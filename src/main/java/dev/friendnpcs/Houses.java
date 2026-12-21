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
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Build a friend a house and they'll move in.
 *
 * Craft a Lease (paper + any bed + emerald block), right-click the front door of a house you built
 * and pick who it's for. The house has to be enclosed with a roof, big enough, lit, and have the
 * things that friend needs (Luke wants his setup and no windows, Cooper wants farmland outside,
 * and so on). If anything's missing you get the checklist. If it's all there they move in, you
 * get a big friendship boost, and you keep getting friendship while they live there happily.
 */
public final class Houses implements Listener {

    private static final int MAX_VOLUME = 3000, MAX_REACH = 24, MAX_UP = 14;
    private static final Set<Material> LIGHTS = EnumSet.of(Material.TORCH, Material.WALL_TORCH, Material.LANTERN,
            Material.SOUL_LANTERN, Material.SOUL_TORCH, Material.SOUL_WALL_TORCH, Material.GLOWSTONE,
            Material.SEA_LANTERN, Material.SHROOMLIGHT, Material.REDSTONE_LAMP, Material.END_ROD,
            Material.OCHRE_FROGLIGHT, Material.PEARLESCENT_FROGLIGHT, Material.VERDANT_FROGLIGHT, Material.CANDLE,
            Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.JACK_O_LANTERN);

    private final FriendNPCsPlugin plugin;

    public Houses(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    // ================================================================ what a house looked like

    /** Everything found by flooding a house from its door. */
    static final class Scan {
        final Set<Block> inside = new HashSet<>();
        final Set<Block> all = new HashSet<>();      // inside + walls/floor/roof/furniture touching it
        final Map<Material, Integer> count = new HashMap<>();
        int floor, beds;
        BoundingBox box;
        String leak;

        int n(Predicate<Material> p) {
            int t = 0;
            for (var e : count.entrySet()) if (p.test(e.getKey())) t += e.getValue();
            return t;
        }

        int n(Material m) {
            return count.getOrDefault(m, 0);
        }

        boolean any(Predicate<Block> p) {
            for (Block b : all) if (p.test(b)) return true;
            return false;
        }
    }

    record Need(String label, Predicate<Scan> ok) {
    }

    private static boolean nextTo(Block b, Material m) {
        for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST,
                BlockFace.UP, BlockFace.DOWN}) {
            if (b.getRelative(f).getType() == m) return true;
        }
        return false;
    }

    private static Block couchPartner(Block b) {
        if (!(b.getBlockData() instanceof Stairs s) || s.getHalf() != Bisected.Half.BOTTOM) return null;
        for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Block o = b.getRelative(f);
            if (o.getBlockData() instanceof Stairs t && t.getFacing() == s.getFacing() && f != s.getFacing()
                    && f != s.getFacing().getOppositeFace()) return o;
        }
        return null;
    }

    private int farmlandNear(Scan s) {
        World w = s.inside.iterator().next().getWorld();
        int r = 10, n = 0;
        for (int x = (int) s.box.getMinX() - r; x <= s.box.getMaxX() + r; x++)
            for (int z = (int) s.box.getMinZ() - r; z <= s.box.getMaxZ() + r; z++)
                for (int y = (int) s.box.getMinY() - 3; y <= s.box.getMinY() + 2; y++)
                    if (w.getBlockAt(x, y, z).getType() == Material.FARMLAND) n++;
        return n;
    }

    private static int armorStands(Scan s) {
        World w = s.inside.iterator().next().getWorld();
        return w.getNearbyEntities(s.box.clone().expand(0.5), e -> e instanceof ArmorStand).size();
    }

    private List<Friend> residents() {
        List<Friend> l = new ArrayList<>(plugin.friends().all());
        if (plugin.honey() != null && plugin.honey().enabled()) l.add(plugin.honey().identity());
        return l;
    }

    private static int hivesNear(Scan s) {
        Set<Long> seen = new HashSet<>();
        int count = 0;
        for (Block b : s.all) {
            if (b.getType() == Material.BEEHIVE || b.getType() == Material.BEE_NEST) {
                long k = blockKey(b.getX(), b.getY(), b.getZ());
                if (seen.add(k)) count++;
            }
        }
        World w = s.inside.iterator().next().getWorld();
        int r = 8;
        for (int x = (int) s.box.getMinX() - r; x <= s.box.getMaxX() + r; x++)
            for (int z = (int) s.box.getMinZ() - r; z <= s.box.getMaxZ() + r; z++)
                for (int y = (int) s.box.getMinY() - 3; y <= s.box.getMaxY() + 3; y++) {
                    Material m = w.getBlockAt(x, y, z).getType();
                    if ((m == Material.BEEHIVE || m == Material.BEE_NEST) && seen.add(blockKey(x, y, z))) count++;
                }
        return count;
    }

    private static int flowersNear(Scan s) {
        Set<Long> seen = new HashSet<>();
        int count = 0;
        for (Block b : s.all) {
            Material m = b.getType();
            if (Tag.FLOWERS.isTagged(m) || m.name().startsWith("POTTED_")) {
                if (seen.add(blockKey(b.getX(), b.getY(), b.getZ()))) count++;
            }
        }
        World w = s.inside.iterator().next().getWorld();
        int r = 8;
        for (int x = (int) s.box.getMinX() - r; x <= s.box.getMaxX() + r; x++)
            for (int z = (int) s.box.getMinZ() - r; z <= s.box.getMaxZ() + r; z++)
                for (int y = (int) s.box.getMinY() - 2; y <= s.box.getMinY() + 3; y++) {
                    Material m = w.getBlockAt(x, y, z).getType();
                    if ((Tag.FLOWERS.isTagged(m) || m.name().startsWith("POTTED_")) && seen.add(blockKey(x, y, z))) count++;
                }
        return count;
    }

    private static long blockKey(int x, int y, int z) {
        return (((long) x & 0x3FFFFFF) << 38) | (((long) z & 0x3FFFFFF) << 12) | ((long) y & 0xFFF);
    }

    /** What each friend needs before they'll move in. */
    List<Need> needs(String friend) {
        int minFloor = plugin.getConfig().getInt("houses.min-floor", 24);
        List<Need> l = new ArrayList<>();
        l.add(new Need("Walls, a roof and a door (closed off from outside)", s -> s.leak == null));
        l.add(new Need("At least " + minFloor + " blocks of floor", s -> s.floor >= minFloor));
        switch (friend) {
            case "luke" -> {
                l.add(new Need("A bed", s -> s.beds >= 1));
                l.add(new Need("His setup: stairs (chair) with a Redstone Lamp next to it",
                        s -> s.any(b -> Tag.STAIRS.isTagged(b.getType()) && nextTo(b, Material.REDSTONE_LAMP))));
                l.add(new Need("Dual monitors: 2+ Redstone Lamps", s -> s.n(Material.REDSTONE_LAMP) >= 2));
                l.add(new Need("Speakers: a Jukebox or Note Block", s -> s.n(Material.JUKEBOX) + s.n(Material.NOTE_BLOCK) >= 1));
                l.add(new Need("Mini fridge: a Barrel", s -> s.n(Material.BARREL) >= 1));
                l.add(new Need("NO windows. Not one bit of glass. Sunlight hurts", s -> s.n(m -> m.name().contains("GLASS")) == 0));
            }
            case "alex" -> {
                l.add(new Need("A bed", s -> s.beds >= 1));
                l.add(new Need("A slot machine: Emerald Block with a Lever on it",
                        s -> s.any(b -> b.getType() == Material.EMERALD_BLOCK && nextTo(b, Material.LEVER))));
                l.add(new Need("A Jukebox (he gambles to music)", s -> s.n(Material.JUKEBOX) >= 1));
                l.add(new Need("Zyn stash: a Chest", s -> s.n(Material.CHEST) + s.n(Material.TRAPPED_CHEST) >= 1));
                l.add(new Need("2+ Flower Pots (\"for the empty Zyn tins\")", s -> s.n(m -> m.name().contains("POTTED") || m == Material.FLOWER_POT) >= 2));
                l.add(new Need("Windows to watch the Civic: 4+ glass", s -> s.n(m -> m.name().contains("GLASS")) >= 4));
            }
            case "derek" -> {
                l.add(new Need("3+ beds (for the girlfriends. don't ask)", s -> s.beds >= 3));
                l.add(new Need("Cologne lab: a Brewing Stand", s -> s.n(Material.BREWING_STAND) >= 1));
                l.add(new Need("Fit check mirror: an Armor Stand", s -> armorStands(s) >= 1));
                l.add(new Need("Wardrobe: 2+ Chests or Barrels",
                        s -> s.n(Material.CHEST) + s.n(Material.BARREL) + s.n(Material.TRAPPED_CHEST) >= 2));
                l.add(new Need("A doorbell: a Bell", s -> s.n(Material.BELL) >= 1));
            }
            case "cooper" -> {
                l.add(new Need("A bed", s -> s.beds >= 1));
                l.add(new Need("Workbench: a Crafting Table", s -> s.n(Material.CRAFTING_TABLE) >= 1));
                l.add(new Need("A Composter", s -> s.n(Material.COMPOSTER) >= 1));
                l.add(new Need("A sink: a Cauldron", s -> s.n(m -> m.name().endsWith("CAULDRON")) >= 1));
                l.add(new Need("2+ Hay Bales", s -> s.n(Material.HAY_BLOCK) >= 2));
                l.add(new Need("A farm outside: 16+ Farmland within 10 blocks", s -> farmlandNear(s) >= 16));
            }
            case "landon" -> {
                l.add(new Need("A couch: two stairs side by side", s -> s.any(b -> couchPartner(b) != null)));
                l.add(new Need("2 beds (one's for him)", s -> s.beds >= 2));
                l.add(new Need("Ring light: an End Rod or Sea Lantern", s -> s.n(Material.END_ROD) + s.n(Material.SEA_LANTERN) >= 1));
                l.add(new Need("Something pink", s -> s.n(m -> m.name().contains("PINK")) >= 1));
                l.add(new Need("A plant in a Flower Pot", s -> s.n(m -> m.name().contains("POTTED")) >= 1));
                l.add(new Need("A Campfire (for... ambience)", s -> s.n(Material.CAMPFIRE) + s.n(Material.SOUL_CAMPFIRE) >= 1));
            }
            case "honeykeeper" -> {
                l.add(new Need("A bed", s -> s.beds >= 1));
                l.add(new Need("Beehives: 2+ Beehives or Bee Nests (inside or within 8 blocks)", s -> hivesNear(s) >= 2));
                l.add(new Need("Candlelight: 3+ Candles", s -> s.n(m -> Tag.CANDLES.isTagged(m)) >= 3));
                l.add(new Need("A Campfire (keeps the bees calm)", s -> s.n(Material.CAMPFIRE) + s.n(Material.SOUL_CAMPFIRE) >= 1));
                l.add(new Need("Flowers: 4+ Flowers or Potted Flowers (inside or nearby)", s -> flowersNear(s) >= 4));
                l.add(new Need("Sticky decor: 2+ Honey Blocks", s -> s.n(Material.HONEY_BLOCK) >= 2));
            }
            default -> { }
        }
        l.add(new Need("Some light (torch, lantern, lamp, candle...)", s -> s.n(m -> LIGHTS.contains(m) || Tag.CANDLES.isTagged(m)) >= 1));
        return l;
    }

    // ================================================================ scanning

    /** Floods the house from the side of the door that's enclosed. */
    static Scan scan(Block door) {
        Block bottom = door;
        if (door.getBlockData() instanceof Door d && d.getHalf() == Bisected.Half.TOP) bottom = door.getRelative(BlockFace.DOWN);
        BlockFace facing = bottom.getBlockData() instanceof Door d ? d.getFacing() : BlockFace.NORTH;
        Scan best = null;
        for (BlockFace side : new BlockFace[]{facing, facing.getOppositeFace()}) {
            Scan s = flood(bottom.getRelative(side));
            if (s.leak == null) return s;
            if (best == null) best = s;
        }
        return best;
    }

    private static boolean wall(Block b) {
        Material m = b.getType();
        if (Tag.DOORS.isTagged(m) || Tag.TRAPDOORS.isTagged(m) || Tag.FENCE_GATES.isTagged(m)) return true;
        return !b.isPassable();
    }

    private static Scan flood(Block start) {
        Scan s = new Scan();
        if (wall(start)) {
            s.leak = "the door doesn't open into a room";
            return s;
        }
        ArrayDeque<Block> q = new ArrayDeque<>();
        q.add(start);
        s.inside.add(start);
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN};
        while (!q.isEmpty()) {
            Block b = q.poll();
            for (BlockFace f : faces) {
                Block n = b.getRelative(f);
                if (s.inside.contains(n)) continue;
                if (wall(n)) {
                    s.all.add(n);
                    continue;
                }
                if (Math.abs(n.getX() - start.getX()) > MAX_REACH || Math.abs(n.getZ() - start.getZ()) > MAX_REACH
                        || n.getY() - start.getY() > MAX_UP || start.getY() - n.getY() > 6
                        || n.getY() >= n.getWorld().getMaxHeight() - 1) {
                    s.leak = "it isn't closed off (or it's huge)";
                    return s;
                }
                s.inside.add(n);
                if (s.inside.size() > MAX_VOLUME) {
                    s.leak = "it isn't closed off (or it's huge)";
                    return s;
                }
                q.add(n);
            }
        }
        s.all.addAll(s.inside);
        double minX = 1e9, minY = 1e9, minZ = 1e9, maxX = -1e9, maxY = -1e9, maxZ = -1e9;
        for (Block b : s.inside) {
            minX = Math.min(minX, b.getX());
            minY = Math.min(minY, b.getY());
            minZ = Math.min(minZ, b.getZ());
            maxX = Math.max(maxX, b.getX() + 1);
            maxY = Math.max(maxY, b.getY() + 1);
            maxZ = Math.max(maxZ, b.getZ() + 1);
            if (b.getType().isAir() && wall(b.getRelative(BlockFace.DOWN))) s.floor++;
        }
        s.box = new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
        for (Block b : s.all) {
            if (b.getType().isAir()) continue;
            s.count.merge(b.getType(), 1, Integer::sum);
            if (b.getBlockData() instanceof Bed bed && bed.getPart() == Bed.Part.HEAD) s.beds++;
        }
        return s;
    }

    // ================================================================ moving in

    /** Where the friend hangs out in the house: Luke at his chair, Landon on his couch, others on the floor. */
    private Location spot(String friend, Scan s) {
        Location seat = seat(friend, s.all);
        if (seat != null) return seat;
        return floorSpot(s);
    }

    /** Luke's chair or Landon's couch among these blocks, or null. */
    private Location seat(String friend, java.util.Collection<Block> blocks) {
        if (friend.equals("luke")) {
            Block any = null;
            for (Block b : blocks) {
                if (Tag.STAIRS.isTagged(b.getType()) && any == null) any = b;
                if (Tag.STAIRS.isTagged(b.getType()) && nextTo(b, Material.REDSTONE_LAMP)) {
                    Location l = b.getLocation().add(0.5, 0.5, 0.5);
                    for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                        if (b.getRelative(f).getType() == Material.REDSTONE_LAMP) {
                            l.setYaw((float) Math.toDegrees(Math.atan2(-f.getModX(), f.getModZ())));
                        }
                    }
                    return l;
                }
            }
            if (any != null) return any.getLocation().add(0.5, 0.5, 0.5); // a chair with no lamp still beats the floor
        }
        if (friend.equals("landon")) {
            for (Block b : blocks) {
                Block other = couchPartner(b);
                if (other == null) continue;
                float yaw = seatYaw(b);
                Location home = b.getLocation().add(0.5, 0.5, 0.5);
                home.setYaw(yaw);
                Location bf = other.getLocation().add(0.5, 0.5, 0.5);
                bf.setYaw(yaw);
                if (plugin.friends().get("landon") instanceof dev.friendnpcs.friends.Landon landon) landon.setBfSeat(bf);
                return home;
            }
        }
        return null;
    }

    private Location floorSpot(Scan s) {
        double cx = s.box.getCenterX(), cz = s.box.getCenterZ();
        Block best = null;
        double bestD = Double.MAX_VALUE;
        for (Block b : s.inside) {
            if (!b.getType().isAir() || !wall(b.getRelative(BlockFace.DOWN)) || wall(b.getRelative(BlockFace.UP))) continue;
            double d = Math.pow(b.getX() + 0.5 - cx, 2) + Math.pow(b.getZ() + 0.5 - cz, 2);
            if (d < bestD) {
                bestD = d;
                best = b;
            }
        }
        return best == null ? null : best.getLocation().add(0.5, 0, 0.5);
    }

    private static float seatYaw(Block b) {
        if (!(b.getBlockData() instanceof Stairs st)) return 0f;
        return switch (st.getFacing().getOppositeFace()) {
            case SOUTH -> 0f;
            case WEST -> 90f;
            case NORTH -> 180f;
            default -> -90f;
        };
    }

    private void moveIn(Player p, Friend f, Block door, Scan s) {
        moveIn(p, f, door, s, false);
    }

    private boolean moveIn(Player p, Friend f, Block door, Scan s, boolean auto) {
        Location home = spot(f.id, s);
        if (home == null) {
            if (auto) return false;
            p.sendMessage(Component.text("There's nowhere for " + f.name() + " to stand in there.", NamedTextColor.RED));
            return false;
        }
        DataStore data = plugin.data();
        if (f.id.equals(HoneyKeeper.ID) && plugin.honey() != null) {
            plugin.honey().setHome(home);
        } else {
            data.setHome(f.id, home);
        }
        data.set("intro." + f.id + ".last", null);
        String base = "house." + f.id + ".";
        data.set(base + "builder", p.getUniqueId().toString());
        data.set(base + "builder-name", p.getName());
        data.set(base + "world", door.getWorld().getName());
        data.set(base + "x", door.getX());
        data.set(base + "y", door.getY());
        data.set(base + "z", door.getZ());
        data.set(base + "broken", 0);
        data.set("cars." + f.id, null); // the car finds a spot by the new house
        boolean firstTime = data.getInt(base + "paid." + p.getUniqueId(), 0) == 0;
        data.set(base + "paid." + p.getUniqueId(), 1);
        data.save();
        if (!f.id.equals(HoneyKeeper.ID)) f.despawn();
        if (plugin.cars() != null) plugin.cars().despawnOne(f.id);

        if (!auto) Friend.removeItems(p.getInventory(), Items.Kind.LEASE, 1);
        int bonus = plugin.getConfig().getInt("houses.move-in-friendship", 15);
        if (firstTime) f.changeFriendship(p, bonus);
        World w = door.getWorld();
        w.spawnParticle(Particle.HAPPY_VILLAGER, home.clone().add(0, 1, 0), 40, 1.5, 1, 1.5);
        w.playSound(home, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.2f);
        p.sendMessage(Component.text(f.name() + (auto ? " saw the house you built and moved straight in!" : " moved into your house!") + (firstTime ? " (+" + bonus + " friendship)" : "")
                + " You'll keep getting friendship while they're happy there.", NamedTextColor.GREEN));
        Bukkit.getScheduler().runTaskLater(plugin, Friend.carry(() -> f.say(moveInLine(f.id))), 40L);
        return true;
    }

    // ================================================================ moving in on their own

    private final Set<UUID> building = new HashSet<>();
    private final Map<String, Long> looked = new HashMap<>();
    private int autoTicks;

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        building.add(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        building.add(e.getPlayer().getUniqueId()); // knocking out Luke's window counts too
    }

    /**
     * Every 2 seconds: a friend you've already found who has no house yet moves into a house that
     * ticks everything on their checklist, no Lease needed. Checks right after someone places or
     * breaks a block, and sweeps everyone every 30 seconds (for houses that were already built).
     */
    private final Map<String, Long> reseatTried = new HashMap<>();

    /**
     * Luke and Landon sit where their chair or couch is. If someone moves or breaks the one in the
     * house you built them, they get up and sit wherever it is in the house now, instead of sitting
     * on thin air. (Homes the plugin made, like Luke's basement, are left alone.)
     */
    private void reseat() {
        for (String id : new String[]{"luke", "landon"}) {
            Friend f = plugin.friends().get(id);
            if (plugin.data().getString("house." + id + ".builder", null) == null) continue; // only a house you built
            Location home = plugin.data().home(id);
            if (f == null || home == null || home.getWorld() == null) continue;
            if (!home.getWorld().isChunkLoaded(home.getBlockX() >> 4, home.getBlockZ() >> 4)) continue;
            Block b = home.getBlock();
            boolean ok = id.equals("luke") ? Tag.STAIRS.isTagged(b.getType()) : couchPartner(b) != null;
            if (ok) {
                reseatTried.remove(id);
                continue;
            }
            long now = System.currentTimeMillis();
            if (now - reseatTried.getOrDefault(id, 0L) < 10_000L) continue;
            reseatTried.put(id, now);
            Location to = null;
            String base = "house." + id + ".";
            World w = Bukkit.getWorld(plugin.data().getString(base + "world", ""));
            if (plugin.data().getString(base + "builder", null) != null && w != null) {
                Block door = w.getBlockAt(plugin.data().getInt(base + "x", 0), plugin.data().getInt(base + "y", 0), plugin.data().getInt(base + "z", 0));
                if (Tag.DOORS.isTagged(door.getType())) {
                    Scan s = scan(door);
                    if (s.leak == null) to = seat(id, s.all);
                }
            }
            if (to == null) continue; // no chair in there right now: he stays put till there is one
            plugin.data().setHome(id, to);
            f.despawn(); // back in a moment, sitting in the new spot
        }
    }

    public void autoTick() {
        reseat();
        if (!plugin.getConfig().getBoolean("houses.auto-move-in", true)) {
            building.clear();
            return;
        }
        boolean sweep = ++autoTicks % 15 == 0;
        DataStore data = plugin.data();
        List<Friend> homeless = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        for (Friend f : residents()) {
            String base = "house." + f.id + ".";
            if (data.getString(base + "builder", null) != null) {
                taken.add(data.getString(base + "world", "") + ":" + data.getInt(base + "x", 0) + ":"
                        + data.getInt(base + "y", 0) + ":" + data.getInt(base + "z", 0));
            } else if (data.home(f.id) != null) {
                homeless.add(f);
            }
        }
        if (homeless.isEmpty()) {
            building.clear();
            return;
        }
        long now = System.currentTimeMillis();
        if (sweep) looked.values().removeIf(t -> now - t > 120_000L);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.ghost() != null && plugin.ghost().isGhost(p)) continue;
            if (HousePreview.active(p.getUniqueId())) continue;
            boolean built = building.remove(p.getUniqueId());
            if (!built && !sweep) continue;
            if (homeless.isEmpty()) break;
            Block at = p.getLocation().getBlock();
            int r = 12;
            for (int dx = -r; dx <= r && !homeless.isEmpty(); dx++) {
                for (int dz = -r; dz <= r && !homeless.isEmpty(); dz++) {
                    for (int dy = -5; dy <= 5; dy++) {
                        Block b = at.getRelative(dx, dy, dz);
                        if (!Tag.DOORS.isTagged(b.getType())) continue;
                        if (!(b.getBlockData() instanceof Door d) || d.getHalf() != Bisected.Half.BOTTOM) continue;
                        String key = b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
                        if (taken.contains(key)) continue;
                        // a sweep doesn't rescan the same door every time; building always does
                        if (!built && now - looked.getOrDefault(key, 0L) < 60_000L) continue;
                        looked.put(key, now);
                        Scan s = scan(b);
                        if (s.leak != null) continue;
                        for (Friend f : homeless) {
                            if (autoBlocker(f, s) != null) continue;
                            boolean[] moved = {false};
                            Friend.privately(p, () -> moved[0] = moveIn(p, f, b, s, true));
                            if (moved[0]) {
                                homeless.remove(f);
                                taken.add(key);
                                break;
                            }
                        }
                    }
                }
            }
        }
    }

    private static String moveInLine(String id) {
        return switch (id) {
            case "luke" -> "no windows. dual monitors. you get me. I'm never leaving this room";
            case "alex" -> "a casino IN my house? I'm literally never paying rent";
            case "derek" -> "three beds. you thought of everything. don't tell any of them about the others";
            case "cooper" -> "it's like the farm but I'm in charge. dad's gonna be so mad";
            case "honeykeeper" -> "Candles, hives, honey blocks... oh, I'm never leaving this place. Don't knock.";
            default -> "the couch is perfect. we're moving in. he says thank you. (he didn't say anything)";
        };
    }

    // ================================================================ the lease

    @EventHandler(priority = EventPriority.LOW)
    public void onLease(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!Items.is(e.getItem(), Items.Kind.LEASE)) return;
        Block b = e.getClickedBlock();
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (plugin.ghost() != null && plugin.ghost().isGhost(p)) {
            p.sendMessage(Component.text("Nobody will sign a lease with a ghost. Come back when you're solid again.", NamedTextColor.AQUA));
            return;
        }
        if (b == null || !Tag.DOORS.isTagged(b.getType())) {
            p.sendActionBar(Component.text("Right-click the front door of the house you built.", NamedTextColor.YELLOW));
            return;
        }
        List<Friend> met = new ArrayList<>();
        for (Friend f : residents()) if (plugin.data().home(f.id) != null) met.add(f);
        if (met.isEmpty()) {
            p.sendMessage(Component.text("You haven't met anyone who needs a house yet. /friends has hints.", NamedTextColor.GRAY));
            return;
        }
        List<ActionButton> buttons = new ArrayList<>();
        for (Friend f : met) buttons.add(button(p, f.name(), pl -> check(pl, f, b)));
        show(p, Component.text("Who's this house for?", NamedTextColor.GOLD),
                List.of(Component.text("Pick a friend and they'll look the place over.", NamedTextColor.GRAY)), buttons);
    }

    private void check(Player p, Friend f, Block door) {
        if (!Tag.DOORS.isTagged(door.getType())) return;
        Scan s = scan(door);
        List<Component> lines = new ArrayList<>();
        boolean allOk = true;
        for (Need n : needs(f.id)) {
            if (s.leak != null) {
                boolean walls = n.label().startsWith("Walls");
                lines.add(Component.text((walls ? "✘  " : "?  ") + n.label(), walls ? NamedTextColor.RED : NamedTextColor.DARK_GRAY));
                continue;
            }
            boolean ok = n.ok().test(s);
            allOk &= ok;
            lines.add(Component.text((ok ? "✔  " : "✘  ") + n.label(), ok ? NamedTextColor.GREEN : NamedTextColor.RED));
        }
        if (s.leak != null) {
            allOk = false;
            lines.add(0, Component.text("Can't check the rest: " + s.leak + ".", NamedTextColor.GRAY));
        }
        List<ActionButton> buttons = new ArrayList<>();
        if (allOk) {
            lines.add(Component.text(" "));
            lines.add(Component.text(f.name() + " loves it.", NamedTextColor.GOLD));
            buttons.add(button(p, "Hand " + f.name() + " the Lease", pl -> {
                if (!Items.is(pl.getInventory().getItemInMainHand(), Items.Kind.LEASE)
                        && Friend.countItems(pl.getInventory(), Items.Kind.LEASE) == 0) return;
                Scan again = scan(door);
                if (again.leak != null) return;
                moveIn(pl, f, door, again);
            }));
        } else {
            lines.add(Component.text(" "));
            lines.add(Component.text(f.name() + " isn't moving in until everything's ticked.", NamedTextColor.GRAY));
        }
        buttons.add(button(p, "Show me an example", pl -> HousePreview.start(plugin, pl, f)));
        buttons.add(button(p, "Close", null));
        show(p, Component.text(f.name() + "'s checklist", NamedTextColor.GOLD), lines, buttons);
    }

    // ================================================================ living there

    /** Every few minutes: check each house still stands; reward its builder while the friend's happy. */
    public void tick() {
        DataStore data = plugin.data();
        for (Friend f : residents()) {
            String base = "house." + f.id + ".";
            String builder = data.getString(base + "builder", null);
            if (builder == null) continue;
            World w = Bukkit.getWorld(data.getString(base + "world", ""));
            if (w == null) continue;
            Block door = w.getBlockAt(data.getInt(base + "x", 0), data.getInt(base + "y", 0), data.getInt(base + "z", 0));
            if (!door.getChunk().isLoaded()) continue;
            Player p = Bukkit.getPlayer(UUID.fromString(builder));
            boolean ok = Tag.DOORS.isTagged(door.getType());
            List<String> missing = new ArrayList<>();
            if (ok) {
                Scan s = scan(door);
                for (Need n : needs(f.id)) if (s.leak != null || !n.ok().test(s)) missing.add(n.label());
                ok = missing.isEmpty();
            } else {
                missing.add("the front door");
            }
            boolean wasBroken = data.getInt(base + "broken", 0) == 1;
            data.set(base + "broken", ok ? 0 : 1);
            if (p == null) continue;
            if (!ok && !wasBroken) {
                p.sendMessage(Component.text("<", NamedTextColor.GRAY).append(f.nameComponent())
                        .append(Component.text(" (text)> ", NamedTextColor.GRAY))
                        .append(Component.text("yo something's wrong with the house. missing: " + String.join(", ", missing),
                                NamedTextColor.WHITE)));
            } else if (ok && wasBroken) {
                p.sendMessage(Component.text(f.name() + " says the house is perfect again.", NamedTextColor.GREEN));
            } else if (ok) {
                data.addFriendship(p.getUniqueId(), f.id, plugin.getConfig().getInt("houses.friendship-per-check", 1));
            }
        }
    }

    /** Why a friend wouldn't move into this house on their own right now, or null if they would. */
    private String autoBlocker(Friend f, Scan s) {
        if (!plugin.getConfig().getBoolean("houses.auto-move-in", true)) return "auto move-in is off";
        if (plugin.data().home(f.id) == null) return "nobody has found " + f.name() + " yet";
        if (plugin.data().getString("house." + f.id + ".builder", null) != null) return f.name() + " already has a house";
        if (plugin.bosses() != null && plugin.bosses().busy(f.id)) return f.name() + " is in a boss fight";
        if (s.leak != null) return s.leak;
        for (Need n : needs(f.id)) if (!n.ok().test(s)) return "missing: " + n.label();
        return null;
    }

    /** /friends checkhouse: prints a friend's checklist for the door at a spot (admin, works over RCON). */
    public void report(org.bukkit.command.CommandSender to, Friend f, Block door) {
        if (!Tag.DOORS.isTagged(door.getType())) {
            to.sendMessage(Component.text("No door at " + door.getX() + " " + door.getY() + " " + door.getZ(), NamedTextColor.RED));
            return;
        }
        Scan s = scan(door);
        to.sendMessage(Component.text(f.name() + "'s checklist" + (s.leak != null ? " (" + s.leak + ")" : "")
                + ", floor " + s.floor + ", beds " + s.beds, NamedTextColor.GOLD));
        for (Need n : needs(f.id)) {
            boolean ok = s.leak == null && n.ok().test(s);
            to.sendMessage(Component.text((ok ? "OK  " : "NO  ") + n.label(), ok ? NamedTextColor.GREEN : NamedTextColor.RED));
        }
        String why = autoBlocker(f, s);
        to.sendMessage(Component.text(why == null ? "Moves in on their own when the builder is nearby."
                : "Won't move in on their own: " + why + ".", why == null ? NamedTextColor.GREEN : NamedTextColor.GRAY));
    }

    /** For /friends: whose house a friend lives in. */
    public String livesWith(String friend) {
        DataStore data = plugin.data();
        String name = data.getString("house." + friend + ".builder-name", null);
        if (name == null) return null;
        return name + "'s house" + (data.getInt("house." + friend + ".broken", 0) == 1 ? " (needs fixing)" : "");
    }

    // ================================================================ dialog helpers

    private ActionButton button(Player p, String label, java.util.function.Consumer<Player> click) {
        UUID id = p.getUniqueId();
        DialogAction action = click == null ? null : DialogAction.customClick(
                (view, audience) -> Bukkit.getScheduler().runTask(plugin, () -> {
                    Player pl = Bukkit.getPlayer(id);
                    if (pl != null && plugin.running()) Friend.privately(pl, () -> click.accept(pl));
                }),
                ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build());
        return ActionButton.create(Component.text(label), null, 260, action);
    }

    private static void show(Player p, Component title, List<Component> body, List<ActionButton> buttons) {
        List<DialogBody> bodies = new ArrayList<>();
        for (Component c : body) bodies.add(DialogBody.plainMessage(c, 340));
        p.showDialog(Dialog.create(d -> d.empty()
                .base(DialogBase.builder(title).canCloseWithEscape(true).body(bodies).build())
                .type(DialogType.multiAction(buttons).columns(1).build())));
    }

    static ItemStack leaseItem() {
        return Items.create(Items.Kind.LEASE);
    }
}
