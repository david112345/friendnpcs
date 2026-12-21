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
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.FaceAttachable;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Candle;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Farmland;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.Switch;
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
    private static final List<String> ALL_IDS = List.of("luke", "alex", "derek", "cooper", "landon", HoneyKeeper.ID);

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

        Location spawn = new Location(preview.center.getWorld(), preview.center.getX(), SKY_Y + 1, preview.center.getZ() - 7.0, 0f, 8f);
        p.closeDialog();
        p.teleport(spawn);
        p.sendMessage(Component.text("Viewing an example house for " + friendName + " (" + preview.secondsLeft + "s). Sneak to return early.", NamedTextColor.GOLD));
        preview.sendBar(p);
        preview.timer = Bukkit.getScheduler().runTaskTimer(plugin, preview::tick, 20L, 20L);
    }

    static String normalizeId(String raw) {
        if (raw == null) return null;
        String s = raw.toLowerCase(Locale.ROOT);
        if (s.equals("honey") || s.equals(HoneyKeeper.ID)) return HoneyKeeper.ID;
        return ALL_IDS.contains(s) ? s : null;
    }

    private void tick() {
        if (ended) return;
        Player p = Bukkit.getPlayer(pid);
        if (p == null || !p.isOnline()) {
            end(false);
            return;
        }
        if (p.getWorld() != center.getWorld() || p.getLocation().distanceSquared(center) > 18 * 18) {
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
        p.sendActionBar(Component.text("Example: " + friendName + "'s house — " + secondsLeft + "s left (sneak to leave)", NamedTextColor.GOLD));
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
                p.sendMessage(Component.text("Returned from " + friendName + "'s example house.", NamedTextColor.GRAY));
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, build::undo, 2L);
    }

    static void stopAll() {
        for (HousePreview hp : new ArrayList<>(ACTIVE.values())) hp.end(false);
        ACTIVE.clear();
    }

    /** Builds each of the 6 example houses temporarily, runs Houses.scan + needs, undoes, and reports. */
    static String verifyAll(FriendNPCsPlugin plugin, World world) {
        if (world == null) world = findOverworld();
        StringBuilder sb = new StringBuilder();
        int passed = 0;
        for (String id : ALL_IDS) {
            TempBuild tb = new TempBuild(world);
            List<Entity> ents = new ArrayList<>();
            int cx = 0, cz = 0;
            try {
                Block door = buildExample(tb, cx, SKY_Y, cz, id, "preview:verify", ents);
                Houses.Scan scan = Houses.scan(door);
                List<String> missing = new ArrayList<>();
                if (scan.leak != null) missing.add("leak: " + scan.leak);
                for (Houses.Need n : plugin.houses().needs(id)) {
                    if (scan.leak != null || !n.ok().test(scan)) missing.add(n.label());
                }
                if (missing.isEmpty()) {
                    passed++;
                    sb.append(id).append(": OK (floor=").append(scan.floor).append(", beds=").append(scan.beds).append(")\n");
                } else {
                    sb.append(id).append(": FAIL (floor=").append(scan.floor).append(", beds=").append(scan.beds)
                            .append(") missing=").append(String.join("; ", missing)).append("\n");
                }
            } finally {
                for (Entity e : ents) if (e != null && e.isValid()) e.remove();
                tb.undo();
            }
        }
        sb.append("Summary: ").append(passed).append("/").append(ALL_IDS.size()).append(" passed");
        return sb.toString();
    }

    // ---------------------------------------------------------------- builders

    /**
     * Builds a 9x9 exterior (7x7 interior = 49 floor spaces, height 4) furnished example house
     * on a fenced sky platform at (cx, y, cz), facing North toward the porch. Returns the bottom door block.
     */
    private static Block buildExample(TempBuild tb, int cx, int y, int cz, String id, String tag, List<Entity> spawned) {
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

        // Sky platform (15x17 centered around house with generous front porch at -Z)
        int pMinX = -7, pMaxX = 7, pMinZ = -9, pMaxZ = 7;
        for (int dx = pMinX; dx <= pMaxX; dx++) {
            for (int dz = pMinZ; dz <= pMaxZ; dz++) {
                tb.set(cx + dx, y, cz + dz, (dx + dz) % 2 == 0 ? Material.STONE_BRICKS : Material.COBBLESTONE);
                for (int dy = 1; dy <= 7; dy++) tb.set(cx + dx, y + dy, cz + dz, Material.AIR);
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

        // Interior furnishings per friend
        switch (id) {
            case "luke" -> buildLuke(tb, cx, y, cz);
            case "alex" -> buildAlex(tb, cx, y, cz);
            case "derek" -> buildDerek(tb, cx, y, cz, tag, spawned);
            case "cooper" -> buildCooper(tb, cx, y, cz, fence);
            case "landon" -> buildLandon(tb, cx, y, cz);
            case HoneyKeeper.ID -> buildHoney(tb, cx, y, cz);
            default -> { }
        }

        return tb.block(cx, y + 1, cz - 4);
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

    private static void buildAlex(TempBuild tb, int cx, int y, int cz) {
        placeBed(tb, cx + 2, y + 1, cz + 2, Material.LIME_BED, BlockFace.SOUTH);
        // Slot machine: Emerald Block + attached wall lever
        tb.set(cx - 2, y + 1, cz + 2, Material.EMERALD_BLOCK);
        Switch lever = (Switch) Material.LEVER.createBlockData();
        lever.setAttachedFace(FaceAttachable.AttachedFace.WALL);
        lever.setFacing(BlockFace.NORTH);
        tb.set(cx - 2, y + 1, cz + 1, lever);
        tb.set(cx - 1, y + 1, cz + 2, Material.JUKEBOX);
        tb.set(cx + 2, y + 1, cz - 1, Material.CHEST);
        tb.set(cx + 1, y + 1, cz - 2, Material.POTTED_OXEYE_DAISY);
        tb.set(cx + 2, y + 1, cz - 2, Material.POTTED_POPPY);
        // 6 solid glass blocks in walls (needs 4+)
        for (int dz = -1; dz <= 1; dz++) {
            tb.set(cx - 4, y + 2, cz + dz, Material.GLASS);
            tb.set(cx + 4, y + 2, cz + dz, Material.GLASS);
        }
        placeHangingLantern(tb, cx, y + 4, cz);
        placeHangingLantern(tb, cx - 2, y + 4, cz - 2);
    }

    private static void buildDerek(TempBuild tb, int cx, int y, int cz, String tag, List<Entity> spawned) {
        // 3 beds
        placeBed(tb, cx - 2, y + 1, cz + 2, Material.YELLOW_BED, BlockFace.SOUTH);
        placeBed(tb, cx, y + 1, cz + 2, Material.PINK_BED, BlockFace.SOUTH);
        placeBed(tb, cx + 2, y + 1, cz + 2, Material.RED_BED, BlockFace.SOUTH);
        // Cologne lab + wardrobe + doorbell
        tb.set(cx - 2, y + 1, cz - 1, Material.BREWING_STAND);
        tb.set(cx + 2, y + 1, cz - 1, Material.CHEST);
        tb.set(cx + 2, y + 1, cz - 2, Material.BARREL);
        tb.set(cx + 1, y + 1, cz - 3, Material.BELL);
        placeHangingLantern(tb, cx, y + 4, cz);
        // Fit check mirror: ArmorStand inside house
        Location standLoc = new Location(tb.world(), cx - 1.5, y + 1, cz - 1.5, 180f, 0f);
        ArmorStand stand = tb.world().spawn(standLoc, ArmorStand.class, a -> {
            a.setInvulnerable(true);
            a.setGravity(false);
            a.setPersistent(false);
            a.addScoreboardTag(tag);
        });
        spawned.add(stand);
    }

    private static void buildCooper(TempBuild tb, int cx, int y, int cz, Material fence) {
        placeBed(tb, cx + 2, y + 1, cz + 2, Material.WHITE_BED, BlockFace.SOUTH);
        tb.set(cx - 2, y + 1, cz + 2, Material.CRAFTING_TABLE);
        tb.set(cx - 1, y + 1, cz + 2, Material.COMPOSTER);
        tb.set(cx, y + 1, cz + 2, Material.CAULDRON);
        tb.set(cx + 2, y + 1, cz - 1, Material.HAY_BLOCK);
        tb.set(cx + 2, y + 1, cz - 2, Material.HAY_BLOCK);
        tb.set(cx + 2, y + 2, cz - 2, Material.HAY_BLOCK);
        placeHangingLantern(tb, cx, y + 4, cz);

        // Attached fenced farm deck behind the house (dz = 8..13, dx = -4..4) -> 24+ Farmland within 10 blocks
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = 7; dz <= 13; dz++) {
                boolean edge = dx == -5 || dx == 5 || dz == 13;
                tb.set(cx + dx, y, cz + dz, Material.DIRT);
                for (int dy = 1; dy <= 5; dy++) tb.set(cx + dx, y + dy, cz + dz, Material.AIR);
                if (edge) {
                    tb.set(cx + dx, y, cz + dz, Material.OAK_PLANKS);
                    tb.set(cx + dx, y + 1, cz + dz, fence);
                } else if (dx == 0 && dz >= 8 && dz <= 12) {
                    tb.set(cx + dx, y, cz + dz, Material.WATER);
                } else if (dz >= 8 && dz <= 12 && Math.abs(dx) <= 3) {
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
        tb.set(cx - 5, y + 2, cz + 13, Material.LANTERN);
        tb.set(cx + 5, y + 2, cz + 13, Material.LANTERN);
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
