package dev.friendnpcs;

import net.kyori.adventure.text.Component;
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
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.TextDisplay;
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
 * somewhere. Luke's is a cable that lags, Alex's a bottomless shaft, Derek's a motorway the wrong way, Cooper's a
 * corn maze at night, Landon's a feed, the Honey Keeper's a throat, and Jacked Pig's is several walls.
 *
 * It's a treadmill, high above where they stood (same world, so there's no loading screen): the victim hangs still
 * and the scenery goes past. Each piece gets one long teleport that the client glides along by itself, so even a
 * hundred pieces at 50 blocks a second cost next to nothing and look smooth. Their head is their own except
 * for the moments worth seeing ({@link Finishers.Scene#look}).
 */
final class FinisherRide {

    enum Kind {
        CABLE(150), SHAFT(130), ROAD(166), CORN(172), FEED(150), THROAT(150), WALLS(140);

        final int ticks;

        Kind(int ticks) {
            this.ticks = ticks;
        }
    }

    /** How far off scenery appears, how far behind it goes before it's taken away. */
    private double far = 76, behind = 20;
    private static final int GRACE = 8; // ticks for the scene to show up before it starts moving

    static Kind of(String friend) {
        return switch (friend) {
            case "luke" -> Kind.CABLE;
            case "alex" -> Kind.SHAFT;
            case "derek" -> Kind.ROAD;
            case "cooper" -> Kind.CORN;
            case HoneyKeeper.ID -> Kind.THROAT;
            case JackedPig.ID -> Kind.WALLS;
            default -> Kind.FEED;
        };
    }

    private final Finishers.Scene s;
    private final Kind kind;
    private final Location home;      // where they hang (feet)
    private final Vector fwd, right;  // the way they're flying
    private final Vector up;
    private final float yaw;
    private final double phase = ThreadLocalRandom.current().nextDouble(10);
    private final List<Piece> pieces = new ArrayList<>();
    private Mannequin face;

    /** Something in the ride. {@code from}/{@code to}/{@code born}/{@code ticks} say where it is along its glide. */
    private static final class Piece {
        final Entity e;
        int dies;
        Location from, to;
        int born, ticks;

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
        final Vector3f shape; // the offset that centres it
        Location at;
        int glide;

        Drawn(Vector3f shape, Location at) {
            this.shape = shape;
            this.at = at;
        }
    }

    private final java.util.Map<Entity, Drawn> drawn = new java.util.HashMap<>();

    private Vector3f offset(Vector3f shape, Location l) {
        Vector v = l.toVector().subtract(at(0, 0, 0).toVector());
        return new Vector3f((float) v.getX(), (float) v.getY(), (float) v.getZ()).add(shape);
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
        Transformation t = b.getTransformation();
        b.setInterpolationDelay(0);
        b.setInterpolationDuration(d.glide);
        b.setTransformation(new Transformation(offset(d.shape, to), t.getLeftRotation(), t.getScale(), t.getRightRotation()));
    }

    private FinisherRide(Finishers.Scene s, Kind kind, Location home) {
        this.s = s;
        this.kind = kind;
        this.home = home;
        this.yaw = home.getYaw();
        double a = Math.toRadians(yaw);
        Vector flat = new Vector(-Math.sin(a), 0, Math.cos(a));
        right = new Vector(-Math.cos(a), 0, -Math.sin(a));
        if (kind == Kind.SHAFT) {
            fwd = new Vector(0, -1, 0);
            up = flat;
        } else {
            fwd = flat;
            up = new Vector(0, 1, 0);
        }
    }

    /** Takes the victim up, runs the ride, puts them back exactly where they were, then carries on. */
    static void play(Finishers.Scene s, Kind kind, Runnable then) {
        Location before = s.leaveFor();
        World w = before.getWorld();
        int top = w.getHighestBlockYAt(before);
        double y = kind == Kind.SHAFT ? Math.max(top + 100, 300) : Math.max(top + 40, 290);
        Location home = new Location(w, before.getX(), y, before.getZ(), s.player.getYaw(), 0);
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
            s.suspendAt(home);
            r.prune(i);
            switch (kind) {
                case CABLE -> r.cable(i);
                case SHAFT -> r.shaft(i);
                case ROAD -> r.road(i);
                case CORN -> r.corn(i);
                case FEED -> r.feed(i);
                case THROAT -> r.throat(i);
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

    /** The friend's colours: two wall blocks, a glowing stripe, and what comes flying down the tunnel. */
    private Material[] look() {
        return switch (s.f.id) {
            case "luke" -> new Material[]{Material.BLACK_CONCRETE, Material.CYAN_CONCRETE, Material.SEA_LANTERN, Material.OBSERVER};
            case "alex" -> new Material[]{Material.RED_CONCRETE, Material.BLACK_CONCRETE, Material.GOLD_BLOCK, Material.EMERALD_BLOCK};
            case "derek" -> new Material[]{Material.BLACK_CONCRETE, Material.PURPLE_CONCRETE, Material.PEARLESCENT_FROGLIGHT, Material.PINK_GLAZED_TERRACOTTA};
            case "cooper" -> new Material[]{Material.HAY_BLOCK, Material.STRIPPED_SPRUCE_WOOD, Material.JACK_O_LANTERN, Material.PUMPKIN};
            case HoneyKeeper.ID -> new Material[]{Material.HONEYCOMB_BLOCK, Material.ORANGE_CONCRETE, Material.OCHRE_FROGLIGHT, Material.BEE_NEST};
            case JackedPig.ID -> new Material[]{Material.POLISHED_BLACKSTONE, Material.RED_NETHER_BRICKS, Material.SHROOMLIGHT, Material.ANVIL};
            default -> new Material[]{Material.PINK_CONCRETE, Material.LIGHT_BLUE_CONCRETE, Material.VERDANT_FROGLIGHT, Material.MOSS_BLOCK};
        };
    }

    private Location at(double ahead, double side, double high) {
        // the middle of the tunnel is the middle of the player
        Location l = home.clone().add(0, 0.9, 0).add(fwd.clone().multiply(ahead)).add(right.clone().multiply(side)).add(up.clone().multiply(high));
        l.setYaw(0);
        l.setPitch(0);
        return l;
    }

    /** Turns "right, up, forward" into this ride's directions, then rolls round the tunnel. */
    private Quaternionf turned(double roll) {
        Vector z = right.clone().crossProduct(up);
        Quaternionf q = new Quaternionf().setFromNormalized(new org.joml.Matrix3f(
                new Vector3f((float) right.getX(), (float) right.getY(), (float) right.getZ()),
                new Vector3f((float) up.getX(), (float) up.getY(), (float) up.getZ()),
                new Vector3f((float) z.getX(), (float) z.getY(), (float) z.getZ())));
        return q.rotateZ((float) roll);
    }

    private BlockDisplay slab(Location l, Material m, double sx, double sy, double sz, double ox, double oy, double roll, int light) {
        Quaternionf q = turned(roll);
        Vector3f off = new Vector3f((float) (ox - sx / 2), (float) (oy - sy / 2), (float) (-sz / 2)).rotate(q);
        BlockDisplay d = l.getWorld().spawn(at(0, 0, 0), BlockDisplay.class, e -> {
            e.setBlock(m.createBlockData());
            e.setBrightness(new Display.Brightness(light, light));
            e.setViewRange(4f);
            e.setPersistent(false);
            e.setTransformation(new Transformation(offset(off, l), q, new Vector3f((float) sx, (float) sy, (float) sz), new Quaternionf()));
        });
        s.own(d);
        drawn.put(d, new Drawn(off, l));
        return d;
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
            if (e.isValid() && !frozen) move(e, p.to);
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
            for (Piece p : pieces) if (p.to != null && p.e.isValid()) move(p.e, p.to);
        });
    }

    private void carryOn(Piece p, int now, double speed) {
        Vector left = p.to.toVector().subtract(p.from.toVector());
        double dist = left.length();
        p.ticks = Math.max(1, Math.min(58, (int) Math.ceil(dist / speed)));
        if (dist > 0.01) p.to = p.from.clone().add(left.multiply(speed * p.ticks / dist));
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
                if (p.e.isValid()) move(p.e, p.to);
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

    // ================================================================ tubes

    private double nextRing;
    private int rings;

    /** One ring of wall. Far rings sit off to the side, so the tube bends and corkscrews as it comes. */
    private void ring(int i, double speed, double bend, double twist, int n, int sides, double radius, double length) {
        Material[] m = look();
        double swing = bend * depth / far;
        double x = Math.sin(i * 0.055 + phase) * swing, y = Math.sin(i * 0.041 + phase * 2) * swing * 0.8;
        double width = 2 * radius * Math.tan(Math.PI / sides) + 0.1;
        for (int k = 0; k < sides; k++) {
            boolean lamp = (k + n) % sides == 0 || sides == 8 && (k + n) % 8 == 4;
            BlockDisplay d = slab(at(depth, x, y), lamp ? m[2] : (k + n) % 2 == 0 ? m[0] : m[1],
                    width, 0.4, length + (sides == 6 ? 1.4 : 0.2), 0, -radius, k * Math.PI * 2 / sides + i * twist, lamp ? 15 : 9);
            fly(i, d, speed, 0, 0, x, y);
        }
    }

    private void tube(int i, double speed, double bend, double twist) {
        if (i == 0) { // they start inside it, not waiting for it
            for (depth = -behind + 6; depth < far; depth += 5.4) ring(i, speed, bend, twist, rings++, 8, 5.2, 5.4);
            depth = far;
        }
        nextRing += speed;
        while (nextRing >= 5.4) {
            nextRing -= 5.4;
            depth = far - nextRing;
            ring(i, speed, bend, twist, rings++, 8, 5.2, 5.4);
        }
        depth = far;
    }

    /** Something big coming down the middle that only just misses. */
    private void nearMiss(int i, double speed) {
        double a = rng().nextDouble(Math.PI * 2), r = 2.4;
        BlockDisplay d = slab(at(far, 0, 0), look()[3], 1.9, 1.9, 1.9, 0, 0, a, 15);
        fly(i, d, speed * 1.25, Math.cos(a) * r, Math.sin(a) * r, 0, 0);
        s.after((int) (far / (speed * 1.25)), () -> {
            s.player.playSound(s.player, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.4f, 0.5f);
            s.player.playSound(s.player, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 0.7f);
            s.glitchWhip(0, 0);
        });
    }

    // ================================================================ Luke: a cable, and his connection

    private void cable(int i) {
        int len = kind.ticks;
        if (i == 0) {
            s.impact("rift");
            s.sayFriend(line("sending you to my server", "you're a packet now. go", "get in the cable"));
            s.riser(40);
            fov(1.2);
            lookAhead(20, 16);
        }
        double speed = i < 50 ? 1.8 : i < 100 ? 2.4 : 3.1; // up to 62 blocks a second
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
                nextRing = 0;
            }
        }
        if (frozen) {
            if (i % 2 == 0) s.player.playSound(s.player, Sound.BLOCK_NOTE_BLOCK_BIT, 0.8f, 0.5f);
            return;
        }
        if (i < len - 24) tube(i, speed, 24, i < 45 ? 0.01 : 0.035);
        if (i > 20 && i < len - 45 && i % 11 == 0) nearMiss(i, speed);
        wind(i, (float) (0.9 + speed * 0.25));
        rush(i, len - 22, len - 2);
    }

    // ================================================================ Alex: the floor was never there

    private void shaft(int i) {
        int len = kind.ticks;
        if (i == 0) {
            s.impact("glass");
            s.sayFriend(line("that chair had a trapdoor", "we're going to the basement tables", "red or black? think fast"));
            lookAhead(30, 18); // down
        }
        double speed = 2.5;
        if (i < len - 24) tube(i, speed, 9, 0.02);
        if (i % 30 == 1) fov(1.2 + i * 0.018);
        if (i > 14 && i < len - 45 && i % 12 == 0) nearMiss(i, speed);
        wind(i, 0.7f + i * 0.008f);
        if (i % 20 == 10) s.player.playSound(s.player, Sound.ENTITY_WARDEN_HEARTBEAT, 1.5f, 1f + i / 200f);
        if (i > 20 && i < len - 34 && i % 10 == 0) {
            boolean red = i % 20 == 0;
            s.actionBar(red ? "RED" : "BLACK", red ? Finishers.Scene.HOT_PINK : Finishers.Scene.NEON_CYAN);
        }
        if (i == len - 34) { // and there's the floor. It's green
            s.sayFriend(line("green. house wins.", "ooh, green. unlucky."));
            lookAhead(30, 32);
            s.riser(30);
            Material[] m = {Material.BLACK_CONCRETE, Material.RED_CONCRETE, Material.LIME_CONCRETE};
            for (int k = 0; k < 3; k++) {
                BlockDisplay d = slab(at(far, 0, 0), m[k], 13 - k * 4, 13 - k * 4, 0.6, 0, 0, k * Math.PI / 4, k == 2 ? 15 : 9);
                pieces.add(new Piece(d, len));
                glide(d, 32);
                Location to = at(1.4 - k * 0.1, 0, 0);
                s.after(1, () -> move(d, to));
            }
        }
        if (i == len - 3) blackout(16);
    }

    // ================================================================ the Honey Keeper: swallowed, slowly

    private void throat(int i) {
        int len = kind.ticks;
        if (i == 0) {
            far = 34;
            behind = 9;
            s.sayFriend(line("shh. just let it take you down.", "slow, baby. it's thick.", "all the way down. nice and slow."));
            s.impact("honey");
            lookAhead(12, 14);
            for (depth = -behind + 3; depth < far; depth += 3) ring(i, 0.78, 7, 0, rings++, 6, 2.6 + Math.sin(depth * 0.45) * 0.5, 3);
            depth = far;
        }
        nextRing += 0.78;
        if (nextRing >= 3 && i < len - 20) {
            nextRing -= 3;
            depth = far - nextRing;
            boolean gulp = rings % 7 == 0; // it swallows
            ring(i, 0.78, 7, 0.006, rings++, 6, gulp ? 1.7 : 2.6 + Math.sin(rings * 0.9) * 0.5, 3);
            depth = far;
        }
        if (i % 18 == 0) {
            s.player.playSound(s.player, Sound.BLOCK_HONEY_BLOCK_SLIDE, 2f, 0.5f);
            s.player.playSound(s.player, Sound.ENTITY_WARDEN_HEARTBEAT, 1.6f, 0.7f);
        }
        if (i % 36 == 20) s.player.playSound(s.player, Sound.ENTITY_GENERIC_DRINK, 1.6f, 0.5f);
        if (i % 3 == 0) s.w.spawnParticle(Particle.DRIPPING_HONEY, at(1.5, 0, 1), 10, 1.4, 0.8, 1.4, 0);
        if (i % 30 == 0) s.player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0, false, false));
        if (s.swings > 0 && i > 15) {
            s.swings = 0;
            s.actionBar(line("struggling only makes it squeeze", "it's stuck to your arms", "shhh"), Finishers.Scene.ACID_YELLOW);
            s.player.playSound(s.player, Sound.BLOCK_HONEY_BLOCK_STEP, 2f, 0.6f);
        }
        if (i == len - 26) {
            s.silence(24);
            s.sayFriend("mmm.");
            lookAhead(12, 20);
        }
        if (i == len - 5) {
            s.player.playSound(s.player, Sound.ENTITY_PLAYER_BURP, 2f, 0.5f);
            blackout(18);
        }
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
        }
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
        double straight = Math.max(0, Math.min(1, 1 - (i - 86) / 14.0)); // nothing may hide the truck
        double x = Math.sin(i * 0.05 + phase) * 26 * straight, y = Math.sin(i * 0.035) * 8 * straight;
        if (i == 0) {
            for (depth = -behind + 6; depth < far; depth += 6) tile(i, speed, x * depth / far, y * depth / far);
            depth = far;
        }
        nextTile += speed;
        while (nextTile >= 6 && i < len - 6) {
            nextTile -= 6;
            depth = far - nextTile;
            tile(i, speed, x, y);
        }
        depth = far;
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
            Location sign = at(far - 1, 0, 11);
            honk = s.w.spawn(at(0, 0, 0), TextDisplay.class, e -> {
                e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                e.setBrightness(new Display.Brightness(15, 15));
                e.setPersistent(false);
                e.setViewRange(4f);
                e.setTransformation(new Transformation(offset(new Vector3f(), sign), turned(0), new Vector3f(9), new Quaternionf()));
                e.text(Component.text("HOOOONK", net.kyori.adventure.text.format.NamedTextColor.RED, net.kyori.adventure.text.format.TextDecoration.BOLD));
            });
            s.own(honk);
            drawn.put(honk, new Drawn(new Vector3f(), sign));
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

    private void tile(int i, double speed, double x, double y) {
        tiles++;
        fly(i, slab(at(depth, x, y), Material.BLACK_CONCRETE, 13, 0.4, 6.4, 0, -1.6, 0, 7), speed, 0, 0, x, y);
        fly(i, slab(at(depth, x, y), tiles % 2 == 0 ? Material.WHITE_CONCRETE : Material.BLACK_CONCRETE, 0.3, 0.06, 4, 0, -1.36, 0, 15), speed, 0, 0, x, y);
        for (int side = -1; side <= 1; side += 2) {
            fly(i, slab(at(depth, x, y), look()[tiles % 2], 0.5, 1, 6.4, side * 6.6, -1, 0, 10), speed, 0, 0, x, y);
            if (tiles % 3 == 0) {
                fly(i, slab(at(depth, x, y), Material.GRAY_CONCRETE, 0.3, 7, 0.3, side * 6.6, 2.4, 0, 8), speed, 0, 0, x, y);
                fly(i, slab(at(depth, x, y), look()[2], 2.6, 0.3, 0.6, side * 5.4, 5.9, 0, 15), speed, 0, 0, x, y);
            }
        }
    }

    /** An oncoming car: body, windscreen, and two very bright headlights. */
    private void traffic(int i, double speed, double lane, double bx, double by) {
        double size = 1.25;
        Material[] paint = {Material.RED_CONCRETE, Material.WHITE_CONCRETE, Material.BLUE_CONCRETE, Material.YELLOW_CONCRETE, look()[1]};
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

    private void hall(BlockDisplay d) {
        pieces.add(new Piece(d, Integer.MAX_VALUE));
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
