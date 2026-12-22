package dev.friendnpcs;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Rotatable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Where a finisher happens. Nobody is scared of the field they were already standing in, so the friend takes them
 * somewhere that's theirs: a sealed hall high above, 21 blocks across and 31 tall, with no daylight in it. Same
 * world, so there's no loading screen. The hall gets worse as the scene goes on.
 *
 * Every friend's hall has its own floor plan, not just its own blocks: Luke's server room is a square box that corrupts, Alex's
 * casino a round roulette wheel, Derek's a street the neighbours watch from their windows, Cooper's a gabled barn
 * with something looking through the planks, Landon's the inside of a phone, the Honey Keeper's a six-sided hive
 * that seals itself, and Jacked Pig's an eight-sided cage with a crowd.
 */
final class FinisherStage {

    /** Half the width of the whole thing, and how high the ceiling is over the floor. */
    static final int R = 13, H = 31;

    private record Cell(int x, int y, int z) {
    }

    private final World w;
    private final TempBuild build;
    private final String who;
    private final int cx, cy, cz, turn;
    private final Random rng = new Random(7);
    /** What changes while they're in here, in the order it changes. */
    private final List<Cell> slow = new ArrayList<>();
    private final List<Cell> lights = new ArrayList<>();
    private int done;

    private FinisherStage(World w, String who, int cx, int cy, int cz, float yaw) {
        this.w = w;
        this.who = who;
        this.cx = cx;
        this.cy = cy;
        this.cz = cz;
        this.turn = Math.floorMod(Math.round(yaw / 90f), 4);
        this.build = new TempBuild(w);
    }

    /** Builds a friend's hall above this spot, or null if there's no room under the build limit. */
    static FinisherStage above(Location at, String who) {
        World w = at.getWorld();
        int x = at.getBlockX(), z = at.getBlockZ(), top = at.getBlockY();
        for (int dx = -R; dx <= R; dx++) {
            for (int dz = -R; dz <= R; dz++) top = Math.max(top, w.getHighestBlockYAt(x + dx, z + dz));
        }
        int floor = Math.max(top + 24, Math.min(200, w.getMaxHeight() - H - 4));
        if (floor + H + 1 >= w.getMaxHeight()) return null;
        FinisherStage s = new FinisherStage(w, who, x, floor, z, at.getYaw());
        s.raise();
        return s;
    }

    /** The middle of the floor, facing the far wall. */
    Location middle() {
        return new Location(w, cx + 0.5, cy, cz + 0.5, turn * 90f, 0);
    }

    void undo() {
        build.undo();
    }

    // ================================================================ placing

    /** In the hall's own directions: z is ahead of them as they arrive, x is to their left. */
    private void set(int x, int y, int z, BlockData d) {
        int a = x, b = z;
        for (int k = 0; k < turn; k++) {
            int t = a;
            a = -b;
            b = t;
        }
        build.set(cx + a, cy + y, cz + b, d);
    }

    private void set(Cell c, Material m) {
        set(c.x, c.y, c.z, m.createBlockData());
    }

    private void set(int x, int y, int z, Material m) {
        set(x, y, z, m.createBlockData());
    }

    private BlockFace turned(int dx, int dz) {
        for (int k = 0; k < turn; k++) {
            int t = dx;
            dx = -dz;
            dz = t;
        }
        for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST}) {
            if (f.getModX() == dx && f.getModZ() == dz) return f;
        }
        return BlockFace.SOUTH;
    }

    private static double noise(int a, int b, int c) {
        long h = a * 73428767L ^ b * 912931L ^ c * 42317861L;
        h = (h ^ (h >>> 13)) * 1274126177L;
        return ((h ^ (h >>> 16)) & 0xFFFF) / 65536.0;
    }

    private void raise() {
        for (int x = -R; x <= R; x++) {
            for (int z = -R; z <= R; z++) {
                for (int y = -1; y <= H; y++) {
                    Material m = switch (who) {
                        case "luke" -> luke(x, y, z);
                        case "alex" -> alex(x, y, z);
                        case "derek" -> derek(x, y, z);
                        case "cooper" -> cooper(x, y, z);
                        case HoneyKeeper.ID -> honey(x, y, z);
                        case JackedPig.ID -> pig(x, y, z);
                        default -> landon(x, y, z);
                    };
                    if (m != null) set(x, y, z, m);
                }
            }
        }
        switch (who) {
            case "luke" -> dressLuke();
            case "alex" -> dressAlex();
            case "derek" -> dressDerek();
            case "cooper" -> dressCooper();
            case HoneyKeeper.ID -> dressHoney();
            case JackedPig.ID -> dressPig();
            default -> dressLandon();
        }
    }

    /** Called every tick they're in here. {@code p} runs 0 to 1 over the scene. */
    void tick(int i, double p) {
        switch (who) {
            case "luke" -> {
                spread(p * 0.55, c -> set(c, ((c.x >> 1) + (c.y >> 1) + (c.z >> 1) & 1) == 0 ? Material.MAGENTA_CONCRETE : Material.BLACK_CONCRETE));
                if (i % 5 == 0) for (int k = 0; k < 9; k++) blink(lights.get(rng.nextInt(lights.size())), rng.nextBoolean());
            }
            case "alex" -> ball(i, p);
            case "derek" -> {
                if (i % 20 == 0 || i % 20 == 13) heart(i % 20 == 0);
                spread(p * 1.1, c -> window(c, true));
            }
            case "cooper" -> spread(p, c -> {
                eye(c.x, c.y, c.z);
                eye(c.x == -12 || c.x == 12 ? c.x : c.x + 2, c.y, c.x == -12 || c.x == 12 ? c.z + 2 : c.z);
            });
            case HoneyKeeper.ID -> spread(p, c -> set(c, noise(c.x, c.y, c.z) < 0.5 ? Material.HONEY_BLOCK : Material.HONEYCOMB_BLOCK));
            case JackedPig.ID -> spread(p, c -> set(c, Material.MAGMA_BLOCK));
            default -> {
                if (i % 12 == 0) screens(i / 12);
            }
        }
    }

    private void spread(double share, java.util.function.Consumer<Cell> step) {
        int want = (int) Math.min(slow.size(), slow.size() * share);
        for (int k = 0; done < want && k < 60; k++) step.accept(slow.get(done++));
    }

    /** Orders cells so they spread out from a few places instead of appearing at random. */
    private void creep(List<Cell> cells, List<Cell> from) {
        cells.sort(Comparator.comparingDouble(c -> {
            double best = 1e9;
            for (Cell f : from) best = Math.min(best, Math.hypot(Math.hypot(c.x - f.x, c.y - f.y), c.z - f.z));
            return best + noise(c.x >> 1, c.y >> 1, c.z >> 1) * 4;
        }));
        slow.addAll(cells);
    }

    // ================================================================ Luke: a server room that's failing

    private Material luke(int x, int y, int z) {
        int a = Math.abs(x), b = Math.abs(z);
        if (y == -1) return a % 6 == 3 && b % 6 == 3 ? Material.SEA_LANTERN : x % 3 == 0 || z % 3 == 0 ? Material.CYAN_CONCRETE : Material.BLACK_CONCRETE;
        if (y == H) return a == 6 || b == 6 ? Material.CYAN_CONCRETE : Material.BLACK_CONCRETE;
        if (a < 12 && b < 12) return null;
        if (a == R || b == R) return Material.BLACK_CONCRETE;
        int u = a == 12 ? z : x;
        if (a == 12 && b == 12) return Material.CYAN_CONCRETE;
        if (Math.floorMod(u, 4) == 2) return Material.BLACK_CONCRETE; // between the racks
        if (y % 10 == 9) return Material.CYAN_CONCRETE;
        if (y % 3 == 2) return Material.GRAY_CONCRETE;
        double n = noise(u, y, a == 12 ? x : z * 3);
        return n < 0.17 ? Material.REDSTONE_LAMP : n < 0.36 ? Material.OBSERVER : n < 0.6 ? Material.POLISHED_DEEPSLATE : Material.DEEPSLATE_TILES;
    }

    private void dressLuke() {
        List<Cell> walls = new ArrayList<>();
        for (int x = -12; x <= 12; x++) {
            for (int z = -12; z <= 12; z++) {
                boolean edge = Math.abs(x) == 12 || Math.abs(z) == 12;
                if (!edge) {
                    if (noise(x, 3, z) < 0.12 && Math.hypot(x, z) > 7) { // cables
                        int down = 6 + (int) (noise(x, 9, z) * 12);
                        for (int y = H - 1; y > H - down; y--) set(x, y, z, noise(x, 5, z) < 0.3 ? Material.CYAN_WOOL : Material.BLACK_WOOL);
                    }
                    walls.add(new Cell(x, -1, z));
                    continue;
                }
                for (int y = 0; y < H; y++) {
                    Material m = luke(x, y, z);
                    if (m == Material.REDSTONE_LAMP) {
                        Cell c = new Cell(x, y, z);
                        lights.add(c);
                        blink(c, noise(x, y, z + 50) < 0.6);
                    } else if (m == Material.OBSERVER) {
                        Directional d = (Directional) Material.OBSERVER.createBlockData();
                        d.setFacing(Math.abs(x) == 12 ? turned(-Integer.signum(x), 0) : turned(0, -Integer.signum(z)));
                        set(x, y, z, d);
                    }
                    walls.add(new Cell(x, y, z));
                }
            }
        }
        creep(walls, List.of(new Cell(4, 7, 12), new Cell(-12, 14, 3), new Cell(12, 3, -6), new Cell(-5, 20, -12), new Cell(9, -1, 9)));
    }

    private void blink(Cell c, boolean on) {
        for (int k = 0; k < done; k++) if (slow.get(k).equals(c)) return; // already gone
        Lightable l = (Lightable) Material.REDSTONE_LAMP.createBlockData();
        l.setLit(on);
        set(c.x, c.y, c.z, l);
    }

    // ================================================================ Alex: standing on the wheel

    private static final int[][] SEVEN = {{1, 1, 1, 1}, {0, 0, 0, 1}, {0, 0, 1, 0}, {0, 0, 1, 0}, {0, 1, 0, 0}, {0, 1, 0, 0}};

    private Material alex(int x, int y, int z) {
        double r = Math.hypot(x, z), a = Math.atan2(z, x);
        if (r > 13.4) return null;
        int wedge = Math.floorMod((int) Math.floor(a / (Math.PI * 2) * 18 + 0.5), 18);
        if (y == -1) {
            if (r < 1.6) return Material.GOLD_BLOCK;
            if (r < 2.8) return Material.SHROOMLIGHT;
            if (r < 9.4) return wedge == 4 ? Material.EMERALD_BLOCK : wedge % 2 == 0 ? Material.RED_CONCRETE : Material.BLACK_CONCRETE;
            return r < 10.5 ? Material.GOLD_BLOCK : Material.POLISHED_BLACKSTONE;
        }
        if (y == H) return Material.BLACK_CONCRETE;
        if (r < 11.4) {
            if (y == 28 && r > 6 && r < 7.6) return wedge % 3 == 0 ? Material.SHROOMLIGHT : Material.GOLD_BLOCK; // chandelier
            return null;
        }
        boolean pillar = Math.floorMod((int) Math.round(Math.toDegrees(a)), 30) < 7;
        if (r >= 12.4) return pillar ? Material.POLISHED_BLACKSTONE : y > 2 && y < 11 ? (noise(x, y, z) < 0.35 ? Material.SHROOMLIGHT : Material.MAGMA_BLOCK) : Material.RED_NETHER_BRICKS;
        if (pillar) return y % 8 == 7 ? Material.GOLD_BLOCK : Material.GILDED_BLACKSTONE;
        if (y > 2 && y < 11) return null; // hell, through the arches
        return y == 11 || y == 2 || y == 24 ? Material.GOLD_BLOCK : y > 24 ? Material.BLACK_CONCRETE : Material.RED_NETHER_BRICKS;
    }

    private void dressAlex() {
        for (int n = -1; n <= 1; n++) { // the machine, over the far wall
            for (int x = -3; x <= 3; x++) {
                for (int y = 0; y < 10; y++) {
                    boolean frame = Math.abs(x) == 3 || y == 0 || y == 9;
                    int c = 2 - x - 1 + 1, row = 7 - y;
                    boolean ink = row >= 0 && row < 6 && c >= 0 && c < 4 && SEVEN[row][c] == 1;
                    set(n * 6 + x, 13 + y, 10, frame ? Material.GOLD_BLOCK : ink ? Material.RED_CONCRETE : Material.SEA_LANTERN);
                }
            }
        }
        List<Cell> rim = new ArrayList<>();
        for (int x = -11; x <= 11; x++) {
            for (int z = -11; z <= 11; z++) {
                double r = Math.hypot(x, z);
                if (r >= 9.4 && r < 10.5) rim.add(new Cell(x, -1, z));
            }
        }
        rim.sort(Comparator.comparingDouble(c -> Math.atan2(c.z, c.x)));
        lights.addAll(rim);
    }

    private double ball;
    private int ballAt = -1;

    /** It comes round faster and faster. */
    private void ball(int i, double p) {
        ball += 0.35 + p * 1.6;
        int at = (int) ball % lights.size();
        if (at == ballAt) return;
        for (int k = 0; k < 3 && ballAt >= 0; k++) set(lights.get((ballAt + k) % lights.size()), Material.GOLD_BLOCK);
        ballAt = at;
        for (int k = 0; k < 3; k++) set(lights.get((at + k) % lights.size()), Material.SEA_LANTERN);
    }

    // ================================================================ Derek: the street outside, and everyone's up

    private static final String[] HEART = {
            "..ppp...ppp..",
            ".ppppp.ppppp.",
            "pppppp.pppppp",
            "ppppp.ppppppp",
            "pppppp.pppppp",
            ".pppp.pppppp.",
            "..pppp.pppp..",
            "...pp.pppp...",
            "....pp.pp....",
            ".....ppp.....",
            "......p......"};

    private Material derek(int x, int y, int z) {
        int a = Math.abs(x), b = Math.abs(z);
        if (y == -1) {
            if (a == 5) return b % 6 == 3 ? Material.SEA_LANTERN : Material.WHITE_CONCRETE;
            if (a == 0 && Math.floorMod(z, 5) < 3) return Material.YELLOW_CONCRETE;
            if (a > 9) return Material.SMOOTH_STONE;
            return noise(x, 0, z) < 0.25 ? Material.COAL_BLOCK : noise(x, 1, z) < 0.5 ? Material.GRAY_CONCRETE : Material.BLACK_CONCRETE;
        }
        if (y == H) return Material.BLACK_CONCRETE;
        if (a == R || b == R) return Material.BLACK_CONCRETE;
        if (a < 12 && b < 12) return null;
        int u = a == 12 ? z : x;
        if (z == 12 && y > 6 && y < 22) return Material.BLACK_CONCRETE; // the sign goes here
        if (y % 5 == 4) return Material.POLISHED_BLACKSTONE_BRICKS;
        if (y > 4 && (y % 5 == 1 || y % 5 == 2) && Math.floorMod(u, 5) >= 1 && Math.floorMod(u, 5) <= 2) return Material.GRAY_CONCRETE;
        return y > 26 ? Material.BLACK_CONCRETE : a == 12 ? Material.BRICKS : Material.DEEPSLATE_BRICKS;
    }

    private void dressDerek() {
        heart(true);
        for (int z : new int[]{-8, 0, 8}) { // street lamps
            for (int side : new int[]{-1, 1}) {
                for (int y = 0; y < 8; y++) set(side * 10, y, z, Material.POLISHED_BLACKSTONE);
                set(side * 9, 8, z, Material.POLISHED_BLACKSTONE);
                set(side * 10, 8, z, Material.POLISHED_BLACKSTONE);
                set(side * 8, 8, z, Material.POLISHED_BLACKSTONE);
                set(side * 8, 7, z, z == 0 ? Material.BLACK_CONCRETE : Material.OCHRE_FROGLIGHT); // one never works
            }
        }
        for (int s = 0; s < 3; s++) {
            for (int y = 5; y < 26; y++) {
                for (int u = -11; u <= 10; u++) {
                    if (y % 5 != 1 || Math.floorMod(u, 5) != 1) continue;
                    Cell c = s == 0 ? new Cell(u, y, -12) : s == 1 ? new Cell(-12, y, u) : new Cell(12, y, u);
                    slow.add(c);
                }
            }
        }
        Collections.shuffle(slow, rng);
        while (done < 5) window(slow.get(done++), true);
    }

    /** A light goes on, and somebody's stood in it. */
    private void window(Cell c, boolean on) {
        boolean side = Math.abs(c.x) == 12;
        for (int u = 0; u < 2; u++) {
            for (int v = 0; v < 2; v++) {
                boolean head = u == 1 && v == 0 && noise(c.x, c.y, c.z) < 0.6;
                set(side ? c.x : c.x + u, c.y + v, side ? c.z + u : c.z, !on || head ? Material.BLACK_CONCRETE : Material.OCHRE_FROGLIGHT);
            }
        }
    }

    private void heart(boolean beat) {
        for (int r = 0; r < HEART.length; r++) {
            for (int c = 0; c < 13; c++) {
                if (HEART[r].charAt(c) == 'p') set(c - 6, 20 - r, 12, beat ? Material.PEARLESCENT_FROGLIGHT : Material.MAGENTA_CONCRETE);
            }
        }
    }

    // ================================================================ Cooper: the barn, and what's round the back of it

    private static final String[] GRIN = {
            "..o.............o..",
            ".ooo...........ooo.",
            "ooooo.........ooooo",
            ".ooooo.......ooooo.",
            "...................",
            ".........o.........",
            "........ooo........",
            "...................",
            "o.................o",
            "ooo..o..o.o..o..ooo",
            ".ooooooooooooooooo.",
            "..ooo.ooo.ooo.ooo..",
            "....o..ooooo..o...."};

    private static int roof(int y) {
        return y < 15 ? 12 : Math.max(1, 12 - (y - 14) * 2 / 3);
    }

    private Material cooper(int x, int y, int z) {
        int a = Math.abs(x), b = Math.abs(z), half = roof(y);
        if (a > half + 1) return null;
        if (y == -1) return noise(x, 0, z) < 0.3 ? Material.HAY_BLOCK : noise(x, 2, z) < 0.4 ? Material.ROOTED_DIRT : noise(x, 4, z) < 0.5 ? Material.COARSE_DIRT : Material.PODZOL;
        if (y == H) return Material.DARK_OAK_PLANKS;
        if (a == half + 1 || b == R) return Material.BLACK_CONCRETE; // the night
        if (a < half && b < 12) return b % 8 == 0 && (y == 15 && a < 12 || a == half - 1 && y > 15) && a > 7 ? Material.STRIPPED_DARK_OAK_WOOD : null;
        int u = b == 12 ? x : z;
        if (Math.floorMod(u, 8) == 0) return Material.DARK_OAK_WOOD;
        if (y == 8 || y == 15) return Material.STRIPPED_DARK_OAK_WOOD;
        if (y > 0 && y < 24 && Math.floorMod(u, 4) == 2 && noise(u, y / 5, b) < 0.7) return null; // a plank's missing
        return noise(u, y / 7, a) < 0.4 ? Material.SPRUCE_PLANKS : Material.DARK_OAK_PLANKS;
    }

    private void dressCooper() {
        for (int r = 0; r < GRIN.length; r++) { // somebody carved the doors
            for (int c = 0; c < 19; c++) {
                int x = c - 9, y = 21 - r;
                if (Math.abs(x) < roof(y)) set(x, y, 12, GRIN[r].charAt(c) == 'o' ? Material.SHROOMLIGHT : Material.DARK_OAK_PLANKS);
            }
        }
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) for (int y = 0; y < 3 - Math.max(x, z) + 1; y++) set(sx * (11 - x), y, sz * (11 - z), Material.HAY_BLOCK);
                for (int y = 20; y > 12; y--) set(sx * 6, y, sz * 7, Material.IRON_CHAIN);
                BlockData lantern = Material.SOUL_LANTERN.createBlockData();
                if (lantern instanceof org.bukkit.block.data.type.Lantern l) l.setHanging(true);
                set(sx * 6, 12, sz * 7, lantern);
                for (int y = 21; y <= H; y++) if (6 < roof(y)) set(sx * 6, y, sz * 7, Material.IRON_CHAIN);
            }
        }
        for (int side = 0; side < 3; side++) {
            for (int u = -10; u <= 8; u += 4) {
                for (int y = 2; y < 14; y += 2) slow.add(side == 0 ? new Cell(u, y, -12) : new Cell(side == 1 ? -12 : 12, y, u));
            }
        }
        Collections.shuffle(slow, rng);
        while (slow.size() > 44) slow.removeLast();
    }

    private void eye(int x, int y, int z) {
        if (Math.abs(x) > 12 || Math.abs(z) > 12) return;
        Directional d = (Directional) Material.JACK_O_LANTERN.createBlockData();
        d.setFacing(Math.abs(x) == 12 ? turned(-Integer.signum(x), 0) : turned(0, -Integer.signum(z)));
        set(x, y, z, d);
    }

    // ================================================================ Landon: inside the phone

    private static final Material[] POST = {Material.PINK_CONCRETE, Material.LIGHT_BLUE_CONCRETE, Material.PURPLE_CONCRETE,
            Material.LIME_CONCRETE, Material.YELLOW_CONCRETE, Material.ORANGE_CONCRETE};
    private static final String[] EYE = {
            "...kkkkkkk...",
            ".kkwwwwwwwkk.",
            "kwwwwpppwwwwk",
            "kwwwppkppwwwk",
            "kwwwppkppwwwk",
            "kwwwwpppwwwwk",
            ".kkwwwwwwwkk.",
            "...kkkkkkk..."};

    private Material landon(int x, int y, int z) {
        int a = Math.abs(x), b = Math.abs(z);
        if (y == -1) {
            boolean heart = Math.pow(x * x / 20.0 + z * z / 20.0 - 1, 3) - x * x / 20.0 * z * z * z / 90.0 <= 0;
            return heart ? Material.PINK_CONCRETE : a == 10 || b == 10 ? Material.PEARLESCENT_FROGLIGHT : Material.BLACK_CONCRETE;
        }
        if (y == H || a == R || b == R) return Material.BLACK_CONCRETE;
        if (a < 12 && b < 12) return null;
        if (a >= 11 && b >= 11) return a == 12 && b == 12 ? Material.BLACK_CONCRETE : y % 6 == 3 ? Material.VERDANT_FROGLIGHT : Material.BLACK_CONCRETE;
        return Material.BLACK_CONCRETE;
    }

    private void dressLandon() {
        screens(0);
        for (int x = -3; x <= 3; x++) for (int z = -1; z <= 1; z++) set(x, H - 1, z, x == 2 && z == 0 ? Material.SEA_LANTERN : Material.BLACK_CONCRETE); // front camera
    }

    /** Four walls of feed, scrolling. The eyes don't scroll. */
    private void screens(int step) {
        for (int side = 0; side < 4; side++) {
            boolean open = step % 9 != 8 || side != step / 9 % 4; // one of them blinks
            for (int y = 1; y < H - 1; y++) {
                int row = y + step, post = Math.floorDiv(row, 7) * 4 + side, in = Math.floorMod(row, 7);
                for (int u = -10; u <= 10; u++) {
                    Material m = in == 0 ? Material.BLACK_CONCRETE : POST[(int) (noise(post, 3, 1) * POST.length)];
                    if (in == 1 && u > -9 && u < -9 + 6 + noise(post, 1, 1) * 9) m = Material.WHITE_CONCRETE; // caption
                    if (in >= 3 && in <= 4 && Math.abs(u - 8) < 1) m = Material.RED_CONCRETE; // like
                    if (in == 6 && u % 2 == 0) m = Material.BLACK_CONCRETE;
                    int er = 18 - y, ec = u + 6;
                    if (er >= 0 && er < EYE.length && ec >= 0 && ec < 13 && EYE[er].charAt(ec) != '.') {
                        char e = open ? EYE[er].charAt(ec) : 'k';
                        m = e == 'k' ? Material.BLACK_CONCRETE : e == 'w' ? Material.SEA_LANTERN : Material.MAGENTA_CONCRETE;
                    }
                    switch (side) {
                        case 0 -> set(u, y, 12, m);
                        case 1 -> set(-12, y, u, m);
                        case 2 -> set(u, y, -12, m);
                        default -> set(12, y, u, m);
                    }
                }
            }
        }
    }

    // ================================================================ the Honey Keeper: a cell with your name on it

    private static double hex(int x, int z) {
        double s = 0.8660254;
        return Math.max(Math.abs(z), Math.max(Math.abs(x * s + z * 0.5), Math.abs(x * s - z * 0.5)));
    }

    private static double comb(int y) {
        return y < 17 ? 11 : 11 - (y - 17) * 0.42;
    }

    private Material honey(int x, int y, int z) {
        double d = hex(x, z), in = comb(y);
        if (d > in + 2.4 && y >= 0 || d > 13.4) return null;
        if (y == -1) return Math.round(d) % 4 == 3 ? Material.OCHRE_FROGLIGHT : Math.round(d) % 2 == 0 ? Material.HONEYCOMB_BLOCK : Material.ORANGE_CONCRETE;
        if (y == H) return Material.HONEYCOMB_BLOCK;
        if (d < in) return null;
        if (d >= in + 1.2 || Math.abs(x) == R) return Material.BROWN_CONCRETE;
        return cell(x, y, z) ? (noise(cellId(x, z), y / 4, 5) < 0.2 ? Material.OCHRE_FROGLIGHT : Material.BLACK_CONCRETE) : Material.HONEYCOMB_BLOCK;
    }

    /** How far along whichever of the six walls this is. */
    private static int along(int x, int z) {
        double s = 0.8660254, a = Math.abs(z), b = Math.abs(x * s + z * 0.5), c = Math.abs(x * s - z * 0.5);
        return a >= b && a >= c ? x : z * (x > 0 ? 1 : -1) + 20;
    }

    private static int cellId(int x, int z) {
        return Math.floorDiv(along(x, z), 4) + (z > 0 ? 40 : 0) + (x > 0 ? 100 : 0);
    }

    private static boolean cell(int x, int y, int z) {
        int row = Math.floorDiv(y, 4), u = Math.floorMod(along(x, z) + (row % 2 == 0 ? 0 : 2), 4), v = Math.floorMod(y, 4);
        return v != 0 && u != 0;
    }

    private void dressHoney() {
        List<Cell> open = new ArrayList<>();
        for (int x = -R; x <= R; x++) {
            for (int z = -R; z <= R; z++) {
                for (int y = 0; y < H; y++) if (honey(x, y, z) == Material.BLACK_CONCRETE) open.add(new Cell(x, y, z));
                double d = hex(x, z);
                if (d > 7 && d < 10.5 && noise(x, 8, z) < 0.09) { // hanging off the roof
                    int top = 17 + (int) ((11 - d) / 0.42), low = top - 3 - (int) (noise(x, 6, z) * 9);
                    for (int y = Math.min(H - 1, top + 2); y > low; y--) set(x, y, z, y < low + 3 ? Material.OCHRE_FROGLIGHT : Material.HONEYCOMB_BLOCK);
                }
            }
        }
        // she seals them from the roof down
        open.sort(Comparator.comparingDouble(c -> -c.y + noise(cellId(c.x, c.z), c.y / 4, 2) * 14));
        slow.addAll(open);
    }

    // ================================================================ Jacked Pig: a cage, and a crowd

    private static double oct(int x, int z) {
        return Math.max(Math.max(Math.abs(x), Math.abs(z)), (Math.abs(x) + Math.abs(z)) / 1.4142);
    }

    private Material pig(int x, int y, int z) {
        double d = oct(x, z);
        if (d > 13) return null;
        if (y == -1) return d < 3.5 ? Material.RED_NETHER_BRICKS : d < 4.6 ? Material.SHROOMLIGHT : d > 10.4 && d < 11.4 ? Material.GILDED_BLACKSTONE : noise(x, 0, z) < 0.3 ? Material.CRACKED_POLISHED_BLACKSTONE_BRICKS : Material.POLISHED_BLACKSTONE_BRICKS;
        if (y == H) return Material.BLACKSTONE;
        if (d < 10.4) return null;
        if (y < 11) {
            if (d > 12.3) return y == 10 || y % 4 == 3 && (x + z & 3) == 0 ? Material.SHROOMLIGHT : Material.BLACKSTONE; // the crowd, lit from behind
            if (d < 11.4) return (x + z & 1) == 0 ? Material.IRON_CHAIN : y == 5 ? Material.IRON_BLOCK : null; // the cage
            return y % 4 == 0 ? Material.POLISHED_BLACKSTONE : null; // the stands
        }
        if (y == 11 || y == 26) return Material.GILDED_BLACKSTONE;
        return d > 11.4 ? Material.BLACKSTONE : y > 26 ? Material.POLISHED_BLACKSTONE : Material.POLISHED_BLACKSTONE_BRICKS;
    }

    private void dressPig() {
        for (int x = -12; x <= 12; x++) {
            for (int z = -12; z <= 12; z++) {
                double d = oct(x, z);
                if (d >= 11.4 && d <= 12.3) {
                    for (int y = 1; y < 10; y += 4) {
                        if (noise(x, y, z) > 0.75) continue;
                        Rotatable head = (Rotatable) Material.PIGLIN_HEAD.createBlockData();
                        head.setRotation(toMiddle(x, z));
                        set(x, y, z, head);
                    }
                }
                if (d < 10.4) { // cracks run out from where the weight comes down
                    double a = Math.atan2(z, x), r = Math.hypot(x, z);
                    for (int k = 0; k < 9; k++) {
                        double line = k * Math.PI * 2 / 9 + Math.sin(r * 0.9 + k * 2) * 0.22;
                        if (Math.abs(Math.IEEEremainder(a - line, Math.PI * 2)) * r < 0.6 && r > 1) {
                            slow.add(new Cell(x, -1, z));
                            break;
                        }
                    }
                }
            }
        }
        slow.sort(Comparator.comparingDouble(c -> Math.hypot(c.x, c.z)));
        for (int side = 0; side < 4; side++) { // plates the size of a house
            for (int u = -6; u <= 6; u++) {
                for (int v = -6; v <= 6; v++) {
                    double r = Math.hypot(u, v);
                    if (r > 6.3) continue;
                    Material m = r < 1 ? Material.BLACK_CONCRETE : r < 2.2 ? Material.IRON_BLOCK : r > 5.2 ? Material.RED_CONCRETE : r > 3.4 && r < 4.3 ? Material.GRAY_CONCRETE : Material.BLACK_CONCRETE;
                    int y = 18 + v;
                    if (Math.abs(u) > 5) continue;
                    switch (side) {
                        case 0 -> set(u, y, 10, m);
                        case 1 -> set(-10, y, u, m);
                        case 2 -> set(u, y, -10, m);
                        default -> set(10, y, u, m);
                    }
                }
            }
        }
        for (int k = 0; k < 4; k++) {
            int x = k < 2 ? 7 : -7, z = k % 2 == 0 ? 7 : -7;
            for (int y = H - 1; y > 15; y--) set(x, y, z, Material.IRON_CHAIN);
            set(x, 15, z, Material.SHROOMLIGHT);
        }
    }

    private BlockFace toMiddle(int x, int z) {
        int a = -x, b = -z;
        for (int k = 0; k < turn; k++) {
            int t = a;
            a = -b;
            b = t;
        }
        BlockFace[] sixteen = {BlockFace.SOUTH, BlockFace.SOUTH_SOUTH_WEST, BlockFace.SOUTH_WEST, BlockFace.WEST_SOUTH_WEST, BlockFace.WEST,
                BlockFace.WEST_NORTH_WEST, BlockFace.NORTH_WEST, BlockFace.NORTH_NORTH_WEST, BlockFace.NORTH, BlockFace.NORTH_NORTH_EAST,
                BlockFace.NORTH_EAST, BlockFace.EAST_NORTH_EAST, BlockFace.EAST, BlockFace.EAST_SOUTH_EAST, BlockFace.SOUTH_EAST, BlockFace.SOUTH_SOUTH_EAST};
        return sixteen[Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(-a, b)) / 22.5), 16)];
    }
}
