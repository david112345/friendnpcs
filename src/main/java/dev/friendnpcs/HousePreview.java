package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.FaceAttachable;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Candle;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Farmland;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.LightningRod;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.Switch;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.block.data.type.TripwireHook;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Temporary furnished example house high in the sky so players can inspect what a friend wants
 * before building it. Built via {@link TempBuild} and completely restored afterwards.
 */
final class HousePreview implements Listener {

    private static final int SKY_Y = 260;
    private static final int BASE_X = 0;
    private static final int BASE_Z = 0;
    private static final int SLOT_SPACING = 48;
    private static final List<String> ALL_IDS = List.of("luke", "alex", "derek", "cooper", "landon", HoneyKeeper.ID, JackedPig.ID);

    private static final Map<UUID, HousePreview> ACTIVE = new HashMap<>();
    private static int nextSlot;

    private final FriendNPCsPlugin plugin;
    private final UUID pid;
    private final String friendId;
    private final String friendName;
    private final Location returnLoc;
    private final Location center;
    private final TempBuild build;
    private final List<Entity> spawned = new ArrayList<>();
    private final long startedAt;
    private int secondsLeft;
    private BukkitTask timer;
    private boolean ended;

    private HousePreview(boolean listenerOnly) {
        this.plugin = null;
        this.pid = null;
        this.friendId = null;
        this.friendName = null;
        this.returnLoc = null;
        this.center = null;
        this.build = null;
        this.startedAt = 0;
    }

    private HousePreview(FriendNPCsPlugin plugin, Player p, String friendId, String friendName, int slot) {
        this.plugin = plugin;
        this.pid = p.getUniqueId();
        this.friendId = friendId;
        this.friendName = friendName;
        this.returnLoc = p.getLocation().clone();
        this.startedAt = System.currentTimeMillis();
        this.secondsLeft = Math.max(5, plugin.getConfig().getInt("houses.preview-seconds", 30));

        World w = findOverworld();
        int cx = BASE_X;
        int cz = BASE_Z + slot * SLOT_SPACING;
        this.build = new TempBuild(w);
        this.center = new Location(w, cx + 0.5, SKY_Y + 1, cz + 0.5);
        buildExample(this.build, cx, SKY_Y, cz, friendId, "preview:" + pid, spawned);
    }

    private static World findOverworld() {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() == World.Environment.NORMAL) return w;
        }
        return Bukkit.getWorlds().get(0);
    }

    static Listener listener() {
        return new HousePreview(true);
    }

    static boolean active(UUID id) {
        return id != null && ACTIVE.containsKey(id);
    }

    static void start(FriendNPCsPlugin plugin, Player p, Friend f) {
        if (p == null || f == null || !p.isOnline()) return;
        start(plugin, p, f.id, f.name());
    }

    static void start(FriendNPCsPlugin plugin, Player p, String friendId, String friendName) {
        if (p == null || !p.isOnline() || friendId == null) return;
        UUID id = p.getUniqueId();
        if (ACTIVE.containsKey(id)) {
            p.sendMessage(Component.text("You're already previewing an example house.", NamedTextColor.GRAY));
            return;
        }
        if (LifeGame.active(id) || TableSafety.playing(id)) {
            p.sendMessage(Component.text("Finish your game first.", NamedTextColor.GRAY));
            return;
        }
        String norm = normalizeId(friendId);
        if (norm == null) {
            p.sendMessage(Component.text("Unknown friend: " + friendId, NamedTextColor.RED));
            return;
        }
        Location ret = p.getLocation().clone();
        saveReturn(plugin, id, ret);
        HousePreview preview = new HousePreview(plugin, p, norm, friendName, nextSlot++);
        ACTIVE.put(id, preview);

        Location spawn = new Location(preview.center.getWorld(), preview.center.getX(), SKY_Y + 1, preview.center.getZ() - 8.5, 0f, 8f);
        p.closeDialog();
        p.teleport(spawn);
        p.sendMessage(Component.text("Stepping into a dream of " + friendName + "'s hearth (" + preview.secondsLeft + "s). Sneak to wake.", NamedTextColor.GOLD));
        preview.sendBar(p);
        preview.timer = Bukkit.getScheduler().runTaskTimer(plugin, preview::tick, 20L, 20L);
    }

    static String normalizeId(String raw) {
        if (raw == null) return null;
        String s = raw.toLowerCase(Locale.ROOT);
        if (s.equals("honey") || s.equals(HoneyKeeper.ID)) return HoneyKeeper.ID;
        if (s.equals("pig") || s.equals("jacked") || s.equals(JackedPig.ID)) return JackedPig.ID;
        return ALL_IDS.contains(s) ? s : null;
    }

    private void tick() {
        if (ended) return;
        Player p = Bukkit.getPlayer(pid);
        if (p == null || !p.isOnline()) {
            end(false);
            return;
        }
        if (p.getWorld() != center.getWorld() || p.getLocation().distanceSquared(center) > 24 * 24) {
            end(true);
            return;
        }
        secondsLeft--;
        if (secondsLeft <= 0) {
            end(true);
            return;
        }
        sendBar(p);
    }

    private void sendBar(Player p) {
        p.sendActionBar(Component.text(friendName + "'s hearth \u2022 " + secondsLeft + "s (sneak to wake)", NamedTextColor.GOLD));
    }

    private void end(boolean notify) {
        if (ended) return;
        ended = true;
        ACTIVE.remove(pid);
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
        for (Entity e : spawned) {
            if (e != null && e.isValid()) e.remove();
        }
        spawned.clear();
        Player p = Bukkit.getPlayer(pid);
        if (p != null && p.isOnline()) {
            p.teleport(returnLoc);
            clearReturn(plugin, pid);
            if (notify) {
                p.sendMessage(Component.text("You wake from " + friendName + "'s hearth.", NamedTextColor.GRAY));
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, build::undo, 2L);
    }

    static void stopAll() {
        for (HousePreview hp : new ArrayList<>(ACTIVE.values())) hp.end(false);
        ACTIVE.clear();
    }

    /**
     * Builds each of the 6 example houses temporarily, evaluates core + theme score, undoes,
     * and runs close-enough garage and bare-box sanity checks.
     */
    static String verifyAll(FriendNPCsPlugin plugin, World world) {
        if (world == null) world = findOverworld();
        StringBuilder sb = new StringBuilder();
        int passed = 0;
        for (String id : ALL_IDS) {
            TempBuild tb = new TempBuild(world);
            List<Entity> ents = new ArrayList<>();
            try {
                Block door = buildExample(tb, 0, SKY_Y, 0, id, "preview:verify", ents);
                Houses.Scan scan = Houses.scan(door);
                Houses.Evaluation ev = plugin.houses().evaluate(id, scan);
                if (scan.leak == null && ev.passed()) {
                    passed++;
                    sb.append(id).append(": OK (floor=").append(scan.floor).append(", beds=").append(scan.beds)
                            .append(", theme=").append(ev.themeScore()).append("/").append(ev.themeTarget()).append(")\n");
                } else {
                    String miss = scan.leak != null ? "leak: " + scan.leak : String.join("; ", ev.missingLabels());
                    sb.append(id).append(": FAIL (floor=").append(scan.floor).append(", beds=").append(scan.beds)
                            .append(", theme=").append(ev.themeScore()).append("/").append(ev.themeTarget())
                            .append(") missing=").append(miss).append("\n");
                }
            } finally {
                for (Entity e : ents) if (e != null && e.isValid()) e.remove();
                tb.undo();
            }
        }
        // Sanity check 1: a creative concrete garage (no brewing stand, armor stand, 3 beds, or bell) should pass for Derek
        TempBuild cg = new TempBuild(world);
        boolean cgOk = false;
        String cgInfo;
        try {
            Block door = buildCloseEnoughGarage(cg, 0, SKY_Y, 0);
            Houses.Scan scan = Houses.scan(door);
            Houses.Evaluation ev = plugin.houses().evaluate("derek", scan);
            cgOk = scan.leak == null && ev.passed();
            cgInfo = cgOk ? "OK (theme=" + ev.themeScore() + "/" + ev.themeTarget() + ")"
                    : "FAIL (" + (scan.leak != null ? "leak: " + scan.leak : String.join("; ", ev.missingLabels())) + ")";
        } finally {
            cg.undo();
        }
        sb.append("close_enough_garage: ").append(cgInfo).append("\n");

        // Sanity check 2: a bare oak box with just a bed and torch must fail for all 6 residents
        TempBuild bb = new TempBuild(world);
        List<String> falselyPassed = new ArrayList<>();
        try {
            Block door = buildBareBox(bb, 0, SKY_Y, 0);
            Houses.Scan scan = Houses.scan(door);
            for (String id : ALL_IDS) {
                if (scan.leak == null && plugin.houses().evaluate(id, scan).passed()) falselyPassed.add(id);
            }
        } finally {
            bb.undo();
        }
        boolean bbOk = falselyPassed.isEmpty();
        sb.append("bare_box_rejected: ").append(bbOk ? "OK" : "FAIL (passed=" + String.join(",", falselyPassed) + ")").append("\n");

        sb.append("Summary: ").append(passed).append("/").append(ALL_IDS.size()).append(" passed")
                .append(cgOk && bbOk ? " (sanity OK)" : " (sanity FAIL)");
        return sb.toString();
    }

    // ---------------------------------------------------------------- builders

    /**
     * Builds a sky example house on a fenced platform at (cx, y, cz). Returns the bottom front door block.
     */
    private static Block buildExample(TempBuild tb, int cx, int y, int cz, String id, String tag, List<Entity> spawned) {
        if (id.equals("derek")) return buildDerekGarage(tb, cx, y, cz, tag, spawned);
        if (id.equals("cooper")) return buildCooperBarn(tb, cx, y, cz);
        if (id.equals("alex")) return buildAlexCasino(tb, cx, y, cz);
        if (id.equals(JackedPig.ID)) return buildPigGym(tb, cx, y, cz);
        Material wall = switch (id) {
            case "luke" -> Material.DARK_OAK_PLANKS;
            case "alex" -> Material.QUARTZ_BLOCK;
            case "derek" -> Material.BIRCH_PLANKS;
            case "cooper" -> Material.SPRUCE_PLANKS;
            case "landon" -> Material.BIRCH_PLANKS;
            case HoneyKeeper.ID -> Material.OAK_PLANKS;
            default -> Material.OAK_PLANKS;
        };
        Material floor = switch (id) {
            case "luke" -> Material.POLISHED_DEEPSLATE;
            case "alex" -> Material.SMOOTH_QUARTZ;
            case "derek" -> Material.SPRUCE_PLANKS;
            case "cooper" -> Material.OAK_PLANKS;
            case "landon" -> Material.OAK_PLANKS;
            case HoneyKeeper.ID -> Material.DARK_OAK_PLANKS;
            default -> Material.OAK_PLANKS;
        };
        Material roof = switch (id) {
            case "luke" -> Material.DARK_OAK_PLANKS;
            case "alex" -> Material.QUARTZ_BRICKS;
            case "derek" -> Material.DARK_OAK_PLANKS;
            case "cooper" -> Material.SPRUCE_PLANKS;
            case "landon" -> Material.PINK_TERRACOTTA;
            case HoneyKeeper.ID -> Material.HONEYCOMB_BLOCK;
            default -> Material.OAK_PLANKS;
        };
        Material doorMat = switch (id) {
            case "luke" -> Material.DARK_OAK_DOOR;
            case "derek" -> Material.SPRUCE_DOOR;
            default -> Material.OAK_DOOR;
        };
        Material fence = id.equals("luke") ? Material.DARK_OAK_FENCE : Material.OAK_FENCE;

        // Sky platform (17x19 centered around house with generous front porch at -Z)
        int pMinX = -8, pMaxX = 8, pMinZ = -10, pMaxZ = 8;
        for (int dx = pMinX; dx <= pMaxX; dx++) {
            for (int dz = pMinZ; dz <= pMaxZ; dz++) {
                tb.set(cx + dx, y, cz + dz, (dx + dz) % 2 == 0 ? Material.STONE_BRICKS : Material.COBBLESTONE);
                for (int dy = 1; dy <= 9; dy++) tb.set(cx + dx, y + dy, cz + dz, Material.AIR);
                boolean edge = dx == pMinX || dx == pMaxX || dz == pMinZ || dz == pMaxZ;
                if (edge) tb.set(cx + dx, y + 1, cz + dz, fence);
            }
        }

        // House shell: exterior -4..4, interior -3..3 (49 blocks), ceiling at y+5
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                boolean isWall = dx == -4 || dx == 4 || dz == -4 || dz == 4;
                tb.set(cx + dx, y, cz + dz, isWall ? wall : floor);
                for (int dy = 1; dy <= 4; dy++) {
                    tb.set(cx + dx, y + dy, cz + dz, isWall ? wall : Material.AIR);
                }
                tb.set(cx + dx, y + 5, cz + dz, roof);
            }
        }

        // Front door at (cx, y+1..y+2, cz-4), facing SOUTH into the house
        placeDoor(tb, cx, y + 1, cz - 4, doorMat, BlockFace.SOUTH);
        // Porch lanterns
        tb.set(cx - 2, y + 2, cz - 5, Material.LANTERN);
        tb.set(cx + 2, y + 2, cz - 5, Material.LANTERN);
        tb.set(cx - 2, y + 1, cz - 5, fence);
        tb.set(cx + 2, y + 1, cz - 5, fence);

        // Interior furnishings for standard-sized houses
        switch (id) {
            case "luke" -> buildLuke(tb, cx, y, cz);
            case "landon" -> buildLandon(tb, cx, y, cz);
            case HoneyKeeper.ID -> buildHoney(tb, cx, y, cz);
            default -> { }
        }

        return tb.block(cx, y + 1, cz - 4);
    }

    private static void buildPlatform(TempBuild tb, int cx, int y, int cz, int pMinX, int pMaxX, int pMinZ, int pMaxZ,
                                      Material floorA, Material floorB, Material fence) {
        for (int dx = pMinX; dx <= pMaxX; dx++) {
            for (int dz = pMinZ; dz <= pMaxZ; dz++) {
                tb.set(cx + dx, y, cz + dz, (dx + dz) % 2 == 0 ? floorA : floorB);
                for (int dy = 1; dy <= 9; dy++) tb.set(cx + dx, y + dy, cz + dz, Material.AIR);
                boolean edge = dx == pMinX || dx == pMaxX || dz == pMinZ || dz == pMaxZ;
                if (edge) tb.set(cx + dx, y + 1, cz + dz, fence);
            }
        }
    }

    /** Jacked Pig's signature 11x11 Iron Temple gym with squat rack, bench press, mirrors, and protein bar. */
    private static Block buildPigGym(TempBuild tb, int cx, int y, int cz) {
        buildPlatform(tb, cx, y, cz, -8, 8, -10, 8, Material.GRAY_CONCRETE, Material.POLISHED_BLACKSTONE, Material.IRON_BARS);

        // 11x11 exterior (-5..5), 9x9 interior (-4..4), 6-block tall ceiling (y+1..y+6, roof y+7)
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                boolean isWall = dx == -5 || dx == 5 || dz == -5 || dz == 5;
                boolean corner = (dx == -5 || dx == 5) && (dz == -5 || dz == 5);
                if (isWall) {
                    tb.set(cx + dx, y, cz + dz, Material.POLISHED_BLACKSTONE);
                    for (int dy = 1; dy <= 6; dy++) {
                        Material m = corner ? Material.POLISHED_BLACKSTONE
                                : dy == 1 ? Material.GRAY_CONCRETE : Material.LIGHT_GRAY_CONCRETE;
                        tb.set(cx + dx, y + dy, cz + dz, m);
                    }
                } else {
                    boolean mat = Math.abs(dx) <= 1 && dz >= -1 && dz <= 2;
                    tb.set(cx + dx, y, cz + dz, mat ? Material.BLACK_CONCRETE
                            : (dx + dz) % 2 == 0 ? Material.GRAY_CONCRETE : Material.POLISHED_BLACKSTONE);
                    for (int dy = 1; dy <= 6; dy++) tb.set(cx + dx, y + dy, cz + dz, Material.AIR);
                }
                tb.set(cx + dx, y + 7, cz + dz, (dx == -5 || dx == 5 || dz == -5 || dz == 5)
                        ? Material.POLISHED_BLACKSTONE : Material.GRAY_CONCRETE);
            }
        }

        // Front door at (cx, y+1..y+2, cz-5), facing SOUTH inside + signage
        placeDoor(tb, cx, y + 1, cz - 5, Material.IRON_DOOR, BlockFace.SOUTH);
        tb.set(cx - 2, y + 2, cz - 6, Material.LANTERN);
        tb.set(cx + 2, y + 2, cz - 6, Material.LANTERN);
        placeWallSign(tb, cx, y + 3, cz - 6, BlockFace.NORTH, "IRON TEMPLE", "NO SKIPPING", "LEG DAY", "");

        // Red carpet lifting platform in center
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 2; dz++) tb.set(cx + dx, y + 1, cz + dz, Material.RED_CARPET);
        }

        // Squat rack along back wall (cz+3..cz+4)
        for (int dy = 1; dy <= 3; dy++) {
            tb.set(cx - 2, y + dy, cz + 3, Material.IRON_BARS);
            tb.set(cx + 2, y + dy, cz + 3, Material.IRON_BARS);
        }
        for (int dx = -1; dx <= 1; dx++) tb.set(cx + dx, y + 3, cz + 3, Material.IRON_CHAIN);
        tb.set(cx - 2, y + 1, cz + 2, Material.IRON_BLOCK);
        tb.set(cx + 2, y + 1, cz + 2, Material.IRON_BLOCK);
        tb.set(cx - 1, y + 1, cz + 3, Material.ANVIL);
        tb.set(cx + 1, y + 1, cz + 3, Material.ANVIL);

        // Dumbbell rack & free weights on West wall
        for (int dz = -2; dz <= 1; dz++) {
            tb.set(cx - 4, y + 1, cz + dz, Material.SMOOTH_STONE_SLAB);
            tb.set(cx - 4, y + 2, cz + dz, dz % 2 == 0 ? Material.ANVIL : Material.IRON_BLOCK);
        }

        // Bench press near front-west corner
        placeStairs(tb, cx - 2, y + 1, cz - 2, Material.POLISHED_BLACKSTONE_STAIRS, BlockFace.NORTH);
        tb.set(cx - 2, y + 1, cz - 1, Material.BLACK_WOOL);

        // Mirror wall along East wall (glass panes)
        for (int dz = -2; dz <= 2; dz++) {
            for (int dy = 2; dy <= 4; dy++) tb.set(cx + 5, y + dy, cz + dz, Material.LIGHT_BLUE_STAINED_GLASS_PANE);
        }

        // Pull-up bar hanging from ceiling
        tb.set(cx, y + 6, cz, Material.IRON_CHAIN);
        tb.set(cx, y + 5, cz, Material.IRON_CHAIN);
        tb.set(cx - 1, y + 5, cz, Material.IRON_BARS);
        tb.set(cx + 1, y + 5, cz, Material.IRON_BARS);

        // Protein shake bar & lockers on East side
        tb.set(cx + 4, y + 1, cz + 1, Material.BARREL);
        tb.set(cx + 4, y + 2, cz + 1, Material.BREWING_STAND);
        tb.set(cx + 4, y + 1, cz + 2, Material.CAULDRON);
        tb.set(cx + 4, y + 1, cz + 3, Material.BARREL);
        tb.set(cx + 4, y + 2, cz + 3, Material.BARREL);

        // PR Bell + Jukebox + Bed
        tb.set(cx + 2, y + 1, cz - 4, Material.BELL);
        tb.set(cx - 3, y + 1, cz - 4, Material.JUKEBOX);
        placeBed(tb, cx + 3, y + 1, cz - 2, Material.RED_BED, BlockFace.EAST);

        // Bright gym ceiling lighting
        for (int lx : new int[]{-2, 2}) {
            for (int lz : new int[]{-2, 2}) tb.set(cx + lx, y + 7, cz + lz, Material.SEA_LANTERN);
        }
        placeHangingLantern(tb, cx, y + 6, cz - 3);
        placeHangingLantern(tb, cx, y + 6, cz + 3);

        return tb.block(cx, y + 1, cz - 5);
    }

    private static void buildLuke(TempBuild tb, int cx, int y, int cz) {
        // ZERO glass anywhere
        placeBed(tb, cx + 2, y + 1, cz + 2, Material.BLACK_BED, BlockFace.SOUTH);
        // Gaming setup: chair (stairs) touching 2 lit Redstone Lamps powered by Redstone Blocks underneath
        placeStairs(tb, cx - 2, y + 1, cz + 1, Material.DARK_OAK_STAIRS, BlockFace.EAST);
        placeLitLamp(tb, cx - 1, y, cz + 1, y + 1);
        placeLitLamp(tb, cx - 1, y, cz + 2, y + 1);
        // Speakers + mini fridge + light
        tb.set(cx - 1, y + 1, cz, Material.JUKEBOX);
        tb.set(cx + 2, y + 1, cz - 2, Material.BARREL);
        tb.set(cx + 2, y + 2, cz - 2, Material.TORCH);
        placeHangingLantern(tb, cx, y + 4, cz);
    }

    /** Derek's signature 11x11 cool garage with roll-up bay door, mini Mustang, hoist, and tool wall. */
    private static Block buildDerekGarage(TempBuild tb, int cx, int y, int cz, String tag, List<Entity> spawned) {
        buildPlatform(tb, cx, y, cz, -8, 8, -10, 8, Material.GRAY_CONCRETE, Material.POLISHED_BLACKSTONE, Material.IRON_BARS);
        // Yellow driveway stripe leading up to the garage bay
        for (int dz = -9; dz <= -6; dz++) tb.set(cx + 1, y, cz + dz, Material.YELLOW_CONCRETE);

        // 11x11 exterior (-5..5), 9x9 interior (-4..4), wall height 5 (y+1..y+5), solid roof at y+6
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                boolean isWall = dx == -5 || dx == 5 || dz == -5 || dz == 5;
                boolean corner = (dx == -5 || dx == 5) && (dz == -5 || dz == 5);
                if (isWall) {
                    tb.set(cx + dx, y, cz + dz, Material.POLISHED_DEEPSLATE);
                    for (int dy = 1; dy <= 5; dy++) {
                        Material m = corner ? Material.POLISHED_DEEPSLATE
                                : dy == 1 ? Material.GRAY_CONCRETE : Material.LIGHT_GRAY_CONCRETE;
                        tb.set(cx + dx, y + dy, cz + dz, m);
                    }
                } else {
                    boolean stripe = (dz == -2 || dz == 2) && dx >= -1 && dx <= 3;
                    tb.set(cx + dx, y, cz + dz, stripe ? Material.YELLOW_CONCRETE
                            : (dx + dz) % 2 == 0 ? Material.POLISHED_BLACKSTONE : Material.GRAY_CONCRETE);
                    for (int dy = 1; dy <= 5; dy++) tb.set(cx + dx, y + dy, cz + dz, Material.AIR);
                }
                tb.set(cx + dx, y + 6, cz + dz, (dx == -5 || dx == 5 || dz == -5 || dz == 5)
                        ? Material.POLISHED_DEEPSLATE : Material.SMOOTH_STONE);
            }
        }

        // Side person entry door (returned as scanned door)
        placeDoor(tb, cx - 3, y + 1, cz - 5, Material.SPRUCE_DOOR, BlockFace.SOUTH);
        tb.set(cx - 4, y + 2, cz - 6, Material.LANTERN);
        tb.set(cx - 2, y + 2, cz - 6, Material.LANTERN);

        // Mock 5-block wide roll-up garage bay door on the front (sealed with solid panels + glass transom)
        for (int dy = 1; dy <= 4; dy++) {
            Material haz = dy % 2 == 0 ? Material.YELLOW_CONCRETE : Material.BLACK_CONCRETE;
            tb.set(cx - 2, y + dy, cz - 5, haz);
            tb.set(cx + 4, y + dy, cz - 5, haz);
            for (int dx = -1; dx <= 3; dx++) {
                Material panel = dy == 4 ? Material.GLASS
                        : dy == 2 ? Material.IRON_BLOCK : Material.QUARTZ_BLOCK;
                tb.set(cx + dx, y + dy, cz - 5, panel);
                placeTrapDoor(tb, cx + dx, y + dy, cz - 6, Material.IRON_TRAPDOOR, BlockFace.NORTH, true);
            }
        }

        // Mini yellow Mustang parked in the bay (dx = 0..2, dz = -1..2)
        tb.set(cx, y + 1, cz - 1, Material.BLACK_CONCRETE);
        tb.set(cx + 2, y + 1, cz - 1, Material.BLACK_CONCRETE);
        tb.set(cx, y + 1, cz + 2, Material.BLACK_CONCRETE);
        tb.set(cx + 2, y + 1, cz + 2, Material.BLACK_CONCRETE);
        tb.set(cx + 1, y + 1, cz - 1, Material.YELLOW_CONCRETE);
        tb.set(cx + 1, y + 1, cz + 2, Material.YELLOW_CONCRETE);
        for (int dz = 0; dz <= 1; dz++) {
            for (int dx = 0; dx <= 2; dx++) tb.set(cx + dx, y + 1, cz + dz, Material.YELLOW_CONCRETE);
        }
        placeStairs(tb, cx + 1, y + 2, cz - 1, Material.YELLOW_CONCRETE_STAIRS, BlockFace.SOUTH);
        tb.set(cx, y + 2, cz, Material.GLASS);
        tb.set(cx + 1, y + 2, cz, Material.YELLOW_CONCRETE);
        tb.set(cx + 2, y + 2, cz, Material.GLASS);
        placeStairs(tb, cx + 1, y + 2, cz + 1, Material.YELLOW_CONCRETE_STAIRS, BlockFace.NORTH);
        // Hanging iron chain engine hoist over the bay
        tb.set(cx + 1, y + 5, cz - 1, Material.IRON_CHAIN);
        tb.set(cx + 1, y + 4, cz - 1, Material.IRON_CHAIN);
        tb.set(cx + 1, y + 5, cz + 2, Material.IRON_CHAIN);

        // Mechanic tool wall along dx = -4
        tb.set(cx - 4, y + 1, cz - 2, Material.ANVIL);
        tb.set(cx - 4, y + 1, cz - 1, Material.GRINDSTONE);
        tb.set(cx - 4, y + 1, cz, Material.SMITHING_TABLE);
        tb.set(cx - 4, y + 1, cz + 1, Material.BLAST_FURNACE);
        tb.set(cx - 4, y + 1, cz + 2, Material.CRAFTING_TABLE);
        tb.set(cx - 4, y + 1, cz + 3, Material.CHEST);
        tb.set(cx - 4, y + 1, cz + 4, Material.BARREL);

        // Derek's personal touches: 3 beds along back wall, cologne lab, mirror, stereo, bell
        placeBed(tb, cx - 2, y + 1, cz + 4, Material.YELLOW_BED, BlockFace.SOUTH);
        placeBed(tb, cx + 1, y + 1, cz + 4, Material.PINK_BED, BlockFace.SOUTH);
        placeBed(tb, cx + 3, y + 1, cz + 4, Material.RED_BED, BlockFace.SOUTH);
        tb.set(cx + 4, y + 1, cz - 2, Material.BREWING_STAND);
        tb.set(cx + 4, y + 1, cz - 1, Material.JUKEBOX);
        tb.set(cx - 2, y + 1, cz - 4, Material.BELL);

        // Overhead shop lighting
        tb.set(cx - 1, y + 6, cz - 2, Material.SEA_LANTERN);
        tb.set(cx + 3, y + 6, cz - 2, Material.SEA_LANTERN);
        tb.set(cx + 1, y + 6, cz + 2, Material.SEA_LANTERN);
        placeHangingLantern(tb, cx - 3, y + 5, cz + 1);
        tb.set(cx + 4, y + 3, cz + 1, Material.END_ROD);

        // Fit check mirror: ArmorStand inside garage
        Location standLoc = new Location(tb.world(), cx + 3.5, y + 1, cz - 3.5, 180f, 0f);
        ArmorStand stand = tb.world().spawn(standLoc, ArmorStand.class, a -> {
            a.setInvulnerable(true);
            a.setGravity(false);
            a.setPersistent(false);
            a.addScoreboardTag(tag);
        });
        spawned.add(stand);
        return tb.block(cx - 3, y + 1, cz - 5);
    }

    /** Cooper's signature 11x11 red gambrel barn with plumbing reference wall and irrigated wheat deck. */
    private static Block buildCooperBarn(TempBuild tb, int cx, int y, int cz) {
        buildPlatform(tb, cx, y, cz, -8, 8, -10, 8, Material.GRASS_BLOCK, Material.COARSE_DIRT, Material.OAK_FENCE);

        // Red barn shell (-5..5), interior (-4..4), white concrete trim corners, height 4 (y+1..y+4)
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                boolean isWall = dx == -5 || dx == 5 || dz == -5 || dz == 5;
                boolean corner = (dx == -5 || dx == 5) && (dz == -5 || dz == 5);
                if (isWall) {
                    tb.set(cx + dx, y, cz + dz, corner ? Material.WHITE_CONCRETE : Material.RED_TERRACOTTA);
                    for (int dy = 1; dy <= 4; dy++) {
                        tb.set(cx + dx, y + dy, cz + dz, corner ? Material.WHITE_CONCRETE : Material.RED_TERRACOTTA);
                    }
                } else {
                    tb.set(cx + dx, y, cz + dz, Material.OAK_PLANKS);
                    for (int dy = 1; dy <= 4; dy++) tb.set(cx + dx, y + dy, cz + dz, Material.AIR);
                }
            }
        }

        // Front barn door framed in white concrete
        placeDoor(tb, cx, y + 1, cz - 5, Material.OAK_DOOR, BlockFace.SOUTH);
        tb.set(cx - 1, y + 1, cz - 5, Material.WHITE_CONCRETE);
        tb.set(cx - 1, y + 2, cz - 5, Material.WHITE_CONCRETE);
        tb.set(cx - 1, y + 3, cz - 5, Material.WHITE_CONCRETE);
        tb.set(cx, y + 3, cz - 5, Material.WHITE_CONCRETE);
        tb.set(cx + 1, y + 3, cz - 5, Material.WHITE_CONCRETE);
        tb.set(cx + 1, y + 2, cz - 5, Material.WHITE_CONCRETE);
        tb.set(cx + 1, y + 1, cz - 5, Material.WHITE_CONCRETE);
        tb.set(cx - 2, y + 2, cz - 6, Material.LANTERN);
        tb.set(cx + 2, y + 2, cz - 6, Material.LANTERN);

        // Sealed stepped gambrel roof (ridge along Z, y+5..y+7)
        for (int dz = -5; dz <= 5; dz++) {
            boolean end = dz == -5 || dz == 5;
            // Level y+5
            placeStairs(tb, cx - 5, y + 5, cz + dz, Material.SPRUCE_STAIRS, BlockFace.EAST);
            placeStairs(tb, cx + 5, y + 5, cz + dz, Material.SPRUCE_STAIRS, BlockFace.WEST);
            tb.set(cx - 4, y + 5, cz + dz, Material.SPRUCE_PLANKS);
            tb.set(cx + 4, y + 5, cz + dz, Material.SPRUCE_PLANKS);
            for (int dx = -3; dx <= 3; dx++) {
                tb.set(cx + dx, y + 5, cz + dz, end ? Material.RED_TERRACOTTA : Material.AIR);
            }
            // Level y+6
            placeStairs(tb, cx - 4, y + 6, cz + dz, Material.SPRUCE_STAIRS, BlockFace.EAST);
            placeStairs(tb, cx + 4, y + 6, cz + dz, Material.SPRUCE_STAIRS, BlockFace.WEST);
            tb.set(cx - 3, y + 6, cz + dz, Material.SPRUCE_PLANKS);
            tb.set(cx + 3, y + 6, cz + dz, Material.SPRUCE_PLANKS);
            for (int dx = -2; dx <= 2; dx++) {
                tb.set(cx + dx, y + 6, cz + dz, end ? Material.RED_TERRACOTTA : Material.AIR);
            }
            // Level y+7 roof cap
            placeStairs(tb, cx - 3, y + 7, cz + dz, Material.SPRUCE_STAIRS, BlockFace.EAST);
            placeStairs(tb, cx + 3, y + 7, cz + dz, Material.SPRUCE_STAIRS, BlockFace.WEST);
            for (int dx = -2; dx <= 2; dx++) tb.set(cx + dx, y + 7, cz + dz, Material.SPRUCE_PLANKS);
        }
        // Closed hayloft shutter on front gable
        placeTrapDoor(tb, cx, y + 5, cz - 5, Material.SPRUCE_TRAPDOOR, BlockFace.NORTH, false);

        // Plumbing reference wall (dx = -4)
        tb.set(cx - 4, y + 3, cz - 2, Material.WAXED_COPPER_BLOCK);
        tb.set(cx - 4, y + 3, cz + 2, Material.WAXED_COPPER_BLOCK);
        for (int dz = -1; dz <= 1; dz++) placePipe(tb, cx - 4, y + 3, cz + dz, BlockFace.SOUTH);
        placePipe(tb, cx - 4, y + 2, cz - 2, BlockFace.UP);
        placePipe(tb, cx - 4, y + 2, cz + 2, BlockFace.UP);
        // Utility sink (full water cauldron) + tripwire hook faucet + shutoff valve lever
        Levelled sink = (Levelled) Material.WATER_CAULDRON.createBlockData();
        sink.setLevel(sink.getMaximumLevel());
        tb.set(cx - 4, y + 1, cz - 1, sink);
        TripwireHook faucet = (TripwireHook) Material.TRIPWIRE_HOOK.createBlockData();
        faucet.setFacing(BlockFace.EAST);
        tb.set(cx - 4, y + 2, cz - 1, faucet);
        Switch valve = (Switch) Material.LEVER.createBlockData();
        valve.setAttachedFace(FaceAttachable.AttachedFace.WALL);
        valve.setFacing(BlockFace.EAST);
        tb.set(cx - 4, y + 1, cz - 2, valve);
        // Sign on plumbing wall
        placeWallSign(tb, cx - 4, y + 2, cz, BlockFace.EAST,
                "COOPER'S BARN", "& PLUMBING", "DO NOT TOUCH", "MAIN VALVE!");
        // Floor drain (hopper beneath closed iron trapdoor), copper grate, sponge, pipe wrench, sump barrel
        tb.set(cx - 3, y, cz - 1, Material.HOPPER);
        placeTrapDoor(tb, cx - 3, y + 1, cz - 1, Material.IRON_TRAPDOOR, BlockFace.EAST, false);
        tb.set(cx - 3, y, cz + 1, Material.WAXED_COPPER_GRATE);
        tb.set(cx - 4, y + 1, cz, Material.SPONGE);
        tb.set(cx - 4, y + 1, cz + 1, Material.GRINDSTONE);
        tb.set(cx - 4, y + 1, cz + 2, Material.BARREL);

        // Barn interior: hay bales, bed, chores workbench, storage, lanterns
        placeBed(tb, cx + 3, y + 1, cz + 3, Material.WHITE_BED, BlockFace.SOUTH);
        tb.set(cx + 4, y + 1, cz - 2, Material.HAY_BLOCK);
        tb.set(cx + 4, y + 1, cz - 1, Material.HAY_BLOCK);
        tb.set(cx + 4, y + 2, cz - 2, Material.HAY_BLOCK);
        tb.set(cx + 3, y + 1, cz - 2, Material.HAY_BLOCK);
        tb.set(cx + 4, y + 1, cz, Material.CRAFTING_TABLE);
        tb.set(cx + 4, y + 1, cz + 1, Material.COMPOSTER);
        tb.set(cx + 4, y + 1, cz + 2, Material.CHEST);
        tb.set(cx - 2, y + 1, cz + 4, Material.BARREL);
        placeHangingLantern(tb, cx, y + 6, cz);
        placeHangingLantern(tb, cx + 2, y + 4, cz);
        tb.set(cx + 2, y + 1, cz - 4, Material.BELL);

        // Attached fenced irrigated wheat farm deck behind the barn (dz = 8..14, dx = -5..5 -> 30 farmland)
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = 8; dz <= 14; dz++) {
                boolean edge = dx == -5 || dx == 5 || dz == 14;
                tb.set(cx + dx, y, cz + dz, Material.DIRT);
                for (int dy = 1; dy <= 5; dy++) tb.set(cx + dx, y + dy, cz + dz, Material.AIR);
                if (edge) {
                    tb.set(cx + dx, y, cz + dz, Material.OAK_PLANKS);
                    tb.set(cx + dx, y + 1, cz + dz, Material.OAK_FENCE);
                } else if (dx == 0 && dz <= 13) {
                    tb.set(cx + dx, y, cz + dz, Material.WATER);
                } else if (dz >= 9 && dz <= 13 && Math.abs(dx) <= 3) {
                    Farmland farm = (Farmland) Material.FARMLAND.createBlockData();
                    farm.setMoisture(farm.getMaximumMoisture());
                    tb.set(cx + dx, y, cz + dz, farm);
                    Ageable wheat = (Ageable) Material.WHEAT.createBlockData();
                    wheat.setAge(wheat.getMaximumAge());
                    tb.set(cx + dx, y + 1, cz + dz, wheat);
                } else {
                    tb.set(cx + dx, y, cz + dz, Material.GRASS_BLOCK);
                }
            }
        }
        tb.set(cx - 5, y + 2, cz + 14, Material.LANTERN);
        tb.set(cx + 5, y + 2, cz + 14, Material.LANTERN);
        return tb.block(cx, y + 1, cz - 5);
    }

    /** Alex's signature 11x11 mini casino with marquee lights, red carpet runner, slot row, and poker table. */
    private static Block buildAlexCasino(TempBuild tb, int cx, int y, int cz) {
        buildPlatform(tb, cx, y, cz, -8, 8, -10, 8, Material.POLISHED_BLACKSTONE, Material.QUARTZ_BLOCK, Material.IRON_BARS);
        // Red carpet runner leading to the front door
        for (int dz = -9; dz <= -6; dz++) {
            for (int dx = -1; dx <= 1; dx++) tb.set(cx + dx, y + 1, cz + dz, Material.RED_CARPET);
        }

        // 11x11 exterior (-5..5), interior (-4..4), wall height 4 (y+1..y+4), roof at y+5
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                boolean isWall = dx == -5 || dx == 5 || dz == -5 || dz == 5;
                boolean corner = (dx == -5 || dx == 5) && (dz == -5 || dz == 5);
                if (isWall) {
                    tb.set(cx + dx, y, cz + dz, Material.POLISHED_BLACKSTONE);
                    for (int dy = 1; dy <= 4; dy++) {
                        Material m = corner ? Material.GOLD_BLOCK
                                : dy == 1 || dy == 4 ? Material.POLISHED_BLACKSTONE : Material.QUARTZ_BLOCK;
                        tb.set(cx + dx, y + dy, cz + dz, m);
                    }
                } else {
                    boolean border = dx == -4 || dx == 4 || dz == -4 || dz == 4;
                    boolean inlay = (dx == 0 || dz == 0) && Math.abs(dx) <= 2 && Math.abs(dz) <= 2;
                    tb.set(cx + dx, y, cz + dz, inlay ? Material.GOLD_BLOCK
                            : border ? Material.BLACK_CONCRETE : Material.RED_WOOL);
                    for (int dy = 1; dy <= 4; dy++) tb.set(cx + dx, y + dy, cz + dz, Material.AIR);
                }
                tb.set(cx + dx, y + 5, cz + dz, (Math.abs(dx) == 5 || Math.abs(dz) == 5)
                        ? Material.GOLD_BLOCK : Material.POLISHED_BLACKSTONE);
            }
        }

        // Windows on front and both sides to watch the Civic
        for (int dx : new int[]{-3, -2, 2, 3}) {
            tb.set(cx + dx, y + 2, cz - 5, Material.GLASS);
            tb.set(cx + dx, y + 3, cz - 5, Material.GLASS);
        }
        for (int dz = -2; dz <= 2; dz++) {
            tb.set(cx - 5, y + 2, cz + dz, Material.GLASS);
            tb.set(cx - 5, y + 3, cz + dz, Material.GLASS);
            tb.set(cx + 5, y + 2, cz + dz, Material.GLASS);
            tb.set(cx + 5, y + 3, cz + dz, Material.GLASS);
        }

        // Front door + lit marquee overhang
        placeDoor(tb, cx, y + 1, cz - 5, Material.OAK_DOOR, BlockFace.SOUTH);
        for (int dx = -3; dx <= 3; dx++) {
            tb.set(cx + dx, y + 4, cz - 5, Material.REDSTONE_BLOCK);
            Lightable lamp = (Lightable) Material.REDSTONE_LAMP.createBlockData();
            lamp.setLit(true);
            tb.set(cx + dx, y + 4, cz - 6, lamp);
        }

        // Row of 3 slot machines along dx = -4
        int[] slotZs = {-1, 1, 3};
        for (int i = 0; i < slotZs.length; i++) {
            int sz = slotZs[i];
            tb.set(cx - 4, y + 1, cz + sz, i == 1 ? Material.GOLD_BLOCK : Material.EMERALD_BLOCK);
            tb.set(cx - 4, y + 2, cz + sz, Material.GLOWSTONE);
            Switch lever = (Switch) Material.LEVER.createBlockData();
            lever.setAttachedFace(FaceAttachable.AttachedFace.WALL);
            lever.setFacing(BlockFace.EAST);
            tb.set(cx - 3, y + 1, cz + sz, lever);
        }

        // Center poker table (green felt + carpet + dark oak chair stairs)
        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                tb.set(cx + dx, y + 1, cz + dz, Material.GREEN_WOOL);
                tb.set(cx + dx, y + 2, cz + dz, Material.GREEN_CARPET);
            }
        }
        placeStairs(tb, cx, y + 1, cz - 1, Material.DARK_OAK_STAIRS, BlockFace.SOUTH);
        placeStairs(tb, cx + 1, y + 1, cz + 2, Material.DARK_OAK_STAIRS, BlockFace.NORTH);
        placeStairs(tb, cx - 1, y + 1, cz, Material.DARK_OAK_STAIRS, BlockFace.EAST);
        placeStairs(tb, cx + 2, y + 1, cz + 1, Material.DARK_OAK_STAIRS, BlockFace.WEST);

        // VIP bar, Zyn stash, empty tins, music, and back-booth bed
        tb.set(cx + 4, y + 1, cz - 3, Material.BREWING_STAND);
        tb.set(cx + 4, y + 1, cz - 2, Material.CHEST);
        tb.set(cx + 4, y + 1, cz - 1, Material.JUKEBOX);
        tb.set(cx + 4, y + 1, cz, Material.POTTED_OXEYE_DAISY);
        tb.set(cx + 4, y + 1, cz + 1, Material.POTTED_POPPY);
        placeBed(tb, cx + 3, y + 1, cz + 4, Material.LIME_BED, BlockFace.SOUTH);

        // Ceiling lighting
        tb.set(cx, y + 5, cz, Material.SEA_LANTERN);
        tb.set(cx + 1, y + 5, cz + 1, Material.SEA_LANTERN);
        placeHangingLantern(tb, cx - 2, y + 4, cz - 2);
        placeHangingLantern(tb, cx + 2, y + 4, cz - 2);
        return tb.block(cx, y + 1, cz - 5);
    }

    /** Sanity builder: a simple concrete garage with anvil, iron bars, bed, and lanterns (no brewing stand/armor stand/3 beds/bell). */
    private static Block buildCloseEnoughGarage(TempBuild tb, int cx, int y, int cz) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                boolean wall = dx == -4 || dx == 4 || dz == -4 || dz == 4;
                tb.set(cx + dx, y, cz + dz, Material.GRAY_CONCRETE);
                for (int dy = 1; dy <= 4; dy++) tb.set(cx + dx, y + dy, cz + dz, wall ? Material.LIGHT_GRAY_CONCRETE : Material.AIR);
                tb.set(cx + dx, y + 5, cz + dz, Material.GRAY_CONCRETE);
            }
        }
        placeDoor(tb, cx, y + 1, cz - 4, Material.OAK_DOOR, BlockFace.SOUTH);
        placeBed(tb, cx + 2, y + 1, cz + 2, Material.WHITE_BED, BlockFace.SOUTH);
        tb.set(cx - 2, y + 1, cz + 2, Material.ANVIL);
        for (int dz = -1; dz <= 2; dz++) tb.set(cx - 4, y + 2, cz + dz, Material.IRON_BARS);
        placeHangingLantern(tb, cx, y + 4, cz);
        placeHangingLantern(tb, cx + 2, y + 4, cz - 1);
        return tb.block(cx, y + 1, cz - 4);
    }

    /** Sanity builder: plain oak box with just a bed and torch (must fail for all 6 residents). */
    private static Block buildBareBox(TempBuild tb, int cx, int y, int cz) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                boolean wall = dx == -4 || dx == 4 || dz == -4 || dz == 4;
                tb.set(cx + dx, y, cz + dz, Material.OAK_PLANKS);
                for (int dy = 1; dy <= 4; dy++) tb.set(cx + dx, y + dy, cz + dz, wall ? Material.OAK_PLANKS : Material.AIR);
                tb.set(cx + dx, y + 5, cz + dz, Material.OAK_PLANKS);
            }
        }
        placeDoor(tb, cx, y + 1, cz - 4, Material.OAK_DOOR, BlockFace.SOUTH);
        placeBed(tb, cx + 2, y + 1, cz + 2, Material.WHITE_BED, BlockFace.SOUTH);
        tb.set(cx, y + 1, cz, Material.TORCH);
        return tb.block(cx, y + 1, cz - 4);
    }

    private static void placePipe(TempBuild tb, int x, int y, int z, BlockFace facing) {
        LightningRod rod = (LightningRod) Material.WAXED_LIGHTNING_ROD.createBlockData();
        rod.setFacing(facing);
        tb.set(x, y, z, rod);
    }

    private static void placeTrapDoor(TempBuild tb, int x, int y, int z, Material mat, BlockFace facing, boolean open) {
        TrapDoor td = (TrapDoor) mat.createBlockData();
        td.setFacing(facing);
        td.setOpen(open);
        tb.set(x, y, z, td);
    }

    private static void placeWallSign(TempBuild tb, int x, int y, int z, BlockFace facing, String l0, String l1, String l2, String l3) {
        WallSign ws = (WallSign) Material.OAK_WALL_SIGN.createBlockData();
        ws.setFacing(facing);
        tb.set(x, y, z, ws);
        if (tb.block(x, y, z).getState() instanceof Sign s) {
            var side = s.getSide(Side.FRONT);
            side.line(0, Component.text(l0));
            side.line(1, Component.text(l1));
            side.line(2, Component.text(l2));
            side.line(3, Component.text(l3));
            s.setWaxed(true);
            s.update(true, false);
        }
    }

    private static void buildLandon(TempBuild tb, int cx, int y, int cz) {
        // Pink accent band on walls
        for (int d = -3; d <= 3; d++) {
            tb.set(cx - 4, y + 3, cz + d, Material.PINK_TERRACOTTA);
            tb.set(cx + 4, y + 3, cz + d, Material.PINK_TERRACOTTA);
            tb.set(cx + d, y + 3, cz + 4, Material.PINK_TERRACOTTA);
        }
        // Couch: two adjacent bottom stairs facing NORTH
        placeStairs(tb, cx - 1, y + 1, cz + 1, Material.OAK_STAIRS, BlockFace.NORTH);
        placeStairs(tb, cx, y + 1, cz + 1, Material.OAK_STAIRS, BlockFace.NORTH);
        // 2 beds
        placeBed(tb, cx + 2, y + 1, cz + 2, Material.PINK_BED, BlockFace.SOUTH);
        placeBed(tb, cx - 2, y + 1, cz + 2, Material.PINK_BED, BlockFace.SOUTH);
        // Ring light (End Rod + Sea Lantern) + pink wool + potted plant + campfire
        tb.set(cx - 2, y + 1, cz - 1, Material.END_ROD);
        tb.set(cx, y + 5, cz, Material.SEA_LANTERN);
        tb.set(cx - 1, y + 1, cz - 1, Material.PINK_CARPET);
        tb.set(cx + 2, y + 1, cz - 2, Material.POTTED_PINK_TULIP);
        tb.set(cx, y + 1, cz - 1, Material.CAMPFIRE);
        placeHangingLantern(tb, cx + 2, y + 4, cz - 1);
    }

    private static void buildHoney(TempBuild tb, int cx, int y, int cz) {
        // Honeycomb wall accents
        for (int d = -2; d <= 2; d++) {
            tb.set(cx - 4, y + 3, cz + d, Material.HONEYCOMB_BLOCK);
            tb.set(cx + 4, y + 3, cz + d, Material.HONEYCOMB_BLOCK);
        }
        placeBed(tb, cx + 2, y + 1, cz + 2, Material.YELLOW_BED, BlockFace.SOUTH);
        // 3 Beehives (2 inside, 1 outside on side deck)
        tb.set(cx + 2, y + 1, cz - 1, Material.BEEHIVE);
        tb.set(cx + 2, y + 1, cz - 2, Material.BEEHIVE);
        tb.set(cx + 5, y + 1, cz, Material.BEEHIVE);
        // 4 lit yellow candles (needs 3+)
        for (int dx : new int[]{-2, -1}) {
            for (int dz : new int[]{1, 2}) {
                Candle c = (Candle) Material.YELLOW_CANDLE.createBlockData();
                c.setLit(true);
                tb.set(cx + dx, y + 1, cz + dz, c);
            }
        }
        // Campfire (keeps bees calm)
        tb.set(cx + 1, y + 1, cz - 1, Material.CAMPFIRE);
        // 6 flowers/potted flowers (needs 4+)
        tb.set(cx - 2, y + 1, cz - 2, Material.POTTED_DANDELION);
        tb.set(cx - 1, y + 1, cz - 2, Material.POTTED_POPPY);
        tb.set(cx + 1, y + 1, cz - 2, Material.POTTED_CORNFLOWER);
        tb.set(cx + 2, y + 1, cz, Material.POTTED_OXEYE_DAISY);
        tb.set(cx + 5, y, cz + 1, Material.GRASS_BLOCK);
        tb.set(cx + 5, y + 1, cz + 1, Material.DANDELION);
        tb.set(cx + 5, y, cz + 2, Material.GRASS_BLOCK);
        tb.set(cx + 5, y + 1, cz + 2, Material.POPPY);
        // 3 Honey Blocks (needs 2+)
        tb.set(cx - 3, y + 1, cz, Material.HONEY_BLOCK);
        tb.set(cx - 3, y + 1, cz + 1, Material.HONEY_BLOCK);
        tb.set(cx - 3, y + 1, cz + 2, Material.HONEY_BLOCK);
        placeHangingLantern(tb, cx, y + 4, cz);
    }

    private static void placeDoor(TempBuild tb, int x, int y, int z, Material mat, BlockFace facing) {
        Door bottom = (Door) mat.createBlockData();
        bottom.setHalf(Bisected.Half.BOTTOM);
        bottom.setFacing(facing);
        tb.set(x, y, z, bottom);
        Door top = (Door) mat.createBlockData();
        top.setHalf(Bisected.Half.TOP);
        top.setFacing(facing);
        tb.set(x, y + 1, z, top);
    }

    private static void placeBed(TempBuild tb, int headX, int y, int headZ, Material mat, BlockFace facing) {
        Bed head = (Bed) mat.createBlockData();
        head.setPart(Bed.Part.HEAD);
        head.setFacing(facing);
        tb.set(headX, y, headZ, head);
        int footX = headX - facing.getModX();
        int footZ = headZ - facing.getModZ();
        Bed foot = (Bed) mat.createBlockData();
        foot.setPart(Bed.Part.FOOT);
        foot.setFacing(facing);
        tb.set(footX, y, footZ, foot);
    }

    private static void placeStairs(TempBuild tb, int x, int y, int z, Material mat, BlockFace facing) {
        Stairs st = (Stairs) mat.createBlockData();
        st.setHalf(Bisected.Half.BOTTOM);
        st.setFacing(facing);
        tb.set(x, y, z, st);
    }

    private static void placeLitLamp(TempBuild tb, int x, int floorY, int z, int lampY) {
        tb.set(x, floorY, z, Material.REDSTONE_BLOCK);
        Lightable lamp = (Lightable) Material.REDSTONE_LAMP.createBlockData();
        lamp.setLit(true);
        tb.set(x, lampY, z, lamp);
    }

    private static void placeHangingLantern(TempBuild tb, int x, int y, int z) {
        Lantern l = (Lantern) Material.LANTERN.createBlockData();
        l.setHanging(true);
        tb.set(x, y, z, l);
    }

    // ---------------------------------------------------------------- persisted return spot

    private static void saveReturn(FriendNPCsPlugin plugin, UUID id, Location l) {
        String b = "preview.return." + id + ".";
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
        String b = "preview.return." + id + ".";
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
        plugin.data().set("preview.return." + id, null);
        plugin.data().save();
    }

    // ---------------------------------------------------------------- listeners

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (active(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (active(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (active(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (active(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (active(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStand(PlayerArmorStandManipulateEvent e) {
        if (active(e.getPlayer().getUniqueId()) || e.getRightClicked().getScoreboardTags().stream().anyMatch(s -> s.startsWith("preview:"))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && active(p.getUniqueId())) e.setCancelled(true);
        else if (e.getEntity().getScoreboardTags().stream().anyMatch(s -> s.startsWith("preview:"))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (!active(e.getPlayer().getUniqueId())) return;
        if (e.getAction() == Action.PHYSICAL) {
            e.setCancelled(true);
            return;
        }
        Block b = e.getClickedBlock();
        if (b != null && e.getAction() == Action.RIGHT_CLICK_BLOCK && Tag.DOORS.isTagged(b.getType())) {
            return; // allow opening the front door
        }
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK || e.getAction() == Action.LEFT_CLICK_BLOCK) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking()) return;
        HousePreview hp = ACTIVE.get(e.getPlayer().getUniqueId());
        if (hp != null && System.currentTimeMillis() - hp.startedAt >= 1000L) {
            hp.end(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        HousePreview hp = ACTIVE.get(e.getPlayer().getUniqueId());
        if (hp != null) hp.end(false);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        HousePreview hp = ACTIVE.get(e.getEntity().getUniqueId());
        if (hp != null) hp.end(false);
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
                p.sendMessage(Component.text("Returned from your house preview.", NamedTextColor.GRAY));
            }
        }, 10L);
    }
}
