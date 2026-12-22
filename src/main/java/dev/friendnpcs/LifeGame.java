package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bet Your Life in Hell: builds a temporary sealed chamber + drag tunnel in the Nether,
 * plays an original Danganronpa-style ("psycho-pop") intro sequence, then seats you at a
 * 5-seat Hell's Table against Alex and 3 of his girls in vex form playing near-GTO poker.
 * On exit everything is cleanly restored. On loss you keep your items and become a ghost.
 */
final class LifeGame implements Listener {

    private static final TextColor MAGENTA = TextColor.color(0xFF2E93);
    private static final Map<UUID, LifeGame> ACTIVE = new HashMap<>();
    private static int nextSlot;

    private final FriendNPCsPlugin plugin;
    private final UUID pid;
    private final Friend alex;
    private final Location returnLoc;
    private final TempBuild build;
    private final Location arenaCenter;
    private final Location tunnelStart;
    private final List<BukkitTask> tasks = new ArrayList<>();
    private ItemDisplay rig;
    private ExecutionMusic.Track introMusic;
    private ExecutionMusic.Track loopMusic;
    private boolean musicOn;
    private boolean inIntro = true;
    private boolean dismounting;
    private boolean ended;

    private LifeGame(FriendNPCsPlugin plugin, Player p, Friend alex, Location returnLoc, int slot) {
        this.plugin = plugin;
        this.pid = p.getUniqueId();
        this.alex = alex;
        this.returnLoc = returnLoc.clone();
        this.musicOn = plugin.getConfig().getBoolean("poker.life.music", true);

        World hell = findHellWorld();
        boolean isNether = hell.getEnvironment() == World.Environment.NETHER;
        int bx = 12000 + slot * 64;
        int by = isNether ? 80 : 260;
        int bz = 12000;
        this.build = new TempBuild(hell);
        buildHellChamber(this.build, bx, by, bz);
        this.arenaCenter = new Location(hell, bx + 0.5, by + 1, bz + 0.5, 0f, 0f);
        this.tunnelStart = new Location(hell, bx + 0.5, by + 1.5, bz - 28.5, 180f, 0f);
    }

    private static World findHellWorld() {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() == World.Environment.NETHER) return w;
        }
        return Bukkit.getWorlds().get(0);
    }

    static Listener listener() {
        return new LifeGame(null, null, null, null, 0, true);
    }

    private LifeGame(Object unused1, Object unused2, Object unused3, Object unused4, int unused5, boolean listenerOnly) {
        this.plugin = null;
        this.pid = null;
        this.alex = null;
        this.returnLoc = null;
        this.build = null;
        this.arenaCenter = null;
        this.tunnelStart = null;
    }

    static boolean active(UUID id) {
        return id != null && ACTIVE.containsKey(id);
    }

    static boolean start(FriendNPCsPlugin plugin, Player p, Friend alex, boolean force) {
        if (p == null || !p.isOnline()) return false;
        UUID id = p.getUniqueId();
        if (ACTIVE.containsKey(id) || Poker.seated(p) || CashTable.seated(p)) return false;
        if (!force && p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) {
            p.sendMessage(Component.text("<Alex> you can't bet a life you can't lose. survival mode or nothing", NamedTextColor.GREEN));
            return false;
        }
        if (HousePreview.active(id)) {
            p.sendMessage(Component.text("Finish your house preview first.", NamedTextColor.GRAY));
            return false;
        }
        Location ret = p.getLocation().clone();
        saveReturn(plugin, id, ret);
        LifeGame game = new LifeGame(plugin, p, alex, ret, nextSlot++);
        ACTIVE.put(id, game);
        game.playIntro(p);
        return true;
    }

    private void buildHellChamber(TempBuild tb, int cx, int by, int cz) {
        // 1. Seal outer shell so surrounding lava or liquids can never leak inside
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                for (int dy = -1; dy <= 9; dy++) {
                    boolean shell = dx == -8 || dx == 8 || dz == -8 || dz == 8 || dy == -1 || dy == 9;
                    tb.set(cx + dx, by + dy, cz + dz, shell ? Material.POLISHED_BLACKSTONE : Material.AIR);
                }
            }
        }
        // Seal and carve the 26-block drag tunnel along -Z
        for (int dz = -31; dz <= -8; dz++) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dy = 0; dy <= 5; dy++) {
                    boolean wall = dx == -3 || dx == 3 || dy == 0 || dy == 5 || dz == -31;
                    if (wall) {
                        Material m = (dz % 4 == 0 && (dx == -3 || dx == 3 || dy == 5))
                                ? Material.NETHER_BRICKS
                                : Material.POLISHED_BLACKSTONE;
                        tb.set(cx + dx, by + dy, cz + dz, m);
                    } else {
                        tb.set(cx + dx, by + dy, cz + dz, Material.AIR);
                    }
                }
            }
            if (dz % 4 == 0 && dz > -30 && dz < -8) {
                tb.set(cx - 2, by + 4, cz + dz, Material.SOUL_LANTERN);
                tb.set(cx + 2, by + 4, cz + dz, Material.SOUL_LANTERN);
                tb.set(cx - 2, by + 1, cz + dz, Material.MAGMA_BLOCK);
                tb.set(cx + 2, by + 1, cz + dz, Material.MAGMA_BLOCK);
            }
        }
        // 2. Arena floor decor: blackstone rim, crimson inner carpet ring, magma + soul-fire ring behind glass/bars
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -7; dz <= 7; dz++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dz));
                if (dist == 7) {
                    tb.set(cx + dx, by, cz + dz, Material.SOUL_SAND);
                    tb.set(cx + dx, by + 1, cz + dz, Material.SOUL_FIRE);
                } else if (dist == 6) {
                    tb.set(cx + dx, by, cz + dz, (dx + dz) % 2 == 0 ? Material.MAGMA_BLOCK : Material.NETHER_BRICKS);
                    tb.set(cx + dx, by + 1, cz + dz, Material.IRON_BARS);
                } else if (dist == 5) {
                    tb.set(cx + dx, by, cz + dz, Material.CRIMSON_PLANKS);
                } else {
                    tb.set(cx + dx, by, cz + dz, (dx + dz) % 2 == 0 ? Material.POLISHED_BLACKSTONE_BRICKS : Material.BLACKSTONE);
                }
            }
        }
        // Pillars, hanging chains, and soul lanterns
        for (int sx : new int[]{-5, 5}) {
            for (int sz : new int[]{-5, 5}) {
                for (int dy = 1; dy <= 8; dy++) tb.set(cx + sx, by + dy, cz + sz, Material.RED_NETHER_BRICKS);
                tb.set(cx + sx, by + 5, cz + sz, Material.SHROOMLIGHT);
            }
        }
        for (int sx : new int[]{-3, 3}) {
            for (int sz : new int[]{-3, 3}) {
                tb.set(cx + sx, by + 8, cz + sz, Material.IRON_CHAIN);
                tb.set(cx + sx, by + 7, cz + sz, Material.IRON_CHAIN);
                tb.set(cx + sx, by + 6, cz + sz, Material.SOUL_LANTERN);
            }
        }
        tb.set(cx, by + 8, cz, Material.IRON_CHAIN);
        tb.set(cx, by + 7, cz, Material.SOUL_LANTERN);
    }

    private void later(long ticks, Runnable r) {
        tasks.add(Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!ended) r.run();
        }, ticks));
    }

    private void playIntro(Player p) {
        // Beat 1: Alex slams the button (original psycho-pop announcement)
        p.sendMessage(Component.text("<", NamedTextColor.GRAY)
                .append(Component.text("Alex", NamedTextColor.GREEN))
                .append(Component.text("> ", NamedTextColor.GRAY))
                .append(Component.text("you actually bet your life? ...IT'S COLLECTION TIME.", NamedTextColor.WHITE)));
        p.playSound(p.getLocation(), Sound.BLOCK_STONE_BUTTON_CLICK_ON, 1.4f, 0.7f);
        p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_LAND, 1.1f, 0.55f);
        p.playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.7f, 1.3f);
        p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, 1.2, 0), 40, 0.7, 0.7, 0.7, 0,
                new Particle.DustOptions(Color.fromRGB(0xFF2E93), 1.6f));
        p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS, 30, 0, false, false, false));

        // Beat 2: Retro "GAME OVER" card + 8-bit psycho-pop execution track
        later(4L, () -> {
            if (!p.isOnline()) return;
            p.showTitle(Title.title(
                    Component.text("G A M E   O V E R", MAGENTA).decorate(TextDecoration.BOLD),
                    Component.text(p.getName() + " bet their life. Time to collect.", NamedTextColor.WHITE),
                    Title.Times.times(Duration.ofMillis(50), Duration.ofMillis(1400), Duration.ofMillis(200))));
            introMusic = ExecutionMusic.start(plugin, p::getLocation, () -> p.isOnline() ? List.of(p) : List.of(),
                    ExecutionMusic.Theme.HELL_INTRO, 0.9f);
        });

        // Beat 3: Collar/chain snaps on and drags player backwards at speed down the hell tunnel
        later(26L, () -> {
            if (!p.isOnline()) return;
            p.teleport(tunnelStart);
            rig = tunnelStart.getWorld().spawn(tunnelStart, ItemDisplay.class, d -> {
                NpcBody.markOwned(d, "life:" + pid);
                d.setTeleportDuration(2);
                d.setRotation(180f, 0f);
            });
            rig.addPassenger(p);
            p.playSound(tunnelStart, Sound.BLOCK_CHAIN_BREAK, 1.5f, 0.75f);
            p.playSound(tunnelStart, Sound.ENTITY_IRON_GOLEM_HURT, 1.0f, 0.55f);
            tunnelStart.getWorld().spawnParticle(Particle.DUST, tunnelStart.clone().add(0, 1.0, 0), 25, 0.5, 0.5, 0.5, 0,
                    new Particle.DustOptions(Color.fromRGB(0xFF2E93), 1.3f));
        });

        // Accelerate backwards from z = -28.5 to z = -2.5 over 78 ticks
        int steps = 39;
        for (int i = 0; i <= steps; i++) {
            int idx = i;
            later(28L + i * 2L, () -> {
                if (!p.isOnline() || rig == null || !rig.isValid()) return;
                double frac = idx / (double) steps;
                double eased = frac * frac * (3.0 - 2.0 * frac);
                double z = (arenaCenter.getZ() - 29.0) + eased * 26.5;
                Location next = new Location(arenaCenter.getWorld(), arenaCenter.getX(), arenaCenter.getY() + 0.4, z, 180f, 0f);
                rig.teleport(next);
                if (idx % 2 == 0) {
                    World w = next.getWorld();
                    w.spawnParticle(Particle.SOUL_FIRE_FLAME, next.clone().add(0, 1.0, -1.0), 8, 1.2, 0.8, 0.6, 0.05);
                    w.spawnParticle(Particle.DUST, next.clone().add(0, 1.2, 0.5), 6, 0.9, 0.6, 0.3, 0,
                            new Particle.DustOptions(Color.fromRGB(0xFF2E93), 1.2f));
                }
            });
        }

        // Beat 4: Slam into the arena, bold magenta title card
        later(108L, () -> {
            if (!p.isOnline()) return;
            dismountRig(p);
            if (introMusic != null) {
                introMusic.stop();
                introMusic = null;
            }
            Location seatSpot = arenaCenter.clone().add(0, 0, -2.0);
            seatSpot.setYaw(0f);
            seatSpot.setPitch(0f);
            p.teleport(seatSpot);
            p.playSound(seatSpot, Sound.ENTITY_WITHER_SPAWN, 0.7f, 1.35f);
            p.playSound(seatSpot, Sound.BLOCK_BELL_RESONATE, 1.0f, 0.6f);
            p.showTitle(Title.title(
                    Component.text("H E L L ' S   T A B L E", MAGENTA).decorate(TextDecoration.BOLD),
                    Component.text("Alex & the Vexes  \u2022  No Mercy, No Cheating", NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1600), Duration.ofMillis(400))));
        });

        // Beat 5: Launch the 5-seat GTO poker table + upbeat psycho-pop background loop
        later(130L, () -> {
            if (!p.isOnline()) {
                finish(false);
                return;
            }
            inIntro = false;
            if (musicOn) startLoopMusic(p);
            Location tableSpot = arenaCenter.clone().add(0, 0, -2.0);
            tableSpot.setYaw(0f);
            tableSpot.setPitch(0f);
            CashTable.startLife(plugin, alex, p, tableSpot, this::finish, () -> toggleMusic(p), () -> musicOn);
        });
    }

    private void startLoopMusic(Player p) {
        if (loopMusic != null) loopMusic.stop();
        loopMusic = ExecutionMusic.start(plugin, p::getLocation, () -> p.isOnline() ? List.of(p) : List.of(),
                ExecutionMusic.Theme.HELL_LOOP, 0.30f);
    }

    private void toggleMusic(Player p) {
        musicOn = !musicOn;
        if (musicOn) startLoopMusic(p);
        else if (loopMusic != null) {
            loopMusic.stop();
            loopMusic = null;
        }
        p.sendActionBar(Component.text("Hell's Table music: " + (musicOn ? "ON" : "OFF"), MAGENTA));
    }

    private void dismountRig(Player p) {
        if (rig == null) return;
        dismounting = true;
        try {
            if (p != null) rig.removePassenger(p);
        } finally {
            dismounting = false;
        }
        rig.remove();
        rig = null;
    }

    private void finish(boolean won) {
        if (ended) return;
        ended = true;
        ACTIVE.remove(pid);
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        if (introMusic != null) {
            introMusic.stop();
            introMusic = null;
        }
        if (loopMusic != null) {
            loopMusic.stop();
            loopMusic = null;
        }
        Player p = Bukkit.getPlayer(pid);
        dismountRig(p);
        if (p != null && p.isOnline()) {
            p.closeDialog();
            p.teleport(returnLoc);
            clearReturn(plugin, pid);
        }
        // Undo temp arena after player has moved away so blocks never pop under their feet
        Bukkit.getScheduler().runTaskLater(plugin, build::undo, 5L);

        if (won) {
            if (p != null && p.isOnline()) {
                p.sendMessage(Component.text("Alex falls in the embers. Returning for your prize...", NamedTextColor.GOLD));
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 0.8f);
                int reward = plugin.getConfig().getInt("poker.life.reward-emeralds", 40);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!p.isOnline()) return;
                    if (alex != null && alex.isSpawned()) {
                        alex.slain(p, "no. NO. I lost in my own arena. tell the 9 to split the Zyn evenly.",
                                List.of(new ItemStack(Material.EMERALD, Math.max(1, reward))));
                    } else {
                        Friend.give(p, new ItemStack(Material.EMERALD, Math.max(1, reward)));
                        p.sendMessage(Component.text("You claimed Alex's stash (" + reward + " emeralds).", NamedTextColor.GOLD));
                    }
                }, 25L);
            }
        } else {
            if (p == null || !p.isOnline()) {
                // Player quit mid-game: curse them immediately; onJoin will return them to overworld
                if (plugin.ghost() != null) plugin.ghost().curse(pid, plugin.ghost().defaultDurationMs());
            } else {
                p.sendMessage(Component.text("Your stake is claimed. You keep your pack, yet walk pale.", NamedTextColor.AQUA));
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!p.isOnline()) return;
                    if (plugin.retaliation() != null) plugin.retaliation().betLifeLoss(p);
                    else if (plugin.ghost() != null) plugin.ghost().curse(p);
                    if (plugin.retaliation() != null && alex != null && alex.isSpawned()) {
                        plugin.retaliation().execute(alex, p);
                    } else if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) {
                        double lethal = Math.max(40.0, p.getHealth() + p.getAbsorptionAmount() + 20.0);
                        p.damage(lethal, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.SONIC_BOOM).build());
                    }
                }, 20L);
            }
        }
    }

    private void abortSilently() {
        if (ended) return;
        ended = true;
        ACTIVE.remove(pid);
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        if (introMusic != null) { introMusic.stop(); introMusic = null; }
        if (loopMusic != null) { loopMusic.stop(); loopMusic = null; }
        Player p = Bukkit.getPlayer(pid);
        dismountRig(p);
        if (p != null && p.isOnline()) {
            p.closeDialog();
            p.teleport(returnLoc);
            clearReturn(plugin, pid);
            p.sendMessage(Component.text("The pit seals early; you return unscathed.", NamedTextColor.GRAY));
        }
        build.undo();
    }

    static void stopAll() {
        for (LifeGame g : new ArrayList<>(ACTIVE.values())) g.abortSilently();
        ACTIVE.clear();
    }

    // ---------------------------------------------------------------- persisted return spot

    private static void saveReturn(FriendNPCsPlugin plugin, UUID id, Location l) {
        String b = "life.return." + id + ".";
        DataStore d = plugin.data();
        d.set(b + "world", l.getWorld().getName());
        d.set(b + "x", String.valueOf(l.getX()));
        d.set(b + "y", String.valueOf(l.getY()));
        d.set(b + "z", String.valueOf(l.getZ()));
        d.set(b + "yaw", String.valueOf(l.getYaw()));
        d.set(b + "pitch", String.valueOf(l.getPitch()));
        d.save();
    }

    private static Location loadReturn(FriendNPCsPlugin plugin, UUID id) {
        String b = "life.return." + id + ".";
        DataStore d = plugin.data();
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
        plugin.data().set("life.return." + id, null);
        plugin.data().save();
    }

    // ---------------------------------------------------------------- listener guards

    @EventHandler(ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        LifeGame g = ACTIVE.get(p.getUniqueId());
        if (g != null && g.inIntro && !g.dismounting && e.getDismounted().equals(g.rig)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p) {
            LifeGame g = ACTIVE.get(p.getUniqueId());
            if (g != null && g.inIntro) e.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        LifeGame g = ACTIVE.get(e.getPlayer().getUniqueId());
        if (g != null && g.inIntro) g.finish(false);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        FriendNPCsPlugin pl = FriendNPCsPlugin.get();
        if (pl == null || !pl.running()) return;
        UUID id = e.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline() || active(id)) return;
            Location back = loadReturn(pl, id);
            if (back != null) {
                p.teleport(back);
                clearReturn(pl, id);
                p.sendMessage(Component.text("The embers release you back to the world above.", NamedTextColor.GRAY));
            }
        }, 10L);
    }
}
