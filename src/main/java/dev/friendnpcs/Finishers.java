package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntConsumer;

/**
 * Orchestrates multi-variant cinematic finishers (3 per NPC = 21 scenes) featuring aerial juggles,
 * cross-dimension rift throws (Nether/End/Sky), temporary self-cleaning stages, anti-repeat variant
 * selection, and live-conducted 1-tick spatial music from {@link ExecutionMusic}.
 *
 * Nothing permanently breaks blocks. Everything spawned belongs to the victim ("summon:fx:<uuid>"),
 * and any cross-dimension teleport persists a return coordinate for disconnect/crash recovery.
 */
final class Finishers implements org.bukkit.event.Listener {

    private final FriendNPCsPlugin plugin;
    private final Map<UUID, Scene> active = new HashMap<>();
    private final Map<String, String> lastVariant = new HashMap<>();
    private int nextToken;
    private static int nextRiftSlot;

    /** Called with the victim's death message right before the kill, so the death event can use it. */
    interface Killer {
        void killing(UUID victim, String deathMessage);
    }

    private final Killer killer;

    Finishers(FriendNPCsPlugin plugin, Killer killer) {
        this.plugin = plugin;
        this.killer = killer;
    }

    /** True while a finisher is landing its own killing blow (so it isn't intercepted). */
    private boolean killing;

    boolean killing() {
        return killing;
    }

    boolean busy(UUID victim) {
        return active.containsKey(victim);
    }

    /** Returns the 3 variant IDs available for an NPC. */
    static List<String> variantsFor(String friendId) {
        return FinisherCatalog.variantIds(friendId);
    }

    /** Stops a scene in progress immediately and restores its world/player state. */
    void cancel(UUID victim) {
        Scene s = active.remove(victim);
        if (s != null) s.end();
    }

    /** Stops all active finishers immediately (called on plugin disable / vote-off). */
    void stopAll() {
        for (Scene s : new ArrayList<>(active.values())) s.end();
        active.clear();
    }

    /** Restores a player who disconnected or crashed mid-dimension-throw. */
    void restoreOnJoin(Player p) {
        if (p == null) return;
        UUID id = p.getUniqueId();
        if (active.containsKey(id)) return;
        Location ret = loadReturn(plugin, id);
        if (ret == null) return;
        ret.getChunk().load();
        p.teleport(ret);
        p.setFallDistance(0);
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 20 * 6, 0, false, false));
        clearReturn(plugin, id);
    }

    String run(Friend f, LivingEntity victim, String line) {
        return run(f, victim, line, null);
    }

    String run(Friend f, LivingEntity victim, String line, String forcedVariant) {
        return run(f, victim, line, forcedVariant, 0);
    }

    /** With {@code lead}, they're taken straight there but it doesn't start for that many ticks: time to work out where they are. */
    String run(Friend f, LivingEntity victim, String line, String forcedVariant, int lead) {
        if (active.containsKey(victim.getUniqueId())) return null;
        FinisherCatalog.Variant variant = chooseVariant(f.id, victim.getUniqueId(), forcedVariant);
        if (variant == null) return null;

        Scene s = new Scene(f, victim, ++nextToken);
        s.rehearsal = rehearsal;
        active.put(victim.getUniqueId(), s);

        Runnable band = () -> {
            if (plugin.getConfig().getBoolean("retaliation.finisher-music", true)) {
                s.music = ExecutionMusic.start(plugin, s::musicAnchor, s::musicListeners,
                        variant.style(), variant.dropStyle(), 0.92f);
            }
        };

        boolean rides = s.player != null && plugin.getConfig().getBoolean("retaliation.finisher-rides", true);
        // always the first time each of them does it, and mostly after that
        String seen = victim.getUniqueId() + ":" + f.id;
        if (rides && !ridden.add(seen)) rides = forcedRide || ThreadLocalRandom.current().nextInt(100) < 75;
        FinisherRide.Kind ride = FinisherRide.of(f.id);
        // half the time it's how the whole thing starts, half the time it hits you in the middle
        if (forcedWhen != null) rides = s.player != null && forcedWhen != When.NEVER;
        boolean riding = rides, opener = rides && (forcedWhen == null ? ThreadLocalRandom.current().nextBoolean() : forcedWhen == When.START);
        s.encore = plugin.getConfig().getBoolean("retaliation.finisher-fever", true)
                ? FinisherEncore.pick(f.id, lastEncore.get(victim.getUniqueId()), forcedEncore) : FinisherEncore.Kind.NONE;
        lastEncore.put(victim.getUniqueId(), s.encore);
        boolean encore = s.encore != FinisherEncore.Kind.NONE;
        Runnable script = () -> {
            s.gap = s.encore.ticks + (riding && !opener ? ride.ticks : 0);
            s.scripting = s.gap > 0;
            s.ticking();
            variant.play().accept(s);
            // each act opens on its star, and the last thing they see is what gets them. In between, their head is their own
            for (long at : new long[]{47, 129, 209}) s.after(at, () -> s.watchStar(18));
            s.after(279, () -> s.watchStar(24));
            s.scripting = false;
            if (riding && !opener) s.after(FinisherFever.AT, () -> FinisherRide.play(s, ride, () -> {
                if (encore) FinisherEncore.play(s);
            }));
            else if (encore) s.after(FinisherFever.AT, () -> FinisherEncore.play(s));
            if (line != null && !line.isBlank()) s.after(42L, () -> s.sayOnScreen(f.nameComponent(), line));
        };
        s.takeToStage();
        Runnable begin = () -> {
            band.run();
            if (opener) FinisherRide.play(s, ride, script);
            else script.run();
        };
        if (lead > 0) s.after(lead, begin);
        else begin.run();
        // Hard safety timeout so no scene or temp build can ever linger
        s.timeoutTask = Bukkit.getScheduler().runTaskLater(plugin, s::end, 20L * 24 + FinisherFever.TICKS + 200 + lead);
        return variant.id();
    }

    private FinisherCatalog.Variant chooseVariant(String friendId, UUID victimId, String forced) {
        List<FinisherCatalog.Variant> list = FinisherCatalog.forFriend(friendId);
        if (list.isEmpty()) return null;
        if (forced != null && !forced.isBlank()) {
            String key = forced.toLowerCase(Locale.ROOT);
            for (FinisherCatalog.Variant v : list) {
                if (v.id().equalsIgnoreCase(key)) {
                    rememberVariant(friendId, victimId, v.id());
                    return v;
                }
            }
        }
        String lastVictim = lastVariant.get(victimId + ":" + friendId);
        String lastGlobal = lastVariant.get(friendId);
        List<FinisherCatalog.Variant> pool = new ArrayList<>();
        for (FinisherCatalog.Variant v : list) {
            if (!v.id().equals(lastVictim) && !v.id().equals(lastGlobal)) pool.add(v);
        }
        if (pool.isEmpty()) {
            for (FinisherCatalog.Variant v : list) {
                if (!v.id().equals(lastVictim)) pool.add(v);
            }
        }
        if (pool.isEmpty()) pool = list;
        FinisherCatalog.Variant pick = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        rememberVariant(friendId, victimId, pick.id());
        return pick;
    }

    private void rememberVariant(String friendId, UUID victimId, String variantId) {
        lastVariant.put(victimId + ":" + friendId, variantId);
        lastVariant.put(friendId, variantId);
    }

    // ================================================================ persisted rift return

    private static void saveReturn(FriendNPCsPlugin plugin, UUID id, Location l) {
        if (l == null || l.getWorld() == null) return;
        DataStore d = plugin.data();
        String b = "finisher.return." + id + ".";
        d.set(b + "world", l.getWorld().getName());
        d.set(b + "x", String.valueOf(l.getX()));
        d.set(b + "y", String.valueOf(l.getY()));
        d.set(b + "z", String.valueOf(l.getZ()));
        d.set(b + "yaw", String.valueOf(l.getYaw()));
        d.set(b + "pitch", String.valueOf(l.getPitch()));
        d.save();
    }

    private static Location loadReturn(FriendNPCsPlugin plugin, UUID id) {
        DataStore d = plugin.data();
        String b = "finisher.return." + id + ".";
        String wn = d.getString(b + "world", null);
        if (wn == null) return null;
        World w = Bukkit.getWorld(wn);
        if (w == null) return null;
        try {
            return new Location(w,
                    Double.parseDouble(d.getString(b + "x", "0")),
                    Double.parseDouble(d.getString(b + "y", "64")),
                    Double.parseDouble(d.getString(b + "z", "0")),
                    Float.parseFloat(d.getString(b + "yaw", "0")),
                    Float.parseFloat(d.getString(b + "pitch", "0")));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void clearReturn(FriendNPCsPlugin plugin, UUID id) {
        plugin.data().set("finisher.return." + id, null);
        plugin.data().save();
    }

    private static World findWorld(World.Environment env, World fallback) {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() == env) return w;
        }
        return fallback;
    }

    private static void loadArea(World w, int cx, int cz) {
        int chX = cx >> 4, chZ = cz >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                w.getChunkAt(chX + dx, chZ + dz).load();
            }
        }
    }

    // ================================================================ letting you do something about it

    private final Map<UUID, FinisherEncore.Kind> lastEncore = new HashMap<>();
    /** Set by the admin test command to see one ending. */
    FinisherEncore.Kind forcedEncore;
    private final java.util.Set<String> ridden = new java.util.HashSet<>();
    /** Set by the admin test command: always throw them. */
    boolean forcedRide;
    /** For /friends finisher: when the ride comes (null = the usual coin toss), and whether they live through it. */
    When forcedWhen;
    boolean rehearsal;

    enum When { START, MIDDLE, NEVER }

    @org.bukkit.event.EventHandler
    public void onSwing(io.papermc.paper.event.player.PlayerArmSwingEvent e) {
        Scene s = active.get(e.getPlayer().getUniqueId());
        if (s != null && !s.ended) s.swing();
    }

    /** While they're up in a hall there's nobody at the bottom to keep the night's mobs from turning up where they'll land. */
    @org.bukkit.event.EventHandler(ignoreCancelled = true)
    public void onSpawn(org.bukkit.event.entity.CreatureSpawnEvent e) {
        if (e.getSpawnReason() != org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL) return;
        for (Scene s : active.values()) {
            Location a = e.getLocation(), b = s.origin;
            if (a.getWorld() == b.getWorld() && Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()) < 32) {
                e.setCancelled(true);
                return;
            }
        }
    }

    /** Halls with somebody lying dead in them, looking at the death screen. */
    private final Map<UUID, FinisherStage> tombs = new HashMap<>();

    private void bury(UUID id) {
        FinisherStage t = tombs.remove(id);
        if (t != null) t.undo();
    }

    @org.bukkit.event.EventHandler
    public void onRespawn(org.bukkit.event.player.PlayerRespawnEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        if (tombs.containsKey(id)) Bukkit.getScheduler().runTaskLater(plugin, () -> bury(id), 2L);
    }

    @org.bukkit.event.EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        bury(e.getPlayer().getUniqueId());
        Scene s = active.get(e.getPlayer().getUniqueId());
        if (s != null) Bukkit.getScheduler().runTask(plugin, s::end); // nobody's in the hall any more
        Screen.forget(e.getPlayer().getUniqueId());
    }

    /** The halls and rifts are made of real blocks. Nobody's mining the sea lanterns. */
    @org.bukkit.event.EventHandler(ignoreCancelled = true)
    public void onBreak(org.bukkit.event.block.BlockBreakEvent e) {
        if (busy(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @org.bukkit.event.EventHandler(ignoreCancelled = true)
    public void onPlace(org.bukkit.event.block.BlockPlaceEvent e) {
        if (busy(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @org.bukkit.event.EventHandler(ignoreCancelled = true)
    public void onDismount(org.bukkit.event.entity.EntityDismountEvent e) {
        Scene s = active.get(e.getEntity().getUniqueId());
        if (s != null && !s.ended && !s.unseating && e.getDismounted().equals(s.seat) && !s.victim.isDead()) e.setCancelled(true);
    }

    // ================================================================ the scene toolkit

    final class Scene {
        final FriendNPCsPlugin pluginRef = Finishers.this.plugin;
        final Friend f;
        final LivingEntity victim;
        final Player player;
        final int token;
        final Location origin;

        World w;
        Location anchor;
        boolean inRift;
        boolean holding;
        BukkitTask holdTask;
        BukkitTask timeoutTask;

        final List<Entity> owned = new ArrayList<>();
        final List<BukkitTask> tasks = new ArrayList<>();
        final List<TempBuild> tempBuilds = new ArrayList<>();
        ExecutionMusic.Track music;
        long titleHoldUntilMs;
        boolean ended;
        /** They asked to see it, so nobody dies. */
        boolean rehearsal;
        /** While a script is being laid out: its final act is pushed back to make room for the fever. */
        boolean scripting;
        FinisherEncore.Kind encore = FinisherEncore.Kind.NONE;
        /** How far the final act is pushed back: the ride plus the ending. */
        int gap;
        /** Extra tidying if the scene is cut short (a ride's scenery and screen effects). */
        Runnable onEnd;
        /** What the victim rides while they're being held in the air, so the camera stays theirs. */
        private org.bukkit.entity.ArmorStand seat;
        private boolean unseating;
        private final Vector sway = new Vector();
        /** Left clicks since someone last asked. Endings use it to let you fight back. */
        int swings;
        long swungAt;
        net.kyori.adventure.bossbar.BossBar hype;

        private long shifted(long ticks) {
            return scripting && ticks >= FinisherFever.AT ? ticks + gap : ticks;
        }

        Scene(Friend f, LivingEntity victim, int token) {
            this.f = f;
            this.victim = victim;
            this.player = victim instanceof Player p ? p : null;
            this.token = token;
            this.w = victim.getWorld();
            this.origin = victim.getLocation().clone();
            this.anchor = victim.getLocation().clone();
        }

        Location musicAnchor() {
            return victim.isValid() ? victim.getLocation() : anchor;
        }

        Collection<Player> musicListeners() {
            List<Player> out = new ArrayList<>();
            World curW = victim.isValid() ? victim.getWorld() : w;
            Location ref = victim.isValid() ? victim.getLocation() : anchor;
            for (Player pl : curW.getPlayers()) {
                if (pl.getLocation().distanceSquared(ref) <= 28 * 28) out.add(pl);
            }
            if (player != null && player.isOnline() && !out.contains(player)) out.add(player);
            return out;
        }

        boolean alive() {
            Scene cur = active.get(victim.getUniqueId());
            boolean ok = !ended && cur == this && victim.isValid() && !victim.isDead()
                    && victim.getWorld() == w && (player == null || player.isOnline());
            if (!ok && !ended) end();
            return ok;
        }

        void after(long ticks, Runnable r) {
            tasks.add(Bukkit.getScheduler().runTaskLater(plugin, Friend.carry(() -> {
                if (alive()) r.run();
            }), Math.max(0L, shifted(ticks))));
        }

        void every(long start, long period, int times, IntConsumer step) {
            BukkitRunnable br = new BukkitRunnable() {
                int i;

                @Override
                public void run() {
                    if (i >= times || !alive()) {
                        cancel();
                        return;
                    }
                    step.accept(i++);
                }
            };
            tasks.add(br.runTaskTimer(plugin, Math.max(0L, shifted(start)), Math.max(1L, period)));
        }

        /** Keeps victim pinned near current {@code anchor} (yaw/pitch still free). */
        void hold() {
            releaseHold();
            unseat();
            holding = true;
            victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20 * 34 + FinisherFever.TICKS, player == null ? 5 : 1, false, false));
            BukkitRunnable br = new BukkitRunnable() {
                @Override
                public void run() {
                    if (!holding || !alive()) {
                        cancel();
                        return;
                    }
                    Location l = victim.getLocation();
                    Vector off = l.toVector().subtract(anchor.toVector());
                    double d = off.length();
                    if (player == null ? d > 1.5 : d > 7) {
                        Location back = anchor.clone();
                        back.setYaw(l.getYaw());
                        back.setPitch(l.getPitch());
                        victim.teleport(back);
                    } else if (d > 3.2) { // run about all you like, but you get pulled back in
                        victim.setVelocity(new Vector(-off.getX() * 0.16, Math.max(-0.1, Math.min(0.3, -off.getY() * 0.1)), -off.getZ() * 0.16));
                    }
                }
            };
            holdTask = br.runTaskTimer(plugin, 0L, 1L);
            tasks.add(holdTask);
        }

        /** Releases the soft tether so the victim can be launched into the sky or through rifts. */
        void releaseHold() {
            holding = false;
            if (holdTask != null) {
                holdTask.cancel();
                holdTask = null;
            }
            victim.removePotionEffect(PotionEffectType.SLOWNESS);
        }

        /** Checks how many clear air/passable blocks sit directly above {@code at}. */
        int clearHeadroom(Location at, int maxCheck) {
            World world = at.getWorld();
            if (world == null) return 0;
            int bx = at.getBlockX(), by = at.getBlockY(), bz = at.getBlockZ();
            int clear = 0;
            for (int dy = 2; dy < 2 + maxCheck; dy++) {
                if (by + dy >= world.getMaxHeight()) break;
                Block b = world.getBlockAt(bx, by + dy, bz);
                if (!b.isPassable()) break;
                clear++;
            }
            return clear;
        }

        /**
         * Teleports the victim into an isolated temporary chamber in the requested dimension.
         * Falls back to a high sky stage in the origin world if that environment is disabled.
         */
        Location enterRift(World.Environment env, Material floorMat, Material pillarMat, Particle aura) {
            releaseHold();
            unseat();
            World target = findWorld(env, origin.getWorld());
            boolean fallbackSky = (env != World.Environment.NORMAL && target.getEnvironment() != env);
            int slot = (nextRiftSlot++) & 7;
            int cx, by, cz;
            if (env == World.Environment.NETHER && !fallbackSky) {
                cx = 1600 + slot * 48;
                by = 98;
                cz = 1600;
            } else if (env == World.Environment.THE_END && !fallbackSky) {
                cx = 1800 + slot * 48;
                by = 110;
                cz = 1800;
            } else {
                cx = origin.getBlockX();
                by = Math.min(target.getMaxHeight() - 32, Math.max(origin.getBlockY() + 45, 220));
                cz = origin.getBlockZ();
            }

            loadArea(target, cx, cz);
            TempBuild tb = new TempBuild(target);
            tempBuilds.add(tb);

            if (env == World.Environment.NETHER && !fallbackSky) {
                // Sealed 11x9x11 cavern shell so lava/netherrack can never leak in
                for (int dx = -5; dx <= 5; dx++) {
                    for (int dz = -5; dz <= 5; dz++) {
                        for (int dy = -1; dy <= 8; dy++) {
                            boolean shell = Math.abs(dx) == 5 || Math.abs(dz) == 5 || dy == -1 || dy == 8;
                            boolean corner = Math.abs(dx) == 5 && Math.abs(dz) == 5;
                            if (shell) {
                                Material m = dy == -1
                                        ? ((dx + dz) % 2 == 0 ? floorMat : Material.POLISHED_BLACKSTONE)
                                        : corner ? pillarMat : Material.BLACKSTONE;
                                tb.set(cx + dx, by + dy, cz + dz, m);
                            } else {
                                tb.set(cx + dx, by + dy, cz + dz, Material.AIR);
                            }
                        }
                    }
                }
                for (int dx : new int[]{-4, 4}) {
                    for (int dz : new int[]{-4, 4}) {
                        tb.set(cx + dx, by, cz + dz, Material.MAGMA_BLOCK);
                        tb.set(cx + dx, by + 1, cz + dz, pillarMat);
                        tb.set(cx + dx, by + 2, cz + dz, pillarMat);
                        tb.set(cx + dx, by + 3, cz + dz, Material.SOUL_LANTERN);
                    }
                }
            } else if (env == World.Environment.THE_END && !fallbackSky) {
                // Open dramatic void platform (9x9) with 4 obsidian pillars
                for (int dx = -4; dx <= 4; dx++) {
                    for (int dz = -4; dz <= 4; dz++) {
                        boolean rim = Math.abs(dx) == 4 || Math.abs(dz) == 4;
                        tb.set(cx + dx, by, cz + dz, rim ? pillarMat : floorMat);
                        for (int dy = 1; dy <= 7; dy++) tb.set(cx + dx, by + dy, cz + dz, Material.AIR);
                    }
                }
                for (int dx : new int[]{-4, 4}) {
                    for (int dz : new int[]{-4, 4}) {
                        for (int dy = 1; dy <= 4; dy++) tb.set(cx + dx, by + dy, cz + dz, pillarMat);
                        tb.set(cx + dx, by + 5, cz + dz, Material.END_ROD);
                    }
                }
            } else {
                // Transparent sky-stage (open air all around, invisible barrier floor)
                for (int dx = -4; dx <= 4; dx++) {
                    for (int dz = -4; dz <= 4; dz++) {
                        boolean rim = Math.abs(dx) == 4 || Math.abs(dz) == 4;
                        tb.set(cx + dx, by, cz + dz, rim ? floorMat : Material.BARRIER);
                        for (int dy = 1; dy <= 6; dy++) tb.set(cx + dx, by + dy, cz + dz, Material.AIR);
                    }
                }
                for (int dx : new int[]{-4, 4}) {
                    for (int dz : new int[]{-4, 4}) {
                        tb.set(cx + dx, by + 1, cz + dz, pillarMat);
                    }
                }
            }

            if (player != null && !inRift) saveReturn(plugin, player.getUniqueId(), origin);
            clearOwned();

            Location dest = new Location(target, cx + 0.5, by + 1.0, cz + 0.5, victim.getLocation().getYaw(), 0f);
            this.w = target;
            this.anchor = dest.clone();
            this.inRift = true;
            victim.setFallDistance(0);
            victim.setVelocity(new Vector(0, 0, 0));
            victim.teleport(dest);
            victim.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 8, 0, false, false));

            portalRing(dest.clone().add(0, 1.2, 0), new Vector(0, 1, 0), 2.8, aura, Color.fromRGB(0xB84DFF));
            impact("rift");
            return dest;
        }

        /**
         * Ensures there is open sky headroom for aerial juggles. If indoors, opens a floating sky
         * stage in the origin world so the victim never slams into a ceiling.
         */
        Location enterSkyStage(int minLift) {
            if (clearHeadroom(anchor, minLift + 4) >= minLift) {
                return anchor.clone();
            }
            return enterRift(World.Environment.NORMAL, Material.TINTED_GLASS, Material.END_ROD, Particle.GUST);
        }

        private boolean rideHeld, rideSeated, rideRift;

        /** Lets go of the victim for a ride, remembering how they were being held. */
        Location leaveFor() {
            rideHeld = holding;
            rideSeated = seat != null;
            rideRift = inRift;
            releaseHold();
            Location before = victim.getLocation();
            if (rideSeated) before.subtract(sway);
            unseat();
            return before;
        }

        /** Far up in the same world. If they quit or the server stops up there, they come back to where it started. */
        void arrive(Location up) {
            if (player != null && !inRift) saveReturn(plugin, player.getUniqueId(), origin);
            inRift = true;
            victim.setFallDistance(0);
            victim.setVelocity(new Vector(0, 0, 0));
            Location to = up.clone();
            to.setPitch(victim.getLocation().getPitch());
            victim.teleport(to);
        }

        void comeBack(Location before) {
            unseat();
            Location to = before.clone();
            to.setYaw(victim.getLocation().getYaw());
            to.setPitch(victim.getLocation().getPitch());
            victim.setFallDistance(0);
            victim.setVelocity(new Vector(0, 0, 0));
            victim.teleport(to);
            inRift = rideRift;
            if (player != null && !inRift) clearReturn(plugin, player.getUniqueId());
            if (rideHeld) hold();
            else if (rideSeated) suspendAt(before);
        }

        /** The friend's own hall, if there was room for one. Scenes start here and come back here between rifts. */
        private FinisherStage stage;

        void takeToStage() {
            if (player == null || !plugin.getConfig().getBoolean("retaliation.finisher-stages", true)) return;
            stage = FinisherStage.above(origin, f.id);
            if (stage == null) return;
            saveReturn(plugin, player.getUniqueId(), origin);
            inRift = true;
            anchor = stage.middle();
            put(anchor);
            victim.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 24, 0, false, false));
            sound(anchor, Sound.BLOCK_IRON_DOOR_CLOSE, 2f, 0.5f);
            sound(anchor, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.6f);
        }

        /** The hall changes while the script runs. */
        void ticking() {
            if (stage != null) every(0, 1, 300 + gap, i -> {
                if (w == origin.getWorld()) stage.tick(i, i / (300.0 + gap));
            });
        }

        private void put(Location at) {
            victim.setFallDistance(0);
            victim.setVelocity(new Vector(0, 0, 0));
            victim.teleport(at);
        }

        /** Out of wherever this has taken them, back to where they really were. */
        private void goHome() {
            releaseHold();
            unseat();
            if (!inRift) return;
            World ow = origin.getWorld();
            if (ow == null) return;
            clearOwned();
            ow.getChunkAt(origin).load();
            Location dest = origin.clone();
            dest.setYaw(victim.getLocation().getYaw());
            dest.setPitch(victim.getLocation().getPitch());
            this.w = ow;
            this.anchor = origin.clone();
            this.inRift = false;
            put(dest);
            if (player != null) clearReturn(plugin, player.getUniqueId());
        }

        /** They earned it: nobody dies, and they come out of it with everything topped up. */
        void secondLife(String line) {
            if (music != null) {
                music.drop(victim.getLocation(), musicListeners());
                music = null;
            }
            goHome();
            end();
            if (player == null) return;
            var max = player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
            player.setHealth(max == null ? 20 : max.getValue());
            player.setFoodLevel(20);
            player.setFireTicks(0);
            player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 20 * 6, 3, false, false));
            player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 6, 1, false, false));
            player.playEffect(org.bukkit.EntityEffect.PROTECTED_FROM_DEATH);
            // and they aren't mad about it any more
            if (!rehearsal && plugin.retaliation() != null) plugin.retaliation().calm(player);
            Screen.title(player, Title.title(Component.text("SECOND LIFE", TOXIC_LIME).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD),
                    Component.text("you outdrew " + f.name(), NamedTextColor.WHITE),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(2200), Duration.ofMillis(400))));
            Component said = f.nameComponent();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) Friend.showFightLine(player, said, line);
            }, 50L);
        }

        /** Teleports victim back to {@code origin} + {@code yOffset} (or the hall, if there is one) and schedules rift cleanup. */
        void returnToOrigin(double yOffset) {
            releaseHold();
            unseat();
            clearOwned();
            World ow = origin.getWorld();
            if (ow == null) return;
            ow.getChunkAt(origin).load();
            Location base = stage != null ? stage.middle() : origin.clone();
            Location dest = base.clone().add(0, yOffset, 0);
            dest.setYaw(victim.getLocation().getYaw());
            dest.setPitch(victim.getLocation().getPitch());
            this.w = ow;
            this.anchor = base;
            this.inRift = stage != null;
            victim.setFallDistance(0);
            victim.setVelocity(new Vector(0, 0, 0));
            victim.teleport(dest);
            if (player != null && !inRift) clearReturn(plugin, player.getUniqueId());
            if (!tempBuilds.isEmpty()) {
                List<TempBuild> old = new ArrayList<>(tempBuilds);
                tempBuilds.clear();
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    for (TempBuild tb : old) tb.undo();
                }, 2L);
            }
            portalRing(dest.clone().add(0, 1.0, 0), new Vector(0, 1, 0), 2.4, Particle.REVERSE_PORTAL, Color.fromRGB(0x55EEFF));
            impact("rift");
        }

        void own(Entity e) {
            NpcBody.markOwned(e, "summon:fx:" + victim.getUniqueId());
            owned.add(e);
        }

        /** Safely removes every owned entity across whichever dimension it currently sits in. */
        void clearOwned() {
            for (Entity e : owned) {
                if (e != null && e.isValid()) {
                    e.getWorld().spawnParticle(Particle.POOF, e.getLocation().add(0, 0.8, 0), 5, 0.2, 0.35, 0.2, 0.02);
                    e.remove();
                }
            }
            owned.clear();
        }

        Mannequin phantom(Location at, Component name, NpcBody.Skin look) {
            return phantomScaled(at, name, look, 1.0);
        }

        Mannequin phantomScaled(Location at, Component name, NpcBody.Skin look, double scale) {
            Location loc = facing(at);
            Mannequin m = loc.getWorld().spawn(loc, Mannequin.class, x -> {
                NpcBody.markOwned(x, "summon:fx:" + victim.getUniqueId());
                x.customName(name);
                x.setCustomNameVisible(name != null && !Component.empty().equals(name));
                x.setDescription(null);
                x.setImmovable(true);
                x.setGravity(false);
                x.setSilent(true);
                x.setInvulnerable(true);
                x.setCollidable(false);
                var profile = look.profile();
                if (profile != null) x.setProfile(profile);
                if (scale != 1.0) {
                    var sc = x.getAttribute(org.bukkit.attribute.Attribute.SCALE);
                    if (sc != null) sc.setBaseValue(scale);
                }
            });
            owned.add(m);
            return m;
        }

        /** Spawns a compact multi-part BlockDisplay car rig (body, windshield, 4 wheels, accent strip). */
        List<BlockDisplay> spawnCar(Location at, Material bodyMat, Material accentMat, float yaw) {
            List<BlockDisplay> parts = new ArrayList<>();
            if (!scripting) look(() -> parts.isEmpty() || !parts.getFirst().isValid() ? null : parts.getFirst().getLocation().add(0, 0.6, 0), 16);
            parts.add(carPart(at, bodyMat, -0.9f, 0.25f, -1.6f, 1.8f, 0.55f, 3.2f, yaw));
            parts.add(carPart(at, Material.BLACK_STAINED_GLASS, -0.8f, 0.8f, -0.7f, 1.6f, 0.48f, 1.5f, yaw));
            parts.add(carPart(at, accentMat, -0.92f, 0.35f, -1.65f, 1.84f, 0.16f, 3.3f, yaw));
            for (float wx : new float[]{-0.98f, 0.68f}) {
                for (float wz : new float[]{-1.2f, 0.7f}) {
                    parts.add(carPart(at, Material.BLACK_CONCRETE, wx, 0.0f, wz, 0.3f, 0.5f, 0.5f, yaw));
                }
            }
            return parts;
        }

        private BlockDisplay carPart(Location at, Material mat, float tx, float ty, float tz,
                                     float sx, float sy, float sz, float yaw) {
            Location loc = at.clone();
            loc.setYaw(yaw);
            loc.setPitch(0f);
            BlockDisplay d = loc.getWorld().spawn(loc, BlockDisplay.class, x -> {
                x.setBlock(mat.createBlockData());
                x.setTeleportDuration(2);
                x.setTransformation(new Transformation(new Vector3f(tx, ty, tz), new AxisAngle4f(),
                        new Vector3f(sx, sy, sz), new AxisAngle4f()));
            });
            own(d);
            return d;
        }

        void moveCar(List<BlockDisplay> car, Location to, float yaw) {
            Location loc = to.clone();
            loc.setYaw(yaw);
            loc.setPitch(0f);
            for (BlockDisplay part : car) {
                if (part != null && part.isValid()) part.teleport(loc);
            }
        }

        /** Launches the victim upward cleanly with gust SFX and particles. */
        void launchUp(double yVel) {
            releaseHold();
            unseat();
            victim.setFallDistance(0);
            Vector v = victim.getVelocity();
            victim.setVelocity(new Vector(v.getX() * 0.25, yVel, v.getZ() * 0.25));
            w.spawnParticle(Particle.GUST_EMITTER_LARGE, victim.getLocation(), 1, 0, 0, 0, 0);
            sound(victim.getLocation(), Sound.ENTITY_BREEZE_WIND_BURST, 1.3f, 0.95f);
            impact("air_hit");
        }

        /** Freezes the victim at an aerial coordinate for crisp anime/Marvel hang-time. */
        void suspendAt(Location spot) {
            Location to = spot.clone();
            victim.setFallDistance(0);
            if (player == null) {
                to.setYaw(victim.getLocation().getYaw());
                to.setPitch(victim.getLocation().getPitch());
                victim.setVelocity(new Vector(0, 0, 0));
                victim.teleport(to);
                return;
            }
            // Teleporting the player pins their view, and so does teleporting what they sit on (the server sends the
            // rider along, facing and all). So the seat is pushed there instead, and nobody gets told where to look.
            to.add(steer());
            if (seat == null || !seat.isValid() || !player.equals(seat.getPassengers().isEmpty() ? null : seat.getPassengers().getFirst())
                    || player.getWorld() != to.getWorld() || player.getLocation().distanceSquared(to) > 8 * 8) {
                unseat();
                if (player.getWorld() != to.getWorld()) return;
                holding = false;
                player.leaveVehicle();
                seat = to.getWorld().spawn(to, org.bukkit.entity.ArmorStand.class, a -> {
                    NpcBody.markOwned(a, "summon:fx:" + victim.getUniqueId());
                    a.setVisible(false);
                    a.setSmall(true);
                    a.setInvulnerable(true);
                    a.setSilent(true);
                    a.setCollidable(false);
                    a.setPersistent(false);
                    a.setCanTick(true);
                    a.setCanMove(true);
                    a.setNoPhysics(true);
                    // not setGravity(false): an armor stand without gravity ignores velocity altogether
                    var g = a.getAttribute(org.bukkit.attribute.Attribute.GRAVITY);
                    if (g != null) g.setBaseValue(0);
                });
                seat.addPassenger(player);
                return;
            }
            seat.setVelocity(to.toVector().subtract(player.getLocation().toVector()));
        }

        /** You're hanging there, but you can still squirm: WASD and jump push you around a little. */
        private Vector steer() {
            org.bukkit.Input in = player.getCurrentInput();
            double f = (in.isForward() ? 1 : 0) - (in.isBackward() ? 1 : 0), l = (in.isLeft() ? 1 : 0) - (in.isRight() ? 1 : 0);
            double yaw = Math.toRadians(player.getYaw());
            Vector want = new Vector(-Math.sin(yaw) * f + Math.cos(yaw) * l, 0, Math.cos(yaw) * f + Math.sin(yaw) * l);
            if (want.lengthSquared() > 0.01) want.normalize().multiply(1.6);
            if (in.isJump()) want.setY(0.7);
            Vector next = sway.clone().add(want.subtract(sway).multiply(0.12));
            Location at = anchorOf(next);
            if (at == null || at.getBlock().isPassable()) sway.copy(next);
            return sway.clone();
        }

        /** Where a nudge would put them, or null when there's nothing to bump into yet. */
        private Location anchorOf(Vector offset) {
            return seat == null || !seat.isValid() ? null : player.getLocation().subtract(sway).add(offset);
        }

        void settle(Location l) {
            sway.zero();
            suspendAt(l);
        }

        /** Off the seat, so they can be teleported or killed. */
        void unseat() {
            unseating = true;
            try {
                if (seat != null) {
                    seat.eject();
                    seat.remove();
                }
            } finally {
                unseating = false;
                seat = null;
                sway.zero();
            }
        }

        /** Swinging at the ones doing this to you. It won't save you, but they feel it. */
        void swing() {
            swings++;
            swungAt = System.nanoTime();
            Location eye = player.getEyeLocation();
            Vector look = eye.getDirection();
            for (Entity e : owned) {
                if (!(e instanceof LivingEntity le) || !e.isValid() || e.getWorld() != eye.getWorld()) continue;
                Location c = e.getLocation().add(0, e.getHeight() / 2, 0);
                Vector d = c.toVector().subtract(eye.toVector());
                double dist = d.length();
                if (dist > 7 || dist < 0.01 || d.multiply(1 / dist).dot(look) < 0.93) continue;
                le.playHurtAnimation(0);
                w.spawnParticle(Particle.DAMAGE_INDICATOR, c, 4, 0.2, 0.3, 0.2, 0.1);
                w.spawnParticle(Particle.CRIT, c, 10, 0.3, 0.4, 0.3, 0.3);
                sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1f);
                return;
            }
        }

        // ------------------------------------------------------------ the camera

        private int lookId;

        /** Turns the player's head to something and keeps it there for a moment, easing in. A new one replaces the last. */
        void look(java.util.function.Supplier<Location> what, int ticks) {
            look(what, ticks, 0.4f, 28);
        }

        /** For things that appear out of nowhere: the head cracks round to it instead of easing. */
        void snap(Entity e, int ticks) {
            look(() -> e == null || !e.isValid() ? null : e.getLocation().add(0, e.getHeight() * 0.8, 0), ticks, 0.85f, 180);
        }

        private void look(java.util.function.Supplier<Location> what, int ticks, float ease, float most) {
            if (player == null || !plugin.getConfig().getBoolean("retaliation.finisher-look", true)) return;
            int id = ++lookId;
            float[] at = {player.getYaw(), player.getPitch()};
            float[] was = {Float.NaN, 0}; // where the target was last tick, and how fast it's been going round them
            every(0, 1, ticks, i -> {
                if (id != lookId) return;
                Location t = what.get();
                Location eye = player.getEyeLocation();
                if (t == null || t.getWorld() != eye.getWorld()) return;
                Vector d = t.toVector().subtract(eye.toVector());
                if (d.lengthSquared() < 0.04) return;
                float yaw = (float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ()));
                float pitch = (float) -Math.toDegrees(Math.atan2(d.getY(), Math.hypot(d.getX(), d.getZ())));
                boolean steep = Math.abs(pitch) > 75; // straight up or down, "which way round" means nothing
                if (!steep && !Float.isNaN(was[0])) {
                    was[1] = was[1] * 0.7f + Math.abs(Location.normalizeYaw(yaw - was[0])) * 0.3f;
                    if (was[1] > 7) { // it's running rings round them: following it would only make them sick
                        lookId++;
                        return;
                    }
                }
                was[0] = yaw;
                if (!steep) at[0] += Math.max(-most, Math.min(most, Location.normalizeYaw(yaw - at[0]) * ease));
                at[1] += Math.max(-most, Math.min(most, (pitch - at[1]) * ease));
                if (Math.abs(Location.normalizeYaw(player.getYaw() - at[0])) + Math.abs(player.getPitch() - at[1]) > 0.5f) {
                    player.setRotation(Location.normalizeYaw(at[0]), Math.max(-90, Math.min(90, at[1])));
                }
            });
        }

        void look(Entity e, int ticks) {
            look(() -> e == null || !e.isValid() ? null : e.getLocation().add(0, e.getHeight() * 0.8, 0), ticks);
        }

        /** Whoever this act is about: the biggest one, or the nearest. With nobody around and a long way down, the ground. */
        void watchStar(int ticks) {
            if (player == null) return;
            Entity star = null;
            double best = -1;
            for (Entity e : owned) {
                if (!(e instanceof LivingEntity) || e instanceof org.bukkit.entity.ArmorStand || !e.isValid() || e.getWorld() != player.getWorld()) continue;
                double dist = e.getLocation().distance(player.getLocation());
                if (dist > 24) continue;
                double score = e.getHeight() * 4 + (e instanceof Mannequin ? 6 : 0) + 6 / (1 + dist);
                if (score > best) {
                    best = score;
                    star = e;
                }
            }
            if (star != null) look(star, ticks);
            else if (player.getWorld() == anchor.getWorld() && player.getLocation().getY() - anchor.getY() > 5) look(() -> anchor, ticks);
        }

        void faceTowards(Location target) {
            if (player != null || target == null || target.getWorld() != victim.getWorld()) return;
            Location l = victim.getLocation();
            Vector d = target.toVector().subtract(l.clone().add(0, 1.4, 0).toVector());
            if (d.lengthSquared() < 1e-4) return;
            l.setDirection(d);
            victim.teleport(l);
        }

        void impact(String kind) {
            Collection<Player> ls = musicListeners();
            if (music != null) music.impact(kind, chest(), ls);
            else ExecutionMusic.playImpact(kind, chest(), ls, 0.9f, true);
        }

        static final TextColor HOT_PINK = TextColor.color(0xFF2E93);
        static final TextColor NEON_CYAN = TextColor.color(0x00F5FF);
        static final TextColor ACID_YELLOW = TextColor.color(0xFFE600);
        static final TextColor TOXIC_LIME = TextColor.color(0x39FF14);
        static final Color DUST_PINK = Color.fromRGB(0xFF2E93);
        static final Color DUST_CYAN = Color.fromRGB(0x00F5FF);
        static final Color DUST_YELLOW = Color.fromRGB(0xFFE600);
        static final Color DUST_LIME = Color.fromRGB(0x39FF14);

        void silence(int ticks) {
            if (music != null) music.silence(ticks);
        }

        void intensify() {
            if (music != null) music.intensify();
        }

        void overdrive() {
            if (music != null) music.overdrive();
        }

        void riser(int ticks) {
            if (music != null) music.riser(ticks);
        }

        void actionBar(String text, TextColor c) {
            if (player != null && player.isOnline() && text != null) {
                Screen.bar(player, Component.text(text, c));
            }
        }

        void neonFlash(String big, String small, TextColor c, int holdMs) {
            if (player == null || !player.isOnline()) return;
            titleHoldUntilMs = System.currentTimeMillis() + Math.min(holdMs, 1400);
            Screen.title(player, Title.title(
                    Component.text(big, c).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD),
                    Component.text(small, NamedTextColor.WHITE),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(holdMs), Duration.ofMillis(120))));
        }

        void neonBurst(Location at, double radius) {
            if (at == null || at.getWorld() == null) return;
            World cw = at.getWorld();
            Color[] cols = {DUST_PINK, DUST_CYAN, DUST_YELLOW, DUST_LIME};
            for (int i = 0; i < 4; i++) {
                cw.spawnParticle(Particle.DUST, at, 14, radius * 0.55, radius * 0.45, radius * 0.55, 0,
                        new Particle.DustOptions(cols[i], 1.55f));
            }
            cw.spawnParticle(Particle.FIREWORK, at, 22, radius * 0.45, radius * 0.45, radius * 0.45, 0.18);
            cw.spawnParticle(Particle.NOTE, at, 8, radius * 0.6, radius * 0.4, radius * 0.6, 1.0);
        }

        void confettiSpiral(Location center, int step) {
            if (center == null || center.getWorld() == null) return;
            World cw = center.getWorld();
            Color[] cols = {DUST_PINK, DUST_CYAN, DUST_YELLOW, DUST_LIME};
            for (int arm = 0; arm < 4; arm++) {
                double a = step * 0.55 + arm * (Math.PI / 2.0);
                double r = 1.8 + (step % 6) * 0.35;
                double y = ((step * 0.28) + arm * 0.7) % 3.2 - 0.8;
                Location pt = center.clone().add(Math.cos(a) * r, y, Math.sin(a) * r);
                cw.spawnParticle(Particle.DUST, pt, 2, 0.08, 0.08, 0.08, 0,
                        new Particle.DustOptions(cols[arm], 1.35f));
                if (arm % 2 == 0 && step % 2 == 0) {
                    cw.spawnParticle(Particle.NOTE, pt, 1, 0.1, 0.1, 0.1, (step % 12) / 12.0);
                }
            }
        }

        void glitchWhip(float maxYaw, float maxPitch) {
            if (player == null || !player.isOnline()) return;
            // tilts the screen like a hit does. Turning their head for them made it feel like a cutscene
            player.sendHurtAnimation(ThreadLocalRandom.current().nextFloat(360f));
        }

        void psychoIntro(String cardTitle, String cardSub, TextColor accent, String verdict) {
            impact("button");
            neonBurst(chest(), 2.6);
            neonFlash("GAME OVER", verdict, HOT_PINK, 950);
            every(2, 2, 18, i -> confettiSpiral(chest(), i));
            after(22L, () -> {
                impact("confetti");
                neonBurst(chest(), 3.2);
                neonFlash(cardTitle, cardSub, accent, 1200);
                glitchWhip(18f, 8f);
            });
        }

        /** Draws an oriented 3D portal ring perpendicular to {@code normal}. */
        void portalRing(Location center, Vector normal, double radius, Particle p, Color dust) {
            World cw = center.getWorld();
            if (cw == null) return;
            Vector n = normal.lengthSquared() < 1e-4 ? new Vector(0, 1, 0) : normal.clone().normalize();
            Vector ref = Math.abs(n.getY()) > 0.9 ? new Vector(1, 0, 0) : new Vector(0, 1, 0);
            Vector u = n.clone().crossProduct(ref).normalize();
            Vector v = n.clone().crossProduct(u).normalize();
            int steps = 28;
            Particle.DustOptions opt = dust != null ? new Particle.DustOptions(dust, 1.35f) : null;
            for (int k = 0; k < steps; k++) {
                double a = (Math.PI * 2.0 * k) / steps;
                Vector off = u.clone().multiply(Math.cos(a) * radius).add(v.clone().multiply(Math.sin(a) * radius));
                Location pt = center.clone().add(off);
                cw.spawnParticle(p, pt, 1, 0, 0, 0, 0);
                if (opt != null && k % 2 == 0) cw.spawnParticle(Particle.DUST, pt, 1, 0, 0, 0, 0, opt);
            }
        }

        /** Draws a horizontal shockwave ring around {@code center}. */
        void shockRing(Location center, double radius, Particle p, Color dust) {
            portalRing(center, new Vector(0, 1, 0), radius, p, dust);
        }

        /** Draws a tilted energy slash crescent through {@code center}. */
        void slashArc(Location center, double radius, double tiltRad, Particle p) {
            World cw = center.getWorld();
            if (cw == null) return;
            double cosT = Math.cos(tiltRad), sinT = Math.sin(tiltRad);
            for (int k = -8; k <= 8; k++) {
                double a = k * 0.17;
                double lx = Math.cos(a) * radius;
                double ly = Math.sin(a) * radius * 0.65;
                Location pt = center.clone().add(lx * cosT, ly, lx * sinT);
                cw.spawnParticle(p, pt, 1, 0, 0, 0, 0);
            }
            cw.spawnParticle(Particle.SWEEP_ATTACK, center, 2, 0.3, 0.3, 0.3, 0);
        }

        /** A point on a circle around where the current stage anchor sits. */
        Location ring(double r, double angle, double up) {
            return anchor.clone().add(Math.cos(angle) * r, up, Math.sin(angle) * r);
        }

        Location chest() {
            return victim.getLocation().add(0, 1.1, 0);
        }

        private Vector lookDir() {
            Vector d = victim.getLocation().getDirection().setY(0);
            return d.lengthSquared() < 1e-4 ? new Vector(0, 0, 1) : d.normalize();
        }

        Location behind(double d) {
            return victim.getLocation().subtract(lookDir().multiply(d));
        }

        Location inFront(double d) {
            return victim.getLocation().add(lookDir().multiply(d));
        }

        /** The same spot, turned to look at the victim. */
        Location facing(Location at) {
            Location l = at.clone();
            Vector d = chest().toVector().subtract(l.toVector().add(new Vector(0, 1.5, 0)));
            if (d.lengthSquared() > 1e-4) l.setDirection(d);
            return l;
        }

        void beam(Location from, Location to, Particle p) {
            if (from.getWorld() != to.getWorld()) return;
            Vector d = to.toVector().subtract(from.toVector());
            double len = d.length();
            if (len < 0.05) return;
            d.normalize().multiply(0.4);
            Location at = from.clone();
            for (double t = 0; t < len; t += 0.4) {
                from.getWorld().spawnParticle(p, at, 1, 0, 0, 0, 0);
                at.add(d);
            }
        }

        void sound(Location at, Sound s, float vol, float pitch) {
            at.getWorld().playSound(at, s, vol, pitch);
        }

        void title(String big, String small, TextColor c) {
            if (player == null) return;
            titleHoldUntilMs = System.currentTimeMillis() + 1600L;
            Screen.title(player, Title.title(Component.text(big, c), Component.text(small, NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(2200), Duration.ofMillis(400))));
        }

        void sayOnScreenTo(Player p, Component who, String line) {
            if (p == null || !p.isOnline() || who == null || line == null || line.isBlank()) return;
            if (System.currentTimeMillis() < titleHoldUntilMs) {
                Component bar = who.decoration(net.kyori.adventure.text.format.TextDecoration.BOLD, true)
                        .append(Component.text(": ", NamedTextColor.GRAY).decoration(net.kyori.adventure.text.format.TextDecoration.BOLD, false))
                        .append(Component.text(line, NamedTextColor.WHITE).decoration(net.kyori.adventure.text.format.TextDecoration.BOLD, false));
                Screen.bar(p, bar);
            } else {
                Friend.showFightLine(p, who, line);
            }
        }

        void sayOnScreen(Component who, String line) {
            if (who == null || line == null || line.isBlank()) return;
            for (Player p : musicListeners()) sayOnScreenTo(p, who, line);
        }

        void whisper(Component who, String line) {
            sayOnScreenTo(player, who, line);
        }

        void sayFriend(String line) {
            sayOnScreen(f.nameComponent(), line);
        }

        void kill(String how) {
            unseat();
            if (music != null) {
                music.drop(victim.getLocation(), musicListeners());
                music = null;
            }
            if (rehearsal) {
                goHome();
                end();
                Location back = origin.clone();
                back.setYaw(victim.getLocation().getYaw());
                back.setPitch(victim.getLocation().getPitch());
                victim.setFallDistance(0);
                victim.teleport(back);
                if (player != null) player.sendMessage(Component.text("...and that would have been it. (Rehearsal: you're fine.)", NamedTextColor.GRAY));
                return;
            }
            // they die in the hall, so the death screen has it behind them. Unless they'd drop their things: those go where they were
            if (stage == null || w != origin.getWorld() || !plugin.getConfig().getBoolean("retaliation.keep-inventory", true)) goHome();
            strike(how, 0);
        }

        /**
         * The blow itself. Minecraft ignores all damage to a player who is still arriving from another
         * dimension, and the rift scenes strike right as they bring you back, so it keeps trying for a few seconds.
         */
        private void strike(String how, int tries) {
            // If still in a rift on death, return player to origin right after kill OR ensure cleanup
            boolean restoreAfter = inRift;
            String name = player != null ? player.getName() : victim.getName();
            killer.killing(victim.getUniqueId(), name + how);
            victim.setNoDamageTicks(0);
            double before = victim.getHealth() + victim.getAbsorptionAmount();
            killing = true;
            try {
                double lethal = Math.max(40.0, before + 20.0);
                var srcBuilder = org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.SONIC_BOOM);
                org.bukkit.entity.Entity ds = f.isSpawned() ? f.damageSource() : null;
                if (ds != null) srcBuilder.withCausingEntity(ds).withDirectEntity(ds);
                victim.damage(lethal, srcBuilder.build());
            } finally {
                killing = false;
            }
            boolean ignored = !victim.isDead() && victim.getHealth() + victim.getAbsorptionAmount() == before;
            boolean mortal = player != null && (player.getGameMode() == org.bukkit.GameMode.SURVIVAL
                    || player.getGameMode() == org.bukkit.GameMode.ADVENTURE);
            if (ignored && mortal && tries < 100) {
                after(1L, () -> strike(how, tries + 1));
                return;
            }
            if (!victim.isDead() && !ignored) {
                Friend.showFightLineNearby(f.nameComponent(), victim.getLocation(), 20, "...a totem? fine. you live. this time.");
            }
            if (restoreAfter && !victim.isDead() && victim.isValid()) goHome();
            end();
        }

        void hideHype() {
            if (hype != null && player != null) player.hideBossBar(hype);
            hype = null;
        }

        void end() {
            if (ended) return;
            ended = true;
            unseat();
            if (onEnd != null) onEnd.run();
            onEnd = null;
            hideHype();
            holding = false;
            if (timeoutTask != null) {
                timeoutTask.cancel();
                timeoutTask = null;
            }
            if (music != null) {
                music.stop();
                music = null;
            }
            Scene cur = active.get(victim.getUniqueId());
            if (cur == this) active.remove(victim.getUniqueId());
            for (BukkitTask t2 : tasks) t2.cancel();
            tasks.clear();
            clearOwned();
            if (player != null && player.isOnline()) player.sendHealthUpdate(); // Alex's table shows them fewer hearts than they have
            victim.removePotionEffect(PotionEffectType.SLOWNESS);
            victim.removePotionEffect(PotionEffectType.DARKNESS);
            victim.removePotionEffect(PotionEffectType.BLINDNESS);

            if (victim.isValid() && !victim.isDead()) {
                if (inRift) {
                    inRift = false;
                    World ow = origin.getWorld();
                    if (ow != null) {
                        ow.getChunkAt(origin).load();
                        victim.teleport(origin);
                    }
                }
                Location vl = victim.getLocation();
                boolean airborne = true;
                for (int dy = 1; dy <= 2; dy++) {
                    if (!vl.clone().subtract(0, dy, 0).getBlock().isPassable()) {
                        airborne = false;
                        break;
                    }
                }
                if (airborne) {
                    victim.setFallDistance(0);
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 20 * 6, 0, false, false));
                }
            }
            if (player != null && player.isOnline()) clearReturn(plugin, player.getUniqueId()); // if they quit, they still need it

            if (stage != null) {
                FinisherStage old = stage;
                stage = null;
                if (!plugin.isEnabled()) old.undo();
                else if (inRift && player != null && player.isOnline() && player.isDead()) {
                    UUID id = player.getUniqueId();
                    bury(id);
                    tombs.put(id, old);
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (tombs.get(id) == old) bury(id);
                    }, 20L * 180);
                } else Bukkit.getScheduler().runTaskLater(plugin, old::undo, 2L);
            }
            if (!tempBuilds.isEmpty()) {
                List<TempBuild> toUndo = new ArrayList<>(tempBuilds);
                tempBuilds.clear();
                if (plugin.isEnabled()) {
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        for (TempBuild tb : toUndo) tb.undo();
                    }, 2L);
                } else {
                    for (TempBuild tb : toUndo) tb.undo();
                }
            }
        }
    }
}
