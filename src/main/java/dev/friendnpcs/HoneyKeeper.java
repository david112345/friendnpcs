package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.VillagerCareerChangeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The Honey Keeper: a villager who is far too into honey. Not one of the boys, just a guy.
 * He turns up the first time someone bottles a full hive, then lives where he appeared.
 * Talk to him and he gushes. Hand him honey and he pays in emeralds (and gushes harder).
 */
public final class HoneyKeeper implements Listener {

    static final String ID = "honeykeeper";
    private static final TextColor GOLD = TextColor.color(0xF2B233);

    private final FriendNPCsPlugin plugin;
    private Villager body;
    private long nextIdleMs;
    private long nextHarvestLineMs;
    private final Map<UUID, Long> cooldown = new HashMap<>();
    private final Map<UUID, Long> hurtCooldown = new HashMap<>();
    private final Map<UUID, Integer> lastLine = new HashMap<>();
    private final Map<UUID, long[]> paidToday = new HashMap<>(); // player -> {day, emeralds}
    private boolean appearing;

    HoneyKeeper(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("honey-keeper.enabled", true);
    }

    private String name() {
        return plugin.getConfig().getString("honey-keeper.name", "Honey Keeper");
    }

    private List<String> lines(String key) {
        return plugin.getConfig().getStringList("honey-keeper." + key);
    }

    private static ThreadLocalRandom rng() {
        return ThreadLocalRandom.current();
    }

    private static String pick(List<String> l) {
        return l.isEmpty() ? null : l.get(rng().nextInt(l.size()));
    }

    // ================================================================ talking

    private Component line(String text) {
        return Component.text("<", NamedTextColor.GRAY).append(Component.text(name(), GOLD))
                .append(Component.text("> ", NamedTextColor.GRAY))
                .append(Component.text(text, NamedTextColor.WHITE));
    }

    private void sayTo(Player p, String text) {
        if (text != null) p.sendMessage(line(text));
    }

    /** Out loud, to everyone near him. */
    private void sayAloud(String text) {
        if (text == null || body == null) return;
        int r = plugin.getConfig().getInt("honey-keeper.chat-radius", 12);
        for (Player p : body.getLocation().getNearbyPlayers(r)) p.sendMessage(line(text));
    }

    /** A line from the list that isn't the one this player heard last time. */
    private String freshLine(Player p, String key) {
        List<String> l = lines(key);
        if (l.isEmpty()) return null;
        int last = lastLine.getOrDefault(p.getUniqueId(), -1);
        int i = rng().nextInt(l.size());
        if (l.size() > 1 && i == last) i = (i + 1 + rng().nextInt(l.size() - 1)) % l.size();
        lastLine.put(p.getUniqueId(), i);
        return l.get(i);
    }

    // ================================================================ body

    boolean isBody(Entity e) {
        return body != null && e.getUniqueId().equals(body.getUniqueId());
    }

    Location home() {
        return plugin.data().home(ID);
    }

    void setHome(Location at) {
        plugin.data().setHome(ID, at);
        plugin.data().save();
        despawn();
        spawn(at);
    }

    void remove() {
        plugin.data().clearHome(ID);
        plugin.data().save();
        despawn();
    }

    void despawn() {
        if (body != null) body.remove();
        body = null;
    }

    private void spawn(Location at) {
        if (at.getWorld() == null) return;
        body = at.getWorld().spawn(at, Villager.class, v -> {
            NpcBody.markOwned(v, ID);
            v.customName(Component.text(name(), GOLD));
            v.setCustomNameVisible(true);
            v.setProfession(Villager.Profession.FARMER);
            v.setVillagerType(Villager.Type.PLAINS);
            v.setVillagerLevel(5);
            v.setVillagerExperience(250);
            v.setInvulnerable(true);
            v.setRemoveWhenFarAway(false);
            v.setCanPickupItems(false);
            v.setRecipes(List.of());
        });
    }

    /** Every second: keep him alive near home, dripping a little, and occasionally talking. */
    void tick() {
        if (!enabled()) {
            despawn();
            return;
        }
        Location home = home();
        if (home == null || home.getWorld() == null) {
            despawn();
            return;
        }
        boolean loaded = home.getWorld().isChunkLoaded(home.getBlockX() >> 4, home.getBlockZ() >> 4);
        if (body == null || !body.isValid()) {
            body = null;
            if (loaded && !home.getNearbyPlayers(48).isEmpty()) spawn(home);
            return;
        }
        if (!body.getWorld().equals(home.getWorld())) {
            body.teleport(home);
            return;
        }
        double d = body.getLocation().distanceSquared(home);
        // Villager AI ignores walking orders, so when he wanders too far from his hives he
        // just pops back in a puff of honey.
        if (d > 12 * 12) {
            body.getWorld().spawnParticle(Particle.FALLING_HONEY, body.getLocation().add(0, 1.2, 0), 20, 0.3, 0.5, 0.3, 0);
            body.teleport(home);
            body.getWorld().spawnParticle(Particle.FALLING_HONEY, home.clone().add(0, 1.2, 0), 20, 0.3, 0.5, 0.3, 0);
            return;
        }

        Location head = body.getLocation().add(0, 2.1, 0);
        if (rng().nextInt(3) == 0) body.getWorld().spawnParticle(Particle.DRIPPING_HONEY, head, 1, 0.25, 0.05, 0.25, 0);

        long now = System.currentTimeMillis();
        if (now >= nextIdleMs) {
            nextIdleMs = now + rng().nextLong(45_000, 100_000);
            if (!body.getLocation().getNearbyPlayers(10).isEmpty()) {
                boolean bees = !body.getLocation().getNearbyEntitiesByType(Bee.class, 10).isEmpty() || hiveNear(body.getLocation(), 6);
                sayAloud(pick(lines(bees && rng().nextBoolean() ? "bee-lines" : "idle-lines")));
            }
        }
    }

    private static boolean hiveNear(Location at, int r) {
        World w = at.getWorld();
        for (int x = -r; x <= r; x++)
            for (int y = -3; y <= 3; y++)
                for (int z = -r; z <= r; z++) {
                    Material m = w.getBlockAt(at.getBlockX() + x, at.getBlockY() + y, at.getBlockZ() + z).getType();
                    if (m == Material.BEEHIVE || m == Material.BEE_NEST) return true;
                }
        return false;
    }

    // ================================================================ right-click

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEntityEvent e) {
        if (!isBody(e.getRightClicked())) return;
        e.setCancelled(true); // no trading screen
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        if (cooldown.getOrDefault(p.getUniqueId(), 0L) > now) return;
        cooldown.put(p.getUniqueId(), now + 1200);
        body.lookAt(p);

        ItemStack hand = p.getInventory().getItemInMainHand();
        switch (hand.getType()) {
            case HONEY_BOTTLE -> buy(p, hand, plugin.getConfig().getInt("honey-keeper.pay.honey-bottle", 1), "given-lines", true);
            case HONEY_BLOCK -> buy(p, hand, plugin.getConfig().getInt("honey-keeper.pay.honey-block", 4), "block-lines", false);
            case HONEYCOMB, HONEYCOMB_BLOCK -> {
                sayTo(p, freshLine(p, "comb-lines"));
                hearts(3);
            }
            case SUGAR, SUGAR_CANE -> {
                sayTo(p, freshLine(p, "sugar-lines"));
                body.shakeHead();
            }
            case GLASS_BOTTLE -> sayTo(p, freshLine(p, "bottle-lines"));
            default -> {
                sayTo(p, freshLine(p, "talk-lines"));
                body.getWorld().playSound(body.getLocation(), Sound.ENTITY_VILLAGER_AMBIENT, 1f, 0.9f);
            }
        }
    }

    /** He takes one, pays emeralds (up to a daily limit), and has a moment. */
    private void buy(Player p, ItemStack hand, int pay, String linesKey, boolean returnBottle) {
        long day = p.getWorld().getFullTime() / 24000;
        int max = plugin.getConfig().getInt("honey-keeper.max-emeralds-per-day", 16);
        long[] paid = paidToday.computeIfAbsent(p.getUniqueId(), k -> new long[]{day, 0});
        if (paid[0] != day) {
            paid[0] = day;
            paid[1] = 0;
        }
        if (paid[1] + pay > max) {
            sayTo(p, freshLine(p, "too-much-lines"));
            body.shakeHead();
            return;
        }
        paid[1] += pay;
        hand.setAmount(hand.getAmount() - 1);
        if (returnBottle) give(p, new ItemStack(Material.GLASS_BOTTLE));
        if (pay > 0) give(p, new ItemStack(Material.EMERALD, pay));
        sayTo(p, freshLine(p, linesKey));
        hearts(6);
        Location at = body.getLocation().add(0, 1.2, 0);
        body.getWorld().spawnParticle(Particle.FALLING_HONEY, at, 25, 0.4, 0.5, 0.4, 0);
        body.getWorld().playSound(at, Sound.BLOCK_HONEY_BLOCK_SLIDE, 1f, 0.8f);
        body.getWorld().playSound(at, Sound.ENTITY_VILLAGER_CELEBRATE, 1f, 1.1f);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.4f);
    }

    private void hearts(int n) {
        body.getWorld().spawnParticle(Particle.HEART, body.getLocation().add(0, 2.2, 0), n, 0.4, 0.2, 0.4, 0);
    }

    private static void give(Player p, ItemStack item) {
        for (ItemStack left : p.getInventory().addItem(item).values()) p.getWorld().dropItem(p.getLocation(), left);
    }

    // ================================================================ keep him safe and himself

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent e) {
        if (!isBody(e.getEntity())) return;
        e.setCancelled(true);
        if (!(e instanceof EntityDamageByEntityEvent by)) return;
        Player p = by.getDamager() instanceof Player pl ? pl
                : by.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player pl2 ? pl2 : null;
        if (p == null) return;
        long now = System.currentTimeMillis();
        if (hurtCooldown.getOrDefault(p.getUniqueId(), 0L) > now) return;
        hurtCooldown.put(p.getUniqueId(), now + 3000);
        sayTo(p, freshLine(p, "hit-lines"));
        body.shakeHead();
    }

    @EventHandler
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() != null && isBody(e.getTarget())) e.setCancelled(true);
    }

    @EventHandler
    public void onTransform(EntityTransformEvent e) {
        if (isBody(e.getEntity())) e.setCancelled(true); // no witch, no zombie villager
    }

    @EventHandler
    public void onCareer(VillagerCareerChangeEvent e) {
        if (isBody(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onLeash(PlayerLeashEntityEvent e) {
        if (isBody(e.getEntity())) e.setCancelled(true);
    }

    // ================================================================ someone bottles a full hive

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onHarvest(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        if (e.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) return;
        Block b = e.getClickedBlock();
        if (b == null || (b.getType() != Material.BEEHIVE && b.getType() != Material.BEE_NEST)) return;
        if (!(b.getBlockData() instanceof org.bukkit.block.data.type.Beehive hive) || hive.getHoneyLevel() < hive.getMaximumHoneyLevel()) return;
        Material item = e.getPlayer().getInventory().getItemInMainHand().getType();
        if (item != Material.GLASS_BOTTLE && item != Material.SHEARS) return;
        if (!enabled()) return;
        Player p = e.getPlayer();

        if (home() == null) {
            if (plugin.getConfig().getBoolean("honey-keeper.appear-on-harvest", true) && !appearing) appear(p, b.getLocation());
            return;
        }
        if (body != null && body.isValid() && body.getWorld().equals(p.getWorld())
                && body.getLocation().distanceSquared(b.getLocation()) < 16 * 16) {
            long now = System.currentTimeMillis();
            if (now < nextHarvestLineMs) return;
            nextHarvestLineMs = now + 20_000;
            body.lookAt(b.getLocation().add(0.5, 0.5, 0.5));
            sayTo(p, pick(lines("harvest-lines")));
            hearts(2);
        }
    }

    /** His first appearance: summoned by the smell of an opened hive. */
    void appear(Player p, Location hive) {
        Location at = standingSpot(p, hive);
        if (at == null) return;
        appearing = true;
        World w = at.getWorld();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                appearing = false;
                return;
            }
            w.spawnParticle(Particle.FALLING_HONEY, at.clone().add(0, 3, 0), 80, 0.8, 0.6, 0.8, 0);
            w.playSound(at, Sound.ENTITY_BEE_LOOP_AGGRESSIVE, 1f, 1f);
        }, 20L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            appearing = false;
            if (!p.isOnline() || home() != null) return;
            at.setDirection(p.getLocation().toVector().subtract(at.toVector()));
            at.setPitch(0);
            setHome(at);
            w.spawnParticle(Particle.CLOUD, at.clone().add(0, 1, 0), 20, 0.3, 0.6, 0.3, 0.02);
            w.spawnParticle(Particle.FALLING_HONEY, at.clone().add(0, 1.5, 0), 40, 0.5, 0.6, 0.5, 0);
            w.playSound(at, Sound.BLOCK_HONEY_BLOCK_PLACE, 1f, 0.7f);
            w.playSound(at, Sound.ENTITY_VILLAGER_CELEBRATE, 1f, 1f);
            List<Bee> bees = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                double a = i * Math.PI / 2;
                bees.add(w.spawn(at.clone().add(Math.cos(a) * 1.5, 2, Math.sin(a) * 1.5), Bee.class, bee -> {
                    NpcBody.markOwned(bee, "summon:fx:" + p.getUniqueId());
                    bee.setInvulnerable(true);
                    bee.setHasStung(false);
                }));
            }
            List<String> intro = lines("appear-lines");
            for (int i = 0; i < intro.size(); i++) {
                String l = intro.get(i);
                Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) sayTo(p, l); }, 10L + i * 50L);
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                for (Bee bee : bees) {
                    if (bee.isValid()) {
                        bee.getWorld().spawnParticle(Particle.POOF, bee.getLocation(), 3, 0.1, 0.1, 0.1, 0.01);
                        bee.remove();
                    }
                }
            }, 10L + intro.size() * 50L + 40L);
            plugin.getLogger().info("The Honey Keeper showed up near " + p.getName() + " at "
                    + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ());
        }, 50L);
    }

    /** Somewhere to stand a few blocks from the player, near the hive, with ground under it. */
    private static Location standingSpot(Player p, Location hive) {
        Location base = p.getLocation();
        Vector away = base.toVector().subtract(hive.toVector()).setY(0);
        if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
        away.normalize();
        Vector side = new Vector(-away.getZ(), 0, away.getX());
        double[][] tries = {{2, 2}, {2, -2}, {3, 0}, {0, 3}, {0, -3}, {-2, 2}, {-2, -2}, {1, 1}, {1, -1}};
        World w = base.getWorld();
        for (double[] t : tries) {
            Vector off = away.clone().multiply(t[0]).add(side.clone().multiply(t[1]));
            int x = base.getBlockX() + (int) Math.round(off.getX());
            int z = base.getBlockZ() + (int) Math.round(off.getZ());
            for (int y = base.getBlockY() + 2; y >= base.getBlockY() - 3; y--) {
                Block ground = w.getBlockAt(x, y - 1, z);
                if (ground.getType().isSolid() && w.getBlockAt(x, y, z).isPassable() && w.getBlockAt(x, y + 1, z).isPassable()
                        && !w.getBlockAt(x, y, z).isLiquid()) {
                    return new Location(w, x + 0.5, y, z + 0.5);
                }
            }
        }
        return null;
    }

    /** Text for /friends honey. */
    String where() {
        Location h = home();
        if (h == null) return "The Honey Keeper hasn't shown up yet. He comes the first time someone bottles a full hive.";
        return "The Honey Keeper lives at " + h.getWorld().getName() + " " + h.getBlockX() + " " + h.getBlockY() + " " + h.getBlockZ()
                + (body != null && body.isValid() ? " (here now)" : " (area not loaded)");
    }
}
