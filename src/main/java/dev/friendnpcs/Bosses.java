package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Husk;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Vex;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Endgame boss fights.
 *
 * 1. Build an arena: a big round floor around a Lodestone, open sky above it, a wall around the
 *    edge, lit everywhere, and decorated the way that friend likes.
 * 2. Craft a Fight Contract (paper + netherite ingot + nether star) and right-click the Lodestone
 *    with it to sign a friend to that arena. They have to respect you first (high friendship).
 * 3. Right-click the Lodestone, pay a stack of that friend's tokens, and fight. Everyone standing
 *    in the arena joins; more people means more boss health.
 *
 * Win and every fighter gets loot, including (always the first time) that friend's unique item.
 */
public final class Bosses implements Listener {

    private final FriendNPCsPlugin plugin;
    private final Map<String, BossFight> fights = new HashMap<>();
    final Map<UUID, String> lastHitBy = new HashMap<>();
    private final Map<String, Long> itemCooldowns = new HashMap<>();
    private final Set<AbstractArrow> aimbot = new HashSet<>();
    private final Map<UUID, UUID> allies = new HashMap<>(); // vex -> owner
    private final Map<String, Integer> paid = new HashMap<>();
    private final Map<UUID, Long> recentFighters = new HashMap<>();
    private long tick;

    public Bosses(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    void markRecentFighter(Player p) {
        if (p != null) recentFighters.put(p.getUniqueId(), System.currentTimeMillis());
    }

    boolean wasRecentFighter(Player p) {
        if (p == null) return false;
        Long at = recentFighters.get(p.getUniqueId());
        return at != null && System.currentTimeMillis() - at < 30_000L;
    }

    static boolean isArmorOrShield(Player p, ItemStack it) {
        if (it == null || it.getType().isAir()) return false;
        Material m = it.getType();
        if (m == Material.SHIELD || m == Material.ELYTRA || m == Material.TURTLE_HELMET) return true;
        if (Tag.ITEMS_HEAD_ARMOR.isTagged(m) || Tag.ITEMS_CHEST_ARMOR.isTagged(m)
                || Tag.ITEMS_LEG_ARMOR.isTagged(m) || Tag.ITEMS_FOOT_ARMOR.isTagged(m)) return true;
        for (ItemStack worn : p.getInventory().getArmorContents()) {
            if (worn != null && worn.equals(it)) return true;
        }
        return false;
    }

    private double radius() {
        return Math.max(10, Math.min(24, plugin.getConfig().getDouble("bosses.arena-radius", 14)));
    }

    private int tokensNeeded() {
        return plugin.getConfig().getInt("bosses.tokens-to-fight", 5);
    }

    private int friendshipNeeded() {
        return plugin.getConfig().getInt("bosses.friendship-needed", 75);
    }

    int honeyBlocksNeeded() {
        return plugin.getConfig().getInt("bosses.honey-blocks-to-fight", 16);
    }

    int pigIronBlocksNeeded() {
        return plugin.getConfig().getInt("bosses.pig-iron-blocks-to-fight", 8);
    }

    private List<Friend> contenders() {
        List<Friend> l = new ArrayList<>(plugin.friends().all());
        if (plugin.honey() != null && plugin.honey().enabled()) l.add(plugin.honey().identity());
        if (plugin.jackedPig() != null && plugin.jackedPig().enabled() && plugin.jackedPig().unlocked()) l.add(plugin.jackedPig().identity());
        return l;
    }

    /** True while a friend is busy being a boss (FriendManager keeps them despawned). */
    public boolean busy(String friendId) {
        return fights.containsKey(friendId);
    }

    /** True while this player is in a boss fight. */
    public boolean inFight(Player p) {
        for (BossFight f : fights.values()) if (f.isFighter(p)) return true;
        return false;
    }

    void later(long ticks, Runnable r) {
        Bukkit.getScheduler().runTaskLater(plugin, r, Math.max(1, ticks));
    }

    // ================================================================ ticking

    public void tick() {
        tick++;
        for (BossFight f : new ArrayList<>(fights.values())) {
            try {
                f.tick();
                if (f.brawl != null && !f.ended && f.t > 20 * 60 * 6) {
                    f.say("okay I'm bored. we're done here.");
                    f.end(false);
                }
            } catch (Throwable ex) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Boss fight " + f.friend.id + " crashed, ending it", ex);
                f.end(false);
            }
        }
        steerAimbot();
        if (tick % 20 == 0) {
            retargetAllies();
            growCrops();
        }
    }

    // ================================================================ brawls

    /**
     * A friend has had enough of this player: both go up to that friend's sky arena for a real fight.
     * False when it can't happen right now (then they just hit back the old way).
     */
    boolean startBrawl(Friend f, Player p) {
        if (!plugin.getConfig().getBoolean("retaliation.brawl", true)) return false;
        if (busy(f.id) || !canBrawl(p)) return false;
        Location near = p.getLocation();
        int slot = 0;
        while (slotTaken(slot)) slot++;
        if (slot >= Brawl.SLOTS) return false;
        Brawl b = new Brawl(slot, f.id);
        BossFight fight = create(f, b.center, p.getUniqueId(), Brawl.RADIUS);
        fight.brawl = b;
        fight.startCountdown = 60;
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.6f);
        p.getWorld().spawnParticle(Particle.REVERSE_PORTAL, p.getLocation().add(0, 1, 0), 60, 0.4, 0.8, 0.4, 0.1);
        b.bring(plugin, p);
        // whoever else was hitting them comes along
        for (Player o : near.getWorld().getPlayers()) {
            if (o != p && plugin.retaliation() != null && plugin.retaliation().fighting(f, o) && canBrawl(o)
                    && o.getLocation().distanceSquared(near) < 16 * 16) b.bring(plugin, o);
        }
        launch(f, fight);
        for (UUID id : b.returns.keySet()) {
            Player o = Bukkit.getPlayer(id);
            if (o != null) o.sendMessage(Component.text(f.name() + " drags you somewhere private. Win, or /friends flee.", NamedTextColor.GRAY));
        }
        return true;
    }

    private boolean canBrawl(Player p) {
        return !inFight(p) && !p.isDead() && !LifeGame.active(p.getUniqueId()) && !HousePreview.active(p.getUniqueId())
                && (p.getGameMode() == org.bukkit.GameMode.SURVIVAL || p.getGameMode() == org.bukkit.GameMode.ADVENTURE);
    }

    private boolean slotTaken(int slot) {
        for (BossFight f : fights.values()) if (f.brawl != null && f.brawl.slot == slot) return true;
        return false;
    }

    private BossFight brawlOf(Player p) {
        for (BossFight f : fights.values()) {
            if (f.brawl != null && f.brawl.returns.containsKey(p.getUniqueId())) return f;
        }
        return null;
    }

    /** Walks out of a brawl. Returns false if they weren't in one. */
    boolean flee(Player p) {
        BossFight f = brawlOf(p);
        if (f == null) return false;
        f.leave(p, null);
        f.brawl.release(plugin, p);
        p.sendMessage(Component.text("You flee. " + f.friend.name() + " will tell everyone.", NamedTextColor.GRAY));
        if (f.players().isEmpty()) f.end(false);
        return true;
    }

    /** The hit that would kill you in a brawl: back where it started, and the friend's finisher does it instead. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBrawlLethal(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || e.getFinalDamage() < p.getHealth()
                || e.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        BossFight f = brawlOf(p);
        if (f == null) return;
        e.setCancelled(true);
        p.setHealth(1);
        p.setNoDamageTicks(100);
        // out of the damage event first: this teleports
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || p.isDead() || f.brawl.release(plugin, p) == null) return;
            f.leave(p, null);
            if (f.players().isEmpty()) f.end(false);
            // the same tick, so they never see the place they were let go to. The loading screen eats some of the wait
            if (plugin.retaliation() != null) Friend.privately(p, () -> plugin.retaliation().executeFrom(f.friend, p, 45));
            Screen.title(p, net.kyori.adventure.title.Title.title(Component.text("DOWN", NamedTextColor.RED),
                    Component.text(f.friend.name() + " isn't finished", NamedTextColor.GRAY)));
        });
    }

    @EventHandler
    public void onBrawlJoin(org.bukkit.event.player.PlayerJoinEvent e) {
        Player p = e.getPlayer();
        later(5, () -> {
            if (p.isOnline() && brawlOf(p) == null) Brawl.restoreOnJoin(plugin, p);
        });
    }

    @EventHandler
    public void onBrawlQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        for (BossFight f : fights.values()) f.loggedOff(e.getPlayer());
        BossFight f = brawlOf(e.getPlayer());
        if (f != null) f.brawl.returns.remove(e.getPlayer().getUniqueId()); // the saved spot brings them back on join
    }

    /** No endermen gatecrashing. */
    @EventHandler(ignoreCancelled = true)
    public void onBrawlSpawn(org.bukkit.event.entity.CreatureSpawnEvent e) {
        if (e.getSpawnReason() != org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL) return;
        for (BossFight f : fights.values()) {
            if (f.brawl != null && f.w == e.getLocation().getWorld()
                    && e.getLocation().distanceSquared(f.center) < 50 * 50) e.setCancelled(true);
        }
    }

    /** The arena is scenery: no digging it up, no building in it. */
    @EventHandler(ignoreCancelled = true)
    public void onBrawlBreak(org.bukkit.event.block.BlockBreakEvent e) {
        if (brawlOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBrawlPlace(org.bukkit.event.block.BlockPlaceEvent e) {
        if (brawlOf(e.getPlayer()) != null) e.setCancelled(true);
    }

    // ================================================================ fight moves

    private FightKit kitOf(Player p) {
        for (BossFight f : fights.values()) if (f.kit.has(p)) return f.kit;
        return null;
    }

    @EventHandler
    public void onMoveInput(org.bukkit.event.player.PlayerInputEvent e) {
        FightKit k = kitOf(e.getPlayer());
        if (k != null) k.input(e.getPlayer(), e.getInput());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHook(org.bukkit.event.player.PlayerSwapHandItemsEvent e) {
        FightKit k = kitOf(e.getPlayer());
        if (e.getPlayer().getVehicle() instanceof org.bukkit.entity.ItemDisplay) e.setCancelled(true); // a scene has hold of them, like Jacked Pig's bar
        if (k == null) return;
        e.setCancelled(true);
        k.hook(e.getPlayer());
    }

    /** Falls never hurt in a fight, and the boss's helpers can't hit you mid-dash either. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onKitDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || BossFight.hurting()) return;
        FightKit k = kitOf(p);
        if (k == null) return;
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL) e.setCancelled(true);
        else if (e instanceof EntityDamageByEntityEvent && k.safe(p)) {
            k.missed(p);
            e.setCancelled(true);
        }
    }

    public void stopAll() {
        for (BossFight f : new ArrayList<>(fights.values())) {
            // the server's stopping or someone voted the mod off: give the entry cost back
            try {
                Integer n = paid.remove(f.friend.id);
                Player p = f.starter == null ? null : Bukkit.getPlayer(f.starter);
                if (n != null && p != null) {
                    if (f.friend.id.equals(HoneyKeeper.ID)) {
                        Friend.give(p, new ItemStack(Material.HONEY_BLOCK, n));
                        p.sendMessage(Component.text("The fight was called off. Your honey blocks are back.", NamedTextColor.GRAY));
                    } else if (f.friend.id.equals(JackedPig.ID)) {
                        Friend.give(p, new ItemStack(Material.IRON_BLOCK, n));
                        p.sendMessage(Component.text("The fight was called off. Your iron blocks are back.", NamedTextColor.GRAY));
                    } else {
                        ItemStack refund = Items.create(f.friend.tokenItem(), 1);
                        for (int i = 0; i < n; i++) Friend.give(p, refund.clone());
                        p.sendMessage(Component.text("The fight was called off. Your tokens are back.", NamedTextColor.GRAY));
                    }
                }
                f.end(false);
            } catch (Throwable ex) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Couldn't stop the " + f.friend.id + " fight cleanly", ex);
            }
        }
        fights.clear();
        for (UUID id : allies.keySet()) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        allies.clear();
    }

    /** Launches the wild Skeletron-style Jacked Pig boss right where a rare piglet was bred. */
    public boolean startWildPig(Location at, Player breeder) {
        if (plugin.jackedPig() == null || busy(JackedPig.ID)) return false;
        Friend f = plugin.jackedPig().identity();
        BossJackedPig fight = new BossJackedPig(plugin, this, f, at, 24.0,
                breeder == null ? null : breeder.getUniqueId(), true);
        List<Player> in = new ArrayList<>();
        for (Player p : fight.w.getPlayers()) {
            if (!p.isDead() && fight.inArena(p.getLocation())
                    && (p.getGameMode() == org.bukkit.GameMode.SURVIVAL || p.getGameMode() == org.bukkit.GameMode.ADVENTURE)) {
                in.add(p);
            }
        }
        if (breeder != null && breeder.isOnline() && !breeder.isDead() && !in.contains(breeder)
                && (breeder.getGameMode() == org.bukkit.GameMode.SURVIVAL || breeder.getGameMode() == org.bukkit.GameMode.ADVENTURE)) {
            in.add(breeder);
        }
        if (in.isEmpty()) {
            if (breeder != null) {
                breeder.sendMessage(Component.text("Wild Jacked Pig only fights Survival/Adventure players nearby (switch gamemode or use /friends bosstest jackedpig).", NamedTextColor.YELLOW));
            }
            return false;
        }
        f.despawn();
        fights.put(f.id, fight);
        fight.begin(in);
        return true;
    }

    // ================================================================ arenas

    record Check(String label, boolean ok) {
    }

    /** Looks an arena over for a friend. */
    List<Check> checkArena(Block lode, String friend) {
        double r = radius();
        int ri = (int) Math.ceil(r);
        World w = lode.getWorld();
        int x0 = lode.getX(), y0 = lode.getY(), z0 = lode.getZ();
        int cols = 0, floor = 0, blocked = 0, litSamples = 0, lit = 0;
        for (int dx = -ri; dx <= ri; dx++) {
            for (int dz = -ri; dz <= ri; dz++) {
                if (dx * dx + dz * dz > r * r) continue;
                cols++;
                if (w.getBlockAt(x0 + dx, y0 - 1, z0 + dz).getType().isSolid()) floor++;
                boolean col = false;
                for (int h = 0; h < 10 && !col; h++) {
                    if (dx == 0 && dz == 0 && h == 0) continue; // the lodestone itself
                    Block b = w.getBlockAt(x0 + dx, y0 + h, z0 + dz);
                    if (b.getType().isSolid()) col = true;
                }
                if (col) blocked++;
                if (dx % 3 == 0 && dz % 3 == 0) {
                    litSamples++;
                    if (w.getBlockAt(x0 + dx, y0, z0 + dz).getLightFromBlocks() >= 7) lit++;
                }
            }
        }
        // the wall: sample all the way round, just outside the floor
        int samples = 96, walled = 0;
        for (int i = 0; i < samples; i++) {
            double a = Math.PI * 2 * i / samples;
            boolean ok = false;
            for (double rr = r + 0.6; rr <= r + 2.6 && !ok; rr += 0.5) {
                int bx = (int) Math.floor(x0 + 0.5 + Math.cos(a) * rr), bz = (int) Math.floor(z0 + 0.5 + Math.sin(a) * rr);
                boolean high = true;
                for (int h = 0; h < 4; h++) if (!w.getBlockAt(bx, y0 + h, bz).getType().isSolid()) high = false;
                ok = high;
            }
            if (ok) walled++;
        }
        Map<Material, Integer> count = new HashMap<>();
        int ro = ri + 3;
        for (int dx = -ro; dx <= ro; dx++)
            for (int dz = -ro; dz <= ro; dz++)
                for (int h = -1; h <= 10; h++) {
                    Material m = w.getBlockAt(x0 + dx, y0 + h, z0 + dz).getType();
                    if (!m.isAir()) count.merge(m, 1, Integer::sum);
                }

        List<Check> l = new ArrayList<>();
        l.add(new Check("A round floor, " + (ri * 2 + 1) + " wide, centred on this Lodestone (" + pct(floor, cols) + " done)",
                floor >= cols * 0.95));
        l.add(new Check("10 blocks of open space above the floor (" + blocked + " blocked spots, max " + (int) (cols * 0.03) + ")",
                blocked <= cols * 0.03));
        l.add(new Check("A wall at least 4 high all the way around the edge (" + pct(walled, samples) + " done)",
                walled >= samples * 0.9));
        l.add(new Check("Lit up everywhere, no dark spots (" + pct(lit, litSamples) + " lit)", lit >= litSamples * 0.85));
        l.add(theme(friend, count));
        return l;
    }

    private static String pct(int a, int b) {
        return (b == 0 ? 0 : (int) Math.floor(100.0 * a / b)) + "%";
    }

    private static int n(Map<Material, Integer> c, Predicate<Material> p) {
        int t = 0;
        for (var e : c.entrySet()) if (p.test(e.getKey())) t += e.getValue();
        return t;
    }

    private static Check theme(String friend, Map<Material, Integer> c) {
        return switch (friend) {
            case "luke" -> new Check("Luke's setup: 4+ Redstone Lamps and a Jukebox",
                    n(c, m -> m == Material.REDSTONE_LAMP) >= 4 && n(c, m -> m == Material.JUKEBOX) >= 1);
            case "alex" -> new Check("A high-roller floor: 4+ Emerald Blocks and 4+ Gold Blocks",
                    n(c, m -> m == Material.EMERALD_BLOCK) >= 4 && n(c, m -> m == Material.GOLD_BLOCK) >= 4);
            case "derek" -> new Check("Somewhere to impress a date: a Bell and 6+ red flowers",
                    n(c, m -> m == Material.BELL) >= 1 && n(c, m -> m == Material.POPPY || m == Material.ROSE_BUSH
                            || m == Material.RED_TULIP || m == Material.POTTED_POPPY || m == Material.POTTED_RED_TULIP) >= 6);
            case "cooper" -> new Check("The farm: 8+ Hay Bales and a Composter",
                    n(c, m -> m == Material.HAY_BLOCK) >= 8 && n(c, m -> m == Material.COMPOSTER) >= 1);
            case "honeykeeper" -> new Check("The apiary: 4+ Beehives/Bee Nests and 4+ Honey Blocks",
                    n(c, m -> m == Material.BEEHIVE || m == Material.BEE_NEST) >= 4
                            && n(c, m -> m == Material.HONEY_BLOCK) >= 4);
            case JackedPig.ID -> new Check("The Iron Ring: 4+ Iron Blocks and 2+ Anvils",
                    n(c, m -> m == Material.IRON_BLOCK) >= 4
                            && n(c, m -> m == Material.ANVIL || m == Material.CHIPPED_ANVIL || m == Material.DAMAGED_ANVIL) >= 2);
            default -> new Check("The aesthetic: 6+ pink blocks and a Campfire",
                    n(c, m -> m.name().startsWith("PINK_") && m.isBlock()) >= 6
                            && n(c, m -> m == Material.CAMPFIRE || m == Material.SOUL_CAMPFIRE) >= 1);
        };
    }

    private static boolean allOk(List<Check> cs) {
        for (Check c : cs) if (!c.ok()) return false;
        return true;
    }

    /** Which friends are signed to the arena at this lodestone. */
    private List<Friend> signedAt(Block lode) {
        List<Friend> l = new ArrayList<>();
        for (Friend f : contenders()) {
            Block b = arenaOf(f.id);
            if (b != null && b.equals(lode)) l.add(f);
        }
        return l;
    }

    private Block arenaOf(String friend) {
        DataStore d = plugin.data();
        String base = "arena." + friend + ".";
        World w = Bukkit.getWorld(d.getString(base + "world", ""));
        if (w == null) return null;
        return w.getBlockAt(d.getInt(base + "x", 0), d.getInt(base + "y", 0), d.getInt(base + "z", 0));
    }

    void assign(Friend f, Block lode, Player by) {
        DataStore d = plugin.data();
        String base = "arena." + f.id + ".";
        d.set(base + "world", lode.getWorld().getName());
        d.set(base + "x", lode.getX());
        d.set(base + "y", lode.getY());
        d.set(base + "z", lode.getZ());
        d.set(base + "owner-name", by == null ? "admin" : by.getName());
        d.save();
    }

    // ================================================================ lodestone clicks

    @EventHandler(priority = EventPriority.LOW)
    public void onLodestone(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block b = e.getClickedBlock();
        if (b == null || b.getType() != Material.LODESTONE) return;
        Player p = e.getPlayer();
        ItemStack hand = e.getItem();
        if (Items.is(hand, Items.Kind.FIGHT_CONTRACT)) {
            e.setCancelled(true);
            if (plugin.ghost() != null && plugin.ghost().isGhost(p)) {
                p.sendMessage(Component.text("They're way too freaked out to fight a ghost. Wait until the curse wears off.", NamedTextColor.AQUA));
                return;
            }
            pickFriend(p, b);
            return;
        }
        if (p.isSneaking() || (hand != null && hand.getType() == Material.COMPASS)) return;
        List<Friend> signed = signedAt(b);
        if (signed.isEmpty()) return;
        e.setCancelled(true);
        if (plugin.ghost() != null && plugin.ghost().isGhost(p)) {
            p.sendMessage(Component.text("They're way too freaked out to fight a ghost. Wait until the curse wears off.", NamedTextColor.AQUA));
            return;
        }
        if (signed.size() == 1) {
            offerFight(p, signed.get(0), b);
            return;
        }
        List<ActionButton> buttons = new ArrayList<>();
        for (Friend f : signed) buttons.add(button(p, f.name(), pl -> offerFight(pl, f, b)));
        buttons.add(button(p, "Not now", null));
        show(p, Component.text("Who are you fighting?", NamedTextColor.RED), List.of(), buttons);
    }

    private void pickFriend(Player p, Block lode) {
        List<ActionButton> buttons = new ArrayList<>();
        for (Friend f : contenders()) {
            if (plugin.data().home(f.id) == null) continue;
            buttons.add(button(p, f.name(), pl -> contractFor(pl, f, lode)));
        }
        if (buttons.isEmpty()) {
            p.sendMessage(Component.text("You haven't met anyone to fight yet.", NamedTextColor.GRAY));
            return;
        }
        buttons.add(button(p, "Close", null));
        show(p, Component.text("Sign who to this arena?", NamedTextColor.RED),
                List.of(Component.text("They'll look the arena over first. Nobody fights in a dump.", NamedTextColor.GRAY)), buttons);
    }

    private void contractFor(Player p, Friend f, Block lode) {
        if (lode.getType() != Material.LODESTONE) return;
        int fr = f.id.equals(HoneyKeeper.ID) && plugin.honey() != null
                ? plugin.honey().friendship(p)
                : f.id.equals(JackedPig.ID) && plugin.jackedPig() != null
                ? plugin.jackedPig().friendship(p)
                : plugin.data().friendship(p.getUniqueId(), f.id);
        List<Component> lines = new ArrayList<>();
        List<Check> checks = checkArena(lode, f.id);
        boolean respect = fr >= friendshipNeeded();
        lines.add(line(respect, f.name() + " respects you enough to fight you (friendship " + fr + "/" + friendshipNeeded() + ")"));
        for (Check c : checks) lines.add(line(c.ok(), c.label()));
        List<ActionButton> buttons = new ArrayList<>();
        if (respect && allOk(checks)) {
            lines.add(Component.text(" "));
            lines.add(Component.text(f.name() + " will fight here. This uses up the contract.", NamedTextColor.GOLD));
            buttons.add(button(p, "Sign " + f.name() + " to this arena", pl -> {
                if (Friend.countItems(pl.getInventory(), Items.Kind.FIGHT_CONTRACT) == 0) return;
                if (!allOk(checkArena(lode, f.id))) return;
                Friend.removeItems(pl.getInventory(), Items.Kind.FIGHT_CONTRACT, 1);
                assign(f, lode, pl);
                lode.getWorld().playSound(lode.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.6f);
                lode.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, lode.getLocation().add(0.5, 1.2, 0.5), 40, 0.4, 0.5, 0.4, 0.03);
                String costText = f.id.equals(HoneyKeeper.ID) ? honeyBlocksNeeded() + " Honey Blocks"
                        : f.id.equals(JackedPig.ID) ? pigIronBlocksNeeded() + " Iron Blocks"
                        : tokensNeeded() + " of their tokens";
                pl.sendMessage(Component.text(f.name() + " signed. Right-click the Lodestone when you're ready. Bring "
                        + costText + ", good armor, food and potions. Seriously.", NamedTextColor.GOLD));
            }));
        } else {
            lines.add(Component.text(" "));
            lines.add(Component.text("Fix the red ones and try again.", NamedTextColor.GRAY));
        }
        buttons.add(button(p, "Close", null));
        show(p, Component.text(f.name() + "'s arena checklist", NamedTextColor.RED), lines, buttons);
    }

    private static Component line(boolean ok, String text) {
        return Component.text((ok ? "✔  " : "✘  ") + text, ok ? NamedTextColor.GREEN : NamedTextColor.RED);
    }

    private void offerFight(Player p, Friend f, Block lode) {
        boolean isHoney = f.id.equals(HoneyKeeper.ID);
        boolean isPig = f.id.equals(JackedPig.ID);
        List<Component> lines = new ArrayList<>();
        lines.add(Component.text(BossLoot.blurb(f.id), NamedTextColor.GRAY));
        lines.add(Component.text(" "));
        lines.add(Component.text("Costs " + (isHoney ? honeyBlocksNeeded() + "x Honey Block"
                : isPig ? pigIronBlocksNeeded() + "x Iron Block"
                : tokensNeeded() + "x " + tokenName(f)) + ".", NamedTextColor.YELLOW));
        lines.add(Component.text("Everyone standing in the arena fights. More people, more health.", NamedTextColor.GRAY));
        lines.add(Component.text("Die or leave the arena and you're out. Armor helps a little. Dodging helps a lot.", NamedTextColor.GRAY));
        lines.add(Component.text("Drops: " + BossLoot.uniqueName(f.id) + " (always the first win), "
                + BossLoot.signature(f.id) + ", sometimes a " + OverBook.name(f.id) + " book, diamonds, netherite ingots, an enchanted golden apple.", NamedTextColor.GOLD));
        int wins = plugin.data().getInt("boss." + f.id + ".wins." + p.getUniqueId(), 0);
        if (wins > 0) lines.add(Component.text("You've beaten " + f.name() + " " + wins + "x.", NamedTextColor.GREEN));
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button(p, "FIGHT " + f.name().toUpperCase(), pl -> start(pl, f, lode)));
        buttons.add(button(p, "Not yet", null));
        show(p, Component.text(f.name() + ", " + BossLoot.epithet(f.id), NamedTextColor.RED), lines, buttons);
    }

    private static String tokenName(Friend f) {
        ItemStack t = Items.create(f.tokenItem());
        Component n = t.getItemMeta().displayName();
        return n == null ? "tokens" : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(n);
    }

    private void start(Player p, Friend f, Block lode) {
        boolean isHoney = f.id.equals(HoneyKeeper.ID);
        boolean isPig = f.id.equals(JackedPig.ID);
        if (busy(f.id)) {
            p.sendMessage(Component.text(f.name() + " is already fighting someone.", NamedTextColor.RED));
            return;
        }
        for (BossFight other : fights.values()) {
            if (other.center.getBlock().equals(lode)) {
                p.sendMessage(Component.text("There's already a fight in this arena.", NamedTextColor.RED));
                return;
            }
        }
        int fr = isHoney && plugin.honey() != null ? plugin.honey().friendship(p)
                : isPig && plugin.jackedPig() != null ? plugin.jackedPig().friendship(p)
                : plugin.data().friendship(p.getUniqueId(), f.id);
        if (fr < friendshipNeeded()) {
            p.sendMessage(Component.text(f.name() + " will not yet answer your challenge. (friendship " + friendshipNeeded() + ")", NamedTextColor.RED));
            return;
        }
        List<Check> checks = checkArena(lode, f.id);
        if (!allOk(checks)) {
            contractFor(p, f, lode);
            p.sendMessage(Component.text("The arena's not up to standard anymore.", NamedTextColor.RED));
            return;
        }
        if (p.getGameMode() != org.bukkit.GameMode.SURVIVAL && p.getGameMode() != org.bukkit.GameMode.ADVENTURE) {
            p.sendMessage(Component.text("Switch to survival to fight.", NamedTextColor.RED));
            return;
        }
        Location c = lode.getLocation().add(0.5, 0, 0.5);
        BossFight fight = create(f, c, p.getUniqueId());
        if (!fight.inArena(p.getLocation())) {
            p.sendMessage(Component.text("Stand in the arena first.", NamedTextColor.RED));
            return;
        }
        if (isHoney) {
            int need = honeyBlocksNeeded();
            int have = Friend.countPlain(p.getInventory(), Material.HONEY_BLOCK);
            if (have < need) {
                p.sendMessage(Component.text("You need " + need + "x Honey Block (you have " + have + ").", NamedTextColor.RED));
                return;
            }
            Friend.removePlain(p.getInventory(), Material.HONEY_BLOCK, need);
            paid.put(f.id, need);
        } else if (isPig) {
            int need = pigIronBlocksNeeded();
            int have = Friend.countPlain(p.getInventory(), Material.IRON_BLOCK);
            if (have < need) {
                p.sendMessage(Component.text("You need " + need + "x Iron Block (you have " + have + ").", NamedTextColor.RED));
                return;
            }
            Friend.removePlain(p.getInventory(), Material.IRON_BLOCK, need);
            paid.put(f.id, need);
        } else {
            int have = Friend.countItems(p.getInventory(), f.tokenItem());
            if (have < tokensNeeded()) {
                p.sendMessage(Component.text("You need " + tokensNeeded() + "x " + tokenName(f) + " (you have " + have + ").", NamedTextColor.RED));
                return;
            }
            Friend.removeItems(p.getInventory(), f.tokenItem(), tokensNeeded());
            paid.put(f.id, tokensNeeded());
        }
        launch(f, fight);
    }

    BossFight create(Friend f, Location center, UUID starter) {
        return create(f, center, starter, radius());
    }

    private BossFight create(Friend f, Location center, UUID starter, double r) {
        return switch (f.id) {
            case "luke" -> new BossLuke(plugin, this, f, center, r, starter);
            case "alex" -> new BossAlex(plugin, this, f, center, r, starter);
            case "derek" -> new BossDerek(plugin, this, f, center, r, starter);
            case "cooper" -> new BossCooper(plugin, this, f, center, r, starter);
            case "honeykeeper" -> new BossHoney(plugin, this, f, center, r, starter);
            case JackedPig.ID -> new BossJackedPig(plugin, this, f, center, r, starter, false);
            default -> new BossLandon(plugin, this, f, center, r, starter);
        };
    }

    private void launch(Friend f, BossFight fight) {
        f.despawn();
        fights.put(f.id, fight);
        List<Player> in = new ArrayList<>();
        for (Player p : fight.w.getPlayers()) {
            if (!p.isDead() && fight.inArena(p.getLocation())
                    && (p.getGameMode() == org.bukkit.GameMode.SURVIVAL || p.getGameMode() == org.bukkit.GameMode.ADVENTURE)) in.add(p);
        }
        fight.begin(in);
    }

    void fightEnded(BossFight f, boolean won) {
        for (UUID id : f.everFought()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) markRecentFighter(p);
        }
        fights.remove(f.friend.id);
        paid.remove(f.friend.id);
        if (f.brawl != null) {
            brawlEnded(f, won);
            return;
        }
        if (won) {
            reward(f);
            if (f.friend.id.equals(JackedPig.ID) && plugin.jackedPig() != null) {
                List<Player> winners = new ArrayList<>();
                for (UUID id : f.everFought()) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) winners.add(p);
                }
                plugin.jackedPig().onDefeated(f.center, winners);
            }
        } else {
            for (UUID id : f.everFought()) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    String forfeit = f.friend.id.equals(HoneyKeeper.ID) ? "honey blocks"
                            : f.friend.id.equals(JackedPig.ID) ? "iron blocks"
                            : "tokens";
                    p.sendMessage(Component.text(f.friend.name() + " prevails. "
                            + (f instanceof BossJackedPig jp && jp.wild
                                ? "The Iron Boar recedes into legend until another rare piglet rises."
                                : "Your " + forfeit + " are forfeit."), NamedTextColor.RED));
                }
            }
        }
    }

    private void brawlEnded(BossFight f, boolean won) {
        Player first = null;
        Location at = null;
        for (UUID id : new ArrayList<>(f.brawl.returns.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || p.isDead()) continue;
            Location back = f.brawl.release(plugin, p);
            if (first == null) {
                first = p;
                at = back;
            }
            if (won) {
                brawlReward(f, p);
                p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                Screen.title(p, net.kyori.adventure.title.Title.title(Component.text("VICTORY", NamedTextColor.GOLD),
                        Component.text(f.friend.name() + " is down", NamedTextColor.GRAY)));
            }
        }
        f.brawl.returns.clear();
        f.brawl.demolish();
        if (won && first != null) f.friend.beaten(first, at);
    }

    /** bosses.reward-multiplier: scales diamonds, netherite, apples, tokens and XP (never the unique). */
    private int scaled(int n) {
        return Math.max(1, (int) Math.round(n * Math.max(0, plugin.getConfig().getDouble("bosses.reward-multiplier", 1.0))));
    }

    /**
     * What only this one carries, and nobody pays out like anybody else: Luke drops maxed books, Alex flips a coin over
     * the pile, Derek hands over diamonds, Cooper feeds you, Landon keeps you alive, and so on. {@code big} = an arena win.
     */
    private String friendLoot(List<ItemStack> loot, Friend f, boolean big) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int k = big ? 2 : 1;
        if (!f.id.equals(HoneyKeeper.ID) && !f.id.equals(JackedPig.ID)) {
            for (int i = 0, n = scaled(big ? 8 : 3); i < n; i++) loot.add(Items.create(f.tokenItem()));
        }
        switch (f.id) {
            case "luke" -> {
                for (int i = 0; i < k; i++) loot.add(maxedBook(r));
                loot.add(new ItemStack(Material.EXPERIENCE_BOTTLE, Math.min(64, scaled(32 * k))));
                loot.add(Items.create(Items.Kind.GAMER_FUEL, scaled(2 * k)));
                return k == 1 ? "a maxed enchanted book and 32 bottles of XP" : "two maxed enchanted books and a stack of XP";
            }
            case "alex" -> {
                boolean heads = r.nextBoolean();
                int n = heads ? 3 : 1;
                loot.add(new ItemStack(Material.EMERALD_BLOCK, Math.min(64, scaled(6 * k * n))));
                loot.add(new ItemStack(Material.GOLD_BLOCK, Math.min(64, scaled(4 * k * n))));
                return heads ? "he flipped you for it and you won. TRIPLE: " + scaled(6 * k * n) + " emerald blocks" : "he flipped you for triple and you lost. "
                        + scaled(6 * k) + " emerald blocks";
            }
            case "derek" -> {
                loot.add(new ItemStack(Material.DIAMOND, Math.min(64, scaled(14 * k))));
                loot.add(Items.create(Items.Kind.COLOGNE, scaled(2 * k)));
                return "the diamonds he was saving for somebody, and his cologne";
            }
            case "cooper" -> {
                loot.add(new ItemStack(Material.GOLDEN_CARROT, Math.min(64, scaled(32 * k))));
                loot.add(new ItemStack(Material.GOLDEN_APPLE, scaled(6 * k)));
                loot.add(new ItemStack(Material.BONE_BLOCK, Math.min(64, scaled(16 * k))));
                return "a golden harvest";
            }
            case HoneyKeeper.ID -> {
                loot.add(Items.create(Items.Kind.GOLDEN_NECTAR, scaled(4 * k)));
                loot.add(new ItemStack(Material.HONEY_BLOCK, Math.min(64, scaled(12 * k))));
                loot.add(new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, scaled(k)));
                return "his good jar, and an enchanted golden apple";
            }
            case JackedPig.ID -> {
                loot.add(Items.create(Items.Kind.STEROIDS, scaled(k)));
                loot.add(new ItemStack(Material.ANCIENT_DEBRIS, scaled(3 * k)));
                loot.add(new ItemStack(Material.IRON_BLOCK, Math.min(64, scaled(12 * k))));
                return "his plates: ancient debris and iron";
            }
            default -> {
                for (int i = 0, n = scaled(k); i < n; i++) loot.add(new ItemStack(Material.TOTEM_OF_UNDYING));
                loot.add(Items.create(Items.Kind.SPECIAL_BROWNIE, scaled(4 * k)));
                return "a totem of undying and a tray of brownies";
            }
        }
    }

    /** One win in five: a book past the normal limit. */
    private String overBook(List<ItemStack> loot, Friend f) {
        if (ThreadLocalRandom.current().nextDouble() >= plugin.getConfig().getDouble("bosses.over-book-chance", 0.2)) return "";
        loot.add(OverBook.create(f.id));
        return ", AND a " + OverBook.name(f.id) + " book";
    }

    private static ItemStack maxedBook(ThreadLocalRandom r) {
        var all = List.of(org.bukkit.enchantments.Enchantment.SHARPNESS, org.bukkit.enchantments.Enchantment.PROTECTION,
                org.bukkit.enchantments.Enchantment.EFFICIENCY, org.bukkit.enchantments.Enchantment.POWER, org.bukkit.enchantments.Enchantment.MENDING,
                org.bukkit.enchantments.Enchantment.UNBREAKING, org.bukkit.enchantments.Enchantment.FORTUNE, org.bukkit.enchantments.Enchantment.LOOTING);
        var e = all.get(r.nextInt(all.size()));
        ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
        book.editMeta(org.bukkit.inventory.meta.EnchantmentStorageMeta.class, m -> m.addStoredEnchant(e, e.getMaxLevel(), false));
        return book;
    }

    /** Winning a brawl: everyone who pulled their weight gets their own share, straight into their inventory. */
    private void brawlReward(BossFight f, Player p) {
        if (f.everFought().size() > 1 && f.dealt.getOrDefault(p.getUniqueId(), 0.0) < f.maxHp * 0.03) {
            p.sendMessage(Component.text("You didn't do enough damage to get any loot.", NamedTextColor.GRAY));
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        List<ItemStack> loot = new ArrayList<>();
        boolean unique = r.nextDouble() < plugin.getConfig().getDouble("bosses.brawl-unique-chance", 0.1);
        if (unique) loot.add(BossLoot.unique(f.friend.id));
        String got = friendLoot(loot, f.friend, false) + overBook(loot, f.friend);
        plugin.progress().won(f.friend.id, loot);
        int diamonds = scaled(r.nextInt(6, 11)), scrap = scaled(r.nextInt(1, 3));
        loot.add(new ItemStack(Material.DIAMOND, diamonds));
        loot.add(new ItemStack(Material.NETHERITE_SCRAP, scrap));
        Friend.give(p, loot.toArray(new ItemStack[0]));
        p.giveExp(scaled(1500));
        p.sendMessage(Component.text("You beat " + f.friend.name() + ": " + got + ". Plus " + diamonds + " diamonds and " + scrap + " netherite scrap."
                + (unique ? " And they dropped " + BossLoot.uniqueName(f.friend.id) + "!" : ""), NamedTextColor.GOLD));
    }

    private void reward(BossFight f) {
        DataStore d = plugin.data();
        boolean isPig = f.friend.id.equals(JackedPig.ID);
        List<String> names = new ArrayList<>();
        double min = f.maxHp * 0.03;
        for (UUID id : f.everFought()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            if (f.everFought().size() > 1 && f.dealt.getOrDefault(id, 0.0) < min) {
                p.sendMessage(Component.text("You didn't do enough damage to get any loot.", NamedTextColor.GRAY));
                continue;
            }
            names.add(p.getName());
            String key = "boss." + f.friend.id + ".wins." + id;
            int wins = d.getInt(key, 0);
            d.set(key, wins + 1);
            ThreadLocalRandom r = ThreadLocalRandom.current();
            boolean unique = wins == 0 || r.nextDouble() < plugin.getConfig().getDouble("bosses.unique-chance", 0.33);
            if (isPig && plugin.steroids() != null && !plugin.steroids().hasLearnedRecipe(p)) unique = true;
            List<ItemStack> loot = new ArrayList<>();
            if (unique) loot.add(BossLoot.unique(f.friend.id));
            String got = friendLoot(loot, f.friend, true) + overBook(loot, f.friend);
            plugin.progress().won(f.friend.id, loot);
            loot.add(new ItemStack(Material.DIAMOND, scaled(wins == 0 ? 32 : r.nextInt(14, 21))));
            loot.add(new ItemStack(Material.NETHERITE_INGOT, scaled(wins == 0 ? 4 : r.nextInt(2, 4))));
            loot.add(new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, scaled(wins == 0 ? 2 : 1)));
            Friend.give(p, loot.toArray(new ItemStack[0]));
            p.giveExp(scaled(4000));
            if (wins == 0) d.addFriendship(p.getUniqueId(), f.friend.id, plugin.getConfig().getInt("bosses.first-win-friendship", 20));
            p.sendMessage(Component.text("Victory over " + f.friend.name() + "! " + (wins == 0
                    ? "Claimed " + BossLoot.uniqueName(f.friend.id) + " \u2014 their regard deepens."
                    : "Victory #" + (wins + 1) + ".") + " You got " + got + ".", NamedTextColor.GOLD));
        }
        d.save();
        if (!names.isEmpty()) {
            Bukkit.broadcast(Component.text(String.join(", ", names) + " beat " + f.friend.name() + ", "
                    + BossLoot.epithet(f.friend.id) + "!", NamedTextColor.GOLD));
        }
    }

    // ================================================================ admin

    /** /friends arena: sign a friend to the lodestone at a spot without any checks. */
    public void adminAssign(CommandSender to, Friend f, Block lode) {
        if (lode.getType() != Material.LODESTONE) {
            to.sendMessage(Component.text("No lodestone there.", NamedTextColor.RED));
            return;
        }
        assign(f, lode, null);
        to.sendMessage(Component.text(f.name() + " is signed to the arena at " + lode.getX() + " " + lode.getY() + " " + lode.getZ(), NamedTextColor.GREEN));
        for (Check c : checkArena(lode, f.id)) {
            to.sendMessage(Component.text((c.ok() ? "OK  " : "NO  ") + c.label(), c.ok() ? NamedTextColor.GREEN : NamedTextColor.RED));
        }
    }

    /** /friends bosstest: runs a friend's fight in their arena against a dummy. */
    public void adminTest(CommandSender to, Friend f, int phase, String move) {
        Block lode = arenaOf(f.id);
        if (lode == null) {
            to.sendMessage(Component.text(f.name() + " has no arena. /friends arena first.", NamedTextColor.RED));
            return;
        }
        if (busy(f.id)) fights.get(f.id).end(false);
        BossFight fight = create(f, lode.getLocation().add(0.5, 0, 0.5), null);
        Location at = fight.center.clone().add(5, 0, 0);
        fight.dummy = fight.w.spawn(at, Husk.class, h -> {
            NpcBody.markOwned(h, "boss:" + f.id);
            h.setAI(false);
            h.customName(Component.text("Test Dummy"));
            var hp = h.getAttribute(Attribute.MAX_HEALTH);
            if (hp != null) hp.setBaseValue(1024);
            h.setHealth(1024);
        });
        launch(f, fight);
        fight.maxHp = fight.hp = fight.health();
        if (phase > 1 || move != null) {
            later(110, () -> {
                if (fight.ended) return;
                fight.forcePhase(phase);
                if (move != null) later(55, () -> {
                    if (!fight.ended) fight.startMove(new BossFight.Move(move, 140, 1));
                });
            });
        }
        to.sendMessage(Component.text("Testing " + f.name() + " (phase " + phase + (move != null ? ", " + move : "") + ").", NamedTextColor.GREEN));
    }

    public String adminStatus() {
        if (fights.isEmpty()) return "No fights.";
        StringBuilder sb = new StringBuilder();
        for (BossFight f : fights.values()) {
            sb.append(f.friend.id).append(": phase ").append(f.phase).append(", hp ").append((int) f.hp).append('/')
                    .append((int) f.maxHp).append(", t ").append(f.t).append(", adds ").append(f.adds.size())
                    .append(", dummy hp ").append(f.dummy == null ? "-" : (int) f.dummy.getHealth()).append("; ");
        }
        return sb.toString();
    }

    public void adminHit(String friend, double amount) {
        BossFight f = fights.get(friend);
        if (f == null) return;
        f.hp -= amount;
        if (f.hp <= 0) {
            f.hp = 0;
            f.end(true);
        }
    }

    /** Forces a move on a running fight (and tops the test dummy up). */
    public void adminMove(String friend, String move) {
        BossFight f = fights.get(friend);
        if (f == null) return;
        if (f.dummy != null && f.dummy.isValid()) f.dummy.setHealth(1024);
        f.startMove(new BossFight.Move(move, 140, 1));
    }

    /** Drops every boss's unique item (and a contract) at a friend's arena. For admins. */
    public void adminLoot(CommandSender to, String friend) {
        Block b = arenaOf(friend);
        if (b == null) {
            to.sendMessage(Component.text("No arena for " + friend, NamedTextColor.RED));
            return;
        }
        Location l = b.getLocation().add(0.5, 1.2, 0.5);
        List<ItemStack> all = new ArrayList<>();
        all.add(Items.create(Items.Kind.FIGHT_CONTRACT));
        for (String id : List.of("luke", "alex", "derek", "cooper", "landon", "honeykeeper", JackedPig.ID)) all.add(BossLoot.unique(id));
        for (ItemStack it : all) l.getWorld().dropItem(l, it);
        to.sendMessage(Component.text("Dropped " + all.size() + " items at " + b.getX() + " " + b.getY() + " " + b.getZ(), NamedTextColor.GREEN));
    }

    public void adminStop() {
        for (BossFight f : new ArrayList<>(fights.values())) f.end(false);
    }

    /** For /friends: a line about a friend's arena, or null. */
    public String arenaLine(Friend f, Player p) {
        Block b = arenaOf(f.id);
        int wins = p == null ? 0 : plugin.data().getInt("boss." + f.id + ".wins." + p.getUniqueId(), 0);
        if (busy(f.id)) return "fighting someone right now";
        if (b == null) return null;
        return "arena at " + b.getX() + " " + b.getY() + " " + b.getZ() + (wins > 0 ? ", beaten " + wins + "x" : "");
    }

    // ================================================================ fight events

    private BossFight fightOf(Entity e) {
        String owner = NpcBody.ownerOf(e);
        if (owner == null || !owner.startsWith("boss:")) return null;
        return fights.get(owner.substring(5));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBossDamaged(EntityDamageEvent e) {
        Entity hit = e.getEntity();
        BossFight f = fightOf(hit);
        if (f == null) {
            // ours, but its fight is over (or an ally)
            String owner = NpcBody.ownerOf(hit);
            if (owner != null && owner.startsWith("boss:") && hit instanceof LivingEntity) e.setCancelled(true);
            return;
        }
        if (hit instanceof org.bukkit.entity.Display) {
            e.setCancelled(true);
            return;
        }
        if (f.dummy != null && hit.equals(f.dummy)) return;
        Player by = null;
        if (e instanceof EntityDamageByEntityEvent be) {
            Entity d = be.getDamager();
            if (d instanceof Player pl) by = pl;
            else if (d instanceof Projectile pr && pr.getShooter() instanceof Player pl) by = pl;
            else if (allies.containsKey(d.getUniqueId())) by = Bukkit.getPlayer(allies.get(d.getUniqueId()));
            // the boss's own adds don't hurt each other
            if (fightOf(d) == f) {
                e.setCancelled(true);
                return;
            }
        }
        if (!f.isBody(hit)) return; // an add: normal damage
        e.setCancelled(true);
        if (by == null) return;
        if (!f.isFighter(by)) {
            if (f.canJoin(by)) {
                f.join(by);
            } else {
                Screen.bar(by, Component.text("Get in the arena to fight.", NamedTextColor.GRAY));
                return;
            }
        }
        f.hitBody(by, hit, e.getDamage());
    }

    @EventHandler
    public void onAddTarget(EntityTargetEvent e) {
        BossFight f = fightOf(e.getEntity());
        if (f != null) {
            Entity tg = e.getTarget();
            if (tg == null || !f.isFighter(tg)) {
                e.setCancelled(true);
                if (e.getEntity() instanceof Mob m) {
                    LivingEntity want = f.spreadAddTarget(m);
                    if (want != null && want.getWorld() == m.getWorld()) m.setTarget(want);
                }
            }
            return;
        }
        if (allies.containsKey(e.getEntity().getUniqueId())) {
            Entity tg = e.getTarget();
            if (tg instanceof Player || (tg != null && allies.containsKey(tg.getUniqueId()))
                    || (tg != null && plugin.friends().owner(tg) != null)) e.setCancelled(true);
        }
    }

    @EventHandler
    public void onAddDeath(EntityDeathEvent e) {
        String owner = NpcBody.ownerOf(e.getEntity());
        if (owner != null && (owner.startsWith("boss:") || owner.startsWith("ally:"))) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
        allies.remove(e.getEntity().getUniqueId());
    }

    @EventHandler
    public void onAddCombust(EntityCombustEvent e) {
        String owner = NpcBody.ownerOf(e.getEntity());
        if (owner != null && owner.startsWith("boss:")) e.setCancelled(true);
    }

    /** Marks fighter state before vanilla armor durability fires when a boss or its add hits a player. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBossAddHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Entity attacker = e.getDamager();
        if (attacker instanceof Projectile pr && pr.getShooter() instanceof Entity se) attacker = se;
        String owner = NpcBody.ownerOf(attacker);
        if (fightOf(attacker) != null || (owner != null && owner.startsWith("boss:"))) {
            markRecentFighter(p);
        }
    }

    /** Boss hits are huge; vanilla would grind your armor to nothing in one fight. In a fight, armor doesn't wear. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArmorWear(org.bukkit.event.player.PlayerItemDamageEvent e) {
        if (plugin.getConfig().getBoolean("bosses.armor-wears", false)) return;
        Player p = e.getPlayer();
        if (!isArmorOrShield(p, e.getItem())) return;
        boolean protect = BossFight.hurting() || wasRecentFighter(p);
        if (!protect) {
            for (BossFight f : fights.values()) {
                if (f.isFighter(p) || f.everFought().contains(p.getUniqueId())
                        || (f.w == p.getWorld() && p.getLocation().distanceSquared(f.center) <= Math.pow(f.radius + 24, 2))) {
                    protect = true;
                    break;
                }
            }
        }
        if (protect) {
            e.setDamage(0);
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        BossFight br = brawlOf(p);
        if (br != null) { // died for good up there (/kill): they respawn at home as usual
            br.brawl.returns.remove(p.getUniqueId());
            Brawl.forget(plugin, p.getUniqueId());
        }
        String by = lastHitBy.remove(p.getUniqueId());
        boolean bossDeath = by != null || wasRecentFighter(p);
        recentFighters.remove(p.getUniqueId());
        boolean teammatesRemain = false;
        int graceSecs = 0;
        for (BossFight f : fights.values()) {
            if (f.isFighter(p) || f.everFought().contains(p.getUniqueId())) {
                bossDeath = true;
                f.leave(p, null);
                f.refreshFighters();
                if (!f.players().isEmpty()) teammatesRemain = true;
                else graceSecs = Math.max(graceSecs, f.emptyGraceSeconds());
            }
        }
        if (!bossDeath) return;
        if (plugin.getConfig().getBoolean("bosses.keep-inventory", true)) {
            // dying to a boss doesn't cost you your stuff: you keep everything, XP included
            e.setKeepInventory(true);
            e.getDrops().clear();
            e.setKeepLevel(true);
            e.setDroppedExp(0);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) p.sendMessage(Component.text("Your pack remains \u2014 the ring claims no gear.",
                        NamedTextColor.GRAY));
            }, 30L);
        }
        if (by != null) e.deathMessage(Component.text(p.getName() + " was destroyed by " + by, NamedTextColor.RED));
        String castMsg = teammatesRemain
                ? "You are cast from the ring \u2014 your teammates fight on! Run back in to rejoin."
                : graceSecs > 0
                    ? "You are cast from the ring \u2014 return within " + graceSecs + "s to keep the fight alive."
                    : "You are cast from the ring.";
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) p.sendMessage(Component.text(castMsg, NamedTextColor.GRAY));
        }, 20L);
    }

    // ================================================================ the loot doing things

    @EventHandler
    public void onShoot(EntityShootBowEvent e) {
        if (e.getEntity() instanceof Player && Items.is(e.getBow(), Items.Kind.AIMBOT) && e.getProjectile() instanceof AbstractArrow a) {
            aimbot.add(a);
        }
    }

    private boolean aimable(LivingEntity e, Player shooter) {
        if (e.equals(shooter) || e.isDead()) return false;
        BossFight f = fightOf(e);
        if (f != null) return f.isFighter(shooter) && !(e instanceof org.bukkit.entity.Display);
        if (e.getScoreboardTags().contains(NpcBody.ENTITY_TAG)) return false; // friends, cars, allies
        return e instanceof Enemy;
    }

    private void steerAimbot() {
        for (Iterator<AbstractArrow> it = aimbot.iterator(); it.hasNext(); ) {
            AbstractArrow a = it.next();
            if (!a.isValid() || a.isInBlock() || a.isOnGround() || a.getTicksLived() > 100 || !(a.getShooter() instanceof Player p)) {
                it.remove();
                continue;
            }
            Vector v = a.getVelocity();
            double speed = v.length();
            if (speed < 0.3) continue;
            LivingEntity best = null;
            double bestScore = Double.MAX_VALUE;
            for (Entity n : a.getNearbyEntities(20, 12, 20)) {
                if (!(n instanceof LivingEntity le) || !aimable(le, p)) continue;
                Vector to = BossFight.bodyCenter(le).toVector().subtract(a.getLocation().toVector());
                double dist = to.length();
                if (dist < 0.01 || to.clone().normalize().dot(v.clone().normalize()) < 0.4) continue;
                if (dist < bestScore) {
                    bestScore = dist;
                    best = le;
                }
            }
            if (best == null) continue;
            Vector want = BossFight.bodyCenter(best).toVector().subtract(a.getLocation().toVector()).normalize().multiply(speed);
            a.setVelocity(v.add(want.subtract(v).multiply(0.3)).normalize().multiply(speed));
            if (a.getTicksLived() % 2 == 0) a.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, a.getLocation(), 1, 0, 0, 0, 0);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLucky(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (!Items.is(p.getInventory().getItemInOffHand(), Items.Kind.LUCKY_POD)) return;
        switch (e.getCause()) {
            case ENTITY_ATTACK, ENTITY_SWEEP_ATTACK, PROJECTILE, ENTITY_EXPLOSION, BLOCK_EXPLOSION, MAGIC, SONIC_BOOM,
                 THORNS, FALLING_BLOCK, CONTACT, FIRE, LAVA, HOT_FLOOR, LIGHTNING, POISON, WITHER, DRAGON_BREATH -> {
            }
            default -> {
                return;
            }
        }
        if (ThreadLocalRandom.current().nextDouble() >= plugin.getConfig().getDouble("bosses.lucky-pod-dodge", 0.2)) return;
        e.setCancelled(true);
        p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, p.getLocation().add(0, 1, 0), 12, 0.4, 0.6, 0.4);
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.8f);
        Screen.bar(p, Component.text("lucky.", NamedTextColor.GREEN));
    }

    private boolean cooldown(Player p, String what, int seconds) {
        String k = p.getUniqueId() + "|" + what;
        long now = System.currentTimeMillis();
        Long until = itemCooldowns.get(k);
        if (until != null && now < until) {
            Screen.bar(p, Component.text("Ready in " + (until - now + 999) / 1000 + "s", NamedTextColor.GRAY));
            return true;
        }
        itemCooldowns.put(k, now + seconds * 1000L);
        return false;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack it = e.getItem();
        Player p = e.getPlayer();
        if (Items.is(it, Items.Kind.LANDONS_STASH)) {
            e.setCancelled(true);
            if (cooldown(p, "stash", plugin.getConfig().getInt("bosses.stash-cooldown-seconds", 120))) return;
            p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 8, 1));
            p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 20 * 60, 1));
            p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 20 * 20, 0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.SATURATION, 20, 4));
            p.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, p.getEyeLocation(), 8, 0.3, 0.2, 0.3, 0.01);
            p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_EAT, 1f, 1f);
            Screen.bar(p, Component.text("don't ask what's in it.", NamedTextColor.LIGHT_PURPLE));
        } else if (Items.is(it, Items.Kind.BLACK_BOOK)) {
            e.setCancelled(true);
            if (cooldown(p, "book", plugin.getConfig().getInt("bosses.black-book-cooldown-seconds", 90))) return;
            callGirlfriends(p);
        }
    }

    private void callGirlfriends(Player p) {
        List<String> names = plugin.getConfig().getStringList("friends.derek.girlfriend-names");
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < 3; i++) {
            String name = names.isEmpty() ? "Derek's ex" : names.get(r.nextInt(names.size()));
            Location at = p.getLocation().add(r.nextDouble(-1.5, 1.5), 1.5, r.nextDouble(-1.5, 1.5));
            Vex v = p.getWorld().spawn(at, Vex.class, x -> {
                NpcBody.markOwned(x, "ally:" + p.getUniqueId());
                x.customName(Component.text(name + " (on your side)", NamedTextColor.LIGHT_PURPLE));
                x.setCustomNameVisible(true);
                x.setLimitedLifetimeTicks(20 * 30);
                x.getEquipment().setItemInMainHandDropChance(0);
            });
            allies.put(v.getUniqueId(), p.getUniqueId());
            later(20 * 31, () -> {
                allies.remove(v.getUniqueId());
                if (v.isValid()) v.remove();
            });
        }
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.5f);
        Screen.bar(p, Component.text("You called three of Derek's exes. They hate monsters more than they hate him.", NamedTextColor.LIGHT_PURPLE));
        retargetAllies();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCrownAttack(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof LivingEntity target)) return;
        Player p = null;
        if (e.getDamager() instanceof Player pl) p = pl;
        else if (e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player pl) p = pl;
        if (p == null || !Items.is(p.getInventory().getHelmet(), Items.Kind.BEE_CROWN)) return;
        if (!aimable(target, p)) return;
        String k = p.getUniqueId() + "|crown_bees";
        long now = System.currentTimeMillis();
        Long until = itemCooldowns.get(k);
        if (until != null && now < until) return;
        itemCooldowns.put(k, now + 12_000L);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        final Player owner = p;
        for (int i = 0; i < 2; i++) {
            Location at = owner.getLocation().add(r.nextDouble(-1.2, 1.2), 1.6, r.nextDouble(-1.2, 1.2));
            org.bukkit.entity.Bee bee = owner.getWorld().spawn(at, org.bukkit.entity.Bee.class, b -> {
                NpcBody.markOwned(b, "ally:" + owner.getUniqueId());
                b.customName(Component.text("Royal Bee (on your side)", NamedTextColor.GOLD));
                b.setCustomNameVisible(true);
                b.setAnger(20 * 18);
                b.setHasStung(false);
                b.setTarget(target);
            });
            allies.put(bee.getUniqueId(), owner.getUniqueId());
            later(20 * 18, () -> {
                allies.remove(bee.getUniqueId());
                if (bee.isValid()) bee.remove();
            });
        }
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BEE_LOOP_AGGRESSIVE, 0.9f, 1.2f);
        Screen.bar(p, Component.text("The hive answers your call!", NamedTextColor.GOLD));
    }

    private void retargetAllies() {
        for (Iterator<Map.Entry<UUID, UUID>> it = allies.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            Entity e = Bukkit.getEntity(en.getKey());
            Player owner = Bukkit.getPlayer(en.getValue());
            if (!(e instanceof Mob m) || !m.isValid() || owner == null) {
                if (e != null) e.remove();
                it.remove();
                continue;
            }
            if (m instanceof org.bukkit.entity.Bee bee) {
                bee.setHasStung(false);
                bee.setAnger(200);
            }
            if (m.getTarget() != null && m.getTarget().isValid() && !m.getTarget().isDead()) continue;
            LivingEntity best = null;
            double bd = Double.MAX_VALUE;
            for (Entity n : owner.getNearbyEntities(16, 8, 16)) {
                if (!(n instanceof LivingEntity le) || !aimable(le, owner)) continue;
                double d = n.getLocation().distanceSquared(owner.getLocation());
                if (d < bd) {
                    bd = d;
                    best = le;
                }
            }
            if (best != null) m.setTarget(best);
            else if (m.getLocation().distanceSquared(owner.getLocation()) > 36) m.teleport(owner.getLocation().add(0, 2, 0));
        }
    }

    /** Dad's Pitchfork: crops near you grow while you hold it. */
    private void growCrops() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!Items.is(p.getInventory().getItemInMainHand(), Items.Kind.DADS_PITCHFORK)) continue;
            Location l = p.getLocation();
            int grown = 0;
            for (int i = 0; i < 40 && grown < 3; i++) {
                Block b = l.getWorld().getBlockAt(l.getBlockX() + r.nextInt(-6, 7), l.getBlockY() + r.nextInt(-2, 2),
                        l.getBlockZ() + r.nextInt(-6, 7));
                if (!(b.getBlockData() instanceof Ageable a) || a.getAge() >= a.getMaximumAge()) continue;
                if (!Tag.CROPS.isTagged(b.getType()) && b.getType() != Material.SWEET_BERRY_BUSH
                        && b.getType() != Material.NETHER_WART && b.getType() != Material.COCOA) continue;
                a.setAge(a.getAge() + 1);
                b.setBlockData(a);
                b.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, b.getLocation().add(0.5, 0.5, 0.5), 4, 0.3, 0.3, 0.3);
                grown++;
            }
        }
    }

    // ================================================================ dialog helpers

    private ActionButton button(Player p, String label, Consumer<Player> click) {
        UUID id = p.getUniqueId();
        DialogAction action = click == null ? null : DialogAction.customClick(
                (view, audience) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    Player pl = Bukkit.getPlayer(id);
                    if (pl != null && plugin.running() && plugin.bosses() == this) click.accept(pl);
                }),
                ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build());
        return ActionButton.create(Component.text(label), null, 300, action);
    }

    private static void show(Player p, Component title, List<Component> body, List<ActionButton> buttons) {
        List<DialogBody> bodies = new ArrayList<>();
        for (Component c : body) bodies.add(DialogBody.plainMessage(c, 380));
        p.showDialog(Dialog.create(d -> d.empty()
                .base(DialogBase.builder(title).canCloseWithEscape(true).body(bodies).build())
                .type(DialogType.multiAction(buttons).columns(1).build())));
    }
}
