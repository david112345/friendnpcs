package dev.friendnpcs;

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
import org.bukkit.event.entity.EntityCombustEvent;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The Honey Keeper: a villager who is far too into honey. Not one of the five, just a guy.
 * He turns up the first time someone bottles a full hive, then lives where he appeared.
 * Talk to him and he gushes. Hand him honey and he pays in emeralds (and gushes harder).
 */
public final class HoneyKeeper implements Listener {

    static final String ID = "honeykeeper";
    private static final TextColor GOLD = TextColor.color(0xF2B233);
    private static final List<String> DEFAULT_KNOCKOUT_LINES = List.of(
            "Whoa... sticky floor... I'll sleep it off in the comb.",
            "Okay, okay, you win this round. Back once the jars cool.");
    private static final List<String> DEFAULT_ERRANDS = List.of(
            "YELLOW_CANDLE:4:A hive needs warm candlelight before dusk.",
            "DANDELION:8:Fresh yellow blooms for the worker bees.",
            "GLASS_BOTTLE:6:I ran dry of jars for tonight's harvest.",
            "HONEYCOMB:6:Fresh combs so the rafters smell sweet.",
            "CAMPFIRE:1:Smoke keeps the girls gentle while I pour.",
            "OAK_PLANKS:16:Dry boards to patch the apiary shelves.",
            "FLOWER_POT:2:Something dainty for the windowsill blooms.",
            "LANTERN:2:Soft light to check the frames past midnight.");

    private final FriendNPCsPlugin plugin;
    private final HoneyIdentity identity;
    private Villager body;
    private long nextIdleMs;
    private long nextHarvestLineMs;
    private double hurt;
    private long lastHitMs;
    private long lastHitLineMs;
    private BossBar healthBar;
    private final Set<UUID> barViewers = new HashSet<>();
    private long respawnAtMs;
    private final Map<UUID, Long> cooldown = new HashMap<>();
    private final Map<UUID, Long> talkFriendCooldown = new HashMap<>();
    private final Map<UUID, Long> flowerCooldown = new HashMap<>();
    private final Map<UUID, Long> ghostScareMs = new HashMap<>();
    private final Map<UUID, Integer> lastLine = new HashMap<>();
    private boolean appearing;

    /** Lightweight Friend identity so Houses, Bosses, Retaliation and Dialogue treat him like the five. */
    private final class HoneyIdentity extends dev.friendnpcs.friends.Friend {
        HoneyIdentity(FriendNPCsPlugin plugin) {
            super(plugin, ID, GOLD);
        }

        @Override
        public String name() {
            return HoneyKeeper.this.name();
        }

        @Override
        public boolean isSpawned() {
            return HoneyKeeper.this.body != null && HoneyKeeper.this.body.isValid();
        }

        @Override
        public Location entityLocation() {
            return HoneyKeeper.this.body == null || !HoneyKeeper.this.body.isValid() ? null : HoneyKeeper.this.body.getLocation();
        }

        @Override
        public Entity damageSource() {
            return HoneyKeeper.this.body == null || !HoneyKeeper.this.body.isValid() ? null : HoneyKeeper.this.body;
        }

        @Override
        public boolean canRespawnNow() {
            return System.currentTimeMillis() >= HoneyKeeper.this.respawnAtMs;
        }

        @Override
        public long respawnInSeconds() {
            return Math.max(0, (HoneyKeeper.this.respawnAtMs - System.currentTimeMillis()) / 1000);
        }

        @Override
        public void beaten(Player p, Location at) {
            HoneyKeeper.this.beaten(p, at);
        }

        @Override
        public void despawn() {
            HoneyKeeper.this.despawn();
        }

        @Override
        public void say(String line) {
            HoneyKeeper.this.sayAloud(line);
        }

        @Override
        public void changeFriendship(Player p, int delta) {
            HoneyKeeper.this.addFriendship(p, delta);
        }

        @Override
        public Map<String, String> placeholders(Player p) {
            Map<String, String> m = super.placeholders(p);
            m.put("friendship", String.valueOf(HoneyKeeper.this.friendship(p)));
            Request r = HoneyKeeper.this.errand();
            m.put("errand", r != null ? r.text() : "Nothing for the hive just now.");
            m.put("errand_item", r != null ? r.itemName() : "anything sweet");
            return m;
        }

        @Override
        public void dialogueAction(Player p, String action) {
            switch (action) {
                case "trade" -> HoneyKeeper.this.openTrades(p);
                case "errand" -> {
                    Request r = HoneyKeeper.this.errand();
                    if (r != null) HoneyKeeper.this.sayTo(p, r.text() + " Bring me " + r.itemName() + ".");
                    HoneyKeeper.this.showFriendshipBar(p, HoneyKeeper.this.friendship(p));
                }
                case "friendship" -> HoneyKeeper.this.showFriendshipBar(p, HoneyKeeper.this.friendship(p));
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

    HoneyKeeper(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        this.identity = new HoneyIdentity(plugin);
    }

    public dev.friendnpcs.friends.Friend identity() {
        return identity;
    }

    public boolean enabled() {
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
        if (text == null) return;
        p.sendMessage(line(text));
        voice(text);
    }

    /** A line with no voice, for moments that play their own sounds. */
    private void quiet(Player p, String text) {
        if (text != null) p.sendMessage(line(text));
    }

    /** Out loud to nearby players, or privately when triggered inside Friend.privately(...). */
    private void sayAloud(String text) {
        if (text == null) return;
        Player only = dev.friendnpcs.friends.Friend.audience();
        if (only != null) {
            only.sendMessage(line(text));
            voice(text);
            return;
        }
        if (body == null || !body.isValid()) return;
        int r = plugin.getConfig().getInt("honey-keeper.chat-radius", 12);
        for (Player p : body.getLocation().getNearbyPlayers(r)) p.sendMessage(line(text));
        voice(text);
    }

    private void sayAmbientAloud(String text) {
        if (text == null || body == null || !body.isValid()) return;
        int r = plugin.getConfig().getInt("honey-keeper.chat-radius", 12);
        boolean heard = false;
        for (Player p : body.getLocation().getNearbyPlayers(r)) {
            if (!dev.friendnpcs.friends.Friend.ambientChatterOn(p)) continue;
            p.sendMessage(line(text));
            heard = true;
        }
        if (heard) voice(text);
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
        hideHealthBar();
        if (body != null) body.remove();
        body = null;
    }

    private void spawn(Location at) {
        if (at.getWorld() == null) return;
        hurt = 0;
        body = at.getWorld().spawn(at, Villager.class, v -> {
            NpcBody.markOwned(v, ID);
            v.customName(Component.text(name(), GOLD));
            v.setCustomNameVisible(true);
            v.setProfession(Villager.Profession.FARMER);
            v.setVillagerType(Villager.Type.PLAINS);
            v.setVillagerLevel(5);
            v.setVillagerExperience(250);
            v.setRemoveWhenFarAway(false);
            v.setCanPickupItems(false);
            v.setRecipes(List.of());
            // vanilla villagers wander off to claim beds, job blocks and bells. He has a home: we do his walking
            v.setAware(false);
        });
        walk = List.of();
        nextStrollMs = System.currentTimeMillis() + 4000;
        Villager v = body;
        plugin.getServer().getScheduler().runTaskTimer(plugin, t -> {
            if (body != v || !v.isValid()) t.cancel();
            else step();
        }, 1L, 1L);
    }

    // ================================================================ walking

    private List<Location> walk = List.of();
    private int walkAt, walkStuck;
    private double walkBest, walkSpeed;
    private long nextStrollMs, lookUntilMs;

    /** Sets off for a spot. False when there's no way there. */
    private boolean walkTo(Location to, double speed) {
        var path = body.getPathfinder().findPath(to);
        if (path == null || path.getPoints().size() < 2) return false;
        walk = List.copyOf(path.getPoints());
        walkAt = 1;
        walkStuck = 0;
        walkBest = Double.MAX_VALUE;
        walkSpeed = speed;
        return path.canReachFinalPoint();
    }

    private void face(Location l) {
        Location me = body.getLocation();
        double dx = l.getX() - me.getX(), dz = l.getZ() - me.getZ(), dy = l.getY() - me.getY() - 1.6;
        body.setRotation((float) Math.toDegrees(Math.atan2(-dx, dz)), (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz))));
    }

    /** Turns to someone for a few seconds, stopping for them. */
    private void face(Player p) {
        face(p.getEyeLocation());
        walk = List.of();
        lookUntilMs = System.currentTimeMillis() + 3000;
    }

    /** Every tick: the next bit of wherever he's going. */
    private void step() {
        if (walkAt >= walk.size()) {
            walk = List.of();
            return;
        }
        Location me = body.getLocation(), to = walk.get(walkAt);
        double dx = to.getBlockX() + 0.5 - me.getX(), dz = to.getBlockZ() + 0.5 - me.getZ(), d = Math.hypot(dx, dz);
        if (d < 0.35 && Math.abs(to.getY() - me.getY()) < 1.2) {
            walkAt++;
            walkStuck = 0;
            walkBest = Double.MAX_VALUE;
            return;
        }
        if (d < walkBest - 0.05) {
            walkBest = d;
            walkStuck = 0;
        } else if (++walkStuck > 30) { // a door, a fence, somebody in the way
            walk = List.of();
            return;
        }
        double y = body.getVelocity().getY();
        if (body.isOnGround() && to.getY() - me.getY() > 0.6) y = 0.42;
        else if (body.isInWater()) y = 0.1;
        double sp = Math.min(walkSpeed, d);
        body.setVelocity(new Vector(dx / d * sp, y, dz / d * sp));
        body.setRotation((float) Math.toDegrees(Math.atan2(-dx, dz)), 0);
    }

    /** Every second: pottering about near home, looking up at whoever's there, and walking back if something moved him. */
    private void potter(Location home) {
        long now = System.currentTimeMillis();
        double d = body.getLocation().distance(home);
        if (d > 8) {
            if (walk.isEmpty() && !walkTo(home, 0.13) && d > 12) {
                body.getWorld().spawnParticle(Particle.FALLING_HONEY, body.getLocation().add(0, 1.2, 0), 20, 0.3, 0.5, 0.3, 0);
                walk = List.of();
                body.teleport(home);
            }
            return;
        }
        if (!walk.isEmpty() || now < lookUntilMs) return;
        Player near = null;
        for (Player p : body.getLocation().getNearbyPlayers(5)) {
            if (near == null || p.getLocation().distanceSquared(body.getLocation()) < near.getLocation().distanceSquared(body.getLocation())) near = p;
        }
        if (near != null) {
            face(near.getEyeLocation());
            nextStrollMs = Math.max(nextStrollMs, now + 3000);
            return;
        }
        if (now < nextStrollMs) return;
        nextStrollMs = now + rng().nextLong(6000, 16000);
        double a = rng().nextDouble(Math.PI * 2), r = rng().nextDouble(1, 5);
        if (!walkTo(home.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r), 0.1)) walk = List.of();
    }

    /** Every second: keep him alive near home, dripping a little, and occasionally talking. */
    void tick() {
        if (!enabled()) {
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
        if (!body.getWorld().equals(home.getWorld())) {
            body.teleport(home);
            return;
        }
        if (plugin.ghost() != null) {
            for (Player gp : body.getLocation().getNearbyPlayers(8)) {
                if (!plugin.ghost().isGhost(gp)) continue;
                Location here = body.getLocation();
                Location gl = gp.getLocation();
                double dx = here.getX() - gl.getX(), dz = here.getZ() - gl.getZ();
                double len = Math.hypot(dx, dz);
                if (len < 0.01) { dx = 1; dz = 0; len = 1; }
if (walk.isEmpty()) walkTo(here.clone().add(dx / len * 6.0, 0, dz / len * 6.0), 0.17);
                body.shakeHead();
                here.getWorld().spawnParticle(Particle.SPLASH, here.clone().add(0, 1.9, 0), 5, 0.25, 0.15, 0.25, 0.03);
                long now = System.currentTimeMillis();
                if (ghostScareMs.getOrDefault(gp.getUniqueId(), 0L) <= now) {
                    ghostScareMs.put(gp.getUniqueId(), now + 14_000L);
                    plugin.ghost().repelPassive(gp, Component.text(name(), GOLD), here, plugin.ghost().scaredLine(ID));
                }
                return;
            }
        }
        potter(home);

        Location head = body.getLocation().add(0, 2.1, 0);
        if (rng().nextInt(3) == 0) body.getWorld().spawnParticle(Particle.DRIPPING_HONEY, head, 1, 0.25, 0.05, 0.25, 0);
        if (rng().nextInt(8) == 0) sfx(Sound.BLOCK_BEEHIVE_DRIP, 0.9f + rng().nextFloat() * 0.3f, 0.35f, 0);

        long now = System.currentTimeMillis();
        if (now >= nextIdleMs) {
            nextIdleMs = now + rng().nextLong(45_000, 100_000);
            if (!body.getLocation().getNearbyPlayers(10).isEmpty()) {
                boolean bees = !body.getLocation().getNearbyEntitiesByType(Bee.class, 10).isEmpty() || hiveNear(body.getLocation(), 6);
                sayAmbientAloud(pick(lines(bees && rng().nextBoolean() ? "bee-lines" : "idle-lines")));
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

    // ================================================================ sounds
    // All vanilla sounds, so nobody needs anything extra: a villager's "hmm" pitched down is a
    // sigh, pitched up is a giggle, and a run of them climbing is him losing it over honey.

    private enum Mood { SIGH, GIGGLE, HUM, SWOON, OOH, SAD, NO, CROON }

    private boolean soundsOn() {
        return plugin.getConfig().getBoolean("honey-keeper.sounds", true);
    }

    /** Plays a sound at his position after a delay (ticks). */
    private void sfx(Sound s, float pitch, float volume, long delay) {
        if (!soundsOn()) return;
        float vol = volume * (float) plugin.getConfig().getDouble("honey-keeper.sound-volume", 1.0);
        Runnable play = () -> {
            if (body != null && body.isValid()) {
                body.getWorld().playSound(body.getLocation().add(0, 1.6, 0), s, org.bukkit.SoundCategory.NEUTRAL, vol,
                        Math.max(0.5f, Math.min(2f, pitch)));
            }
        };
        if (delay <= 0) play.run();
        else Bukkit.getScheduler().runTaskLater(plugin, play, delay);
    }

    /** Picks how a line sounds from what it says. */
    private void voice(String text) {
        String t = text.toLowerCase(java.util.Locale.ROOT);
        Mood m;
        if (t.contains("fuck") || t.contains("omg") || t.contains("!") || text.matches(".*\\b[A-Z]{4,}\\b.*")) m = Mood.SWOON;
        else if (t.contains("*sings") || t.contains("falsetto") || t.contains("baby") || t.contains("all night") || t.contains("ooh")) m = Mood.CROON;
        else if (t.contains("moan") || t.contains("yeah") || t.contains("slower")) m = Mood.SWOON;
        else if (t.contains("*hums")) m = Mood.HUM;
        else if (t.contains("mmm") || t.contains("sigh") || t.contains("sit down") || t.contains("moment") || t.contains("lie down")) m = Mood.SIGH;
        else if (t.contains("saddest") || t.contains("empty")) m = Mood.SAD;
        else {
            int r = rng().nextInt(10);
            m = r < 4 ? Mood.SIGH : r < 7 ? Mood.HUM : Mood.GIGGLE;
        }
        mood(m, 0);
    }

    private void mood(Mood m, long at) {
        switch (m) {
            case SIGH -> { // a long, low "hmmmm... hm"
                sfx(Sound.ENTITY_VILLAGER_AMBIENT, 0.75f, 1f, at);
                sfx(Sound.ENTITY_VILLAGER_AMBIENT, 0.62f, 0.9f, at + 7);
                sfx(Sound.BLOCK_HONEY_BLOCK_SLIDE, 0.6f, 0.5f, at + 12);
            }
            case GIGGLE -> {
                sfx(Sound.ENTITY_VILLAGER_YES, 1.5f, 0.9f, at);
                sfx(Sound.ENTITY_VILLAGER_YES, 1.75f, 0.8f, at + 3);
                sfx(Sound.ENTITY_VILLAGER_YES, 1.6f, 0.7f, at + 6);
            }
            case HUM -> { // a little tune
                float[] tune = {0.79f, 0.94f, 1.06f, 0.94f, 1.19f};
                for (int i = 0; i < tune.length; i++) sfx(Sound.BLOCK_NOTE_BLOCK_FLUTE, tune[i], 0.6f, at + i * 5L);
                sfx(Sound.ENTITY_VILLAGER_AMBIENT, 0.9f, 0.6f, at + 2);
            }
            case SWOON -> { // climbing "hm hm hm HM HMMM", a squeal, sparkles, then a long exhale
                float[] up = {0.8f, 0.95f, 1.1f, 1.3f, 1.5f, 1.75f};
                for (int i = 0; i < up.length; i++) sfx(Sound.ENTITY_VILLAGER_YES, up[i], 1f, at + i * 3L);
                sfx(Sound.ENTITY_VILLAGER_CELEBRATE, 1.3f, 1f, at + 19);
                float[] chime = {1.0f, 1.26f, 1.5f, 2.0f};
                for (int i = 0; i < chime.length; i++) sfx(Sound.BLOCK_AMETHYST_BLOCK_CHIME, chime[i], 0.8f, at + 20 + i * 2L);
                sfx(Sound.ENTITY_VILLAGER_AMBIENT, 0.55f, 1f, at + 34);
                sfx(Sound.BLOCK_HONEY_BLOCK_SLIDE, 0.55f, 0.6f, at + 38);
            }
            case OOH -> { // "ooOOooh"
                sfx(Sound.ENTITY_VILLAGER_AMBIENT, 1.4f, 1f, at);
                sfx(Sound.ENTITY_VILLAGER_AMBIENT, 1.7f, 1f, at + 5);
                sfx(Sound.ENTITY_VILLAGER_AMBIENT, 1.1f, 1f, at + 10);
                sfx(Sound.BLOCK_BEEHIVE_DRIP, 1f, 1f, at + 12);
            }
            case SAD -> {
                sfx(Sound.ENTITY_VILLAGER_AMBIENT, 0.6f, 1f, at);
                sfx(Sound.ENTITY_VILLAGER_NO, 0.7f, 0.8f, at + 8);
            }
            case NO -> sfx(Sound.ENTITY_VILLAGER_NO, 1f, 1f, at);
            case CROON -> { // a slow late-night R&B riff: bass, soft keys, then a falsetto run
                float A = 0.595f, C = 0.707f, D = 0.794f, E = 0.891f, G = 1.059f, A2 = 1.189f;
                float[][] bass = {{A, 0}, {A, 12}, {D * 0.5f + 0.25f, 24}, {E * 0.5f + 0.2f, 36}};
                for (float[] n : bass) sfx(Sound.BLOCK_NOTE_BLOCK_BASS, n[0], 0.9f, at + (long) n[1]);
                float[][] keys = {{C, 0}, {E, 0}, {G, 0}, {C, 12}, {E, 12}, {A2, 12}, {D, 24}, {G, 24}, {E, 36}, {G, 36}, {A2, 36}};
                for (float[] n : keys) sfx(Sound.BLOCK_NOTE_BLOCK_HARP, n[0], 0.45f, at + (long) n[1]);
                float[] falsetto = {1.6f, 1.78f, 1.9f, 1.78f, 1.6f, 1.42f};
                for (int i = 0; i < falsetto.length; i++) sfx(Sound.ENTITY_VILLAGER_AMBIENT, falsetto[i], 0.9f, at + 8 + i * 4L);
                sfx(Sound.BLOCK_NOTE_BLOCK_CHIME, 1.78f, 0.5f, at + 44);
            }
        }
    }

    // ================================================================ rotating hive errands

    dev.friendnpcs.friends.Friend.Request errand() {
        String raw = plugin.data().getString("honeykeeper.errand", null);
        dev.friendnpcs.friends.Friend.Request r = dev.friendnpcs.friends.Friend.Request.parse(raw);
        return r != null ? r : newErrand();
    }

    dev.friendnpcs.friends.Friend.Request newErrand() {
        List<String> pool = plugin.getConfig().getStringList("honey-keeper.errands");
        if (pool.isEmpty()) pool = DEFAULT_ERRANDS;
        dev.friendnpcs.friends.Friend.Request r = dev.friendnpcs.friends.Friend.Request.parse(pick(pool));
        if (r == null) r = dev.friendnpcs.friends.Friend.Request.parse(DEFAULT_ERRANDS.get(0));
        plugin.data().set("honeykeeper.errand", r.serialize());
        plugin.data().save();
        return r;
    }

    // ================================================================ right-click: talk, errands, trade

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEntityEvent e) {
        if (!isBody(e.getRightClicked())) return;
        e.setCancelled(true); // our own dialogue and trade screen, not a villager's
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        if (plugin.ghost() != null && plugin.ghost().isGhost(p)) {
            body.shakeHead();
            Location here = body.getLocation(), pl = p.getLocation();
            Vector away = here.toVector().subtract(pl.toVector()).setY(0);
            if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
            body.setVelocity(away.normalize().multiply(0.35).setY(0.1));
            plugin.ghost().repel(p, Component.text(name(), GOLD), here, plugin.ghost().scaredLine(ID));
            return;
        }
        long now = System.currentTimeMillis();
        if (cooldown.getOrDefault(p.getUniqueId(), 0L) > now) return;
        cooldown.put(p.getUniqueId(), now + 800);
        face(p);

        ItemStack mainHand = p.getInventory().getItemInMainHand();
        if ((mainHand.getType() == Material.SUGAR || mainHand.getType() == Material.SUGAR_CANE)
                && Items.kindOf(mainHand) == null) { // he won't even trade with you
            quiet(p, freshLine(p, "sugar-lines"));
            mood(Mood.NO, 0);
            body.shakeHead();
            return;
        }

        // Check rotating hive errand hand-in first.
        dev.friendnpcs.friends.Friend.Request r = errand();
        if (r != null && mainHand.getType() == r.material() && Items.kindOf(mainHand) == null
                && dev.friendnpcs.friends.Friend.countPlain(p.getInventory(), r.material()) >= r.amount()) {
            dev.friendnpcs.friends.Friend.removePlain(p.getInventory(), r.material(), r.amount());
            addFriendship(p, 10);
            give(p, it(Material.EMERALD, rng().nextInt(4, 9)));
            give(p, it(Material.HONEY_BOTTLE, rng().nextInt(1, 3)));
            give(p, it(Material.CANDLE, rng().nextInt(2, 5)));
            if (rng().nextDouble() < 0.30) give(p, Items.create(Items.Kind.GOLDEN_NECTAR));
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
            hearts(6);
            body.getWorld().spawnParticle(Particle.FALLING_HONEY, body.getLocation().add(0, 1.6, 0), 18, 0.35, 0.35, 0.35, 0);
            sayTo(p, pick(List.of(
                    "Oh, you actually brought them! My hero \u2014 take a little gold from the hive.",
                    "Right on time, sweetheart. The bees are humming your name tonight.",
                    "You spoil me rotten. Here, a proper thank-you from the apiary.")));
            newErrand();
            return;
        }

        if (org.bukkit.Tag.FLOWERS.isTagged(mainHand.getType()) && Items.kindOf(mainHand) == null) {
            mainHand.setAmount(mainHand.getAmount() - 1);
            body.getWorld().playSound(body.getLocation(), Sound.ENTITY_BEE_POLLINATE, 1f, 1.1f);
            body.getWorld().spawnParticle(Particle.WAX_ON, body.getLocation().add(0, 1.6, 0), 12, 0.3, 0.3, 0.3, 0);
            hearts(5);
            sayTo(p, pick(List.of(
                    "Oh! Fresh petals! Do you have any idea how happy that makes the bees?",
                    "A flower? Just for me and the hive? You're a sweetheart.",
                    "Smells like sunrise and clover. Put it right by the candles.")));
            if (flowerCooldown.getOrDefault(p.getUniqueId(), 0L) <= now) {
                flowerCooldown.put(p.getUniqueId(), now + 120_000L);
                addFriendship(p, 4);
            } else {
                showFriendshipBar(p, friendship(p));
            }
            return;
        }

        if (talkFriendCooldown.getOrDefault(p.getUniqueId(), 0L) <= now) {
            talkFriendCooldown.put(p.getUniqueId(), now + 300_000L);
            addFriendship(p, 2);
        }

        if (p.isSneaking() || !plugin.dialogue().has(identity)) {
            switch (mainHand.getType()) {
                case HONEYCOMB, HONEYCOMB_BLOCK -> {
                    sayTo(p, freshLine(p, "comb-lines"));
                    sfx(Sound.BLOCK_BEEHIVE_WORK, 1.2f, 0.8f, 0);
                    hearts(3);
                }
                case HONEY_BOTTLE, HONEY_BLOCK -> sayTo(p, freshLine(p, "holding-honey-lines"));
                case GLASS_BOTTLE -> sayTo(p, freshLine(p, "bottle-lines"));
                default -> sayTo(p, freshLine(p, "talk-lines"));
            }
            openTrades(p);
            return;
        }
        if (mainHand.getType() == Material.HONEYCOMB || mainHand.getType() == Material.HONEYCOMB_BLOCK) {
            sfx(Sound.BLOCK_BEEHIVE_WORK, 1.2f, 0.8f, 0);
            hearts(3);
        }
        dev.friendnpcs.friends.Friend.privately(p, () -> plugin.dialogue().open(p, identity));
    }

    // ================================================================ trades

    /** One trade: what you get, what it costs, how many times a day, and how much he needs to like you. */
    private record Trade(String id, ItemStack result, List<ItemStack> cost, int uses, int love, int lovePer) {}

    private static ItemStack it(Material m, int n) {
        return new ItemStack(m, n);
    }

    private List<Trade> catalog() {
        var c = plugin.getConfig();
        int nectar = c.getInt("honey-keeper.love-needed.golden-nectar", 8);
        int jelly = c.getInt("honey-keeper.love-needed.royal-jelly", 24);
        int dipper = c.getInt("honey-keeper.love-needed.honey-dipper", 40);
        int boots = c.getInt("honey-keeper.love-needed.honey-boots", 64);
        return List.of(
                // he sells you honey (reluctantly)
                new Trade("buy_bottle", it(Material.HONEY_BOTTLE, 1), List.of(it(Material.EMERALD, 2)), 12, 0, 0),
                new Trade("buy_block", it(Material.HONEY_BLOCK, 1), List.of(it(Material.EMERALD, 7)), 4, 0, 0),
                new Trade("buy_comb", it(Material.HONEYCOMB, 3), List.of(it(Material.EMERALD, 2)), 8, 0, 0),
                // beekeeping supplies
                new Trade("buy_hive", it(Material.BEEHIVE, 1), List.of(it(Material.EMERALD, 4)), 4, 0, 0),
                new Trade("buy_bee", it(Material.BEE_SPAWN_EGG, 1), List.of(it(Material.EMERALD, 10)), 2, 0, 0),
                new Trade("buy_campfire", it(Material.CAMPFIRE, 1), List.of(it(Material.EMERALD, 1)), 4, 0, 0),
                new Trade("buy_candle", it(Material.CANDLE, 2), List.of(it(Material.EMERALD, 1)), 8, 0, 0),
                // he buys your honey (and likes you more each time)
                new Trade("sell_bottle", it(Material.EMERALD, 1), List.of(it(Material.HONEY_BOTTLE, 1)), 16, 0, 1),
                new Trade("sell_block", it(Material.EMERALD, 4), List.of(it(Material.HONEY_BLOCK, 1)), 8, 0, 4),
                new Trade("sell_comb", it(Material.EMERALD, 1), List.of(it(Material.HONEYCOMB, 6)), 8, 0, 1),
                // his private stock, once he trusts you
                new Trade("nectar", Items.create(Items.Kind.GOLDEN_NECTAR), List.of(it(Material.EMERALD, 5), it(Material.HONEY_BOTTLE, 1)), 6, nectar, 0),
                new Trade("jelly", Items.create(Items.Kind.ROYAL_JELLY, 2), List.of(it(Material.EMERALD, 10), it(Material.HONEY_BLOCK, 1)), 4, jelly, 0),
                new Trade("dipper", Items.create(Items.Kind.HONEY_DIPPER), List.of(it(Material.EMERALD, 20), it(Material.HONEY_BLOCK, 2)), 1, dipper, 0),
                new Trade("boots", Items.create(Items.Kind.HONEY_BOOTS), List.of(it(Material.EMERALD, 32), it(Material.HONEY_BLOCK, 4)), 1, boots, 0));
    }

    /** Real friendship with the Honey Keeper (0..100), migrating old honey-love values once. */
    public int friendship(Player p) {
        return friendship(p.getUniqueId());
    }

    public int friendship(UUID id) {
        DataStore d = plugin.data();
        if (d.getInt("honey-love-migrated." + id, 0) == 0) {
            int old = d.getInt("honey-love." + id, 0);
            if (old > 0) {
                d.setFriendship(id, ID, Math.max(d.friendship(id, ID), Math.min(100, old)));
            }
            d.set("honey-love-migrated." + id, 1);
            d.save();
        }
        return d.friendship(id, ID);
    }

    int addFriendship(Player p, int rawDelta) {
        int before = friendship(p);
        int after = plugin.data().addFriendship(p.getUniqueId(), ID, rawDelta);
        showFriendshipBar(p, after);
        if (dev.friendnpcs.friends.Friend.hintsOn(p)) {
            int bossNeed = plugin.getConfig().getInt("bosses.friendship-needed", 75);
            String key = "hinted." + ID + "." + p.getUniqueId();
            int done = plugin.data().getInt(key, 0);
            if (done < 1 && after >= 20) {
                plugin.data().set(key, 1);
                quiet(p, "You know... I'd love a proper cottage with hives, candles, honey blocks and flowers. (Lease: paper + bed + emerald block)");
            } else if (done < 2 && after >= bossNeed) {
                plugin.data().set(key, 2);
                quiet(p, "You really know your honey. Build me an apiary arena and sign a Fight Contract. Let's see if you can handle the Sovereign of the Hive.");
            }
        }
        if (after > before && body != null && body.isValid()) hearts(3);
        return after;
    }

    private void showFriendshipBar(Player p, int fr) {
        String next = nextUnlock(fr);
        String capped = fr < 100 && plugin.data().friendshipCappedToday(p.getUniqueId(), ID) ? "  (that's all for today)" : "";
        Screen.bar(p, Component.text("Friendship with " + name() + ": " + fr + "/100"
                + (next == null ? "  (he'd do anything for you)" : "  \u2022  next: " + next) + capped, GOLD));
    }

    /** Today's uses per trade, per player. Everything restocks each Minecraft day. */
    private final Map<UUID, Map<String, Integer>> usedToday = new HashMap<>();
    private final Map<UUID, Long> usedDay = new HashMap<>();
    private final Map<UUID, Open> open = new HashMap<>();

    private record Open(org.bukkit.inventory.Merchant merchant, List<Trade> trades, int[] usesAtOpen) {}

    private Map<String, Integer> used(Player p) {
        long day = p.getWorld().getFullTime() / 24000;
        if (!Long.valueOf(day).equals(usedDay.get(p.getUniqueId()))) {
            usedDay.put(p.getUniqueId(), day);
            usedToday.put(p.getUniqueId(), new HashMap<>());
        }
        return usedToday.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
    }

    private void openTrades(Player p) {
        int fr = friendship(p);
        Map<String, Integer> used = used(p);
        List<Trade> trades = new ArrayList<>();
        List<org.bukkit.inventory.MerchantRecipe> recipes = new ArrayList<>();
        for (Trade t : catalog()) {
            if (fr < t.love()) continue;
            org.bukkit.inventory.MerchantRecipe r = new org.bukkit.inventory.MerchantRecipe(t.result().clone(),
                    used.getOrDefault(t.id(), 0), t.uses(), false, 0, 0f);
            for (ItemStack c : t.cost()) r.addIngredient(c.clone());
            r.setIgnoreDiscounts(true);
            trades.add(t);
            recipes.add(r);
        }
        @SuppressWarnings("deprecation")
        org.bukkit.inventory.Merchant m = Bukkit.createMerchant(Component.text(name() + " \u2665", GOLD));
        m.setRecipes(recipes);
        int[] at = new int[recipes.size()];
        for (int i = 0; i < at.length; i++) at[i] = recipes.get(i).getUses();
        open.put(p.getUniqueId(), new Open(m, trades, at));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) p.openMerchant(m, true);
        }, 2L);
        showFriendshipBar(p, fr);
    }

    /** "Golden Nectar at 8 friendship" style hint for the next thing he'd sell you. */
    private String nextUnlock(int fr) {
        Trade best = null;
        for (Trade t : catalog()) if (t.love() > fr && (best == null || t.love() < best.love())) best = t;
        if (best == null) return null;
        return plain(best.result()) + " at " + best.love() + " friendship (sell honey or gift flowers)";
    }

    private static String plain(ItemStack s) {
        Component n = s.getItemMeta() != null && s.getItemMeta().hasDisplayName() ? s.getItemMeta().displayName() : null;
        if (n == null) return s.getType().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(n);
    }

    @EventHandler
    public void onClose(org.bukkit.event.inventory.InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        Open o = open.get(p.getUniqueId());
        if (o == null || !(e.getInventory() instanceof org.bukkit.inventory.MerchantInventory mi) || mi.getMerchant() != o.merchant()) return;
        open.remove(p.getUniqueId());
        Map<String, Integer> used = used(p);
        Map<String, Integer> done = new HashMap<>();
        int loveGain = 0;
        List<org.bukkit.inventory.MerchantRecipe> rs = o.merchant().getRecipes();
        for (int i = 0; i < rs.size() && i < o.trades().size(); i++) {
            Trade t = o.trades().get(i);
            int now = rs.get(i).getUses();
            used.put(t.id(), now);
            int n = now - o.usesAtOpen()[i];
            if (n > 0) {
                done.put(t.id(), n);
                loveGain += n * t.lovePer();
            }
        }
        if (done.isEmpty()) return;
        int before = friendship(p);
        int after = before;
        if (loveGain > 0) {
            // *2 offsets the global friendship gain-multiplier (0.5) so trades feel roughly the same while respecting the daily cap
            after = addFriendship(p, loveGain * 2);
            plugin.data().save();
        }
        react(p, done, before, after);
    }

    /** What he does after you trade: one reaction, the biggest thing that happened. */
    private void react(Player p, Map<String, Integer> done, int before, int after) {
        if (body == null || !body.isValid()) return;
        face(p);
        Location at = body.getLocation().add(0, 1.2, 0);
        // he likes you enough for something new
        List<String> unlocked = new ArrayList<>();
        for (Trade t : catalog()) if (t.love() > before && t.love() <= after) unlocked.add(plain(t.result()));
        if (!unlocked.isEmpty()) {
            quiet(p, freshLine(p, "unlock-lines"));
            p.sendMessage(Component.text("  New trade: " + String.join(", ", unlocked), GOLD));
            hearts(10);
            body.getWorld().spawnParticle(Particle.FALLING_HONEY, at, 40, 0.5, 0.6, 0.5, 0);
            mood(Mood.CROON, 0);
            mood(Mood.SWOON, 60);
            return;
        }
        for (String id : List.of("boots", "dipper", "jelly", "nectar")) {
            if (done.containsKey(id)) {
                quiet(p, pick(lines(id + "-lines")));
                hearts(5);
                mood(Mood.CROON, 0);
                return;
            }
        }
        if (done.containsKey("sell_block")) { // he flops onto it
            quiet(p, freshLine(p, "block-lines"));
            hearts(8);
            body.getWorld().spawnParticle(Particle.FALLING_HONEY, at, 30, 0.4, 0.5, 0.4, 0);
            sfx(Sound.BLOCK_HONEY_BLOCK_FALL, 0.8f, 1f, 2);
            for (int i = 0; i < 3; i++) sfx(Sound.BLOCK_HONEY_BLOCK_SLIDE, 0.7f + i * 0.1f, 1f, 6 + i * 6L);
            mood(Mood.SWOON, 26);
            mood(Mood.SIGH, 70);
            return;
        }
        if (done.containsKey("sell_bottle") || done.containsKey("sell_comb")) { // glug glug glug... aaah
            quiet(p, freshLine(p, "given-lines"));
            hearts(6);
            body.getWorld().spawnParticle(Particle.FALLING_HONEY, at, 25, 0.4, 0.5, 0.4, 0);
            for (int i = 0; i < 3; i++) sfx(Sound.ITEM_HONEY_BOTTLE_DRINK, 0.9f + i * 0.05f, 1f, 4 + i * 6L);
            sfx(Sound.ENTITY_PLAYER_BURP, 0.8f, 0.7f, 26);
            mood(Mood.SWOON, 32);
            return;
        }
        if (done.containsKey("buy_bottle") || done.containsKey("buy_block") || done.containsKey("buy_comb")) {
            quiet(p, freshLine(p, "parting-lines")); // he hates letting it go
            mood(Mood.SIGH, 0);
            return;
        }
        quiet(p, freshLine(p, "supplies-lines"));
        mood(Mood.GIGGLE, 0);
    }

    // ================================================================ his special items

    @EventHandler
    public void onConsume(org.bukkit.event.player.PlayerItemConsumeEvent e) {
        Items.Kind k = Items.kindOf(e.getItem());
        Player p = e.getPlayer();
        if (k == Items.Kind.GOLDEN_NECTAR) {
            Bukkit.getScheduler().runTask(plugin, () -> { // after vanilla honey's own effect
                p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.REGENERATION, 20 * 12, 1));
                p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.ABSORPTION, 20 * 120, 1));
                p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.FIRE_RESISTANCE, 20 * 180, 0));
                p.getWorld().spawnParticle(Particle.FALLING_HONEY, p.getLocation().add(0, 1.8, 0), 20, 0.3, 0.2, 0.3, 0);
                p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
            });
        } else if (k == Items.Kind.ROYAL_JELLY) {
            p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.STRENGTH, 20 * 300, 0));
            p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE, 20 * 300, 0));
            p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.HASTE, 20 * 300, 1));
            p.getWorld().spawnParticle(Particle.WAX_ON, p.getLocation().add(0, 1.2, 0), 25, 0.4, 0.5, 0.4, 0);
            p.playSound(p.getLocation(), Sound.ENTITY_BEE_POLLINATE, 1f, 1.2f);
            Screen.bar(p, Component.text("You feel... regal.", GOLD));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDipper(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        ItemStack hand = e.getPlayer().getInventory().getItemInMainHand();
        if (!Items.is(hand, Items.Kind.HONEY_DIPPER)) return;
        Block b = e.getClickedBlock();
        if (b == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        World w = b.getWorld();
        Location mid = b.getLocation().add(0.5, 0.8, 0.5);
        // dip it in a full hive to refill
        if ((b.getType() == Material.BEEHIVE || b.getType() == Material.BEE_NEST)
                && b.getBlockData() instanceof org.bukkit.block.data.type.Beehive hive) {
            if (hive.getHoneyLevel() < hive.getMaximumHoneyLevel()) {
                Screen.bar(p, Component.text("That hive isn't full yet.", NamedTextColor.GRAY));
                return;
            }
            hive.setHoneyLevel(0);
            b.setBlockData(hive);
            Items.setDipperHoney(hand, Items.DIPPER_MAX);
            w.playSound(mid, Sound.BLOCK_HONEY_BLOCK_SLIDE, 1f, 0.8f);
            w.playSound(mid, Sound.BLOCK_BEEHIVE_DRIP, 1f, 1f);
            w.spawnParticle(Particle.FALLING_HONEY, mid, 15, 0.3, 0.2, 0.3, 0);
            Screen.bar(p, Component.text("Honey Dipper refilled (" + Items.DIPPER_MAX + "/" + Items.DIPPER_MAX + ")", GOLD));
            return;
        }
        int honey = Items.dipperHoney(hand);
        if (honey <= 0) {
            Screen.bar(p, Component.text("It's dry. Right-click a full beehive to refill it.", NamedTextColor.RED));
            return;
        }
        int grown = 0;
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++)
                for (int dy = -1; dy <= 1; dy++) {
                    Block t = b.getRelative(dx, dy, dz);
                    if (!growable(t)) continue;
                    if (t.applyBoneMeal(org.bukkit.block.BlockFace.UP)) grown++;
                }
        if (grown == 0) {
            Screen.bar(p, Component.text("Nothing here to grow.", NamedTextColor.GRAY));
            return;
        }
        Items.setDipperHoney(hand, honey - 1);
        w.spawnParticle(Particle.HAPPY_VILLAGER, mid, 30, 2, 0.4, 2, 0);
        w.spawnParticle(Particle.FALLING_HONEY, mid.clone().add(0, 0.8, 0), 10, 1.5, 0.2, 1.5, 0);
        w.playSound(mid, Sound.ITEM_BONE_MEAL_USE, 1f, 1f);
        w.playSound(mid, Sound.BLOCK_HONEY_BLOCK_STEP, 0.8f, 1.2f);
        Screen.bar(p, Component.text("Grew " + grown + "  \u2022  Honey: " + (honey - 1) + "/" + Items.DIPPER_MAX, GOLD));
    }

    /** Crops, saplings, berries and the like: things bone meal grows, not grass and flowers everywhere. */
    private static boolean growable(Block b) {
        Material m = b.getType();
        if (org.bukkit.Tag.SAPLINGS.isTagged(m) || org.bukkit.Tag.CROPS.isTagged(m)) return true;
        return switch (m) {
            case SWEET_BERRY_BUSH, COCOA, MELON_STEM, PUMPKIN_STEM, BAMBOO, BAMBOO_SAPLING, CAVE_VINES, CAVE_VINES_PLANT,
                 MANGROVE_PROPAGULE, BROWN_MUSHROOM, RED_MUSHROOM, TORCHFLOWER_CROP, PITCHER_CROP, GLOW_BERRIES -> true;
            default -> false;
        };
    }

    @EventHandler(ignoreCancelled = true)
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && e.getEntity() instanceof Player p
                && Items.is(p.getInventory().getBoots(), Items.Kind.HONEY_BOOTS)) {
            e.setCancelled(true);
            p.getWorld().playSound(p.getLocation(), Sound.BLOCK_HONEY_BLOCK_FALL, 1f, 1f);
            p.getWorld().spawnParticle(Particle.FALLING_HONEY, p.getLocation().add(0, 0.3, 0), 8, 0.3, 0.1, 0.3, 0);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBeeAngry(EntityTargetEvent e) {
        if (e.getEntity() instanceof Bee && e.getTarget() instanceof Player p
                && (Items.is(p.getInventory().getBoots(), Items.Kind.HONEY_BOOTS)
                || Items.is(p.getInventory().getHelmet(), Items.Kind.BEE_CROWN))) {
            e.setCancelled(true);
        }
    }

    private void hearts(int n) {
        body.getWorld().spawnParticle(Particle.HEART, body.getLocation().add(0, 2.2, 0), n, 0.4, 0.2, 0.4, 0);
    }

    private static void give(Player p, ItemStack item) {
        for (ItemStack left : p.getInventory().addItem(item).values()) p.getWorld().dropItem(p.getLocation(), left);
    }

    // ================================================================ keep him safe and himself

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
        dev.friendnpcs.friends.Friend.privately(p, () -> handleHit(p, dmg));
    }

    private void handleHit(Player p, double rawDamage) {
        if (body == null || !body.isValid()) return;
        long now = System.currentTimeMillis();
        int resetMs = plugin.getConfig().getInt("knockout.hit-reset-seconds", 15) * 1000;
        if (now - lastHitMs > resetMs) hurt = 0;
        lastHitMs = now;
        double max = Math.max(1, plugin.getConfig().getDouble("knockout.health", 96));
        boolean geared = dev.friendnpcs.friends.Friend.maxNetherite(p);
        double dealt = Math.max(0, rawDamage) * (geared ? 1.0 : plugin.getConfig().getDouble("knockout.weak-damage", 0.03));
        hurt += dealt;
        boolean spoke = plugin.retaliation() != null && plugin.retaliation().onHit(identity, p);
        if (body == null || !body.isValid()) return;
        body.playHurtAnimation(0f);
        body.getWorld().playSound(body.getLocation(), Sound.ENTITY_VILLAGER_HURT, 1f, 1f);
        face(p);
        updateHealthBar(p, max, geared);
        if (hurt >= max) {
            knockout(p);
            return;
        }
        if (now - lastHitLineMs > 2500) {
            lastHitLineMs = now;
            if (!spoke) {
                String hl = freshLine(p, "hit-lines");
                if (hl != null) {
                    dev.friendnpcs.friends.Friend.showFightLineNearby(Component.text(name(), GOLD), body.getLocation(), 12, hl);
                    voice(hl);
                }
            }
        }
    }

    private void updateHealthBar(Player p, double max, boolean geared) {
        double left = Math.max(0, max - hurt);
        Component title = Component.text(name(), GOLD)
                .append(Component.text("  " + (int) Math.ceil(left) + " / " + (int) max, NamedTextColor.WHITE));
        float progress = (float) Math.max(0, Math.min(1, left / max));
        if (healthBar == null) {
            healthBar = BossBar.bossBar(title, progress, BossBar.Color.YELLOW, BossBar.Overlay.NOTCHED_10);
        } else {
            healthBar.name(title);
            healthBar.progress(progress);
        }
        if (barViewers.add(p.getUniqueId())) p.showBossBar(healthBar);
        if (!geared) {
            Screen.bar(p, Component.text("Scarcely a scratch \u2014 only full netherite steel bites deep.",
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
        beaten(p, body.getLocation());
    }

    private void beaten(Player p, Location l) {
        List<String> ko = lines("knockout-lines");
        String kl = pick(ko.isEmpty() ? DEFAULT_KNOCKOUT_LINES : ko);
        if (kl != null) {
            dev.friendnpcs.friends.Friend.showFightLineNearby(Component.text(name(), GOLD), l, 12, kl);
            voice(kl);
        }
        l.getWorld().spawnParticle(Particle.FALLING_HONEY, l.clone().add(0, 1.2, 0), 30, 0.4, 0.6, 0.4, 0);
        l.getWorld().spawnParticle(Particle.POOF, l.clone().add(0, 1, 0), 25, 0.4, 0.6, 0.4, 0.02);
        l.getWorld().playSound(l, Sound.ENTITY_VILLAGER_DEATH, 1f, 1f);
        l.getWorld().dropItemNaturally(l, it(Material.HONEY_BOTTLE, rng().nextInt(2, 5)));
        l.getWorld().dropItemNaturally(l, it(Material.HONEYCOMB, rng().nextInt(3, 7)));
        l.getWorld().dropItemNaturally(l, it(Material.HONEY_BLOCK, rng().nextInt(1, 3)));
        if (rng().nextDouble() < 0.25) l.getWorld().dropItemNaturally(l, Items.create(Items.Kind.GOLDEN_NECTAR));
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
            face(b.getLocation().add(0.5, 0.5, 0.5));
            String hl = pick(lines("harvest-lines"));
            if (hl != null && dev.friendnpcs.friends.Friend.ambientChatterOn(p)) {
                p.sendMessage(line(hl));
                mood(Mood.OOH, 0);
            }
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
            w.playSound(at, Sound.BLOCK_BEEHIVE_WORK, 1f, 1f);
            float[] chime = {0.7f, 0.89f, 1.06f, 1.41f, 1.78f};
            for (int i = 0; i < chime.length; i++) sfx(Sound.BLOCK_NOTE_BLOCK_CHIME, chime[i], 0.9f, 2 + i * 3L);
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
