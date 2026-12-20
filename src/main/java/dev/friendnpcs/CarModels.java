package dev.friendnpcs;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * What each friend drives, built out of block displays. Every model is in blocks, with the car's
 * centre on the ground at 0,0,0 and the nose pointing +Z. The driver sits at about (0, 0.8, -0.4)
 * and their eyes end up about 1.8 above the ground, so roofs are thick enough to hide their head.
 */
final class CarModels {

    private CarModels() {}

    /** One box of a car. tiltDeg tips it around its bottom-front edge (negative leans the top back). */
    record Box(Material m, float x0, float y0, float z0, float x1, float y1, float z1, float tiltDeg, boolean glow) {
        static Box of(Material m, double x0, double y0, double z0, double x1, double y1, double z1) {
            return new Box(m, (float) x0, (float) y0, (float) z0, (float) x1, (float) y1, (float) z1, 0f, false);
        }

        Box glowing() {
            return new Box(m, x0, y0, z0, x1, y1, z1, tiltDeg, true);
        }

        Box tilted(float deg) {
            return new Box(m, x0, y0, z0, x1, y1, z1, deg, glow);
        }
    }

    /** Little things each car does while you drive it. */
    enum Quirk { BACKFIRE, STALLS, UNDERGLOW, MOO, HOTBOX }

    record Spec(String friend, String name, NamedTextColor nameColor, Items.Kind key, double speed, double step,
                Material defaultColor, double halfW, double height, double halfL, double exhaustX, double exhaustZ,
                Quirk quirk, Function<Material, List<Box>> model) {
    }

    private static final Material BLACK = Material.BLACK_CONCRETE;
    private static final Material CHROME = Material.IRON_BLOCK;
    private static final Material PLASTIC = Material.GRAY_CONCRETE;
    private static final Material TINT = Material.GRAY_STAINED_GLASS;
    private static final Material GLASS = Material.LIGHT_BLUE_STAINED_GLASS;
    private static final Material HEADLIGHT = Material.SEA_LANTERN;
    private static final Material TAILLIGHT = Material.REDSTONE_BLOCK;

    static final List<Spec> ALL = List.of(
            new Spec("derek", "Derek's Mustang", NamedTextColor.YELLOW, Items.Kind.MUSTANG_FOB, 0.42, 1.25,
                    Material.YELLOW_CONCRETE, 1.0, 1.4, 2.2, 0.52, -2.25, Quirk.BACKFIRE, CarModels::mustang),
            new Spec("alex", "Alex's Civic", NamedTextColor.GREEN, Items.Kind.CIVIC_FOB, 0.40, 1.0,
                    Material.BLUE_CONCRETE, 1.0, 1.85, 2.3, 0.0, -2.3, Quirk.STALLS, CarModels::civic),
            new Spec("luke", "Luke's CR-V", NamedTextColor.AQUA, Items.Kind.CRV_KEY, 0.36, 1.25,
                    Material.BLACK_CONCRETE, 1.05, 2.15, 2.3, 0.6, -2.3, Quirk.UNDERGLOW, CarModels::crv),
            new Spec("cooper", "Cooper's Truck", NamedTextColor.GOLD, Items.Kind.TRUCK_KEY, 0.34, 1.6,
                    Material.WHITE_CONCRETE, 1.0, 2.7, 2.55, 0.6, -2.6, Quirk.MOO, CarModels::truck),
            new Spec("landon", "Landon's Soul", NamedTextColor.LIGHT_PURPLE, Items.Kind.SOUL_KEY, 0.35, 1.0,
                    Material.LIME_CONCRETE, 1.0, 1.95, 2.0, 0.5, -2.05, Quirk.HOTBOX, CarModels::soul));

    static Spec of(String friend) {
        for (Spec s : ALL) if (s.friend().equals(friend)) return s;
        return null;
    }

    // ---------------------------------------------------------------- helpers

    private static void mirror(List<Box> l, Material m, double xIn, double xOut, double y0, double z0, double y1, double z1) {
        l.add(Box.of(m, -xOut, y0, z0, -xIn, y1, z1));
        l.add(Box.of(m, xIn, y0, z0, xOut, y1, z1));
    }

    private static void glowPair(List<Box> l, Material m, double xIn, double xOut, double y0, double z0, double y1, double z1) {
        l.add(Box.of(m, -xOut, y0, z0, -xIn, y1, z1).glowing());
        l.add(Box.of(m, xIn, y0, z0, xOut, y1, z1).glowing());
    }

    /** Four wheels (sides at +-xOut, width w, height h) and hubcaps. */
    private static void wheels(List<Box> l, double xOut, double w, double h, double front0, double front1,
                               double rear0, double rear1) {
        for (double[] z : new double[][]{{front0, front1}, {rear0, rear1}}) {
            mirror(l, BLACK, xOut - w, xOut, 0, z[0], h, z[1]);
            double mid = (z[0] + z[1]) / 2, r = (z[1] - z[0]) * 0.25;
            mirror(l, CHROME, xOut, xOut + 0.02, h * 0.28, mid - r, h * 0.72, mid + r);
        }
    }

    private static void seat(List<Box> l, Material m, double back) {
        l.add(Box.of(m, -0.6, 0.7, back + 0.15, 0.6, 0.8, back + 0.8));
        l.add(Box.of(m, -0.6, 0.8, back, 0.6, 1.3, back + 0.15));
    }

    // ---------------------------------------------------------------- Derek: yellow convertible Mustang

    static List<Box> mustang(Material body) {
        List<Box> l = new ArrayList<>();
        l.add(Box.of(body, -0.9, 0.25, -2.0, 0.9, 0.7, 2.0));
        l.add(Box.of(body, -0.9, 0.7, 0.6, 0.9, 0.9, 2.0));            // hood
        l.add(Box.of(body, -0.9, 0.7, -2.0, 0.9, 0.95, -0.9));         // rear deck
        mirror(l, body, 0.75, 0.9, 0.7, -0.9, 0.95, 0.6);              // doors
        l.add(Box.of(BLACK, -0.2, 0.9, 1.0, 0.2, 1.0, 1.5));           // hood scoop
        Material stripe = body == BLACK ? Material.WHITE_CONCRETE : BLACK;
        mirror(l, stripe, 0.1, 0.25, 0.9, 0.6, 0.91, 2.0);              // racing stripes
        mirror(l, stripe, 0.1, 0.25, 0.95, -2.0, 0.96, -0.9);
        seat(l, Material.RED_WOOL, -0.9);
        l.add(Box.of(BLACK, -0.75, 0.7, 0.45, 0.75, 0.95, 0.6));       // dashboard
        l.add(Box.of(BLACK, -0.15, 0.95, 0.38, 0.15, 1.2, 0.42));      // steering wheel
        l.add(Box.of(GLASS, -0.85, 0.95, 0.6, 0.85, 1.35, 0.64).tilted(-25f));
        mirror(l, BLACK, 0.55, 0.65, 0.95, -1.9, 1.1, -1.85);          // spoiler posts
        l.add(Box.of(BLACK, -0.9, 1.1, -2.0, 0.9, 1.15, -1.75));       // spoiler
        l.add(Box.of(CHROME, -0.9, 0.25, 2.0, 0.9, 0.4, 2.1));
        l.add(Box.of(CHROME, -0.9, 0.25, -2.1, 0.9, 0.4, -2.0));
        l.add(Box.of(BLACK, -0.5, 0.4, 2.0, 0.5, 0.65, 2.03));         // grille
        glowPair(l, HEADLIGHT, 0.55, 0.8, 0.45, 2.0, 0.62, 2.05);
        glowPair(l, TAILLIGHT, 0.5, 0.85, 0.5, -2.05, 0.65, -2.0);
        mirror(l, CHROME, 0.45, 0.6, 0.25, -2.2, 0.35, -2.0);          // exhausts
        wheels(l, 0.95, 0.25, 0.55, 1.05, 1.6, -1.6, -1.05);
        return l;
    }

    // ---------------------------------------------------------------- Alex: blue Civic, the newest one, in its sporty spec
    // Low fastback, wide fenders, big wing, three exhausts in the middle, red trim. He still stalls it.

    static List<Box> civic(Material body) {
        Material red = Material.RED_CONCRETE;
        List<Box> l = new ArrayList<>();
        l.add(Box.of(body, -0.92, 0.22, -2.1, 0.92, 0.65, 2.15));
        l.add(Box.of(body, -0.92, 0.65, 0.7, 0.92, 0.8, 2.15));        // long hood
        l.add(Box.of(BLACK, -0.25, 0.8, 1.25, 0.25, 0.83, 1.7));       // hood vent
        l.add(Box.of(body, -0.92, 0.65, -2.1, 0.92, 0.95, -1.8));      // trunk
        mirror(l, body, 0.82, 0.92, 0.65, -1.8, 0.95, 0.7);            // doors
        for (double[] z : new double[][]{{1.0, 1.7}, {-1.65, -0.95}}) {
            mirror(l, body, 0.92, 0.99, 0.4, z[0], 0.68, z[1]);        // wide fenders
        }
        mirror(l, BLACK, 0.9, 0.97, 0.22, -0.95, 0.3, 1.0);            // side skirts
        mirror(l, red, 0.97, 0.975, 0.26, -0.95, 0.29, 1.0);           // red pinstripe
        // fastback glasshouse
        mirror(l, BLACK, 0.82, 0.9, 0.95, 0.45, 1.45, 0.7);            // blacked-out A pillars
        mirror(l, TINT, 0.84, 0.87, 0.95, -1.35, 1.42, 0.45);          // side windows
        mirror(l, body, 0.82, 0.9, 0.95, -1.75, 1.3, -1.35);           // C pillars
        l.add(Box.of(TINT, -0.85, 0.82, 0.68, 0.85, 1.9, 0.72).tilted(-56f));   // raked windscreen
        l.add(Box.of(body, -0.86, 1.45, -1.0, 0.86, 1.83, -0.15));     // low roof
        l.add(Box.of(TINT, -0.82, 0.95, -1.84, 0.82, 1.95, -1.8).tilted(62f));  // long fastback glass
        // the wing
        mirror(l, BLACK, 0.48, 0.56, 0.95, -2.02, 1.22, -1.92);        // swan-neck posts
        l.add(Box.of(BLACK, -0.95, 1.22, -2.14, 0.95, 1.28, -1.82));
        mirror(l, BLACK, 0.95, 0.98, 1.12, -2.14, 1.32, -1.82);        // end plates
        // front
        l.add(Box.of(BLACK, -0.95, 0.2, 2.15, 0.95, 0.26, 2.3));       // splitter
        l.add(Box.of(red, -0.95, 0.2, 2.3, 0.95, 0.24, 2.32));         // red lip
        l.add(Box.of(BLACK, -0.6, 0.3, 2.15, 0.6, 0.56, 2.18));        // honeycomb grille
        l.add(Box.of(red, -0.06, 0.58, 2.15, 0.06, 0.64, 2.19));       // red badge
        glowPair(l, HEADLIGHT, 0.45, 0.86, 0.6, 2.1, 0.67, 2.16);      // slim LED headlights
        // back
        l.add(Box.of(TAILLIGHT, -0.9, 0.8, -2.12, 0.9, 0.86, -2.1).glowing()); // light bar
        glowPair(l, TAILLIGHT, 0.6, 0.9, 0.7, -2.12, 0.86, -2.1);
        l.add(Box.of(BLACK, -0.62, 0.22, -2.15, 0.62, 0.32, -2.1));    // diffuser
        for (double x : new double[]{-0.19, 0.0, 0.19}) {
            l.add(Box.of(CHROME, x - 0.07, 0.25, -2.25, x + 0.07, 0.37, -2.1)); // three exhausts
        }
        // inside
        seat(l, Material.RED_WOOL, -0.95);                             // red bucket seats
        l.add(Box.of(BLACK, -0.8, 0.65, 0.5, 0.8, 0.92, 0.7));         // dashboard
        l.add(Box.of(BLACK, -0.15, 0.92, 0.42, 0.15, 1.17, 0.46));
        wheels(l, 0.97, 0.24, 0.52, 1.1, 1.6, -1.55, -1.05);
        for (double z : new double[]{1.35, -1.3}) {
            mirror(l, red, 0.73, 0.75, 0.3, z - 0.08, 0.42, z + 0.08); // red brake calipers
        }
        return l;
    }

    // ---------------------------------------------------------------- Luke: black CR-V

    static List<Box> crv(Material body) {
        List<Box> l = new ArrayList<>();
        l.add(Box.of(body, -0.95, 0.3, -2.2, 0.95, 0.85, 2.2));
        mirror(l, PLASTIC, 0.95, 0.96, 0.3, -2.2, 0.45, 2.2);          // cladding
        l.add(Box.of(body, -0.95, 0.85, 0.9, 0.95, 1.05, 2.2));        // hood
        mirror(l, body, 0.85, 0.95, 0.85, -2.2, 1.15, 0.9);            // sides
        l.add(Box.of(body, -0.95, 0.85, -2.2, 0.95, 1.25, -2.0));      // tailgate
        l.add(Box.of(TINT, -0.8, 1.25, -2.2, 0.8, 1.72, -2.12));       // rear window
        mirror(l, body, 0.85, 0.95, 1.15, 0.75, 1.75, 0.85);           // pillars
        mirror(l, body, 0.85, 0.95, 1.15, -0.3, 1.75, -0.2);
        mirror(l, body, 0.8, 0.95, 1.15, -2.2, 1.75, -2.0);
        mirror(l, TINT, 0.88, 0.91, 1.15, -2.0, 1.75, 0.75);
        l.add(Box.of(TINT, -0.9, 1.05, 0.9, 0.9, 1.8, 0.94).tilted(-28f));
        l.add(Box.of(body, -0.95, 1.7, -2.2, 0.95, 2.1, 0.6));         // roof
        mirror(l, CHROME, 0.7, 0.75, 2.1, -1.9, 2.15, 0.3);            // roof rails
        seat(l, Material.GRAY_WOOL, -0.75);
        l.add(Box.of(PLASTIC, -0.85, 0.85, 0.7, 0.85, 1.1, 0.9));
        l.add(Box.of(BLACK, -0.15, 1.1, 0.62, 0.15, 1.35, 0.66));
        l.add(Box.of(CHROME, -0.6, 0.6, 2.2, 0.6, 0.85, 2.23));        // grille
        l.add(Box.of(PLASTIC, -0.95, 0.3, 2.2, 0.95, 0.55, 2.28));
        l.add(Box.of(PLASTIC, -0.95, 0.3, -2.28, 0.95, 0.55, -2.2));
        glowPair(l, HEADLIGHT, 0.6, 0.9, 0.75, 2.2, 0.9, 2.24);
        glowPair(l, TAILLIGHT, 0.8, 0.95, 0.9, -2.24, 1.4, -2.2);
        mirror(l, CHROME, 0.5, 0.7, 0.3, -2.35, 0.4, -2.2);
        glowPair(l, Material.MAGENTA_STAINED_GLASS, 0.96, 0.98, 0.3, -1.0, 0.34, 1.0); // RGB underglow, obviously
        wheels(l, 1.0, 0.25, 0.62, 1.15, 1.8, -1.8, -1.15);
        return l;
    }

    // ---------------------------------------------------------------- Cooper: a boxy old road-trip station wagon
    // Long flat roof, upright tailgate, round lights, chrome bumpers, rust, a junkyard door, and a
    // roof rack loaded with fuel cans, a spare and (it's Cooper) a hay bale.

    static List<Box> truck(Material body) {
        Material rust = Material.BROWN_TERRACOTTA, rust2 = Material.ORANGE_TERRACOTTA;
        Material junkDoor = Material.SMOOTH_SANDSTONE;
        List<Box> l = new ArrayList<>();
        l.add(Box.of(body, -0.95, 0.3, -2.4, 0.95, 0.9, 2.4));
        l.add(Box.of(body, -0.95, 0.9, 1.1, 0.95, 1.05, 2.4));         // long flat hood
        mirror(l, body, 0.85, 0.95, 0.9, -2.4, 1.3, 1.1);              // sides
        l.add(Box.of(junkDoor, -0.96, 0.4, 0.1, -0.95, 1.3, 1.05));    // the replacement door
        l.add(Box.of(body, -0.95, 0.9, -2.4, 0.95, 1.3, -2.3));        // tailgate
        // boxy glasshouse
        mirror(l, GLASS, 0.88, 0.91, 1.3, -2.3, 1.75, 1.0);            // long side windows
        for (double z : new double[]{1.0, 0.0, -1.25, -2.4}) {
            mirror(l, body, 0.85, 0.95, 1.3, z, 1.75, z + 0.1);        // pillars
        }
        l.add(Box.of(GLASS, -0.85, 1.05, 1.1, 0.85, 1.75, 1.14).tilted(-15f)); // upright windscreen
        l.add(Box.of(GLASS, -0.8, 1.3, -2.4, 0.8, 1.75, -2.37));       // tailgate window
        l.add(Box.of(body, -0.95, 1.75, -2.4, 0.95, 2.1, 1.1));        // long flat roof
        // roof rack and the stuff on it
        mirror(l, BLACK, 0.72, 0.8, 2.1, -2.25, 2.17, 0.95);
        for (double z : new double[]{-2.0, -0.6, 0.75}) l.add(Box.of(BLACK, -0.8, 2.17, z, 0.8, 2.21, z + 0.08));
        l.add(Box.of(Material.RED_CONCRETE, 0.25, 2.21, 0.3, 0.6, 2.6, 0.55));    // fuel cans
        l.add(Box.of(Material.RED_CONCRETE, 0.25, 2.21, -0.05, 0.6, 2.6, 0.2));
        l.add(Box.of(Material.GREEN_CONCRETE, -0.6, 2.21, 0.3, -0.25, 2.6, 0.55)); // water
        l.add(Box.of(BLACK, -0.65, 2.21, -1.0, 0.05, 2.36, -0.3));     // spare tyre
        l.add(Box.of(CHROME, -0.4, 2.36, -0.75, -0.2, 2.37, -0.55));
        l.add(Box.of(Material.HAY_BLOCK, 0.1, 2.21, -2.1, 0.75, 2.71, -1.3)); // farm stuff
        // rust
        mirror(l, rust, 0.95, 0.955, 0.35, -1.9, 0.6, -1.3);
        mirror(l, rust2, 0.95, 0.955, 0.3, 1.6, 0.5, 2.0);
        l.add(Box.of(rust, 0.5, 1.05, 2.0, 0.8, 1.055, 2.35));
        l.add(Box.of(rust2, -0.7, 1.3, -2.405, -0.4, 1.5, -2.4));
        // front and back
        l.add(Box.of(BLACK, -0.55, 0.55, 2.4, 0.55, 0.95, 2.43));      // flat grille
        glowPair(l, HEADLIGHT, 0.6, 0.85, 0.62, 2.4, 0.88, 2.44);      // round-ish lights
        l.add(Box.of(CHROME, -1.0, 0.3, 2.4, 1.0, 0.5, 2.55));         // chrome bumpers
        l.add(Box.of(CHROME, -1.0, 0.3, -2.55, 1.0, 0.5, -2.4));
        glowPair(l, TAILLIGHT, 0.7, 0.95, 0.6, -2.43, 0.95, -2.4);
        l.add(Box.of(CHROME, -0.08, 0.25, -2.75, 0.08, 0.35, -2.55));  // tow hitch
        l.add(Box.of(CHROME, 0.5, 0.3, -2.6, 0.7, 0.42, -2.4));        // exhaust
        mirror(l, BLACK, 0.7, 0.95, 0.05, -1.25, 0.4, -1.2);           // mud flaps
        // inside
        seat(l, Material.BROWN_WOOL, -0.5);
        l.add(Box.of(PLASTIC, -0.85, 0.9, 0.9, 0.85, 1.15, 1.1));
        l.add(Box.of(BLACK, -0.17, 1.15, 0.8, 0.17, 1.4, 0.84));
        wheels(l, 0.98, 0.25, 0.6, 1.3, 1.95, -1.95, -1.3);
        return l;
    }

    // ---------------------------------------------------------------- Landon: lime green Kia Soul (the box)

    static List<Box> soul(Material body) {
        List<Box> l = new ArrayList<>();
        l.add(Box.of(body, -0.9, 0.25, -1.9, 0.9, 0.75, 1.9));
        l.add(Box.of(body, -0.9, 0.75, 1.1, 0.9, 0.95, 1.9));          // short hood
        mirror(l, body, 0.8, 0.9, 0.75, -1.9, 1.05, 1.1);              // sides
        l.add(Box.of(body, -0.9, 0.75, -1.9, 0.9, 1.1, -1.8));         // hatch
        l.add(Box.of(TINT, -0.75, 1.1, -1.9, 0.75, 1.6, -1.85));       // rear window
        mirror(l, BLACK, 0.8, 0.9, 1.05, 0.95, 1.6, 1.05);             // black pillars
        mirror(l, BLACK, 0.75, 0.9, 1.05, -1.9, 1.6, -1.8);
        mirror(l, TINT, 0.83, 0.86, 1.05, -1.8, 1.6, 0.95);
        l.add(Box.of(TINT, -0.85, 0.95, 1.1, 0.85, 1.7, 1.14).tilted(-25f));
        l.add(Box.of(BLACK, -0.9, 1.6, -1.9, 0.9, 1.95, 0.85));        // black roof (two-tone)
        l.add(Box.of(Material.PINK_WOOL, 0.1, 1.42, 0.45, 0.2, 1.52, 0.55)); // fuzzy dice
        l.add(Box.of(Material.WHITE_WOOL, 0.22, 1.4, 0.45, 0.32, 1.5, 0.55));
        seat(l, Material.PINK_WOOL, -0.85);
        l.add(Box.of(BLACK, -0.8, 0.75, 0.85, 0.8, 1.0, 1.1));
        l.add(Box.of(BLACK, -0.15, 1.0, 0.77, 0.15, 1.25, 0.81));
        l.add(Box.of(BLACK, -0.6, 0.4, 1.9, 0.6, 0.65, 1.93));
        l.add(Box.of(PLASTIC, -0.9, 0.25, 1.9, 0.9, 0.4, 1.98));
        l.add(Box.of(PLASTIC, -0.9, 0.25, -1.98, 0.9, 0.4, -1.9));
        glowPair(l, HEADLIGHT, 0.55, 0.85, 0.65, 1.9, 0.85, 1.94);
        glowPair(l, TAILLIGHT, 0.75, 0.9, 0.8, -1.94, 1.5, -1.9);
        l.add(Box.of(CHROME, 0.4, 0.25, -2.05, 0.55, 0.35, -1.9));
        wheels(l, 0.92, 0.22, 0.5, 0.95, 1.45, -1.45, -0.95);
        return l;
    }
}
