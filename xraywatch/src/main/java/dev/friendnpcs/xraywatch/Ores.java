package dev.friendnpcs.xraywatch;

import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.block.Block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * How common real ore is in one world, counted from its own chunks. With that, digging up to a real vein nobody could see is evidence just
 * like digging up to bait: someone digging blind meets them at a known rate.
 */
final class Ores {

    static final Set<Material> DIAMOND = Set.of(Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE), DEBRIS = Set.of(Material.ANCIENT_DEBRIS),
            VALUABLE = Set.of(Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE, Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE, Material.LAPIS_ORE,
                    Material.DEEPSLATE_LAPIS_ORE, Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE, Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE);
    /** Below this many chunks the count could be off, and real ore isn't held against anyone yet. */
    static final int ENOUGH = 60, PLENTY = 400;
    private static final int SMOOTH = 3, BIGGEST = 40;

    final Set<Material> what;
    private final Odds.Zone zone;
    private final double[] reach;
    private int chunks;

    Ores(Odds.Zone zone, Set<Material> what) {
        this.zone = zone;
        this.what = what;
        this.reach = new double[zone.maxY() - zone.minY() + 1];
    }

    boolean ready() {
        return chunks >= ENOUGH;
    }

    /** What a chunk adds. Safe off the main thread. */
    double[] count(ChunkSnapshot c) {
        double[] out = new double[reach.length];
        Set<Long> ore = new HashSet<>();
        List<int[]> all = new ArrayList<>();
        for (int y = zone.minY(); y <= zone.maxY(); y++) for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            if (what.contains(c.getBlockType(x, y, z)) && ore.add(Odds.key(x, y, z))) all.add(new int[]{x, y, z});
        }
        for (int[] first : all) { // bottom up, so the first block met is the lowest
            if (!ore.remove(Odds.key(first[0], first[1], first[2]))) continue;
            Set<Long> near = new HashSet<>();
            ArrayDeque<int[]> todo = new ArrayDeque<>(List.of(first));
            while (!todo.isEmpty()) {
                int[] a = todo.poll();
                for (int[] d : XrayWatchPlugin.NEAR) near.add(Odds.key(a[0] + d[0], a[1] + d[1], a[2] + d[2]));
                for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
                    int[] b = {a[0] + x, a[1] + y, a[2] + z};
                    if (ore.remove(Odds.key(b[0], b[1], b[2]))) todo.add(b);
                }
            }
            // a single dug block passes NEAR.length others and gets to this vein from near.size() places
            out[first[1] - zone.minY()] += near.size() / (double) XrayWatchPlugin.NEAR.length;
        }
        return out;
    }

    void add(double[] counted) {
        for (int i = 0; i < reach.length; i++) reach[i] += counted[i];
        chunks++;
    }

    /** The most a block dug past at this height can be expected to turn up a new vein. */
    double chance(int y) {
        int at = y - zone.minY(), n = 0;
        if (!ready() || at < 0 || at >= reach.length) return 0;
        double sum = 0;
        for (int i = Math.max(0, at - SMOOTH); i <= Math.min(reach.length - 1, at + SMOOTH); i++, n++) sum += reach[i];
        return sum / n / (256.0 * chunks);
    }

    /** The whole vein a block belongs to. */
    List<Block> vein(Block from) {
        List<Block> out = new ArrayList<>(List.of(from));
        Set<Block> seen = new HashSet<>(out);
        for (int i = 0; i < out.size() && out.size() < BIGGEST; i++) {
            for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
                Block b = out.get(i);
                if (!b.getWorld().isChunkLoaded(b.getX() + x >> 4, b.getZ() + z >> 4)) continue;
                b = b.getRelative(x, y, z);
                if (what.contains(b.getType()) && seen.add(b)) out.add(b);
            }
        }
        return out;
    }

    /** Nobody could have seen any of it: solid two deep all round. */
    static boolean hidden(List<Block> vein) {
        for (Block b : vein) if (!XrayWatchPlugin.enclosed(b)) return false;
        return true;
    }
}
