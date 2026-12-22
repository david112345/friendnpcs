package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Cooper, the Farmhand, on a tractor pulling a very long line of hay wagons. The whole train burrows under the
 * field and comes back up through it at you; every wagon hurts to touch, every wagon can be hit, and the
 * chickens riding on them throw eggs. Phase 2 his dad shows up and the train starts circling the arena with you
 * inside. Phase 3 the hitch snaps and there are two trains.
 */
final class BossCooper extends BossFight {

    private static final Color HAY = Color.fromRGB(0xE0C040), BROWN = Color.fromRGB(0x8B5A2B), RED = Color.fromRGB(0xFF3030);

    private static final double GAP = 1.75;

    /** One hay wagon: a block you see and an invisible slime you hit. */
    private final class Wagon {
        final org.bukkit.entity.BlockDisplay hay;
        final org.bukkit.entity.Slime box;
        Location p;

        Wagon(Location at, int i) {
            p = at.clone();
            box = w.spawn(at, org.bukkit.entity.Slime.class, s -> {
                NpcBody.markOwned(s, "boss:" + friend.id);
                s.setSize(3);
                s.setInvisible(true);
                s.setAI(false);
                s.setGravity(false);
                s.setSilent(true);
                s.setCollidable(false);
                s.setRemoveWhenFarAway(false);
            });
            hay = w.spawn(at, org.bukkit.entity.BlockDisplay.class, d -> {
                NpcBody.markOwned(d, "boss:" + friend.id);
                d.setBlock((i % 4 == 3 ? org.bukkit.Material.RED_CONCRETE : org.bukkit.Material.HAY_BLOCK).createBlockData());
                d.setTeleportDuration(2);
                d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(-0.7f, 0f, -0.7f), new org.joml.AxisAngle4f(),
                        new org.joml.Vector3f(1.4f, 1.4f, 1.4f), new org.joml.AxisAngle4f()));
            });
            extraBodies.add(box);
            extraBodies.add(hay);
        }

        /** Dragged along by whatever is in front of it. */
        void follow(Location front) {
            Vector d = p.toVector().subtract(front.toVector());
            double l = d.length();
            if (l > GAP) p = front.clone().add(d.multiply(GAP / l));
            Location to = p.clone();
            to.setYaw(yawTo(p, front));
            to.setPitch((float) Math.max(-80, Math.min(80, -Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, (front.getY() - p.getY()) / GAP)))))));
            hay.teleport(to);
            to.setPitch(0);
            box.teleport(to);
            if (!exhausted) touch(p, 1.15, 1.4, 6, false);
        }
    }

    private final List<Wagon> train = new ArrayList<>();
    private final List<Wagon> loose = new ArrayList<>(); // phase 3: the back half, on its own
    private Vector go = new Vector(0.3, 0, 0), looseGo = new Vector(0, 0.3, 0);
    private Location looseHead;
    private double lap;
    private Location burst;
    private IronGolem dad;
    private boolean dadDied;

    BossCooper(FriendNPCsPlugin plugin, Bosses bosses, Friend friend, Location center, double radius, UUID starter) {
        super(plugin, bosses, friend, center, radius, starter);
        scale = 1.9;
        contactDamage = 11;
        faceTravel = true;
    }

    @Override
    String epithet() {
        return "the Farmhand";
    }

    @Override
    TextColor color() {
        return NamedTextColor.GOLD;
    }

    @Override
    BossBar.Color barColor() {
        return BossBar.Color.YELLOW;
    }

    @Override
    String[] openLines() {
        return new String[]{"dad said I could fight you if I finished my chores", "I'm not that dumb. watch."};
    }

    @Override
    protected void onBodySpawned() {
        int n = radius >= 17 ? 14 : 11;
        for (int i = 0; i < n; i++) train.add(new Wagon(pos.clone().add(0, -i * 0.5, 0), i));
        w.playSound(pos, Sound.ENTITY_MINECART_RIDING, 1.5f, 0.6f);
    }

    /** The train goes under the field. That's the whole point of it. */
    @Override
    void clampPos() {
        double y = pos.getY();
        inside(pos);
        if (!exhausted && y < floorY) pos.setY(Math.max(floorY - 7, y));
    }

    @Override
    void idle() {
        LivingEntity tg = target();
        if (tg != null) hunt(tg);
    }

    private void hunt(LivingEntity tg) {
        pos = steer(pos, go, tg, phase == 1 ? 0.62 : phase == 2 ? 0.72 : 0.8);
    }

    /** Turns hard underground and barely at all in the air, so it always overshoots and has to come round again. */
    private Location steer(Location at, Vector v, LivingEntity tg, double top) {
        boolean under = at.getY() < floorY - 0.3;
        Vector want = bodyCenter(tg).toVector().subtract(at.toVector());
        if (want.lengthSquared() > 0.01) want.normalize().multiply(top);
        v.add(want.subtract(v).multiply(under ? 0.13 : 0.035));
        if (!under) v.setY(v.getY() - 0.028);
        if (v.length() > top * 1.25) v.normalize().multiply(top * 1.25);
        Location to = at.clone().add(v);
        double dx = to.getX() - center.getX(), dz = to.getZ() - center.getZ();
        if (Math.hypot(dx, dz) > radius - 1.5) { // turns away from the wall
            v.add(new Vector(-dx, 0, -dz).normalize().multiply(0.12));
        }
        if (to.getY() < floorY - 5) v.setY(Math.abs(v.getY()) * 0.6 + 0.1);
        if ((at.getY() < floorY) != (to.getY() < floorY)) {
            Location hole = floorAt(to);
            w.spawnParticle(Particle.BLOCK, hole, 40, 0.9, 0.2, 0.9, 0.1, org.bukkit.Material.DIRT.createBlockData());
            w.playSound(hole, Sound.ENTITY_WARDEN_EMERGE, 0.8f, 1.8f);
        } else if (under && t % 3 == 0) { // you can see it coming under the grass
            w.spawnParticle(Particle.BLOCK, floorAt(to).add(0, 0.1, 0), 8, 0.5, 0, 0.5, 0, org.bukkit.Material.DIRT.createBlockData());
        }
        return to;
    }

    /** The chickens in the wagons, one after another. */
    private void eggs(int every) {
        if (t % every != 0) return;
        List<Wagon> all = new ArrayList<>(train);
        all.addAll(loose);
        all.removeIf(x -> x.p.getY() < floorY + 0.3);
        LivingEntity tg = randomTarget();
        if (all.isEmpty() || tg == null) return;
        Location from = all.get(rng().nextInt(all.size())).p.clone().add(0, 1.5, 0);
        shoot(from, aim(from, tg, 0.62, false), 5, "egg", 0.6);
        w.playSound(from, Sound.ENTITY_CHICKEN_EGG, 1f, 1.2f);
    }

    /** Round and round with you in the middle, every wagon throwing in turn. */
    private void circle(int at) {
        if (at == 0) {
            say(pick("circle the wagons!", "yer surrounded", "round and round"));
            lap = Math.atan2(pos.getZ() - center.getZ(), pos.getX() - center.getX());
        }
        lap += 0.075;
        double r = Math.min(radius - 2.5, 13) - at * 0.045; // closing in
        glide(center.clone().add(Math.cos(lap) * r, 0.4 + Math.sin(lap * 3) * 0.9, Math.sin(lap) * r), 1.1);
        go = new Vector(-Math.sin(lap), 0, Math.cos(lap)).multiply(0.7);
        if (at > 20 && at % 4 == 0 && !train.isEmpty()) {
            Wagon x = train.get(at / 4 % train.size());
            Location from = x.p.clone().add(0, 1, 0);
            Vector in = center.toVector().subtract(from.toVector()).setY(0);
            if (in.lengthSquared() > 1) shoot(from, in.normalize().multiply(0.45), 5, "wheat", 0.7);
        }
    }

    /** Goes quiet, then comes straight up under your feet. */
    private void breach(int at) {
        int a = at % 45;
        LivingEntity tg = pickTarget(at / 45);
        if (at == 0) say(pick("*goes under*", "guess where", "dad calls this one the gopher"));
        if (a < 22) {
            Location under = floorAt(tg.getLocation()).add(0, -6, 0);
            glide(under, 0.9);
            burst = floorAt(tg.getLocation());
            if (a % 3 == 0) w.spawnParticle(Particle.BLOCK, floorAt(pos).add(0, 0.1, 0), 20, 0.8, 0, 0.8, 0, org.bukkit.Material.DIRT.createBlockData());
        } else if (a == 22) {
            circle(burst, 2.8, 12, 10, RED, () -> shockwave(burst, 0.42, 9, 7, BROWN));
            sound(Sound.ENTITY_WARDEN_DIG, 1.5f, 1.6f);
        } else if (a >= 31) {
            glide(burst.clone().add(0, 11, 0), 1.25);
            go = new Vector(0.2, 0.6, 0);
        }
        dashing = a >= 31;
        if (at == 134) dashing = false;
    }

    @Override
    void lastStand(int at) {
        if (at == 25) lap = Math.atan2(pos.getZ() - center.getZ(), pos.getX() - center.getX());
        circle(Math.min(at, 90) + 1);
        lap += 0.03;
        eggs(5);
    }

    @Override
    int restTicks() {
        return 30;
    }

    @Override
    List<Move> moves() {
        if (phase == 1) return List.of(new Move("hunt", 130, 1), new Move("breach", 135, 1), new Move("hunt", 110, 1), new Move("hay", 90, 1));
        if (phase == 2) return List.of(new Move("circle", 110, 1), new Move("hunt", 130, 1), new Move("breach", 135, 1),
                new Move("pitchfork", 50, 1), new Move("hunt", 110, 1));
        return List.of(new Move("hunt", 150, 1), new Move("stampede", 100, 1), new Move("breach", 135, 1),
                new Move("hunt", 130, 1), new Move("circle", 100, 1));
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        switch (move) {
            case "hunt" -> {
                if (at == 0) say(pick("CHOO CHOO", "dad lets me drive the big one", "HYAH"));
                hunt(tg);
                eggs(phase == 1 ? 13 : phase == 2 ? 9 : 6);
            }
            case "circle" -> circle(at);
            case "breach" -> breach(at);
            case "pitchfork" -> {
                idle();
                if (at == 0) say(pick("HYAH", "pitchfork time", "dad lets me use the big one now"));
                if (at == 10 || at == 30 || (phase == 3 && at == 45)) {
                    LivingEntity pt = pickTarget(at / 15);
                    if (pt == null) pt = tg;
                    Location from = eye();
                    fan(from, aim(from, pt, 0.8, at != 10), phase == 1 ? 3 : 5, 40, 0.8, 8, "trident", 1.0);
                    sound(org.bukkit.Sound.ITEM_TRIDENT_THROW, 2f, 0.8f);
                }
            }
            case "hay" -> hayLanes(at, phase == 1 ? 3 : 5, 0.55);
            case "stampede" -> hayLanes(at, 7, 0.7);
            default -> {
            }
        }
    }

    /** Hay bales roll across the arena in straight lanes. The lanes flash first. */
    private void hayLanes(int at, int lanes, double speed) {
        if (at == 0) {
            say(pick("HAY BALES", "*kicks the hay*", "this is what dad calls a workout"));
            double dirA = Math.toRadians(rng().nextDouble(360));
            Vector dir = new Vector(Math.cos(dirA), 0, Math.sin(dirA));
            Vector side = new Vector(-dir.getZ(), 0, dir.getX());
            double gap = (radius * 2 - 2) / lanes;
            int skip = rng().nextInt(lanes); // one lane is always safe
            for (int i = 0; i < lanes; i++) {
                if (i == skip) continue;
                double off = -radius + 1 + gap * (i + 0.5);
                boolean flip = lanes >= 7 && i % 2 == 1;
                Vector d = flip ? dir.clone().multiply(-1) : dir.clone();
                Location start = center.clone().add(side.clone().multiply(off)).subtract(d.clone().multiply(radius)).add(0, 0.9, 0);
                Location end = start.clone().add(d.clone().multiply(radius * 2));
                int delay = 25 + (lanes >= 7 ? (i % 3) * 8 : 0);
                for (int k = 0; k < delay; k += 4) bosses.later(k, () -> {
                    if (!ended) lineWarn(start, end, HAY);
                });
                bosses.later(delay, () -> {
                    if (ended) return;
                    Shot s = shoot(start, d.clone().multiply(speed), 10, "hay_block", 1.8);
                    s.r = 1.1;
                    s.life = (int) (radius * 2 / speed) + 5;
                    s.each = sh -> {
                        if (sh.age % 3 == 0) w.spawnParticle(Particle.BLOCK, sh.loc().add(0, -0.6, 0), 3, 0.4, 0, 0.4, 0,
                                org.bukkit.Material.HAY_BLOCK.createBlockData());
                    };
                    w.playSound(start, Sound.BLOCK_GRASS_BREAK, 1.5f, 0.6f);
                });
            }
        }
        LivingEntity tg = target();
        if (tg != null) idle();
    }

    @Override
    void always() {
        Location front = pos;
        for (Wagon x : train) {
            x.follow(front);
            front = x.p;
        }
        if (looseHead != null) {
            LivingEntity tg = secondaryTarget();
            if (exhausted) looseHead = toward(looseHead, floorAt(looseHead), 0.4);
            else if (tg != null) looseHead = steer(looseHead, looseGo, tg, 0.7);
            front = looseHead;
            for (Wagon x : loose) {
                x.follow(front);
                front = x.p;
            }
        }
        if (t % 4 == 0 && pos.getY() > floorY) w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, pos.clone().add(0, scale * 2, 0), 1, 0.1, 0.1, 0.1, 0.01);
        if (dad != null && !dad.isValid()) {
            dad = null;
            damageTaken = 1.0;
            if (!dadDied) {
                dadDied = true;
                say("DAD NO. ...okay he's fine he just went home. BUT STILL.");
            }
        }
        if (dad != null && t % 5 == 0) {
            w.spawnParticle(Particle.HAPPY_VILLAGER, pos.clone().add(0, scale * 2, 0), 2, 0.4, 0.2, 0.4);
        }
    }

    @Override
    void hitBody(org.bukkit.entity.Player by, org.bukkit.entity.Entity what, double amount) {
        super.hitBody(by, what, what.equals(body) ? amount : amount * 0.75);
    }

    @Override
    String shieldHint() {
        return "Cooper's dad has his back.";
    }

    @Override
    void onPhase(int ph) {
        if (ph == 2) {
            dad = summon(IronGolem.class, center.clone().add(2, 0.5, 2), "Cooper's Dad", g -> {
                g.setPlayerCreated(false);
                var hpAttr = g.getAttribute(Attribute.MAX_HEALTH);
                if (hpAttr != null) hpAttr.setBaseValue(160);
                g.setHealth(160);
            });
            damageTaken = 0.5;
        }
        if (ph == 3) { // the hitch snaps
            for (int i = train.size() / 2; i < train.size(); ) loose.add(train.remove(i));
            looseHead = loose.get(0).p.clone();
            say("the hitch! ...no wait that's better");
        }
    }

    @Override
    String phaseLine(int ph) {
        return ph == 2 ? "DAAAAAD" : "okay I'm actually mad now";
    }

    @Override
    String winLine() {
        return pick("I'm not that dumb!!", "dad's gonna be so proud");
    }

    @Override
    String loseLine() {
        return "ow. okay. you win. don't tell dad. actually tell dad, he'll think it's funny.";
    }
}
