package dev.friendnpcs;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.type.Light;
import org.bukkit.entity.Player;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Where you end up when you push a friend too far: their own arena, floating in the empty ring of the
 * End (or high over the overworld when there's no End). Built for the fight, gone after it. Remembers
 * where everybody was standing so they can be put back, restarts included.
 */
final class Brawl {

    static final double RADIUS = 18;
    static final int SLOTS = 7;

    final int slot;
    final Location center;
    final Map<UUID, Location> returns = new LinkedHashMap<>();
    private final TempBuild build;

    Brawl(int slot, String friend) {
        this.slot = slot;
        World end = null;
        for (World w : Bukkit.getWorlds()) if (w.getEnvironment() == World.Environment.THE_END) end = w;
        World w = end != null ? end : Bukkit.getWorlds().get(0);
        // the End is bare void between 200 and 1000 blocks out; overhead, stay under the build limit
        int y = end != null ? 140 : w.getMaxHeight() - 60;
        center = new Location(w, 500.5, y, (slot - SLOTS / 2) * 100 + 0.5);
        build = new TempBuild(w);
        build(friend);
    }

    private static Material[] look(String friend) { // floor, accent, platform
        return switch (friend) {
            case "luke" -> new Material[]{Material.CYAN_CONCRETE, Material.BLACK_CONCRETE, Material.WARPED_SLAB};
            case "alex" -> new Material[]{Material.GREEN_CONCRETE, Material.RED_CONCRETE, Material.DARK_OAK_SLAB};
            case "derek" -> new Material[]{Material.GRAY_CONCRETE, Material.RED_CONCRETE, Material.SMOOTH_STONE_SLAB};
            case "cooper" -> new Material[]{Material.GRASS_BLOCK, Material.HAY_BLOCK, Material.OAK_SLAB};
            case HoneyKeeper.ID -> new Material[]{Material.HONEYCOMB_BLOCK, Material.ORANGE_CONCRETE, Material.BIRCH_SLAB};
            case JackedPig.ID -> new Material[]{Material.BLACK_CONCRETE, Material.PINK_CONCRETE, Material.POLISHED_DEEPSLATE_SLAB};
            default -> new Material[]{Material.PURPLE_CONCRETE, Material.PINK_CONCRETE, Material.CHERRY_SLAB};
        };
    }

    private void build(String friend) {
        Material[] m = look(friend);
        int cx = center.getBlockX(), cy = center.getBlockY(), cz = center.getBlockZ();
        int r = (int) RADIUS;
        for (int dx = -r - 2; dx <= r + 2; dx++) {
            for (int dz = -r - 2; dz <= r + 2; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > r + 1.6) continue;
                if (d > r + 0.5) { // nobody falls off
                    for (int y = -1; y <= 26; y++) build.set(cx + dx, cy + y, cz + dz, Material.BARRIER);
                    build.set(cx + dx, cy - 1, cz + dz, m[1]);
                    continue;
                }
                boolean ring = Math.abs(d - 6) < 0.6 || Math.abs(d - 13) < 0.6 || d > r - 0.6;
                build.set(cx + dx, cy - 1, cz + dz, dx % 6 == 0 && dz % 6 == 0 ? Material.SEA_LANTERN : ring ? m[1] : m[0]);
            }
        }
        // platforms to hop between, spiralling up
        for (int i = 0; i < 6; i++) {
            double a = Math.PI * 2 * i / 6;
            int px = cx + (int) Math.round(Math.cos(a) * 10.5), pz = cz + (int) Math.round(Math.sin(a) * 10.5);
            int py = cy + 4 + (i % 3) * 3;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) build.set(px + dx, py, pz + dz, m[2]);
            Light light = (Light) Material.LIGHT.createBlockData();
            light.setLevel(15);
            build.set(px, py + 1, pz, light);
        }
    }

    /** Brings someone in, on the rim, facing the middle. */
    void bring(FriendNPCsPlugin plugin, Player p) {
        Location from = p.getLocation();
        returns.put(p.getUniqueId(), from);
        save(plugin, p.getUniqueId(), from);
        double a = Math.PI * 2 * returns.size() / 8.0;
        Location to = center.clone().add(Math.cos(a) * 8, 0.1, Math.sin(a) * 8);
        to.setDirection(center.toVector().subtract(to.toVector()).setY(0));
        p.closeInventory();
        p.leaveVehicle();
        p.eject();
        p.teleport(to);
        p.setFallDistance(0);
        p.setFireTicks(0);
        p.setHealth(p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
    }

    /** Sends someone back to where they were. Returns that spot, or null if they weren't ours. */
    Location release(FriendNPCsPlugin plugin, Player p) {
        Location to = returns.remove(p.getUniqueId());
        if (to == null) return null;
        p.leaveVehicle();
        p.setFallDistance(0);
        p.teleport(to);
        p.setNoDamageTicks(60);
        forget(plugin, p.getUniqueId());
        return to;
    }

    void demolish() {
        build.undo();
    }

    // ================================================================ surviving a crash or a quit

    private static void save(FriendNPCsPlugin plugin, UUID id, Location l) {
        plugin.data().set("brawl.return." + id, l.getWorld().getName() + "|" + l.getX() + "|" + l.getY() + "|" + l.getZ()
                + "|" + l.getYaw() + "|" + l.getPitch());
        plugin.data().save();
    }

    static void forget(FriendNPCsPlugin plugin, UUID id) {
        plugin.data().set("brawl.return." + id, null);
        plugin.data().save();
    }

    /** Someone who left mid-fight goes back to where the fight picked them up. */
    static void restoreOnJoin(FriendNPCsPlugin plugin, Player p) {
        String s = plugin.data().getString("brawl.return." + p.getUniqueId(), null);
        if (s == null) return;
        String[] a = s.split("\\|");
        World w = a.length == 6 ? Bukkit.getWorld(a[0]) : null;
        if (w != null) {
            p.setFallDistance(0);
            p.teleport(new Location(w, Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]),
                    Float.parseFloat(a[4]), Float.parseFloat(a[5])));
        }
        forget(plugin, p.getUniqueId());
    }
}
