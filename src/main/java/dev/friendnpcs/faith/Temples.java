package dev.friendnpcs.faith;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

/**
 * Builds a small place of worship for a faith, with its entrance where the admin is standing.
 * The building runs 11 wide (x -5..5) and 15 deep toward the north (z 0..-14). It clears
 * everything in that box (and a little around it), so pick an empty spot.
 *
 * Returns where the clergy member should stand.
 */
final class Temples {

    private Temples() {}

    static Location build(Faith f, Location entrance) {
        B b = new B(entrance);
        b.prepare();
        Location spot = switch (f) {
            case CHRISTIANITY -> church(b);
            case ISLAM -> mosque(b);
            case JUDAISM -> synagogue(b);
            case HINDUISM -> mandir(b);
            case BUDDHISM -> temple(b);
            case NONE -> null;
        };
        return spot;
    }

    // ================================================================ church

    private static Location church(B b) {
        b.fill(-5, 0, -14, 5, 0, 0, "oak_planks");
        b.fill(0, 0, -12, 0, 0, -1, "red_wool"); // aisle
        b.shell("stone_bricks", 6, "polished_andesite");
        String[] glass = {"yellow_stained_glass", "light_blue_stained_glass", "red_stained_glass"};
        int g = 0;
        for (int z : new int[]{-3, -7, -11}) {
            b.fill(-5, 2, z, -5, 4, z, glass[g % 3]);
            b.fill(5, 2, z, 5, 4, z, glass[(g + 1) % 3]);
            g++;
        }
        b.fill(-1, 4, -14, 1, 5, -14, "light_blue_stained_glass");
        b.door(0, "oak_door");
        // gable roof
        for (int i = 0; i <= 6; i++) {
            int y = 7 + i;
            if (i < 6) {
                b.fill(-6 + i, y, -15, -6 + i, y, 1, "spruce_stairs[facing=east]");
                b.fill(6 - i, y, -15, 6 - i, y, 1, "spruce_stairs[facing=west]");
                if (i > 0) {
                    b.fill(-5 + i, y, 0, 5 - i, y, 0, "stone_bricks");
                    b.fill(-5 + i, y, -14, 5 - i, y, -14, "stone_bricks");
                }
            } else {
                b.fill(0, y, -15, 0, y, 1, "spruce_planks");
            }
        }
        b.fill(-4, 7, -14, 4, 7, -14, "stone_bricks");
        b.fill(-4, 7, 0, 4, 7, 0, "stone_bricks");
        b.set(0, 9, 0, "light_blue_stained_glass");
        // belfry and cross on the front of the ridge
        for (int x : new int[]{-1, 1}) for (int z : new int[]{-2, 0}) b.fill(x, 13, z, x, 15, z, "stone_bricks");
        b.fill(-1, 16, -2, 1, 16, 0, "stone_brick_slab");
        b.set(0, 15, -1, "stone_bricks");
        b.set(0, 14, -1, "bell[attachment=ceiling]");
        b.fill(0, 17, -1, 0, 20, -1, "dark_oak_fence");
        b.set(-1, 19, -1, "dark_oak_fence");
        b.set(1, 19, -1, "dark_oak_fence");
        // pews facing the altar
        for (int z : new int[]{-3, -5, -7, -9}) {
            b.fill(-4, 1, z, -1, 1, z, "oak_stairs[facing=south]");
            b.fill(1, 1, z, 4, 1, z, "oak_stairs[facing=south]");
        }
        // altar
        b.fill(-1, 1, -12, 1, 1, -12, "quartz_block");
        b.set(-1, 2, -12, "white_candle[candles=3,lit=true]");
        b.set(1, 2, -12, "white_candle[candles=3,lit=true]");
        b.set(0, 2, -12, "white_carpet");
        b.set(3, 1, -11, "lectern[facing=south]");
        b.fill(0, 2, -13, 0, 4, -13, "dark_oak_fence");
        b.set(-1, 3, -13, "dark_oak_fence");
        b.set(1, 3, -13, "dark_oak_fence");
        b.hang(0, 6, -4);
        b.hang(0, 6, -9);
        return b.spot(0, 1, -10);
    }

    // ================================================================ mosque

    private static Location mosque(B b) {
        b.fill(-5, 0, -14, 5, 0, 0, "smooth_sandstone");
        b.shell("smooth_sandstone", 5, "cut_sandstone");
        for (int z : new int[]{-3, -7, -11}) {
            b.fill(-5, 2, z, -5, 3, z, "glass");
            b.fill(5, 2, z, 5, 3, z, "glass");
        }
        b.door(0, null);
        b.set(0, 3, 0, "sandstone_stairs[facing=south,half=top]");
        // prayer rugs, in rows facing the qibla wall
        for (int z = -12; z <= -2; z++) {
            String rug = ((z & 1) == 0) ? "green_carpet" : "red_carpet";
            b.fill(-4, 1, z, 4, 1, z, rug);
        }
        // mihrab: a niche in the qibla wall, and a small minbar beside it
        b.fill(-1, 1, -14, 1, 4, -14, "chiseled_quartz_block");
        b.fill(0, 1, -14, 0, 2, -14, "quartz_pillar");
        b.set(0, 1, -13, "air");
        b.set(0, 3, -14, "smooth_quartz");
        b.set(3, 1, -13, "sandstone_stairs[facing=south]");
        b.set(3, 1, -12, "sandstone_stairs[facing=south]");
        b.set(3, 2, -13, "sandstone_stairs[facing=south]");
        // flat roof and dome
        b.fill(-5, 6, -14, 5, 6, 0, "smooth_sandstone");
        b.fill(-5, 7, -14, 5, 7, 0, "sandstone_wall");
        b.fill(-4, 7, -13, 4, 7, -1, "air");
        b.dome(0, 6, -7, 4, "white_concrete");
        b.set(0, 11, -7, "gold_block");
        b.set(0, 12, -7, "lightning_rod");
        // minaret
        b.fill(5, 10, 0, 7, 10, 2, "smooth_quartz_slab");
        b.fill(6, 0, 1, 6, 14, 1, "quartz_pillar");
        b.set(6, 15, 1, "gold_block");
        b.set(6, 16, 1, "lightning_rod");
        b.set(6, 11, 2, "lantern");
        // wudu: water for washing before prayer
        b.set(-3, 1, 2, "water_cauldron[level=3]");
        b.set(-2, 1, 2, "water_cauldron[level=3]");
        b.hang(-2, 5, -7);
        b.hang(2, 5, -7);
        return b.spot(0, 1, -11);
    }

    // ================================================================ synagogue

    private static Location synagogue(B b) {
        b.fill(-5, 0, -14, 5, 0, 0, "polished_diorite");
        b.shell("stone_bricks", 7, "quartz_pillar");
        b.fill(-5, 5, -14, 5, 7, -14, "smooth_quartz");
        for (int z : new int[]{-3, -7, -11}) {
            b.fill(-5, 2, z, -5, 5, z, "blue_stained_glass");
            b.fill(5, 2, z, 5, 5, z, "blue_stained_glass");
        }
        b.fill(-1, 4, 0, 1, 6, 0, "light_blue_stained_glass");
        b.door(0, "spruce_door");
        b.fill(-5, 8, -14, 5, 8, 0, "smooth_stone_slab");
        b.fill(-5, 9, -14, 5, 9, 0, "stone_brick_wall");
        b.fill(-4, 9, -13, 4, 9, -1, "air");
        // the ark on the front wall, the eternal light above it
        b.fill(-2, 1, -13, 2, 4, -13, "dark_oak_planks");
        b.fill(-1, 1, -13, 1, 3, -13, "chiseled_bookshelf[facing=south]");
        b.fill(-1, 4, -13, 1, 4, -13, "gold_block");
        b.set(-2, 5, -13, "white_candle[candles=3,lit=true]");
        b.set(2, 5, -13, "white_candle[candles=3,lit=true]");
        b.set(-2, 4, -13, "gold_block");
        b.set(2, 4, -13, "gold_block");
        b.set(0, 7, -12, "iron_chain");
        b.set(0, 6, -12, "lantern[hanging=true]");
        // bimah in the middle
        b.fill(-2, 1, -8, 2, 1, -6, "spruce_slab[type=top]");
        b.set(0, 2, -7, "lectern[facing=north]");
        b.fill(-2, 2, -8, 2, 2, -8, "spruce_fence");
        b.fill(-2, 2, -6, -1, 2, -6, "spruce_fence");
        b.fill(1, 2, -6, 2, 2, -6, "spruce_fence");
        // benches
        for (int z : new int[]{-2, -3, -4}) {
            b.fill(-4, 1, z, -2, 1, z, "spruce_stairs[facing=south]");
            b.fill(2, 1, z, 4, 1, z, "spruce_stairs[facing=south]");
        }
        b.fill(-4, 1, -9, -4, 1, -5, "spruce_stairs[facing=west]");
        b.fill(4, 1, -9, 4, 1, -5, "spruce_stairs[facing=east]");
        b.hang(-3, 7, -7);
        b.hang(3, 7, -7);
        return b.spot(0, 1, -11);
    }

    // ================================================================ mandir

    private static Location mandir(B b) {
        b.fill(-5, 0, -14, 5, 0, 0, "smooth_quartz");
        for (int z = -14; z <= 0; z++) for (int x = -5; x <= 5; x++) {
            if (((x + z) & 1) == 0) b.set(x, 0, z, "red_terracotta");
        }
        b.shell("cut_red_sandstone", 5, "red_sandstone");
        for (int z : new int[]{-3, -7}) {
            b.fill(-5, 2, z, -5, 3, z, "orange_stained_glass");
            b.fill(5, 2, z, 5, 3, z, "orange_stained_glass");
        }
        b.door(0, null);
        b.set(-2, 1, 1, "potted_orange_tulip");
        b.set(2, 1, 1, "potted_orange_tulip");
        b.fill(-5, 6, -14, 5, 6, 0, "smooth_red_sandstone");
        // inner sanctum
        b.fill(-3, 1, -10, 3, 5, -10, "red_sandstone");
        b.fill(-3, 1, -13, -3, 5, -10, "red_sandstone");
        b.fill(3, 1, -13, 3, 5, -10, "red_sandstone");
        b.fill(0, 1, -10, 0, 2, -10, "air");
        b.fill(-1, 1, -13, 1, 1, -13, "chiseled_red_sandstone");
        b.set(-1, 2, -13, "potted_orange_tulip");
        b.set(0, 2, -13, "orange_candle[candles=4,lit=true]");
        b.set(1, 2, -13, "potted_red_tulip");
        b.set(-2, 1, -12, "potted_poppy");
        b.set(2, 1, -12, "potted_dandelion");
        b.set(0, 5, -9, "bell[attachment=ceiling]");
        // shikhara: the tower over the sanctum
        int[] half = {3, 3, 2, 2, 1, 1, 0};
        for (int i = 0; i < half.length; i++) {
            int h = half[i];
            b.fill(-h, 7 + i, -11 - h, h, 7 + i, -11 + h, (i & 1) == 0 ? "cut_red_sandstone" : "red_terracotta");
        }
        b.set(0, 14, -11, "gold_block");
        b.set(0, 15, -11, "orange_banner");
        for (int z : new int[]{-3, -6}) {
            b.set(-4, 1, z, "orange_candle[candles=2,lit=true]");
            b.set(4, 1, z, "yellow_candle[candles=2,lit=true]");
        }
        b.hang(0, 5, -4);
        return b.spot(0, 1, -8);
    }

    // ================================================================ buddhist temple

    private static Location temple(B b) {
        b.fill(-5, 0, -14, 5, 0, 0, "spruce_planks");
        b.shell("white_terracotta", 5, "stripped_mangrove_log");
        for (int z : new int[]{-3, -7, -11}) {
            b.fill(-5, 2, z, -5, 3, z, "spruce_trapdoor[half=bottom,open=true,facing=east]");
            b.fill(5, 2, z, 5, 3, z, "spruce_trapdoor[half=bottom,open=true,facing=west]");
        }
        b.door(0, null);
        b.fill(-1, 5, 0, 1, 5, 0, "dark_oak_planks");
        // hipped roof, two tiers
        b.fill(-5, 6, -14, 5, 6, 0, "dark_oak_planks");
        for (int i = 0; i < 4; i++) b.ring(-6 + i, 6 + i, -15 + i, 6 - i, 1 - i, "deepslate_tile_stairs");
        b.fill(-2, 10, -11, 2, 10, -3, "dark_oak_planks");
        b.fill(-2, 11, -9, 2, 12, -5, "white_terracotta");
        b.fill(-2, 13, -9, 2, 13, -5, "dark_oak_planks");
        b.fill(-1, 14, -8, 1, 14, -6, "dark_oak_planks");
        b.set(0, 15, -7, "dark_oak_planks");
        for (int i = 0; i < 3; i++) b.ring(-3 + i, 13 + i, -10 + i, 3 - i, -4 - i, "deepslate_tile_stairs");
        b.set(0, 16, -7, "gold_block");
        b.set(0, 17, -7, "lantern");
        // cushions
        for (int z = -9; z <= -3; z += 2) for (int x = -3; x <= 3; x += 2) b.set(x, 1, z, "orange_carpet");
        // altar
        b.fill(-2, 1, -13, 2, 1, -13, "dark_oak_planks");
        b.set(-2, 2, -13, "potted_white_tulip");
        b.set(-1, 2, -13, "yellow_candle[candles=3,lit=true]");
        b.set(0, 2, -13, "potted_cherry_sapling");
        b.set(1, 2, -13, "yellow_candle[candles=3,lit=true]");
        b.set(2, 2, -13, "potted_white_tulip");
        // bell outside
        b.fill(-4, 1, 3, -4, 2, 3, "dark_oak_fence");
        b.fill(-2, 1, 3, -2, 2, 3, "dark_oak_fence");
        b.fill(-4, 3, 3, -2, 3, 3, "dark_oak_slab");
        b.set(-3, 2, 3, "bell[attachment=ceiling]");
        // garden
        b.fill(2, 0, 2, 4, 0, 4, "moss_block");
        b.set(3, 1, 3, "flowering_azalea");
        b.set(2, 1, 4, "moss_carpet");
        b.hang(-2, 5, -7);
        b.hang(2, 5, -7);
        return b.spot(0, 1, -11);
    }

    // ================================================================ builder

    /** Local coordinates: x across, y up from the floor, z negative into the building. */
    private static final class B {
        final World w;
        final int ox, oy, oz;

        B(Location entrance) {
            w = entrance.getWorld();
            ox = entrance.getBlockX();
            oy = entrance.getBlockY() - 1;
            oz = entrance.getBlockZ();
        }

        Block at(int x, int y, int z) {
            return w.getBlockAt(ox + x, oy + y, oz + z);
        }

        void set(int x, int y, int z, String data) {
            BlockData d = Bukkit.createBlockData("minecraft:" + data);
            at(x, y, z).setBlockData(d, false);
        }

        void fill(int x1, int y1, int z1, int x2, int y2, int z2, String data) {
            BlockData d = Bukkit.createBlockData("minecraft:" + data);
            for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
                for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                    for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++)
                        at(x, y, z).setBlockData(d, false);
        }

        /** Clears the plot and fills in a foundation underneath it. */
        void prepare() {
            fill(-8, 1, -17, 8, 22, 5, "air");
            for (int x = -7; x <= 7; x++) {
                for (int z = -16; z <= 4; z++) {
                    at(x, 0, z).setType(Material.GRASS_BLOCK, false);
                    for (int y = -1; y >= -12; y--) {
                        Block blk = at(x, y, z);
                        if (blk.getType().isSolid()) break;
                        blk.setType(Material.STONE, false);
                    }
                }
            }
        }

        /** Four walls (and corner posts) from y 1 to height. */
        void shell(String wall, int height, String posts) {
            fill(-5, 1, 0, 5, height, 0, wall);
            fill(-5, 1, -14, 5, height, -14, wall);
            fill(-5, 1, -14, -5, height, 0, wall);
            fill(5, 1, -14, 5, height, 0, wall);
            for (int x : new int[]{-5, 5}) for (int z : new int[]{-14, 0}) fill(x, 1, z, x, height, z, posts);
            fill(-5, height + 1, -14, 5, height + 1, 0, wall);
        }

        void door(int x, String door) {
            fill(x, 1, 0, x, 2, 0, "air");
            if (door != null) {
                set(x, 1, 0, door + "[facing=south,half=lower]");
                set(x, 2, 0, door + "[facing=south,half=upper]");
            }
        }

        void hang(int x, int y, int z) {
            set(x, y + 1, z, "iron_chain");
            set(x, y, z, "lantern[hanging=true]");
        }

        /** A ring of stairs facing outward, x1..x2 by z1..z2 (z2 is the front). */
        void ring(int x1, int y, int z1, int x2, int z2, String stairs) {
            // A stair's tall side is its "facing" side, so each edge faces the middle.
            fill(x1, y, z1, x2, y, z1, stairs + "[facing=south]");
            fill(x1, y, z2, x2, y, z2, stairs + "[facing=north]");
            fill(x1, y, z1 + 1, x1, y, z2 - 1, stairs + "[facing=east]");
            fill(x2, y, z1 + 1, x2, y, z2 - 1, stairs + "[facing=west]");
        }

        void dome(int cx, int baseY, int cz, int r, String block) {
            for (int x = -r; x <= r; x++)
                for (int y = 0; y <= r; y++)
                    for (int z = -r; z <= r; z++) {
                        double d = Math.sqrt(x * x + y * y + z * z);
                        if (d <= r + 0.5 && d > r - 0.6) set(cx + x, baseY + y, cz + z, block);
                    }
        }

        Location spot(int x, int y, int z) {
            Location l = at(x, y, z).getLocation();
            l.setYaw(0); // facing south, toward the door
            return l;
        }
    }
}
