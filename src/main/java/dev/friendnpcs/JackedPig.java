package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Jacked Pig: has a 1/100 chance to mutate from a newly bred piglet into a massive
 * Skeletron-style boss fight. Once defeated, he becomes a full-fledged NPC (2.4x scale)
 * with friendship, gym errands, dialogue quests, retaliation, finisher, gym house,
 * and an expensive Steroids shop.
 */
public final class JackedPig implements Listener {

    static final String ID = "jackedpig";
    static final double SCALE = 2.4;
    static final TextColor PINK = TextColor.color(0xFF6B8B);

    private static final List<String> DEFAULT_IDLE_LINES = List.of(
            "Light weight, baby!",
            "Did you hit legs today? Be honest.",
            "Two hundred grams of protein before noon or you're shrinking.",
            "*flexes so hard a seam pops*",
            "Cardio kills gains. Walking to the mirror counts.",
            "Spot me on the anvil bench when you're free.");
    private static final List<String> DEFAULT_HIT_LINES = List.of(
            "Bro, that didn't even break my pump.",
            "Careful, you'll chip a 45lb plate.",
            "Cute warm-up. Try harder.",
            "You hit like someone on PCT.");
    private static final List<String> DEFAULT_KNOCKOUT_LINES = List.of(
            "Okay... okay... skipped recovery day. Back in five.",
            "Dropping the bar... need a protein shake and a nap.");
    private static final List<String> DEFAULT_ERRANDS = List.of(
            "IRON_INGOT:8:I'm forging fresh collars for the squat bar.",
            "BONE_MEAL:16:Running low on grip chalk for heavy pulls.",
            "GOLDEN_CARROT:8:Pre-workout carbs. Don't ask questions.",
            "COOKED_BEEF:8:Post-lift protein. Pure clean macros.",
            "MILK_BUCKET:1:Whole milk recovery shake. Straight from the barn.",
            "IRON_CHAIN:4:Need heavier rigging for the pull-up rig.",
            "IRON_BLOCK:1:Time to add another plate to the deadlift bar.",
            "LEATHER:6:Re-stitching my lifting straps.");

    private final FriendNPCsPlugin plugin;
    private final PigIdentity identity;
    private NpcBody body;
    private int ticks;
    private long nextIdleMs;
    private long nextWanderMs;
    private double hurt;
    private long lastHitMs;
    private long lastHitLineMs;
    private BossBar healthBar;
    private final Set<UUID> barViewers = new HashSet<>();
    private long respawnAtMs;
    private boolean transforming;
    private final Map<UUID, Long> cooldown = new HashMap<>();
    private final Map<UUID, Long> talkCooldown = new HashMap<>();
    private final Map<UUID, Long> giftCooldown = new HashMap<>();
    private final Map<UUID, Long> ghostScareMs = new HashMap<>();
    private final Map<UUID, Integer> lastLine = new HashMap<>();

    // Daily Merchant tracking
    private record Trade(String id, ItemStack result, List<ItemStack> cost, int uses, int frReq) {}
    private record Open(Merchant merchant, List<Trade> trades, int[] usesAtOpen) {}
    private final Map<UUID, Map<String, Integer>> usedToday = new HashMap<>();
    private final Map<UUID, Long> usedDay = new HashMap<>();
    private final Map<UUID, Open> open = new HashMap<>();

    private final class PigIdentity extends Friend {
        PigIdentity(FriendNPCsPlugin plugin) {
            super(plugin, ID, PINK);
        }

        @Override
        public String name() {
            return JackedPig.this.name();
        }

        @Override
        public NpcBody.Skin look() {
            return NpcBody.Skin.of(plugin.getConfig().getString("jacked-pig.skin", ""), ID);
        }

        @Override
        public boolean isSpawned() {
            return JackedPig.this.body != null && JackedPig.this.body.isValid();
        }

        @Override
        public Location entityLocation() {
            return JackedPig.this.body == null || !JackedPig.this.body.isValid()
                    ? null : JackedPig.this.body.location();
        }

        @Override
        public Entity damageSource() {
            return JackedPig.this.body == null || !JackedPig.this.body.isValid()
                    ? null : JackedPig.this.body.skin();
        }

        @Override
        public boolean canRespawnNow() {
            return System.currentTimeMillis() >= JackedPig.this.respawnAtMs;
        }

        @Override
        public long respawnInSeconds() {
            return Math.max(0, (JackedPig.this.respawnAtMs - System.currentTimeMillis()) / 1000);
        }

        @Override
        public void beaten(Player p, Location at) {
            JackedPig.this.beaten(p, at);
        }

        @Override
        public void despawn() {
            JackedPig.this.despawn();
        }

        @Override
        public void say(String line) {
            JackedPig.this.sayAloud(line);
        }

        @Override
        public void changeFriendship(Player p, int delta) {
            JackedPig.this.addFriendship(p, delta);
        }

        @Override
        public Map<String, String> placeholders(Player p) {
            Map<String, String> m = super.placeholders(p);
            m.put("friendship", String.valueOf(JackedPig.this.friendship(p)));
            Request r = JackedPig.this.errand();
            m.put("errand", r != null ? r.text() : "Nothing needed on the rack right now.");
            m.put("errand_item", r != null ? r.itemName() : "something heavy");
            m.put("steroid_cost", String.valueOf(steroidEmeraldBlocks()));
            return m;
        }

        @Override
        public void dialogueAction(Player p, String action) {
            switch (action) {
                case "shop" -> JackedPig.this.openShop(p);
                case "errand" -> {
                    Request r = JackedPig.this.errand();
                    if (r != null) JackedPig.this.sayTo(p, r.text() + " Bring me " + r.itemName() + ".");
                    JackedPig.this.showFriendshipBar(p, JackedPig.this.friendship(p));
                }
                case "friendship" -> JackedPig.this.showFriendshipBar(p, JackedPig.this.friendship(p));
                default -> super.dialogueAction(p, action);
            }
        }

        @Override
        protected NpcBody createBody(Location home) {
            return null;
        }

        @Override
        protected void onInteract(Player p, ItemStack hand, boolean sneaking) {
        }

        @Override
        protected Items.Kind token() {
            return null;
        }

        @Override
        protected void giveBigReward(Player p) {
        }

        @Override
        protected List<ItemStack> knockoutLoot() {
            return List.of();
        }
    }

    JackedPig(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        this.identity = new PigIdentity(plugin);
    }

    public Friend identity() {
        return identity;
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean("jacked-pig.enabled", true);
    }

    public boolean unlocked() {
        return plugin.data().getInt("jackedpig.unlocked", 0) == 1;
    }

    public String name() {
        return plugin.getConfig().getString("jacked-pig.name", "Jacked Pig");
    }

    private int steroidEmeraldBlocks() {
        return Math.max(1, plugin.getConfig().getInt("jacked-pig.steroid-emerald-blocks", 10));
    }

    private List<String> lines(String key, List<String> fallback) {
        List<String> l = plugin.getConfig().getStringList("jacked-pig." + key);
        return l.isEmpty() ? fallback : l;
    }

    private static ThreadLocalRandom rng() {
        return ThreadLocalRandom.current();
    }

    private static String pick(List<String> l) {
        return l == null || l.isEmpty() ? null : l.get(rng().nextInt(l.size()));
    }

    // ================================================================ talking

    private Component line(String text) {
        return Component.text("<", NamedTextColor.GRAY)
                .append(Component.text(name(), PINK))
                .append(Component.text("> ", NamedTextColor.GRAY))
                .append(Component.text(text, NamedTextColor.WHITE));
    }

    private void sayTo(Player p, String text) {
        if (text != null) p.sendMessage(line(text));
    }

    private void sayAloud(String text) {
        if (text == null) return;
        Player only = Friend.audience();
        if (only != null) {
            only.sendMessage(line(text));
            return;
        }
        if (body == null || !body.isValid()) return;
        int r = plugin.getConfig().getInt("chat-radius", 20);
        for (Player p : body.location().getNearbyPlayers(r)) p.sendMessage(line(text));
    }

    private boolean sayAmbientAloud(String text) {
        if (text == null || body == null || !body.isValid()) return false;
        int r = plugin.getConfig().getInt("chat-radius", 20);
        boolean heard = false;
        for (Player p : body.location().getNearbyPlayers(r)) {
            if (!Friend.ambientChatterOn(p)) continue;
            p.sendMessage(line(text));
            heard = true;
        }
        return heard;
    }

    private String freshLine(Player p, String key, List<String> fallback) {
        List<String> l = lines(key, fallback);
        if (l.isEmpty()) return null;
        int last = lastLine.getOrDefault(p.getUniqueId(), -1);
        int i = rng().nextInt(l.size());
        if (l.size() > 1 && i == last) i = (i + 1 + rng().nextInt(l.size() - 1)) % l.size();
        lastLine.put(p.getUniqueId(), i);
        return l.get(i);
    }

    // ================================================================ lifecycle

    boolean isBody(Entity e) {
        return body != null && body.owns(e);
    }

    Location home() {
        return plugin.data().home(ID);
    }

    void setHome(Location at) {
        plugin.data().set("jackedpig.unlocked", 1);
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

    void reset() {
        plugin.data().set("jackedpig.unlocked", 0);
        plugin.data().clearHome(ID);
        plugin.data().save();
        despawn();
    }

    void despawn() {
        hideHealthBar();
        if (body != null) body.remove();
        body = null;
    }

    private void spawn(Location at) {
        if (at == null || at.getWorld() == null) return;
        hurt = 0;
        body = NpcBody.walker(at, ID, Component.text(name(), PINK), identity.look());
        body.setScale(SCALE);
    }

    void tick() {
        if (body != null && body.isValid()) body.sync();
        if (++ticks % 20 != 0) return;
        if (!enabled() || !unlocked()) {
            despawn();
            return;
        }
        if (plugin.bosses() != null && plugin.bosses().busy(ID)) {
            despawn();
            return;
        }
        Location home = home();
        if (home == null || home.getWorld() == null) {
            despawn();
            return;
        }
        if (!barViewers.isEmpty() && System.currentTimeMillis() - lastHitMs
                > plugin.getConfig().getInt("knockout.hit-reset-seconds", 15) * 1000L) {
            hurt = 0;
            hideHealthBar();
        }
        boolean loaded = home.getWorld().isChunkLoaded(home.getBlockX() >> 4, home.getBlockZ() >> 4);
        if (body == null || !body.isValid()) {
            body = null;
            hideHealthBar();
            if (identity.canRespawnNow() && loaded && !home.getNearbyPlayers(48).isEmpty()) spawn(home);
            return;
        }
        Location here = body.location();
        if (!here.getWorld().equals(home.getWorld())) {
            body.teleport(home);
            return;
        }
        // Ghost repel
        if (plugin.ghost() != null) {
            for (Player gp : here.getNearbyPlayers(8)) {
                if (!plugin.ghost().isGhost(gp)) continue;
                Location gl = gp.getLocation();
                double dx = here.getX() - gl.getX(), dz = here.getZ() - gl.getZ();
                double len = Math.hypot(dx, dz);
                if (len < 0.01) { dx = 1; dz = 0; len = 1; }
                body.moveTo(new Location(here.getWorld(), here.getX() + (dx / len) * 6.0, here.getY(), here.getZ() + (dz / len) * 6.0), 0.9);
                here.getWorld().spawnParticle(Particle.SPLASH, here.clone().add(0, 2.2 * SCALE * 0.6, 0), 5, 0.3, 0.2, 0.3, 0.03);
                long now = System.currentTimeMillis();
                if (ghostScareMs.getOrDefault(gp.getUniqueId(), 0L) <= now) {
                    ghostScareMs.put(gp.getUniqueId(), now + 14_000L);
                    plugin.ghost().repelPassive(gp, Component.text(name(), PINK), here, plugin.ghost().scaredLine(ID));
                }
                return;
            }
        }
        // Leash back to home/gym
        if (here.distanceSquared(home) > 14 * 14) {
            here.getWorld().spawnParticle(Particle.CLOUD, here.clone().add(0, 1.5, 0), 16, 0.5, 0.8, 0.5, 0.03);
            body.teleport(home);
            home.getWorld().playSound(home, Sound.BLOCK_ANVIL_LAND, 0.45f, 0.6f);
            return;
        }
        long now = System.currentTimeMillis();
        if (now >= nextWanderMs && !body.isMoving()) {
            nextWanderMs = now + rng().nextLong(6_000, 14_000);
            Location goal = home.clone().add(rng().nextDouble(-3.0, 3.0), 0, rng().nextDouble(-3.0, 3.0));
            body.moveTo(goal, 0.75);
        }
        if (now >= nextIdleMs) {
            nextIdleMs = now + rng().nextLong(40_000, 85_000);
            if (!here.getNearbyPlayers(12).isEmpty()) {
                if (sayAmbientAloud(pick(lines("idle-lines", DEFAULT_IDLE_LINES)))) body.swingArm();
            }
        }
    }

    // ================================================================ 1/100 pig breeding trigger

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent e) {
        if (!enabled() || unlocked() || transforming) return;
        if (plugin.bosses() != null && plugin.bosses().busy(ID)) return;
        if (!(e.getEntity() instanceof Pig baby) || !(e.getMother() instanceof Pig) || !(e.getFather() instanceof Pig)) return;
        double chance = plugin.getConfig().getDouble("jacked-pig.spawn-chance", 0.01);
        if (rng().nextDouble() >= chance) return;
        Player breeder = e.getBreeder() instanceof Player bp ? bp : nearestPlayer(baby.getLocation(), 24);
        transformAndFight(baby, breeder);
    }

    /** Spawns a wild Jacked Pig encounter right away (for admin testing). */
    void spawnWild(Location at, Player breeder) {
        if (at == null || at.getWorld() == null || (plugin.bosses() != null && plugin.bosses().busy(ID))) return;
        Pig pig = at.getWorld().spawn(at, Pig.class, p -> p.setBaby());
        transformAndFight(pig, breeder);
    }

    private void transformAndFight(Pig baby, Player breeder) {
        transforming = true;
        Location spot = baby.getLocation().clone();
        World w = spot.getWorld();
        baby.setAI(false);
        baby.setInvulnerable(true);
        baby.customName(Component.text("...Wait, why is he flexing?", PINK));
        baby.setCustomNameVisible(true);
        if (breeder != null) {
            breeder.sendActionBar(Component.text("The newborn piglet begins to swell with terrifying gains...", PINK));
        }
        double[] scales = {0.8, 1.4, 2.1, 2.6};
        for (int i = 0; i < scales.length; i++) {
            double sc = scales[i];
            int idx = i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!baby.isValid()) return;
                AttributeInstance a = baby.getAttribute(Attribute.SCALE);
                if (a != null) a.setBaseValue(sc);
                Location l = baby.getLocation().add(0, 0.8 + idx * 0.3, 0);
                w.spawnParticle(Particle.ANGRY_VILLAGER, l, 8, 0.6, 0.5, 0.6, 0.02);
                w.spawnParticle(Particle.FLAME, l, 12, 0.5, 0.5, 0.5, 0.05);
                w.playSound(l, Sound.ENTITY_PIGLIN_BRUTE_ANGRY, 1.3f, 0.9f - idx * 0.12f);
            }, i * 12L);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            transforming = false;
            Location finalSpot = baby.isValid() ? baby.getLocation().clone() : spot;
            if (baby.isValid()) {
                w.spawnParticle(Particle.EXPLOSION, finalSpot.clone().add(0, 1.2, 0), 3, 0.5, 0.5, 0.5, 0);
                w.playSound(finalSpot, Sound.ENTITY_WITHER_SPAWN, 1.1f, 0.85f);
                baby.remove();
            }
            for (Player p : finalSpot.getNearbyPlayers(32)) {
                Friend.showFightLine(p, Component.text(name(), PINK), "OINK. WHO DARED DISTURB MY BULK?!");
            }
            if (plugin.bosses() != null) plugin.bosses().startWildPig(finalSpot, breeder);
        }, 50L);
    }

    /** Called by Bosses when Jacked Pig is defeated (wild or rematch). */
    void onDefeated(Location at, List<Player> winners) {
        if (unlocked()) return;
        Location base = at != null ? at : (!winners.isEmpty() ? winners.get(0).getLocation() : null);
        if (base == null) return;
        Location safe = safeSpot(base);
        setHome(safe);
        for (Player p : winners) {
            p.sendMessage(Component.text("The Iron Boar lowers his fists and bows his massive head. Jacked Pig now walks the world as a friend.", PINK));
        }
        Bukkit.getScheduler().runTaskLater(plugin, () ->
                sayAloud("Respect. You broke my guard. Come talk whenever you need gear... or steroids."), 30L);
    }

    private static Location safeSpot(Location base) {
        World w = base.getWorld();
        int x = base.getBlockX(), z = base.getBlockZ();
        for (int y = base.getBlockY() + 3; y >= base.getBlockY() - 6; y--) {
            Block ground = w.getBlockAt(x, y - 1, z);
            if (ground.getType().isSolid() && w.getBlockAt(x, y, z).isPassable() && w.getBlockAt(x, y + 1, z).isPassable()) {
                return new Location(w, x + 0.5, y, z + 0.5, base.getYaw(), 0f);
            }
        }
        return base.clone();
    }

    private static Player nearestPlayer(Location at, double r) {
        Player best = null;
        double bestD = r * r;
        for (Player p : at.getNearbyPlayers(r)) {
            double d = p.getLocation().distanceSquared(at);
            if (d <= bestD) { bestD = d; best = p; }
        }
        return best;
    }

    // ================================================================ friendship & errands

    public int friendship(Player p) {
        return plugin.data().friendship(p.getUniqueId(), ID);
    }

    int addFriendship(Player p, int rawDelta) {
        int before = friendship(p);
        int after = plugin.data().addFriendship(p.getUniqueId(), ID, rawDelta);
        showFriendshipBar(p, after);
        if (Friend.hintsOn(p)) {
            int bossNeed = plugin.getConfig().getInt("bosses.friendship-needed", 75);
            String key = "hinted." + ID + "." + p.getUniqueId();
            int done = plugin.data().getInt(key, 0);
            if (done < 1 && after >= 20) {
                plugin.data().set(key, 1);
                sayTo(p, "Build me a real gym — weights, racks, mirrors. Lease: paper + bed + emerald block.");
            } else if (done < 2 && after >= bossNeed) {
                plugin.data().set(key, 2);
                sayTo(p, "You're looking solid. Set up an Iron Ring arena with 4 Iron Blocks and 2 Anvils — rematch me with a Fight Contract.");
            }
        }
        if (after > before && body != null && body.isValid()) {
            body.location().getWorld().spawnParticle(Particle.HEART, body.location().add(0, 3.8, 0), 3, 0.4, 0.2, 0.4, 0);
        }
        return after;
    }

    private void showFriendshipBar(Player p, int fr) {
        String capped = fr < 100 && plugin.data().friendshipCappedToday(p.getUniqueId(), ID) ? "  (that's all for today)" : "";
        p.sendActionBar(Component.text("Friendship with " + name() + ": " + fr + "/100" + capped, PINK));
    }

    Friend.Request errand() {
        String raw = plugin.data().getString("jackedpig.errand", null);
        Friend.Request r = Friend.Request.parse(raw);
        return r != null ? r : newErrand();
    }

    Friend.Request newErrand() {
        List<String> pool = lines("errands", DEFAULT_ERRANDS);
        Friend.Request r = Friend.Request.parse(pick(pool));
        if (r == null) r = Friend.Request.parse(DEFAULT_ERRANDS.get(0));
        plugin.data().set("jackedpig.errand", r.serialize());
        plugin.data().save();
        return r;
    }

    // ================================================================ interaction & shop

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEntityEvent e) {
        if (!isBody(e.getRightClicked())) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        if (plugin.ghost() != null && plugin.ghost().isGhost(p)) {
            plugin.ghost().repel(p, Component.text(name(), PINK), body.location(), plugin.ghost().scaredLine(ID));
            return;
        }
        long now = System.currentTimeMillis();
        if (cooldown.getOrDefault(p.getUniqueId(), 0L) > now) return;
        cooldown.put(p.getUniqueId(), now + 800);
        body.face(p.getLocation());

        ItemStack hand = p.getInventory().getItemInMainHand();
        Material type = hand.getType();
        if ((type == Material.COOKED_PORKCHOP || type == Material.PORKCHOP) && Items.kindOf(hand) == null) {
            sayTo(p, "Whoa, bro. Is that my cousin? Put that away before I bench you.");
            p.playSound(p.getLocation(), Sound.ENTITY_PIGLIN_BRUTE_ANGRY, 0.9f, 0.8f);
            return;
        }
        // Rotating gym errand hand-in
        Friend.Request r = errand();
        if (r != null && type == r.material() && Items.kindOf(hand) == null
                && Friend.countPlain(p.getInventory(), r.material()) >= r.amount()) {
            Friend.removePlain(p.getInventory(), r.material(), r.amount());
            addFriendship(p, 10);
            Friend.give(p,
                    new ItemStack(Material.EMERALD, rng().nextInt(5, 11)),
                    new ItemStack(Material.GOLDEN_CARROT, 2),
                    new ItemStack(Material.IRON_BLOCK, 1));
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.1f);
            body.swingArm();
            sayTo(p, "PR-worthy delivery, champ. Take your cut from the rack.");
            newErrand();
            return;
        }
        // Protein gifts
        if (Items.kindOf(hand) == null) {
            if (type == Material.GOLDEN_APPLE) {
                hand.setAmount(hand.getAmount() - 1);
                body.swingArm();
                sayTo(p, "Golden pre-workout? Now we're talking.");
                if (giftCooldown.getOrDefault(p.getUniqueId(), 0L) <= now) {
                    giftCooldown.put(p.getUniqueId(), now + 180_000L);
                    addFriendship(p, 6);
                } else showFriendshipBar(p, friendship(p));
                return;
            }
            if (type == Material.COOKED_BEEF || type == Material.COOKED_CHICKEN
                    || type == Material.GOLDEN_CARROT || type == Material.MILK_BUCKET) {
                if (type == Material.MILK_BUCKET) hand.setType(Material.BUCKET);
                else hand.setAmount(hand.getAmount() - 1);
                body.swingArm();
                sayTo(p, "Clean macros. Straight to the biceps.");
                if (giftCooldown.getOrDefault(p.getUniqueId(), 0L) <= now) {
                    giftCooldown.put(p.getUniqueId(), now + 120_000L);
                    addFriendship(p, 4);
                } else showFriendshipBar(p, friendship(p));
                return;
            }
        }
        if (talkCooldown.getOrDefault(p.getUniqueId(), 0L) <= now) {
            talkCooldown.put(p.getUniqueId(), now + 300_000L);
            addFriendship(p, 2);
        }
        if (p.isSneaking() || !plugin.dialogue().has(identity)) {
            openShop(p);
            return;
        }
        Friend.privately(p, () -> plugin.dialogue().open(p, identity));
    }

    private List<Trade> catalog() {
        int blocks = steroidEmeraldBlocks();
        return List.of(
                new Trade("steroids", Items.create(Items.Kind.STEROIDS),
                        List.of(new ItemStack(Material.EMERALD_BLOCK, blocks)), 4, 0),
                new Trade("belt", Items.create(Items.Kind.LIFTING_BELT),
                        List.of(new ItemStack(Material.EMERALD, 32), new ItemStack(Material.IRON_BLOCK, 4)), 1, 50),
                new Trade("carbs", new ItemStack(Material.GOLDEN_CARROT, 8),
                        List.of(new ItemStack(Material.EMERALD, 6)), 8, 0),
                new Trade("chalk", new ItemStack(Material.BONE_MEAL, 16),
                        List.of(new ItemStack(Material.EMERALD, 4)), 8, 0),
                new Trade("plates", new ItemStack(Material.IRON_BLOCK, 2),
                        List.of(new ItemStack(Material.EMERALD, 6)), 6, 0));
    }

    private Map<String, Integer> used(Player p) {
        long day = p.getWorld().getFullTime() / 24000;
        if (!Long.valueOf(day).equals(usedDay.get(p.getUniqueId()))) {
            usedDay.put(p.getUniqueId(), day);
            usedToday.put(p.getUniqueId(), new HashMap<>());
        }
        return usedToday.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
    }

    void openShop(Player p) {
        int fr = friendship(p);
        Map<String, Integer> used = used(p);
        List<Trade> trades = new ArrayList<>();
        List<MerchantRecipe> recipes = new ArrayList<>();
        for (Trade t : catalog()) {
            if (fr < t.frReq()) continue;
            MerchantRecipe r = new MerchantRecipe(t.result().clone(),
                    used.getOrDefault(t.id(), 0), t.uses(), false, 0, 0f);
            for (ItemStack c : t.cost()) r.addIngredient(c.clone());
            r.setIgnoreDiscounts(true);
            trades.add(t);
            recipes.add(r);
        }
        @SuppressWarnings("deprecation")
        Merchant m = Bukkit.createMerchant(Component.text(name() + " \u2022 Iron Shop", PINK));
        m.setRecipes(recipes);
        int[] at = new int[recipes.size()];
        for (int i = 0; i < at.length; i++) at[i] = recipes.get(i).getUses();
        open.put(p.getUniqueId(), new Open(m, trades, at));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) p.openMerchant(m, true);
        }, 2L);
        showFriendshipBar(p, fr);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        Open o = open.get(p.getUniqueId());
        if (o == null || !(e.getInventory() instanceof MerchantInventory mi) || mi.getMerchant() != o.merchant()) return;
        open.remove(p.getUniqueId());
        Map<String, Integer> used = used(p);
        boolean boughtRoids = false;
        List<MerchantRecipe> rs = o.merchant().getRecipes();
        for (int i = 0; i < rs.size() && i < o.trades().size(); i++) {
            Trade t = o.trades().get(i);
            int now = rs.get(i).getUses();
            used.put(t.id(), now);
            if (now > o.usesAtOpen()[i] && t.id().equals("steroids")) boughtRoids = true;
        }
        if (boughtRoids) {
            sayTo(p, "Seven days of glory. Don't cry to me when the PCT Demon shows up.");
        }
    }

    // ================================================================ combat & knockout

    @EventHandler
    public void onCombust(EntityCombustEvent e) {
        if (isBody(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent e) {
        if (!isBody(e.getEntity())) return;
        e.setCancelled(true);
        if (!(e instanceof EntityDamageByEntityEvent by)) return;
        Player p = by.getDamager() instanceof Player pl ? pl
                : by.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player pl2 ? pl2 : null;
        if (p == null) return;
        double dmg = e.getDamage();
        Friend.privately(p, () -> handleHit(p, dmg));
    }

    private void handleHit(Player p, double rawDamage) {
        if (body == null || !body.isValid()) return;
        long now = System.currentTimeMillis();
        int resetMs = plugin.getConfig().getInt("knockout.hit-reset-seconds", 15) * 1000;
        if (now - lastHitMs > resetMs) hurt = 0;
        lastHitMs = now;
        double max = Math.max(1, plugin.getConfig().getDouble("knockout.health", 96));
        boolean geared = Friend.maxNetherite(p);
        double dealt = Math.max(0, rawDamage) * (geared ? 1.0 : plugin.getConfig().getDouble("knockout.weak-damage", 0.03));
        hurt += dealt;
        boolean spoke = plugin.retaliation() != null && plugin.retaliation().onHit(identity, p);
        if (body == null || !body.isValid()) return;
        body.hurtAnimation();
        body.location().getWorld().playSound(body.location(), Sound.ENTITY_PIGLIN_BRUTE_HURT, 1f, 0.7f);
        body.face(p.getLocation());
        updateHealthBar(p, max, geared);
        if (hurt >= max) {
            knockout(p);
            return;
        }
        if (now - lastHitLineMs > 2500) {
            lastHitLineMs = now;
            if (!spoke) {
                String hl = freshLine(p, "hit-lines", DEFAULT_HIT_LINES);
                if (hl != null) Friend.showFightLineNearby(Component.text(name(), PINK), body.location(), 20, hl);
            }
        }
    }

    private void updateHealthBar(Player p, double max, boolean geared) {
        double left = Math.max(0, max - hurt);
        Component title = Component.text(name(), PINK)
                .append(Component.text("  " + (int) Math.ceil(left) + " / " + (int) max, NamedTextColor.WHITE));
        float progress = (float) Math.max(0, Math.min(1, left / max));
        if (healthBar == null) {
            healthBar = BossBar.bossBar(title, progress, BossBar.Color.PINK, BossBar.Overlay.NOTCHED_10);
        } else {
            healthBar.name(title);
            healthBar.progress(progress);
        }
        if (barViewers.add(p.getUniqueId())) p.showBossBar(healthBar);
        if (!geared) {
            p.sendActionBar(Component.text("Scarcely a scratch \u2014 only full netherite steel bites deep.",
                    NamedTextColor.GRAY));
        }
    }

    private void hideHealthBar() {
        if (healthBar != null) {
            for (UUID id : barViewers) {
                Player v = Bukkit.getPlayer(id);
                if (v != null) v.hideBossBar(healthBar);
            }
        }
        barViewers.clear();
    }

    private void knockout(Player p) {
        beaten(p, body.location());
    }

    private void beaten(Player p, Location l) {
        String kl = pick(lines("knockout-lines", DEFAULT_KNOCKOUT_LINES));
        if (kl != null) Friend.showFightLineNearby(Component.text(name(), PINK), l, 20, kl);
        l.getWorld().spawnParticle(Particle.POOF, l.clone().add(0, 1.8, 0), 35, 0.6, 0.9, 0.6, 0.03);
        l.getWorld().playSound(l, Sound.ENTITY_PIGLIN_BRUTE_DEATH, 1f, 0.6f);
        l.getWorld().dropItemNaturally(l, new ItemStack(Material.COOKED_PORKCHOP, rng().nextInt(4, 9)));
        l.getWorld().dropItemNaturally(l, new ItemStack(Material.IRON_INGOT, rng().nextInt(2, 5)));
        l.getWorld().dropItemNaturally(l, new ItemStack(Material.IRON_BLOCK, rng().nextInt(1, 3)));
        if (rng().nextDouble() < 0.25) l.getWorld().dropItemNaturally(l, new ItemStack(Material.GOLDEN_APPLE));
        if (plugin.retaliation() != null) plugin.retaliation().onKnockout(identity, p);
        despawn();
        hurt = 0;
        respawnAtMs = System.currentTimeMillis() + plugin.getConfig().getInt("knockout.respawn-seconds", 300) * 1000L;
    }

    @EventHandler
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() != null && isBody(e.getTarget())) e.setCancelled(true);
    }

    @EventHandler
    public void onLeash(PlayerLeashEntityEvent e) {
        if (isBody(e.getEntity())) e.setCancelled(true);
    }

    String where() {
        if (!unlocked()) return "Jacked Pig hasn't been defeated yet. Breed pigs — 1 in 100 is built different.";
        Location h = home();
        if (h == null) return "Jacked Pig is unlocked, no home set.";
        return "Jacked Pig lives at " + h.getWorld().getName() + " " + h.getBlockX() + " " + h.getBlockY() + " " + h.getBlockZ()
                + (body != null && body.isValid() ? " (here now)" : " (area not loaded)");
    }
}
