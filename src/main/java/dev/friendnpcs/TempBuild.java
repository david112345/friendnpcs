package dev.friendnpcs;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Blocks put somewhere for a little while (the hell table's room, an example house in the sky).
 * Remembers whatever was there first and puts it all back afterwards, items dropped inside included.
 * Every build ever made is cleaned up on shutdown too.
 */
final class TempBuild {

    private static final List<TempBuild> OPEN = new ArrayList<>();

    private final World w;
    private final Map<Block, BlockState> before = new LinkedHashMap<>();
    private int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
    private int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
    private boolean undone;

    TempBuild(World w) {
        this.w = w;
        OPEN.add(this);
    }

    World world() {
        return w;
    }

    /** Sets a block, remembering what was there the first time this spot is touched. */
    void set(int x, int y, int z, Material m) {
        set(x, y, z, m.createBlockData());
    }

    void set(int x, int y, int z, BlockData data) {
        if (undone || y < w.getMinHeight() || y >= w.getMaxHeight()) return;
        Block b = w.getBlockAt(x, y, z);
        before.computeIfAbsent(b, Block::getState);
        b.setBlockData(data, false);
        minX = Math.min(minX, x);
        minY = Math.min(minY, y);
        minZ = Math.min(minZ, z);
        maxX = Math.max(maxX, x);
        maxY = Math.max(maxY, y);
        maxZ = Math.max(maxZ, z);
    }

    void set(Location l, Material m) {
        set(l.getBlockX(), l.getBlockY(), l.getBlockZ(), m);
    }

    Block block(int x, int y, int z) {
        return w.getBlockAt(x, y, z);
    }

    /** Puts everything back the way it was (top down, so nothing falls or pops off), and clears dropped items. */
    void undo() {
        if (undone) return;
        undone = true;
        OPEN.remove(this);
        List<Map.Entry<Block, BlockState>> l = new ArrayList<>(before.entrySet());
        l.sort((a, b) -> Integer.compare(b.getKey().getY(), a.getKey().getY()));
        for (var e : l) e.getKey().setType(Material.AIR, false);
        l.sort((a, b) -> Integer.compare(a.getKey().getY(), b.getKey().getY()));
        for (var e : l) e.getValue().update(true, false);
        if (minX <= maxX) {
            for (Entity e : w.getNearbyEntities(new org.bukkit.util.BoundingBox(minX - 1, minY - 1, minZ - 1, maxX + 2, maxY + 2, maxZ + 2))) {
                if (e instanceof Item) e.remove();
            }
        }
        before.clear();
    }

    /** Part of something that's standing right now, or in the space inside it. */
    static boolean guards(Block b) {
        for (TempBuild t : OPEN) {
            if (t.w.equals(b.getWorld()) && b.getX() >= t.minX && b.getX() <= t.maxX && b.getY() >= t.minY && b.getY() <= t.maxY
                    && b.getZ() >= t.minZ && b.getZ() <= t.maxZ) return true;
        }
        return false;
    }

    static void undoAll() {
        for (TempBuild t : new ArrayList<>(OPEN)) {
            try {
                t.undo();
            } catch (RuntimeException ignored) {
                // a world unloading under us: nothing to put back
            }
        }
        OPEN.clear();
    }
}
