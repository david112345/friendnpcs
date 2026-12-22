package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Bee;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Villager;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The part of a finisher that isn't standing in a room: they get thrown somewhere, and everyone has their own
 * somewhere. Luke's is a cable that lags (the only tunnel: keep it that way), Alex's a roulette wheel with them for a
 * ball, Derek's a motorway the wrong way, Cooper's a corn maze at night, Landon's a feed, the Honey Keeper's a cell in
 * his comb while the days go by outside, and Jacked Pig's is several walls.
 *
 * It all happens high above where they stood (same world, so there's no loading screen): the victim hangs still
 * and the scenery does the moving. Each piece gets one long teleport that the client glides along by itself, so even a
 * hundred pieces at 50 blocks a second cost next to nothing and look smooth. Their head is their own except
 * for the moments worth seeing ({@link Finishers.Scene#look}).
 */
final class FinisherRide {

    enum Kind {
        CABLE(150), WHEEL(130), ROAD(166), CORN(172), FEED(150), CELL(150), WALLS(140);

        final int ticks;

        Kind(int ticks) {
            this.ticks = ticks;
        }
    }

    /** How far off scenery appears, how far behind it goes before it's taken away. */
    private final double far = 76, behind = 20;
    private static final int GRACE = 8; // ticks for the scene to show up before it starts moving

    static Kind of(String friend) {
        return switch (friend) {
            case "luke" -> Kind.CABLE;
            case "alex" -> Kind.WHEEL;
            case "derek" -> Kind.ROAD;
            case "cooper" -> Kind.CORN;
            case HoneyKeeper.ID -> Kind.CELL;
            case JackedPig.ID -> Kind.WALLS;
            default -> Kind.FEED;
        };
    }

    private final Finishers.Scene s;
    private final Kind kind;
    private final Location home;      // where they hang (feet)
    private final Vector fwd, right;  // the way they're flying
    private final Vector up = new Vector(0, 1, 0);
    private final float yaw;
    private final double phase = ThreadLocalRandom.current().nextDouble(10);
    private final List<Piece> pieces = new ArrayList<>();
    private LivingEntity face;

    /** Something in the ride. {@code from}/{@code to}/{@code born}/{@code ticks} say where it is along its glide. */
    private static final class Piece {
        final Entity e;
        int dies;
        Location from, to;
        int born, ticks;
        double line = Double.NaN, end; // where on the bend it was laid, and how far ahead it stops (behind them, so negative)

        Piece(Entity e, int dies) {
            this.e = e;
            this.dies = dies;
        }
    }

    /**
     * A block or sign in the ride. It never really leaves the player: the server only shows people things inside their view
     * distance, so anything that started far down the line went unseen. It sits by them and is only drawn far away.
     */
    private static final class Drawn {
        final Vector3f shape; // the offset that centres it, before it's turned
        final Quaternionf turn;
        Location at;
        int glide;
        float leanX, leanY; // how far it follows the bend: sideways and up, per block forward

        Drawn(Vector3f shape, Quaternionf turn, Location at) {
            this.shape = shape;
            this.turn = turn;
            this.at = at;
        }
    }

    private final java.util.Map<Entity, Drawn> drawn = new java.util.HashMap<>();

    private Transformation pose(Drawn d, Vector3f scale) {
        Quaternionf q = new Quaternionf(d.turn);
        if (d.leanX != 0 || d.leanY != 0) {
            Vector v = fwd.clone().add(right.clone().multiply(d.leanX)).add(up.clone().multiply(d.leanY));
            q = new Quaternionf().rotationTo(vec(fwd), vec(v).normalize()).mul(d.turn);
        }
        Vector3f off = vec(d.at.toVector().subtract(at(0, 0, 0).toVector())).add(new Vector3f(d.shape).rotate(q));
        return new Transformation(off, q, scale, new Quaternionf());
    }

    private static Vector3f vec(Vector v) {
        return new Vector3f((float) v.getX(), (float) v.getY(), (float) v.getZ());
    }

    private void lean(Entity e, double x, double y) {
        Drawn d = drawn.get(e);
        if (d == null) return;
        d.leanX = (float) x;
        d.leanY = (float) y;
    }

    /** How long its next {@link #move} takes. */
    private void glide(Entity e, int ticks) {
        Drawn d = drawn.get(e);
        if (d != null) d.glide = ticks;
    }

    private void move(Entity e, Location to) {
        Drawn d = drawn.get(e);
        if (d == null || !(e instanceof Display b)) {
            e.teleport(to);
            return;
        }
        d.at = to;
        b.setInterpolationDelay(0);
        b.setInterpolationDuration(d.glide);
        b.setTransformation(pose(d, b.getTransformation().getScale()));
    }

    private FinisherRide(Finishers.Scene s, Kind kind, Location home) {
        this.s = s;
        this.kind = kind;
        this.home = home;
        this.yaw = home.getYaw();
        double a = Math.toRadians(yaw);
        fwd = new Vector(-Math.sin(a), 0, Math.cos(a));
        right = new Vector(-Math.cos(a), 0, -Math.sin(a));
    }

    /** Takes the victim up, runs the ride, puts them back exactly where they were, then carries on. */
    static void play(Finishers.Scene s, Kind kind, Runnable then) {
        Location before = s.leaveFor();
        World w = before.getWorld();
        int top = w.getHighestBlockYAt(before);
        Location home = new Location(w, before.getX(), Math.max(top + 40, 290), before.getZ(), s.player.getYaw(), 0);
        FinisherRide r = new FinisherRide(s, kind, home);
        s.portalRing(before.clone().add(0, 1, 0), new Vector(0, 1, 0), 2, Particle.REVERSE_PORTAL, Color.fromRGB(0xB84DFF));
        s.arrive(home);
        s.onEnd = r::clear;
        s.every(0, 1, kind.ticks, i -> {
            if (i == kind.ticks - 1) {
                r.clear();
                s.onEnd = null;
                s.comeBack(before);
                s.impact("slam");
                then.run();
                return;
            }
            s.suspendAt(home.clone().add(0, r.lift, 0));
            r.prune(i);
            switch (kind) {
                case CABLE -> r.cable(i);
                case WHEEL -> r.wheel(i);
                case ROAD -> r.road(i);
                case CORN -> r.corn(i);
                case FEED -> r.feed(i);
                case CELL -> r.cell(i);
                case WALLS -> r.walls(i);
            }
        });
    }

    private void prune(int i) {
        pieces.removeIf(p -> {
            if (i < p.dies) return false;
            p.e.remove();
            s.owned.remove(p.e);
            drawn.remove(p.e);
            return true;
        });
    }

    private void clear() {
        for (Piece p : pieces) p.e.remove();
        for (Piece p : pieces) s.owned.remove(p.e);
        pieces.clear();
        drawn.clear();
        for (Entity e : posts) e.remove();
        s.owned.removeAll(posts);
        posts.clear();
        if (face != null) {
            face.remove();
            s.owned.remove(face);
            face = null;
        }
        fov(0);
        s.player.resetPlayerTime();
        s.player.removePotionEffect(PotionEffectType.BLINDNESS);
        s.player.removePotionEffect(PotionEffectType.DARKNESS);
        s.player.stopSound(Sound.ITEM_ELYTRA_FLYING);
        s.player.stopSound(Sound.ENTITY_MINECART_INSIDE);
    }

    // ================================================================ what it's made of

    private Location at(double ahead, double side, double high) {
        // the middle of it all is the middle of the player
        Location l = home.clone().add(0, 0.9, 0).add(fwd.clone().multiply(ahead)).add(right.clone().multiply(side)).add(up.clone().multiply(high));
        l.setYaw(0);
        l.setPitch(0);
        return l;
    }

    /** Turns "right, up, forward" into this ride's directions, then rolls round the way they're facing. */
    private Quaternionf turned(double roll) {
        Vector z = right.clone().crossProduct(up);
        Quaternionf q = new Quaternionf().setFromNormalized(new org.joml.Matrix3f(
                new Vector3f((float) right.getX(), (float) right.getY(), (float) right.getZ()),
                new Vector3f((float) up.getX(), (float) up.getY(), (float) up.getZ()),
                new Vector3f((float) z.getX(), (float) z.getY(), (float) z.getZ())));
        return q.rotateZ((float) roll);
    }

    private BlockDisplay slab(Location l, Material m, double sx, double sy, double sz, double ox, double oy, double roll, int light) {
        return slab(l, m, sx, sy, sz, ox, oy, roll, light, 0, 0);
    }

    private BlockDisplay slab(Location l, Material m, double sx, double sy, double sz, double ox, double oy, double roll, int light,
                              double leanX, double leanY) {
        Drawn at = new Drawn(new Vector3f((float) (ox - sx / 2), (float) (oy - sy / 2), (float) (-sz / 2)), turned(roll), l);
        at.leanX = (float) leanX;
        at.leanY = (float) leanY;
        BlockDisplay d = l.getWorld().spawn(at(0, 0, 0), BlockDisplay.class, e -> {
            e.setBlock(m.createBlockData());
            e.setBrightness(new Display.Brightness(light, light));
            e.setViewRange(4f);
            e.setPersistent(false);
            e.setTransformation(pose(at, new Vector3f((float) sx, (float) sy, (float) sz)));
        });
        s.own(d);
        drawn.put(d, at);
        return d;
    }

    // ================================================================ the bend

    /**
     * The line the ride follows, by distance: a piece laid at distance {@code c} sits this far off to the side when it's
     * {@link #far} away and slides in as it comes. Everything reads the same line, so there's nothing to step or gap, and each
     * piece leans to point at the next.
     */
    private double swayX, swayY, waveX, waveY, straightFrom = Double.MAX_VALUE, straightOver = 1;
    /** How far they've gone, and how far down the line it's been built. */
    private double travel, laid;

    private double lineX(double c) {
        return Math.sin(c * waveX + phase) * swayX * straight(c);
    }

    private double lineY(double c) {
        return Math.sin(c * waveY + phase * 2) * swayY * straight(c);
    }

    private double straight(double c) {
        double k = Math.max(0, Math.min(1, (c - straightFrom) / straightOver));
        return 1 - k * k * (3 - 2 * k);
    }

    private void line(double swayX, double waveX, double swayY, double waveY) {
        this.swayX = swayX;
        this.waveX = waveX;
        this.swayY = swayY;
        this.waveY = waveY;
    }

    /** Which way the line points at {@code c} when that spot is {@code d} blocks off. */
    private double leanX(double c, double d) {
        return (lineX(c + 0.5) - lineX(c - 0.5)) * d / far + lineX(c) / far;
    }

    private double leanY(double c, double d) {
        return (lineY(c + 0.5) - lineY(c - 0.5)) * d / far + lineY(c) / far;
    }

    /** A piece of the line itself, {@code depth} away now and laid at distance {@code c}. */
    private void lay(int now, double speed, double c, Material m, double sx, double sy, double sz, double ox, double oy, double roll, int light) {
        double x = lineX(c) * depth / far, y = lineY(c) * depth / far;
        BlockDisplay d = slab(at(depth, x, y), m, sx, sy, sz, ox, oy, roll, light, leanX(c, depth), leanY(c, depth));
        fly(now, d, speed, 0, 0, x, y);
        Piece p = pieces.getLast();
        p.line = c;
        p.end = depth - speed * p.ticks;
    }

    /** Lays more line until it reaches as far as they can see. */
    private void extend(double step, java.util.function.DoubleConsumer piece) {
        if (laid == 0 && travel == 0) laid = -behind + step;
        while (laid - travel < far) {
            depth = laid - travel;
            piece.accept(laid);
            laid += step;
        }
        depth = far;
    }

    /**
     * Sends a piece from {@code (bx, by)} off to the side far ahead, past the player at {@code (x, y)}, and on behind.
     * The client draws the whole trip itself from a single update.
     */
    private void fly(int now, Entity e, double speed, double x, double y, double bx, double by) {
        int ticks = Math.max(2, Math.min(58, (int) Math.ceil((depth + behind) / speed)));
        double end = depth - speed * ticks; // exactly this fast, so neighbours stay neighbours
        glide(e, ticks);
        Piece p = new Piece(e, now + ticks + 2);
        p.from = drawn.get(e).at;
        double k = end / Math.max(1, depth);
        p.to = depth < 1 ? at(end, x, y) : at(end, x + (bx - x) * k, y + (by - y) * k);
        p.born = now + 1;
        p.ticks = ticks;
        pieces.add(p);
        // the tick after it appears, or there's nothing on their screen to glide yet
        s.after(1, () -> {
            if (!e.isValid() || frozen) return;
            if (!Double.isNaN(p.line)) lean(e, leanX(p.line, p.end), leanY(p.line, p.end));
            move(e, p.to);
        });
    }

    /** Where new pieces appear: {@link #far}, except when the first stretch is laid out all at once. */
    private double depth = 76;
    private boolean frozen;

    /** Luke's connection: everything stops dead where it is on their screen. */
    private void freeze(int now) {
        frozen = true;
        for (Piece p : pieces) if (p.to != null) glide(p.e, 0);
        s.after(1, () -> {
            for (Piece p : pieces) {
                if (p.to == null) continue;
                double k = Math.max(0, Math.min(1, (now + 1 - p.born) / (double) p.ticks));
                p.from = p.from.clone().add(p.to.clone().subtract(p.from).toVector().multiply(k));
                if (!Double.isNaN(p.line)) {
                    double d = p.line - travel;
                    lean(p.e, leanX(p.line, d), leanY(p.line, d));
                }
                move(p.e, p.from);
                p.dies = Integer.MAX_VALUE;
            }
        });
    }

    /** ...and catches up, faster than before. */
    private void thaw(int now, double speed) {
        for (Piece p : pieces) {
            if (p.to == null) continue;
            carryOn(p, now, speed);
            p.dies = now + p.ticks + 2;
            glide(p.e, p.ticks);
        }
        s.after(1, () -> {
            frozen = false;
            for (Piece p : pieces) {
                if (p.to == null || !p.e.isValid()) continue;
                if (!Double.isNaN(p.line)) lean(p.e, leanX(p.line, p.end), leanY(p.line, p.end));
                move(p.e, p.to);
            }
        });
    }

    private void carryOn(Piece p, int now, double speed) {
        Vector left = p.to.toVector().subtract(p.from.toVector());
        double dist = left.length();
        p.ticks = Math.max(1, Math.min(58, (int) Math.ceil(dist / speed)));
        if (dist > 0.01) {
            p.to = p.from.clone().add(left.multiply(speed * p.ticks / dist));
            p.end -= speed * p.ticks - dist;
        }
        p.born = now + 1;
    }

    /** Everything already on its way speeds up without missing a beat (the client glides on from wherever it's drawn). */
    private void faster(int now, double speed) {
        for (Piece p : pieces) {
            if (p.to == null || !p.e.isValid()) continue;
            double k = Math.max(0, Math.min(1, (now + 1 - p.born) / (double) p.ticks));
            p.from = p.from.clone().add(p.to.toVector().subtract(p.from.toVector()).multiply(k));
            carryOn(p, now, speed);
            p.dies = now + p.ticks + 2;
            glide(p.e, p.ticks);
            s.after(1, () -> {
                if (!p.e.isValid()) return;
                if (!Double.isNaN(p.line)) lean(p.e, leanX(p.line, p.end), leanY(p.line, p.end));
                move(p.e, p.to);
            });
        }
    }

    /** Turns them to a point down the line. */
    private void lookAhead(double ahead, int ticks) {
        Location l = at(ahead, 0, 0.6);
        s.look(() -> l, ticks);
    }

    /** Wider view the faster it goes, like sprinting. */
    private void fov(double amount) {
        AttributeInstance a = s.player.getAttribute(Attribute.MOVEMENT_SPEED);
        if (a == null) return;
        NamespacedKey key = new NamespacedKey(s.pluginRef, "finisher_ride");
        a.removeModifier(key);
        if (amount > 0) a.addTransientModifier(new AttributeModifier(key, amount, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
    }

    private void wind(int i, float pitch) {
        if (i % 12 == 0) s.player.playSound(s.player, Sound.ITEM_ELYTRA_FLYING, 0.7f, pitch);
        if (i % 5 == 0) s.player.playSound(s.player, Sound.ENTITY_BREEZE_SHOOT, 0.35f, pitch * 0.6f);
        // streaks past their head
        for (int k = 0; k < 5; k++) {
            double a = rng().nextDouble(Math.PI * 2), r = rng().nextDouble(1.6, 3.6);
            Vector v = fwd.clone().multiply(-1);
            s.w.spawnParticle(Particle.END_ROD, at(rng().nextDouble(8, 22), Math.cos(a) * r, Math.sin(a) * r), 0,
                    v.getX(), v.getY(), v.getZ(), 1.6);
        }
    }

    private static ThreadLocalRandom rng() {
        return ThreadLocalRandom.current();
    }

    // ================================================================ Luke: a cable, and his connection

    private int rings;

    /**
     * Luke's cable, from the inside: twelve strands running the whole way down, so there's no pattern of hoops to see the joins in.
     * Short overlapping lengths take the bends, and data goes past as rings of light.
     */
    private void cable(int i, double speed, double c) {
        int n = rings++;
        double radius = 5.2, step = 4.2;
        boolean pulse = n % 9 == 0;
        for (int k = 0; k < 12; k++) {
            Material m = pulse ? Material.SEA_LANTERN : k % 6 == 0 ? Material.LIGHT_BLUE_CONCRETE : k % 3 == 0 ? Material.CYAN_CONCRETE
                    : k % 3 == 1 ? Material.BLACK_CONCRETE : Material.GRAY_CONCRETE;
            lay(i, speed, c, m, 2 * radius * Math.tan(Math.PI / 12) + 0.35, 0.5, step + 1.6,
                    0, -radius - (pulse ? 0 : 0.05), k * Math.PI / 6, pulse ? 15 : k % 6 == 0 ? 15 : 10);
        }
    }

    /** Something big coming down the middle that only just misses. */
    private void nearMiss(int i, double speed) {
        double a = rng().nextDouble(Math.PI * 2), r = 2.4;
        double x = lineX(travel + far), y = lineY(travel + far); // down the pipe, not through its wall
        BlockDisplay d = slab(at(far, x, y), Material.OBSERVER, 1.9, 1.9, 1.9, 0, 0, a, 15);
        fly(i, d, speed * 1.12, Math.cos(a) * r, Math.sin(a) * r, x, y);
        s.after((int) (far / (speed * 1.12)), () -> {
            s.player.playSound(s.player, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.4f, 0.5f);
            s.player.playSound(s.player, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 0.7f);
            s.glitchWhip(0, 0);
        });
    }

    private void cable(int i) {
        int len = kind.ticks;
        if (i == 0) {
            s.impact("rift");
            s.sayFriend(line("sending you to my server", "you're a packet now. go", "get in the cable"));
            s.riser(40);
            fov(1.2);
            line(22, 0.022, 17, 0.017);
            lookAhead(20, 16);
        }
        double speed = i < 50 ? 1.8 : i < 100 ? 2.4 : 3.1; // up to 62 blocks a second
        // measured to match the pieces: nothing moves from the tick it freezes to the tick it catches up
        if (i > 0 && !(i > 42 && i <= 56) && !(i > 90 && i <= 104)) travel += speed;
        for (int lag : new int[]{42, 90}) {
            if (i == lag) {
                freeze(i);
                fov(0);
                s.silence(14);
                s.player.stopSound(Sound.ITEM_ELYTRA_FLYING);
                s.player.playSound(s.player, Sound.BLOCK_NOTE_BLOCK_BIT, 1.5f, 0.5f);
                s.neonFlash(lag == 42 ? "ping: 999" : "ping: 4,812", "connection unstable", Finishers.Scene.NEON_CYAN, 600);
            }
            if (i == lag + 14) {
                thaw(i, lag == 42 ? 2.4 : 3.1);
                fov(lag == 42 ? 2.2 : 3.5);
                s.impact("braaam");
                s.glitchWhip(0, 0);
            }
        }
        if (frozen) {
            if (i % 2 == 0) s.player.playSound(s.player, Sound.BLOCK_NOTE_BLOCK_BIT, 0.8f, 0.5f);
            return;
        }
        if (i < len - 24) extend(4.2, c -> cable(i, speed, c));
        if (i > 20 && i < len - 45 && i % 11 == 0) nearMiss(i, speed);
        wind(i, (float) (0.9 + speed * 0.25));
        rush(i, len - 22, len - 2);
    }

    // ================================================================ Alex: you're the ball

    private static final int NO_MORE_BETS = 58, LANDED = 98, GREEN = 106;
    private static final double HUB = 9.5, FLOOR = -2.1, SLICE = 20, SPIN = 9; // blocks to its middle, how far under them it is, degrees a pocket, degrees a tick
    /** Round the wheel in the real order: odd places are red, even ones black, the first one green. */
    private static final int[] NUMBERS = {0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23};
    private final List<Spoke> spokes = new ArrayList<>();
    private final BlockDisplay[] pocket = new BlockDisplay[NUMBERS.length];
    private final TextDisplay[] number = new TextDisplay[NUMBERS.length];
    private boolean red = rng().nextBoolean();
    private double turn, stop;
    private double lift; // how far over home they're held
    private int under = -1;

    /** Something that goes round with the wheel: where on it, how it's tipped, and how fast it goes compared to the pockets. */
    private record Spoke(Display e, double angle, double radius, double high, double tip, double gear) {
    }

    private void wheel(int i) {
        if (i == 0) {
            s.swings = 0;
            s.player.setPlayerTime(18000, false);
            s.impact("glass");
            s.sayFriend(line("you're the ball.", "place your bets. you're the ball.", "red or black? you're the ball."));
            buildWheel();
            s.look(face, 16);
        }
        if (i == NO_MORE_BETS) {
            s.sayFriend("no more bets.");
            stop = turnAt(i) + stopFrom(turnAt(i));
            s.riser(LANDED - NO_MORE_BETS);
        }
        lift = i < NO_MORE_BETS ? 3.4 : 3.4 * Math.pow(Math.max(0, 1 - (i - NO_MORE_BETS) / 36.0), 1.5);
        if (i > 82 && i < LANDED) lift += Math.abs(Math.sin((LANDED - i) * 0.6)) * (LANDED - i) * 0.04; // it hops before it settles
        if (i % 2 == 0 && i < LANDED + 2) {
            turn = turnAt(i + 2);
            for (Spoke k : spokes) {
                glide(k.e, 2);
                place(k);
            }
        }
        int at = Math.floorMod(Math.round((float) (-turnAt(i) / SLICE)), NUMBERS.length);
        if (at != under && i < GREEN) {
            under = at;
            s.player.playSound(s.player, Sound.BLOCK_DECORATED_POT_HIT, 1.4f, i < NO_MORE_BETS ? 1.9f : 1.2f);
            if (i >= NO_MORE_BETS) s.actionBar(name(under), colour(under));
        }
        if (i < NO_MORE_BETS && i > 10 && (s.swings > 0 || i % 12 == 11)) {
            if (s.swings > 0) {
                red = !red;
                s.player.playSound(s.player, Sound.UI_BUTTON_CLICK, 0.8f, red ? 1.4f : 1f);
            }
            s.swings = 0;
            s.actionBar("you're on " + (red ? "RED" : "BLACK") + "   (click to switch)", red ? Finishers.Scene.HOT_PINK : NamedTextColor.WHITE);
        }
        if (i == LANDED) {
            s.silence(26);
            s.neonFlash(name(under), "you actually hit it", colour(under), 700);
            s.impact("cheer");
        }
        int wave = i - GREEN; // ...and then they all go green, from the far side round to theirs
        if (wave >= 0 && wave <= 9) {
            for (int side = -1; side <= 1; side += 2) {
                int k = Math.floorMod(under + side * (9 - wave), NUMBERS.length);
                pocket[k].setBlock(Material.LIME_CONCRETE.createBlockData());
                pocket[k].setBrightness(new Display.Brightness(15, 15));
                number[k].text(Component.text("0", NamedTextColor.WHITE));
            }
            s.player.playSound(s.player, Sound.BLOCK_COPPER_BULB_TURN_ON, 1.6f, 0.6f + wave * 0.15f);
        }
        if (wave == 11) {
            s.impact("buzzer");
            s.sayFriend(line("green. house wins.", "ooh, green. unlucky."));
            face.teleport(s.facing(at(4.4, 0, FLOOR))); // right over your pocket
            s.look(face, 10);
        }
        if (i == kind.ticks - 3) blackout(16);
    }

    private static String name(int k) {
        return (k == 0 ? "GREEN " : k % 2 == 1 ? "RED " : "BLACK ") + NUMBERS[k];
    }

    private static TextColor colour(int k) {
        return k == 0 ? Finishers.Scene.TOXIC_LIME : k % 2 == 1 ? Finishers.Scene.HOT_PINK : NamedTextColor.WHITE;
    }

    /** Flat out until the bets close, then it runs down to {@link #stop}. */
    private double turnAt(int i) {
        if (i <= NO_MORE_BETS) return SPIN * i;
        double t = Math.min(1, (i - NO_MORE_BETS) / (double) (LANDED - NO_MORE_BETS)), from = SPIN * NO_MORE_BETS;
        return from + (t * t * t - 2 * t * t + t) * SPIN * (LANDED - NO_MORE_BETS) + (3 * t * t - 2 * t * t * t) * (stop - from);
    }

    /** How much further it goes to stop with a pocket of their colour under them: about half a turn. */
    private double stopFrom(double now) {
        double best = 0;
        for (int k = red ? 1 : 2; k < NUMBERS.length; k += 2) {
            double left = ((-k * SLICE - now) % 360 + 360) % 360;
            if (Math.abs(left - 200) < Math.abs(best - 200)) best = left;
        }
        return best;
    }

    private void place(Spoke k) {
        double a = Math.toRadians(k.angle + turn * k.gear);
        Vector out = fwd.clone().multiply(-Math.cos(a)).add(right.clone().multiply(Math.sin(a)));
        drawn.get(k.e).turn.rotationY((float) Math.atan2(out.getX(), out.getZ())).rotateX((float) Math.toRadians(k.tip));
        move(k.e, at(HUB, 0, FLOOR + k.high).add(out.multiply(k.radius)));
    }

    private BlockDisplay spoke(Material m, double wide, double thick, double length, double angle, double radius, double high, double tip, double gear, int light) {
        BlockDisplay d = slab(at(HUB, 0, FLOOR), m, wide, thick, length, 0, 0, 0, light);
        hall(d);
        Spoke k = new Spoke(d, angle, radius, high, tip, gear);
        place(k);
        if (gear != 0) spokes.add(k);
        return d;
    }

    /** Pockets with gold between them, a wooden bowl going the other way round the outside, and Alex in the middle. */
    private void buildWheel() {
        for (int k = 0; k < NUMBERS.length; k++) {
            double a = k * SLICE;
            pocket[k] = spoke(k == 0 ? Material.LIME_CONCRETE : k % 2 == 1 ? Material.RED_CONCRETE : Material.BLACK_CONCRETE,
                    2.4, 0.3, 4.4, a, 8.8, -0.15, 0, 1, k == 0 ? 15 : 13);
            Drawn at = new Drawn(new Vector3f(), new Quaternionf(), at(HUB, 0, FLOOR));
            String n = "" + NUMBERS[k];
            number[k] = s.w.spawn(at(0, 0, 0), TextDisplay.class, e -> {
                e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                e.setBrightness(new Display.Brightness(15, 15));
                e.setPersistent(false);
                e.setTransformation(pose(at, new Vector3f(5)));
                e.text(Component.text(n, NamedTextColor.WHITE));
            });
            s.own(number[k]);
            drawn.put(number[k], at);
            hall(number[k]);
            Spoke t = new Spoke(number[k], a, 8.4, 0.05, -90, 1); // lying flat, the right way up from the rim
            place(t);
            spokes.add(t);
            spoke(k % 3 == 0 ? Material.GOLD_BLOCK : Material.DARK_OAK_PLANKS, 5.1, 0.4, 4.2, a, 12.4, 1.2, -42, -0.4, k % 3 == 0 ? 14 : 9);
        }
        for (int k = 0; k < 9; k++) spoke(Material.GOLD_BLOCK, 3.9, 0.3, 22, k * SLICE, 0, -0.3 - k * 0.01, 0, 0, 12);
        for (int k = 0; k < 4; k++) {
            spoke(Material.POLISHED_BLACKSTONE, 4.9, 0.6, 11.8, k * 45, 0, 0.2 + k * 0.01, 0, 0, 10);
            spoke(Material.GOLD_BLOCK, 2.3, 0.8, 5.6, k * 45, 0, 0.8 + k * 0.01, 0, 0, 15);
        }
        face = giant(at(HUB, 0, FLOOR + 1.2), 3);
    }

    // ================================================================ the Honey Keeper: put away for the winter

    private static final double CELL = 2, MOUTH = 3.2; // how far the walls are from them, and the way out
    private static final int SEALED = 108;
    private static final int[] WAX = {20, 48, 74, 96};             // when each ring of wax goes on
    private static final double[] HOLE = {CELL, 1.4, 0.9, 0.45, 0}; // and how much way out that leaves
    private final List<BlockDisplay> comb = new ArrayList<>(), glow = new ArrayList<>();
    private final List<Mannequin> others = new ArrayList<>();
    private final List<Bee> bees = new ArrayList<>();
    private long clock = 2000;
    private int quiet = WAX[0]; // he's said something: the days wait their turn

    /** He isn't hurting anyone. He's keeping them. They don't go anywhere: the days do. */
    private void cell(int i) {
        if (i == 0) {
            s.sayFriend(line("In you go. Winter's coming.", "There's your bed, sugar.", "I keep what I love. Get comfy."));
            s.impact("honey");
            buildCell();
            lookAhead(6, 14);
        }
        int waxed = 0;
        while (waxed < WAX.length && i >= WAX[waxed]) waxed++;
        if (i < SEALED) {
            double k = i / (double) SEALED;
            clock += (long) (250 + 2100 * k * k); // two days a second at the most
            s.player.setPlayerTime(clock, false);
            if (i % 2 == 0) {
                double sun = Math.max(0, Math.cos((clock % 24000 - 6000) / 24000.0 * Math.PI * 2));
                int b = 3 + (int) Math.round(sun * 3 * (WAX.length - waxed));
                for (BlockDisplay d : comb) d.setBrightness(new Display.Brightness(b, b));
                keepAt(5.6 - waxed * 0.32, waxed / 2.0);
                for (int n = 0; n < bees.size(); n++) {
                    double a = i * 0.16 + n * Math.PI * 2 / bees.size(), r = HOLE[waxed] + 0.2;
                    Location l = at(MOUTH + 0.6, Math.cos(a) * r, Math.sin(a) * r - 0.3);
                    bees.get(n).teleport(s.facing(l));
                    if (waxed > 0) s.w.spawnParticle(Particle.WAX_ON, l, 1, 0.1, 0.1, 0.1, 0);
                }
            }
            if (i >= quiet && i % 4 == 0) s.actionBar("day " + (1 + (int) (96 * Math.pow((i - WAX[0]) / (double) (SEALED - WAX[0]), 2.2))), Finishers.Scene.ACID_YELLOW);
        }
        if (waxed > 0 && i == WAX[waxed - 1]) wax(waxed - 1);
        if (i == WAX[1] + 8) s.sayFriend(line("Every day I come and look.", "You're keeping beautifully."));
        if (i % 16 == 0 && i < SEALED) s.player.playSound(s.player, Sound.BLOCK_BEEHIVE_WORK, 1.6f, 0.7f);
        if (i % 3 == 0) s.w.spawnParticle(Particle.DRIPPING_HONEY, at(1, 0, 1.5), 4, 1.4, 0.2, 1, 0);
        if (s.swings > 0 && i >= quiet) {
            quiet = i + 26;
            s.actionBar(i < SEALED ? line("don't pick at it, sugar", "careful, that's still wet") : line("shhh. you'll wake the others", "it's set now"), Finishers.Scene.ACID_YELLOW);
            s.w.spawnParticle(Particle.BLOCK, at(MOUTH - 0.3, 0, 0), 12, 0.8, 0.8, 0.1, 0, Material.SMOOTH_SANDSTONE.createBlockData());
            s.player.playSound(s.player, Sound.BLOCK_HONEY_BLOCK_HIT, 1.6f, 0.7f);
        }
        s.swings = 0;
        if (i == SEALED) { // that's the light gone
            s.silence(kind.ticks - SEALED);
            s.player.setPlayerTime(18000, false);
            for (BlockDisplay d : comb) d.setBrightness(new Display.Brightness(1, 1));
            s.player.playSound(s.player, Sound.ITEM_HONEYCOMB_WAX_ON, 2f, 0.5f);
        }
        if (i > SEALED && i % 11 == 0) s.player.playSound(s.player, Sound.ENTITY_PLAYER_BREATH, 1f, i % 2 == 0 ? 0.5f : 0.7f); // that isn't them breathing
        if (i == SEALED + 6) { // the walls are thin, and there's somebody in the next one
            for (BlockDisplay d : glow) d.setBrightness(new Display.Brightness(14, 14));
            s.sayFriend("Say hi to the others.");
            Location window = at(0.3, CELL + 1.2, 0.6);
            s.look(() -> window, 14);
        }
        if (i == SEALED + 16) {
            s.player.setPlayerTime(6000, false);
            for (Mannequin m : others) {
                Location l = s.facing(m.getLocation());
                m.setRotation(l.getYaw(), l.getPitch());
            }
        }
        if (i == SEALED + 26) {
            for (BlockDisplay d : glow) d.setBrightness(new Display.Brightness(0, 0));
            s.player.setPlayerTime(18000, false);
            lookAhead(6, 10);
            s.sayFriend("See you in spring.");
        }
        if (i == SEALED + 28 || i == SEALED + 33) s.player.playSound(s.player, Sound.ENTITY_ZOMBIE_ATTACK_WOODEN_DOOR, 0.7f, 0.5f); // pat, pat
        if (i == kind.ticks - 6) blackout(18);
    }

    private void buildCell() {
        for (int k = 0; k < 6; k++) {
            double roll = Math.toRadians(30 + k * 60);
            boolean window = k % 3 == 1; // left and right
            for (int n = 0; n < 3; n++) {
                BlockDisplay d = slab(at(-1.5 + n * 1.87, 0, 0), window ? Material.HONEY_BLOCK : Material.HONEYCOMB_BLOCK,
                        2.36, window ? 0.12 : 0.4, 1.88, 0, -CELL - (window ? 0.06 : 0.2) - n % 2 * 0.02, roll, 12);
                hall(d);
                comb.add(d);
            }
            if (k < 3) {
                BlockDisplay back = slab(at(-2.5 - k * 0.02, 0, 0), Material.HONEYCOMB_BLOCK, 2.36, 4.2, 0.2, 0, 0, roll, 11);
                hall(back);
                comb.add(back);
            }
            if (!window) continue;
            BlockDisplay lamp = slab(at(0.6, 0, 0), Material.OCHRE_FROGLIGHT, 8, 0.3, 11.6, 0, -CELL - 2.4, roll, 0);
            hall(lamp);
            glow.add(lamp);
            Location l = at(0.4, k == 1 ? CELL + 1.2 : -CELL - 1.2, -0.9);
            Mannequin m = s.phantom(l, Component.empty(), NpcBody.Skin.of(null));
            m.setRotation(s.facing(l).getYaw() + 180, 20); // asleep, as far as you can tell
            others.add(m);
            hall(m);
        }
        BlockDisplay bed = slab(at(0.4, 0, 0), Material.HONEY_BLOCK, 3, 1.4, 5.5, 0, -1.4, 0, 12);
        hall(bed);
        comb.add(bed);
        for (int n = 0; n < 3; n++) {
            Bee b = s.w.spawn(at(MOUTH + 1, n - 1, 0), Bee.class, e -> {
                e.setAI(false);
                e.setGravity(false);
                e.setInvulnerable(true);
                e.setSilent(true);
                e.setPersistent(false);
            });
            s.own(b);
            bees.add(b);
            hall(b);
        }
        face = s.w.spawn(at(5.6, 0, 0), Villager.class, v -> {
            v.setProfession(Villager.Profession.FARMER);
            v.setAI(false);
            v.setGravity(false);
            v.setSilent(true);
            v.setInvulnerable(true);
            v.setCollidable(false);
            v.setPersistent(false);
            AttributeInstance size = v.getAttribute(Attribute.SCALE);
            if (size != null) size.setBaseValue(2.4);
        });
        s.own(face);
        keepAt(5.6, 0);
    }

    /** Him, looking in: eye to eye at first, then ({@code stoop} 1) low enough to be seen through what's left of the hole. */
    private void keepAt(double ahead, double stoop) {
        Location l = at(ahead, 0, 0.72 - 0.72 * ahead / MOUTH * Math.min(1, stoop) - 1.62 * 2.4);
        l.setDirection(fwd.clone().multiply(-1));
        face.teleport(l);
    }

    /** One more ring of wax round the way out, growing in from the last one. */
    private void wax(int n) {
        double wide = 2 * HOLE[n] * Math.tan(Math.PI / 6) + 0.05, deep = HOLE[n] - HOLE[n + 1] + 0.04;
        for (int k = 0; k < 6; k++) {
            double thick = 0.3 + k % 2 * 0.02 + n * 0.03;
            BlockDisplay d = slab(at(MOUTH - 0.1, 0, 0), Material.SMOOTH_SANDSTONE, wide, 0.02, thick, 0, -HOLE[n] + 0.01, Math.toRadians(30 + k * 60), 9);
            hall(d);
            comb.add(d);
            s.after(1, () -> {
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(14);
                d.setTransformation(pose(drawn.get(d), new Vector3f((float) wide, (float) deep, (float) thick)));
            });
        }
        s.player.playSound(s.player, Sound.ITEM_HONEYCOMB_WAX_ON, 2f, 0.8f - n * 0.1f);
        s.player.playSound(s.player, Sound.BLOCK_HONEY_BLOCK_PLACE, 1.6f, 0.6f);
    }

    // ================================================================ Jacked Pig: thrown through walls, for reps

    private static final int WALLS = 5, EVERY = 20;

    private void walls(int i) {
        int len = kind.ticks;
        double speed = 2.4;
        int trip = (int) Math.round(far / speed);
        if (i == 0) {
            s.sayFriend(line("LIGHT WEIGHT!", "YOU ARE THE WARMUP SET!", "FIVE WALLS! NO SPOTTER!"));
            s.impact("braaam");
            s.player.playSound(s.player, Sound.ENTITY_RAVAGER_ROAR, 2f, 0.7f);
            fov(2);
            face = giant(floor(-4), 4); // he's behind you, getting smaller
            s.look(face, 13); // see who threw you, then see where
        }
        if (face != null && i < 30) {
            Location l = floor(-4 - i * speed);
            l.setDirection(fwd);
            face.teleport(l);
        } else if (face != null) {
            s.owned.remove(face);
            face.remove();
            face = null;
        }
        wind(i, 1.3f);
        if (i == 14) lookAhead(20, 18);
        if (i == (WALLS - 1) * EVERY + trip - 18) lookAhead(20, 18); // the one that wins
        if (i % EVERY == 0 && i / EVERY < WALLS) wall(i, i / EVERY + 1, speed, trip);
        if (i == (WALLS - 1) * EVERY + trip) blackout(20);
    }

    private void wall(int i, int n, double speed, int trip) {
        boolean last = n == WALLS;
        Material[] m = last ? new Material[]{Material.OBSIDIAN, Material.CRYING_OBSIDIAN}
                : new Material[][]{{Material.BRICKS, Material.BRICKS}, {Material.STONE_BRICKS, Material.CRACKED_STONE_BRICKS},
                {Material.GLASS, Material.WHITE_STAINED_GLASS}, {Material.IRON_BLOCK, Material.POLISHED_BLACKSTONE}}[n - 1];
        double side = 3.6;
        List<BlockDisplay> tiles = new ArrayList<>();
        List<Vector> spots = new ArrayList<>();
        for (int a = -2; a <= 2; a++) {
            for (int b = -2; b <= 2; b++) {
                BlockDisplay d = slab(at(far, a * side, b * side), m[(a + b + 4) % 2], side, side, 0.8, 0, 0, 0, 12);
                glide(d, trip);
                Location to = at(1, a * side, b * side);
                s.after(1, () -> move(d, to));
                pieces.add(new Piece(d, i + trip + 24));
                tiles.add(d);
                spots.add(right.clone().multiply(a * side).add(up.clone().multiply(b * side)));
            }
        }
        s.after(trip - 2, () -> tiles.forEach(d -> glide(d, 12)));
        s.after(trip, () -> {
            s.impact("slam");
            s.glitchWhip(0, 0);
            s.player.playSound(s.player, last ? Sound.BLOCK_ANVIL_LAND : n == 3 ? Sound.BLOCK_GLASS_BREAK : Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 2f, 0.6f);
            s.neonFlash(last ? "FAILED REP" : "REP " + n, last ? "that one was load-bearing" : m[0].name().toLowerCase(java.util.Locale.ROOT).replace('_', ' '),
                    last ? Finishers.Scene.HOT_PINK : Finishers.Scene.ACID_YELLOW, 500);
            if (last) return;
            s.w.spawnParticle(Particle.BLOCK, at(1, 0, 0), 90, 1.8, 1.8, 1.8, 0.3, m[0].createBlockData());
            for (int k = 0; k < tiles.size(); k++) { // out and back past them
                Vector v = spots.get(k).clone().multiply(1.6 + rng().nextDouble()).subtract(fwd.clone().multiply(rng().nextDouble(14, 26)));
                Location to = at(0, 0, 0).add(v);
                move(tiles.get(k), to);
            }
        });
    }

    // ================================================================ Landon: you're content now

    private static final double POST = 9;
    private final List<Entity> posts = new ArrayList<>();
    private int nextSwipe = 12, swipes;

    private void feed(int i) {
        int len = kind.ticks;
        if (i == 0) {
            for (int row = -2; row <= 3; row++) post(row * POST, row);
            s.sayFriend(line("ok you're on my for you page now", "stay there. you're trending", "don't scroll. I'll scroll."));
        }
        boolean end = i > len - 30;
        if (i == nextSwipe && !end) {
            swipes++;
            nextSwipe = i + Math.max(5, 20 - swipes * 2);
            for (Entity e : new ArrayList<>(posts)) {
                Location l = e.getLocation().subtract(0, POST, 0);
                if (l.getY() < home.getY() - POST * 2.6) {
                    posts.remove(e);
                    e.remove();
                    s.owned.remove(e);
                } else e.teleport(l);
            }
            post(3 * POST, swipes + 3);
            s.player.playSound(s.player, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.2f, 1.4f + Math.min(0.6f, swipes * 0.04f));
            s.player.playSound(s.player, Sound.UI_BUTTON_CLICK, 0.6f, 1.8f);
            s.w.spawnParticle(Particle.HEART, at(2, 0, 1), 6, 2, 1.5, 2, 0);
            s.actionBar("\u2764 " + (long) (17 * Math.pow(2.1, swipes)) + "   you've been scrolling for " + swipes * swipes + " hours", Finishers.Scene.HOT_PINK);
        }
        if (i == len - 30) { // the feed stops on you
            s.silence(26);
            for (Entity e : posts) {
                if (e instanceof TextDisplay t) {
                    t.text(Component.text("\u25CF LIVE\n", net.kyori.adventure.text.format.NamedTextColor.RED)
                            .append(Component.text(s.player.getName() + "\n", net.kyori.adventure.text.format.NamedTextColor.WHITE))
                            .append(Component.text("last seen: now", net.kyori.adventure.text.format.NamedTextColor.GRAY)));
                }
            }
            s.player.playSound(s.player, Sound.BLOCK_BEACON_DEACTIVATE, 1.5f, 0.7f);
            Location you = home.clone().add(fwd.clone().multiply(5)).add(0, 1.6, 0);
            s.look(() -> you, 26);
        }
        if (end && i % 6 == 0) s.player.playSound(s.player, Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 0.6f);
        if (i == len - 4) {
            s.sayFriend(line("aaand banned.", "ok unfollowed."));
            blackout(16);
        }
    }

    /** One screen of the feed: posts all the way round, so it's there whichever way they look. */
    private void post(double high, int n) {
        String[] captions = {"wait for it...", "part 7 of 94", "he did NOT just say that", "suggested for you:\nthis", "POV: you hit Landon",
                "unpopular opinion:\nyou lose", "she found out \uD83D\uDE2D", "get ready with me\nto get finished", "do NOT try this", "1 like = 1 more post",
                "tag someone\nwho's cooked", "storytime"};
        Material[] c = {Material.PINK_CONCRETE, Material.LIGHT_BLUE_CONCRETE, Material.LIME_CONCRETE, Material.PURPLE_CONCRETE, Material.YELLOW_CONCRETE, Material.WHITE_CONCRETE};
        for (int k = 0; k < 6; k++) {
            Location l = home.clone().add(0, 1.2 + high, 0);
            l.setYaw(yaw + k * 60);
            l.setPitch(0);
            int f = k;
            BlockDisplay d = l.getWorld().spawn(l, BlockDisplay.class, e -> {
                e.setBlock(c[Math.floorMod(n * 3 + f, c.length)].createBlockData());
                e.setBrightness(new Display.Brightness(13, 13));
                e.setPersistent(false);
                e.setTeleportDuration(4);
                e.setTransformation(new Transformation(new Vector3f(-2.6f, -4, 5.4f), new AxisAngle4f(), new Vector3f(5.2f, 8, 0.3f), new AxisAngle4f()));
            });
            Location t = home.clone().add(0, 1 + high, 0).add(new Vector(-Math.sin(Math.toRadians(yaw + k * 60)), 0, Math.cos(Math.toRadians(yaw + k * 60))).multiply(5));
            TextDisplay x = l.getWorld().spawn(t, TextDisplay.class, e -> {
                e.setBillboard(Display.Billboard.VERTICAL);
                e.setBackgroundColor(Color.fromARGB(150, 0, 0, 0));
                e.setBrightness(new Display.Brightness(15, 15));
                e.setPersistent(false);
                e.setTeleportDuration(4);
                e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(1.7f), new AxisAngle4f()));
                e.text(Component.text(captions[Math.floorMod(n * 5 + f * 3, captions.length)]));
            });
            for (Entity e : new Entity[]{d, x}) {
                s.own(e);
                posts.add(e);
            }
        }
    }

    /** The end of the tunnel is somebody's enormous face. */
    private void rush(int i, int from, int to) {
        if (i < from) return;
        if (i == from) {
            Location there = at(far * 0.8, 0, -7);
            face = giant(there, 7);
            Location eyes = at(4, 0, 0);
            s.look(() -> eyes, to - from);
            s.sound(home, Sound.ENTITY_ENDER_DRAGON_GROWL, 2f, 0.6f);
        }
        if (face != null && i < to) {
            double k = (i - from) / (double) (to - from);
            Location l = at(far * 0.8 * (1 - k * k) + 2, 0, -11.5 + k * 1.2);
            l.setDirection(fwd.clone().multiply(-1));
            face.teleport(l);
        }
        if (i == to) blackout(14);
    }

    private Mannequin giant(Location l, double scale) {
        return s.phantomScaled(l, Component.empty(), s.f.look(), scale);
    }

    private void blackout(int ticks) {
        s.player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks, 0, false, false));
        s.impact("air_hit");
    }

    private String line(String... l) {
        return l[rng().nextInt(l.length)];
    }

    // ================================================================ Derek: the wrong way down the motorway

    private double nextTile;
    private int tiles;

    private static final int TRUCK = 112, HIT = 157;
    private double roadSpeed = 2.6; // 52 blocks a second, and that's him taking it easy
    private final List<BlockDisplay> truck = new ArrayList<>();
    private final List<Double> truckAt = new ArrayList<>();
    private TextDisplay honk;

    private void road(int i) {
        int len = kind.ticks;
        if (i == 0) {
            s.player.setPlayerTime(18000, false);
            s.sayFriend(line("she said she likes a guy who can drive. dodge.", "you're on the wrong side, bro", "my insurance is NOT covering this"));
            s.actionBar("WASD to swerve", Finishers.Scene.ACID_YELLOW);
            s.impact("car");
            lookAhead(30, 14);
            fov(1.6);
            line(26, 0.015, 8, 0.011);
            straightFrom = 365; // nothing may hide the truck
            straightOver = 80;
        } else travel += roadSpeed;
        if (i == 40 || i == 84) { // he finds another gear, twice
            roadSpeed = i == 40 ? 4 : 5.6;
            faster(i, roadSpeed);
            fov(i == 40 ? 3 : 5);
            s.impact("braaam");
            s.glitchWhip(0, 0);
            s.neonFlash(i == 40 ? "180 MPH" : "250 MPH", i == 40 ? "he found fourth" : "that's all of them", Finishers.Scene.ACID_YELLOW, 500);
            s.player.playSound(s.player, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 2f, 0.5f);
            s.w.spawnParticle(Particle.FLASH, at(4, 0, 0), 1, Color.fromRGB(0xFFD27F));
        }
        double speed = roadSpeed;
        double x = lineX(travel + far), y = lineY(travel + far);
        if (i < len - 6) extend(6, c -> tile(i, speed, c));
        wind(i, (float) (0.7 + speed * 0.22));
        if (speed > 3) wind(i + 6, (float) (0.7 + speed * 0.22));
        if (i % 4 == 0) s.player.playSound(s.player, Sound.ENTITY_MINECART_INSIDE, 0.7f, (float) Math.min(2, 0.9 + speed * 0.2));
        // none on the road when he changes gear, so each one arrives when it looks like it will
        boolean clear = i >= 3 && i < 20 && i % 8 == 3 || i >= 42 && i < 67 && i % 6 == 0 || i >= 86 && i < 99 && i % 5 == 0;
        if (clear) traffic(i, speed + 1, rng().nextInt(3) * 3.2 - 3.2 + (rng().nextInt(3) == 0 ? 0 : 0.6), x, y);
        if (i >= TRUCK) truck(i);
    }

    /** The one you can't dodge: as wide as the road, lit up like a building, with Derek standing on the roof. */
    private void truck(int i) {
        if (i == TRUCK) {
            s.sayFriend(line("oh that one's mine", "ok not that one", "...truck."));
            s.neonFlash("TRUCK", "", net.kyori.adventure.text.format.NamedTextColor.RED, 1100);
            s.silence(HIT - TRUCK - 14);
            Material red = Material.RED_CONCRETE, chrome = Material.IRON_BLOCK, lamp = Material.SEA_LANTERN;
            // width, height, length, across, up, how far back its middle is
            box(red, 8, 5, 5, 0, 3.2, 2.5, 13);
            box(Material.WHITE_CONCRETE, 9, 9, 16, 0, 5, 13.5, 9);
            box(Material.BLACK_STAINED_GLASS, 6.6, 1.8, 0.3, 0, 4.3, -0.15, 15);
            box(chrome, 3.6, 2.6, 0.4, 0, 1.6, -0.2, 15);
            box(chrome, 9.4, 0.9, 1, 0, -0.4, -0.5, 15);
            for (int k = -1; k <= 1; k += 2) {
                box(lamp, 2, 1.7, 0.7, k * 2.9, 1.3, -0.3, 15);
                box(chrome, 0.6, 6, 0.6, k * 4.4, 6, 3, 15);
                box(Material.BLACK_CONCRETE, 1.4, 2.4, 2.4, k * 3.8, -0.6, 2.4, 6);
            }
            for (int k = -2; k <= 2; k++) box(Material.SHROOMLIGHT, 0.8, 0.5, 0.5, k * 1.7, 6, 0.2, 15);
            Drawn sign = new Drawn(new Vector3f(), turned(0), at(far - 1, 0, 11));
            honk = s.w.spawn(at(0, 0, 0), TextDisplay.class, e -> {
                e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                e.setBrightness(new Display.Brightness(15, 15));
                e.setPersistent(false);
                e.setViewRange(4f);
                e.setTransformation(pose(sign, new Vector3f(9)));
                e.text(Component.text("HOOOONK", net.kyori.adventure.text.format.NamedTextColor.RED, net.kyori.adventure.text.format.TextDecoration.BOLD));
            });
            s.own(honk);
            drawn.put(honk, sign);
            glide(honk, 31);
            pieces.add(new Piece(honk, Integer.MAX_VALUE));
            face = giant(at(far + 3, 0, 5.8), 2.6);
            lookAhead(40, HIT - TRUCK);
            s.after(1, () -> truckTo(42));
        }
        if (i == HIT - 14) {
            for (BlockDisplay d : truck) glide(d, 12);
            glide(honk, 12);
        }
        if (i == HIT - 13) truckTo(0.4);
        if (face != null) {
            double z = i < HIT - 13 ? far - (far - 42) * Math.min(1, (i - TRUCK) / 32.0) : 42 * (1 - Math.min(1, (i - HIT + 13) / 12.0));
            Location l = at(z + 2.5, 0, 5.8);
            l.setDirection(fwd.clone().multiply(-1));
            face.teleport(l);
        }
        int t = i - TRUCK;
        if (t % 11 == 0 || i == HIT - 13) s.player.playSound(s.player, Sound.EVENT_RAID_HORN, 8f, 0.5f);
        if (t % 5 == 0) s.player.playSound(s.player, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 3f, 0.5f);
        if (t % 4 == 0) for (BlockDisplay d : truck) { // flashing his lights at you
            int b = t % 8 == 0 ? 15 : 4;
            if (d.getBlock().getMaterial() == Material.SEA_LANTERN) d.setBrightness(new Display.Brightness(b, b));
        }
        if (i == HIT) {
            blackout(16);
            s.impact("car");
            s.impact("slam");
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, at(1, 0, 0), 2, 0.5, 0.5, 0.5, 0);
        }
    }

    private void box(Material m, double wide, double tall, double length, double across, double high, double back, int light) {
        BlockDisplay d = slab(at(far + back, 0, 0), m, wide, tall, length, across, high, 0, light);
        glide(d, 31);
        truck.add(d);
        truckAt.add(back);
        pieces.add(new Piece(d, Integer.MAX_VALUE));
    }

    private void truckTo(double ahead) {
        for (int k = 0; k < truck.size(); k++) move(truck.get(k), at(ahead + truckAt.get(k), 0, 0));
        if (honk != null) move(honk, at(ahead - 1, 0, 11));
    }

    private void tile(int i, double speed, double c) {
        tiles++;
        double drop = tiles % 2 * 0.03; // so the overlaps don't flicker
        lay(i, speed, c, Material.BLACK_CONCRETE, 13, 0.4, 7.4, 0, -1.6 - drop, 0, 7);
        lay(i, speed, c, tiles % 2 == 0 ? Material.WHITE_CONCRETE : Material.BLACK_CONCRETE, 0.3, 0.06, 4, 0, -1.33, 0, 15);
        for (int side = -1; side <= 1; side += 2) {
            lay(i, speed, c, tiles % 2 == 0 ? Material.BLACK_CONCRETE : Material.PURPLE_CONCRETE, 0.5, 1, 7.4, side * 6.6, -1 - drop, 0, 10);
            if (tiles % 3 == 0) {
                lay(i, speed, c, Material.GRAY_CONCRETE, 0.3, 7, 0.3, side * 6.6, 2.4, 0, 8);
                lay(i, speed, c, Material.PEARLESCENT_FROGLIGHT, 2.6, 0.3, 0.6, side * 5.4, 5.9, 0, 15);
            }
        }
    }

    private void traffic(int i, double speed, double lane, double bx, double by) {
        double size = 1.25;
        Material[] paint = {Material.RED_CONCRETE, Material.WHITE_CONCRETE, Material.BLUE_CONCRETE, Material.YELLOW_CONCRETE, Material.PURPLE_CONCRETE};
        double floor = -1.4;
        Location l = at(far, lane + bx, by);
        List<Entity> parts = new ArrayList<>();
        parts.add(slab(l, paint[rng().nextInt(paint.length)], 2 * size, 0.8 * size, 4 * size, 0, floor + 0.6 * size, 0, 15));
        parts.add(slab(l, Material.BLACK_CONCRETE, 1.7 * size, 0.6 * size, 2 * size, 0, floor + 1.3 * size, 0, 6));
        for (int side = -1; side <= 1; side += 2) {
            parts.add(slab(l, Material.SEA_LANTERN, 0.6 * size, 0.42 * size, 4.1 * size, side * 0.7 * size, floor + 0.7 * size, 0, 15));
        }
        for (Entity e : parts) fly(i, e, speed, lane, 0, lane + bx, by);
        s.after((int) Math.round(far / speed), () -> {
            double off = s.player.getLocation().toVector().subtract(home.toVector()).dot(right);
            boolean hit = Math.abs(off - lane) < 1.4;
            s.player.playSound(s.player, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.4f, 0.5f);
            if (hit) {
                s.impact("slam");
                s.glitchWhip(0, 0);
                s.w.spawnParticle(Particle.CRIT, s.chest(), 25, 0.5, 0.5, 0.5, 0.6);
                s.actionBar(line("BONK", "that was a car", "ow"), Finishers.Scene.HOT_PINK);
            } else {
                s.player.playSound(s.player, Sound.ENTITY_GOAT_HORN_BREAK, 1f, 0.6f);
            }
        });
    }

    // ================================================================ Cooper: something in the corn

    private static final int SCARE = 148;
    /** When the lightning goes, and how far off the scarecrow is each time. A little different every time. */
    private final int[] flash = {26 + rng().nextInt(8), 56 + rng().nextInt(8), 82 + rng().nextInt(8), 104 + rng().nextInt(8)};
    private static final double[] DIST = {32, 20, 10, 4};

    private void corn(int i) {
        if (i == 0) {
            s.silence(SCARE);
            s.player.setPlayerTime(18000, false);
            blackout(12);
            s.sayFriend(line("dad says don't go in the corn at night.", "that scarecrow's not ours.", "stay on the row. okay?"));
            for (int k = -2; k < 13; k++) {
                double z = k * 3.2;
                hall(slab(at(z, 0, 0), k % 3 == 0 ? Material.COARSE_DIRT : Material.DIRT, 9, 0.4, 3.2, 0, -1.2, 0, 2));
                for (int side = -1; side <= 1; side += 2) { // ragged rows of it, taller than they are
                    for (int row = 0; row < 2; row++) {
                        double tall = 3.2 + rng().nextDouble(1.6) + row;
                        hall(slab(at(z + rng().nextDouble(-0.4, 0.4), 0, 0), rng().nextInt(3) == 0 ? Material.DRIED_KELP_BLOCK : Material.HAY_BLOCK,
                                0.9, tall, 2.6, side * (2.1 + row * 1.3 + rng().nextDouble(0.3)), -1 + tall / 2, 0, 2));
                    }
                }
            }
        }
        if (i == GRACE) {
            face = scarecrow(floor(40), 1.15);
            s.player.playSound(s.player, Sound.AMBIENT_CAVE, 2f, 0.6f);
        }
        if (i % 9 == 0 && i < SCARE - 26) { // rustling, first one side and then the other
            Location l = at(rng().nextDouble(-3, 8), rng().nextBoolean() ? 3 : -3, 0);
            s.player.playSound(l, Sound.BLOCK_AZALEA_LEAVES_BREAK, 1.3f, 0.5f + rng().nextFloat() * 0.3f);
        }
        int beat = i < flash[1] ? 22 : 13;
        if (i % beat == 0 && i < SCARE - 26) s.player.playSound(s.player, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.8f);
        for (int k = 0; k < flash.length; k++) {
            if (i == flash[k] - 2 && face != null) face.teleport(floor(DIST[k])); // it only moves in the dark
            if (i == flash[k] - 1 && face != null) s.look(face, 13); // you will look at it
            if (i == flash[k] || i == flash[k] + 5) {
                light(15);
                s.player.playSound(s.player, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.4f, 0.7f + k * 0.12f);
            }
            if (i == flash[k] + 3 || i == flash[k] + 12) light(1);
        }
        if (i == SCARE - 26) { // gone. and then nothing, for a bit too long
            light(0);
            s.player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 25, 0, false, false));
            if (face != null) {
                face.remove();
                s.owned.remove(face);
                face = null;
            }
        }
        if (i == SCARE - 11) s.player.playSound(s.player.getLocation().subtract(s.player.getLocation().getDirection().multiply(2)),
                Sound.ENTITY_PLAYER_BREATH, 1.5f, 0.6f); // behind you
        if (i >= SCARE) scare(i - SCARE);
    }

    private Mannequin scarecrow(Location l, double scale) {
        Mannequin m = giant(l, scale);
        if (m.getEquipment() != null) m.getEquipment().setHelmet(new org.bukkit.inventory.ItemStack(Material.CARVED_PUMPKIN));
        return m;
    }

    /** Stays till the end of the ride. */
    private void hall(Entity e) {
        pieces.add(new Piece(e, Integer.MAX_VALUE));
    }

    private Location floor(double ahead) {
        Location l = at(ahead, 0, -1);
        l.setDirection(fwd.clone().multiply(-1));
        return l;
    }

    private void light(int b) {
        for (Piece p : pieces) if (p.e instanceof BlockDisplay d) d.setBrightness(new Display.Brightness(b, b));
    }

    /** Right in their face, wherever they happen to be looking, and screaming. */
    private void scare(int j) {
        Location eye = s.player.getEyeLocation();
        double scale = 2.4, shake = j < 18 ? 0.16 : 0.05;
        Location l = eye.clone().add(eye.getDirection().multiply(Math.max(1.35, 2.6 - j * 0.45)));
        l.add(rng().nextDouble(-shake, shake), rng().nextDouble(-shake, shake) - 1.62 * scale, rng().nextDouble(-shake, shake));
        l.setDirection(eye.getDirection().multiply(-1));
        l.setYaw(l.getYaw() + rng().nextInt(-9, 10));
        l.setPitch(l.getPitch() + rng().nextInt(-14, 15));
        if (j == 0) {
            Location there = eye.clone().add(eye.getDirection().multiply(20)); // no looking away
            s.look(() -> there, 22);
            face = scarecrow(l, scale);
            light(15);
            s.w.spawnParticle(Particle.FLASH, eye.clone().add(eye.getDirection()), 1, Color.fromRGB(0xFF2020));
            for (Object[] x : new Object[][]{{Sound.ENTITY_GHAST_SCREAM, 0.6f}, {Sound.ENTITY_ENDERMAN_SCREAM, 0.5f}, {Sound.ENTITY_WARDEN_ROAR, 1.6f},
                    {Sound.ENTITY_GOAT_SCREAMING_DEATH, 0.6f}, {Sound.ENTITY_ELDER_GUARDIAN_CURSE, 1.8f}}) {
                s.player.playSound(s.player, (Sound) x[0], 1.6f, (float) x[1]);
            }
        } else if (face != null) face.teleport(l);
        if (j % 3 == 0) s.glitchWhip(0, 0);
        if (j == 7) s.player.playSound(s.player, Sound.ENTITY_GHAST_HURT, 1.4f, 0.5f);
        if (j == 21) blackout(14);
    }
}
