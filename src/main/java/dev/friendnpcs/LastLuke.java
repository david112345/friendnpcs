package dev.friendnpcs;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.util.TriState;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * "It's not lag, you're just bad." Luke blames lag for everything, and this time it's real, only it's yours. Every few seconds a
 * ghost of you is left standing where you are, and two seconds later you're yanked back to it. The further you got, the harder your
 * next hit lands, if he's in reach when you land. Everything else you do to him barely registers.
 *
 * Each snap he does one of four things about it, always in the same order: a spin that hits everyone close before they're pulled
 * back, a shot aimed at the ghosts for just after, waiting next to one ghost, or fire where people were about to leave theirs.
 */
final class LastLuke extends LastPhase {

    private static final int LAG = 40, WINDOW = 22;     // how long a ghost stands; how long after a snap the big hit is on
    private static final int SHOT = 13, SWING = 14;     // ticks after the snap
    private static final double BLAST = 6.2, NEAR = 7, FIRE = 2.8, CHIP = 0.1;
    private static final Color RED = Color.fromRGB(0xFF3030), ORANGE = Color.fromRGB(0xFF9020);
    private static final Component PING = Component.text("  8ms", NamedTextColor.GREEN).decoration(TextDecoration.BOLD, false);

    private enum Round {SPIN, PREFIRE, CAMP, MOLLY}

    /** One player's terrible connection. */
    private static final class Link {
        Location back;          // where the ghost stands; null when there isn't one
        Mannequin ghost;
        TextDisplay sign;
        double power;           // 0 to 1, how far the last snap pulled them
        int window, late, saves, quiet;
        long landed;
        boolean taut;
    }

    private BossFight.Part alt;
    private final Map<UUID, Link> links = new HashMap<>();
    private final List<Location> fires = new ArrayList<>();
    private final List<Vector> aims = new ArrayList<>();

    private Round round = Round.SPIN;
    private int turn;                    // rounds so far
    private int lag = -1;                // ticks since the ghosts appeared, or -1 between snaps
    private int since = WINDOW, gap = WINDOW + 56; // the first one's slow: it's the lesson
    private Location at;                 // his feet, without the bunny hops
    private Vector v = new Vector();
    private UUID mark;                   // who this round is about
    private boolean jammed;              // someone hit him before he got his shot off
    private int reel;
    private Vector shove;
    private float spin;
    private long quietUntil;

    LastLuke(BossLuke f, BossFight.Part alt) {
        super(f);
        this.alt = alt;
    }

    @Override
    String title() {
        return "999 PING";
    }

    @Override
    String subtitle() {
        return "your ghost pulls you back. use it";
    }

    @Override
    void start() {
        f.contactDamage = 0; // you're supposed to stand next to him
        if (alt != null) {
            String name = "xX_" + f.friend.name() + "_Xx left the game";
            TextDisplay e = sign(alt.chest().add(0, 0.6, 0), Component.text(name, NamedTextColor.YELLOW), 1.3f);
            f.add(new BossFight.Hazard() {
                int age;

                @Override
                public boolean tick() {
                    return ++age < 60;
                }

                @Override
                public void remove() {
                    e.remove();
                }
            });
            alt.gone();
            alt = null;
        }
        f.say("kicked my alt. need the bandwidth");
        tag(PING);
    }

    // ================================================================ the clock

    @Override
    void tick(int now) {
        if (at == null) at = f.pos.clone();
        Set<UUID> here = new HashSet<>();
        for (Player p : players()) here.add(p.getUniqueId());
        links.entrySet().removeIf(e -> { // someone who logged off never gets released
            if (here.contains(e.getKey())) return false;
            clear(e.getValue());
            return true;
        });
        for (Link l : links.values()) {
            if (l.window > 0) l.window--;
            if (l.quiet > 0) l.quiet--;
        }
        if (lag >= 0) {
            for (Player p : players()) ghost(p);
            during(lag);
            if (++lag == LAG) {
                lag = -1;
                since = 0;
                gap = WINDOW + 18 + (int) (32 * Math.min(1, f.hp / (f.maxHp / 3)));
                for (Player p : players()) snap(p);
            }
        } else {
            since++;
            for (Player p : players()) {
                Link l = links.get(p.getUniqueId());
                if (l != null && l.back != null) snap(p); // was mid-dash
            }
            if (since <= WINDOW) after(since);
            else between(since - WINDOW - 1);
            if (since >= gap) save();
        }
        meter(now);
        double hop = v.length() > 0.12 ? Math.abs(Math.sin(f.t * 0.33)) * 0.9 : 0;
        f.pos = at.clone().add(0, hop, 0);
    }

    /** A ghost of everyone, right where they are. */
    private void save() {
        lag = 0;
        spin = f.body.getLocation().getYaw();
        jammed = false;
        aims.clear();
        for (Player p : players()) {
            if (p.isDead() || !f.inArena(p.getLocation())) continue;
            Link l = links.computeIfAbsent(p.getUniqueId(), k -> new Link());
            clear(l);
            l.back = p.getLocation();
            f.inside(l.back);
            l.taut = false;
            l.late = 0;
            l.window = 0;
            l.saves++;
            l.ghost = f.w.spawn(l.back, Mannequin.class, m -> {
                NpcBody.markOwned(m, "boss:" + f.friend.id);
                m.setDescription(null);
                m.setImmovable(true);
                m.setGravity(false);
                m.setCollidable(false);
                m.setInvulnerable(true);
                m.setSilent(true);
                m.setGlowing(true);
                m.setProfile(ResolvableProfile.resolvableProfile(p.getPlayerProfile()));
                m.getEquipment().setItemInMainHand(p.getInventory().getItemInMainHand().clone());
            });
            l.sign = sign(l.back.clone().add(0, 2.25, 0), Component.empty(), 1.1f);
            p.playSound(p, Sound.BLOCK_BEACON_DEACTIVATE, 0.9f, 1.7f);
            p.playSound(p, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 0.9f, 1.4f);
            if (l.saves <= 2) f.kit.note(p, Component.text("your ghost stays here. RUN, it pulls you back in 2s", NamedTextColor.AQUA));
        }
        begin();
    }

    /** The ghost flickers and counts down, and the band to it goes from grey to gold as it stretches. */
    private void ghost(Player p) {
        Link l = links.get(p.getUniqueId());
        if (l == null || l.back == null || !l.ghost.isValid()) return;
        int left = LAG - lag;
        int every = left > 20 ? 5 : left > 8 ? 3 : 1;
        if (lag % every == 0) l.ghost.setInvisible(!l.ghost.isInvisible()); // glowing and invisible: only an outline
        if (lag % 4 == 0) {
            l.sign.text(Component.text(p.getName(), NamedTextColor.WHITE).append(Component.newline())
                    .append(Component.text(String.format("%.1fs", left / 20.0), left > 20 ? NamedTextColor.AQUA : left > 8 ? NamedTextColor.YELLOW : NamedTextColor.RED)));
            l.ghost.setVisualFire(burning(l.back) ? TriState.TRUE : TriState.NOT_SET);
        }
        if (left == 30 || left == 20 || left == 12 || left == 7 || left == 3) {
            p.playSound(p, Sound.BLOCK_TRIPWIRE_CLICK_ON, 1f, 2f - left / 30f);
            p.playSound(l.back, Sound.BLOCK_TRIPWIRE_CLICK_ON, 0.8f, 2f - left / 30f);
        }
        if (p.getWorld() != f.w) return;
        double d = p.getLocation().distance(l.back), power = power(d);
        if (power >= 1 && !l.taut) {
            l.taut = true;
            p.playSound(p, Sound.ITEM_CROSSBOW_LOADING_END, 1f, 1.3f);
        }
        if (lag % 2 == 0 && d > 1.5) {
            Vector from = l.back.toVector().add(new Vector(0, 1, 0));
            Vector step = p.getLocation().add(0, 0.8, 0).toVector().subtract(from);
            Particle.DustOptions dust = new Particle.DustOptions(power >= 1 ? Color.fromRGB(0xFFC020) : power > 0 ? Color.fromRGB(0x40E0FF) : Color.fromRGB(0x909090),
                    (float) (0.7 + power * 0.7));
            int n = (int) Math.min(16, d / 0.6);
            for (int i = 1; i < n; i++) {
                Vector s = from.clone().add(step.clone().multiply(i / (double) n));
                p.spawnParticle(Particle.DUST, s.getX(), s.getY(), s.getZ(), 1, 0, 0, 0, 0, dust);
            }
        }
    }

    private static double power(double stretch) {
        return Math.max(0, Math.min(1, (stretch - 3) / 5));
    }

    /** Back you go, still looking wherever you're looking. */
    private void snap(Player p) {
        Link l = links.get(p.getUniqueId());
        if (l == null || l.back == null) return;
        Location from = p.getLocation();
        if (p.isDead() || !f.inArena(from)) {
            clear(l);
            return;
        }
        if (f.kit.safe(p) && l.late++ < 6) return; // let a dash finish
        Location to = room(l.back);
        if (to == null) { // something's been built there since
            clear(l);
            return;
        }
        l.power = power(from.distance(to));
        clear(l);
        if (p.isInsideVehicle()) p.leaveVehicle();
        if (p.isGliding()) p.setGliding(false);
        f.w.spawnParticle(Particle.REVERSE_PORTAL, from.clone().add(0, 1, 0), 20, 0.3, 0.6, 0.3, 0.05);
        yank(p, to);
        p.setFallDistance(0);
        l.landed = f.t;
        f.w.spawnParticle(Particle.END_ROD, to.clone().add(0, 1, 0), 12, 0.3, 0.6, 0.3, 0.08);
        f.w.playSound(to, Sound.ENTITY_PLAYER_TELEPORT, 1f, 1.5f);
        f.w.playSound(to, Sound.BLOCK_GLASS_BREAK, 0.8f, 1.6f);
        boolean near = to.distance(at) <= NEAR;
        l.window = near && l.power > 0 ? WINDOW : 0;
        if (l.window > 0) {
            p.playSound(p, Sound.ITEM_CROSSBOW_SHOOT, 1f, 0.8f);
            f.kit.note(p, Component.text("HIT HIM. NOW", NamedTextColor.GOLD).decorate(TextDecoration.BOLD));
        } else {
            f.kit.note(p, Component.text(near ? "you barely moved. run further from your ghost" : "leave your ghost right next to him", NamedTextColor.GRAY));
        }
    }

    /**
     * Moves them without touching where they look. The API always sends a direction too, and by the time it arrives it's the one they
     * had a moment ago, so mid-turn their head jerks back. The game's own packet can say "turn by nothing", so ask the server for that.
     */
    private static void yank(Player p, Location to) {
        try {
            Object handle = p.getClass().getMethod("getHandle").invoke(p);
            Object connection = handle.getClass().getField("connection").get(handle);
            Class<?> vec = Class.forName("net.minecraft.world.phys.Vec3"), move = Class.forName("net.minecraft.world.entity.PositionMoveRotation");
            Object there = vec.getConstructor(double.class, double.class, double.class).newInstance(to.getX(), to.getY(), to.getZ());
            Object still = vec.getConstructor(double.class, double.class, double.class).newInstance(0.0, 0.0, 0.0);
            Object change = move.getConstructor(vec, vec, float.class, float.class).newInstance(there, still, 0f, 0f);
            Object keep = Class.forName("net.minecraft.world.entity.Relative").getField("ROTATION").get(null);
            connection.getClass().getMethod("teleport", move, Set.class).invoke(connection, change, keep);
        } catch (ReflectiveOperationException | RuntimeException e) {
            to.setYaw(p.getYaw());
            to.setPitch(p.getPitch());
            p.teleport(to);
        }
    }

    /** Somewhere to stand at (or just over) a spot, or null. */
    private Location room(Location spot) {
        for (double up = 0; up <= 1; up += 0.5) {
            Location l = spot.clone().add(0, up, 0);
            double x = l.getX(), y = l.getY(), z = l.getZ();
            if (!f.w.hasCollisionsIn(new BoundingBox(x - 0.28, y + 0.05, z - 0.28, x + 0.28, y + 1.75, z + 0.28))) return l;
        }
        return null;
    }

    /** Their ping, where the XP level goes: it climbs until a ghost appears, then the bar runs out until the snap. */
    private void meter(int now) {
        if (now % 3 != 0) return;
        double full = lag >= 0 ? 1 - lag / (double) LAG : Math.min(1, since / (double) gap);
        int ping = lag >= 0 ? 999 : 30 + (int) (500 * full * full * full) + BossFight.rng().nextInt(12);
        for (Player p : players()) p.sendExperienceChange((float) Math.max(0, Math.min(1, full)), ping);
    }

    // ================================================================ what he does about it

    /** After the big hit is off, until the next ghost: gets where he wants to be. */
    private void between(int k) {
        if (k == 0) {
            round = Round.values()[turn++ % 4];
            fires.clear();
            tag(PING);
            f.overrideYaw = null;
            f.dashing = false;
            if (shove != null) v = shove;
            shove = null;
            List<LivingEntity> ts = targets();
            mark = ts.isEmpty() ? null : ts.get((turn + turn / 4) % ts.size()).getUniqueId(); // four moves: with two players, take turns at each
            if (round == Round.MOLLY) throwFire();
        }
        LivingEntity tg = marked();
        if (tg == null) return;
        Location tl = tg.getLocation();
        Vector off = at.toVector().subtract(tl.toVector()).setY(0);
        double d = off.length();
        off = BossFight.unit(off);
        switch (round) {
            case SPIN -> go(tl.clone().add(off.multiply(2.4)), 0.65);
            case MOLLY -> go(clearOfFire(tl), 0.5);
            default -> { // strafing, badly
                off.rotateAroundY(Math.sin(f.t / 16.0) * 0.7);
                go(tl.clone().add(off.multiply(Math.max(3, Math.min(5.5, d)))), 0.32);
            }
        }
    }

    private void go(Location dest, double top) {
        dest.setY(Math.max(f.floorY, dest.getY()));
        Vector want = dest.toVector().subtract(at.toVector()).multiply(0.3);
        if (want.length() > top) want.normalize().multiply(top);
        v.add(want.clone().setY(0).subtract(v).multiply(0.3));
        at.add(v.getX(), want.getY(), v.getZ());
        f.inside(at);
    }

    /** The ghosts are up. */
    private void begin() {
        if (round != Round.CAMP) v = new Vector();
        switch (round) {
            case SPIN -> f.say(turn == 1 ? "it's not lag. you're just bad" : BossFight.pick("360 no scope", "stand still for the montage", "watch this. 360"));
            case PREFIRE -> f.say(BossFight.pick("prefiring your spawn", "it's called game sense", "I know where you'll be"));
            case CAMP -> f.say(BossFight.pick("spawn camping is a strat", "I'll wait here", "hurry up and lag back"));
            case MOLLY -> f.say(BossFight.pick("don't lag back into that", "full auto", "cracked at this game btw"));
        }
    }

    /** Where someone is going to be after the snap. */
    private Location spawnOf(LivingEntity e) {
        Link l = links.get(e.getUniqueId());
        return l != null && l.back != null ? l.back.clone() : e.getLocation();
    }

    private void during(int k) {
        switch (round) {
            case SPIN -> {
                if (k < 30) {
                    spin += 8 + k * 1.6f;
                    f.overrideYaw = spin % 360;
                    if (k % 3 == 0) ring(at, BLAST, k > 20 ? RED : ORANGE, k > 20 ? 1.7f : 1.2f);
                    if (k % 6 == 0) f.sound(Sound.ENTITY_BREEZE_CHARGE, 1.2f, 0.7f + k / 30f);
                } else if (k == 30) {
                    blast();
                    f.overrideYaw = null;
                    tag(Component.text("  reloading...", NamedTextColor.GOLD).decoration(TextDecoration.BOLD, false));
                    f.sound(Sound.ITEM_CROSSBOW_LOADING_START, 1.5f, 0.8f);
                }
            }
            case PREFIRE -> {
                if (k == 0) for (LivingEntity e : targets()) aims.add(spawnOf(e).toVector().add(new Vector(0, 1, 0)));
                aimLines(k);
                if (k == 25) f.sound(Sound.ITEM_CROSSBOW_LOADING_MIDDLE, 1.5f, 0.7f);
            }
            case CAMP -> {
                LivingEntity e = marked();
                if (e == null) return;
                Location g = spawnOf(e);
                Vector in = BossFight.unit(f.center.toVector().subtract(g.toVector()).setY(0));
                go(g.clone().add(in.multiply(2)), 0.75);
                f.overrideYaw = BossFight.yawTo(at, g);
                boolean there = at.distance(g) < 3;
                f.dashing = there && k < LAG - 8 && k / 4 % 2 == 0; // teabagging
                if (there && k % 8 == 0) f.sound(Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.4f, 0.7f);
                if (k % 3 == 0) ring(at, 3.4, k > 20 ? RED : ORANGE, 1.2f);
            }
            case MOLLY -> {
                f.overrideYaw = null;
                LivingEntity e = f.pickTarget(k / 4);
                if (e == null || k < 8 || k > 32 || k % 4 != 0) return;
                f.shoot(f.eye(), f.aim(f.eye(), e, 0.95, false), 6, "arrow", 0.7).life = 40;
                f.sound(Sound.ENTITY_ARROW_SHOOT, 1.1f, 1.7f);
                if (k == 32) f.sound(Sound.ITEM_CROSSBOW_LOADING_START, 1.5f, 0.8f);
            }
        }
    }

    /** They've just landed. What he had waiting for them, unless one of them was quicker. */
    private void after(int k) {
        if (reel > 0) {
            reel--;
            f.overrideYaw = BossFight.rng().nextFloat() * 360;
            if (reel == 0) f.overrideYaw = null;
        }
        if (jammed) return;
        if (round == Round.PREFIRE) {
            if (k < SHOT) aimLines(LAG + k);
            else if (k == SHOT) fire();
        } else if (round == Round.CAMP) {
            f.dashing = false;
            if (k == 2) f.sound(Sound.ENTITY_BREEZE_INHALE, 1.4f, 1.4f);
            if (k < SWING && k % 3 == 0) ring(at, 3.4, RED, 1.7f);
            if (k == SWING) swing();
        }
    }

    private LivingEntity marked() {
        List<LivingEntity> ts = targets();
        for (LivingEntity e : ts) if (e.getUniqueId().equals(mark)) return e;
        if (ts.isEmpty()) return null;
        mark = ts.getFirst().getUniqueId();
        return ts.getFirst();
    }

    private void blast() {
        for (int i = 0; i < 20; i++) {
            double a = Math.PI * 2 * i / 20;
            for (double r = 1.5; r <= BLAST; r += 1.2) {
                f.w.spawnParticle(Particle.CRIT, at.getX() + Math.cos(a) * r, at.getY() + 1.4, at.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0.05);
            }
        }
        f.w.spawnParticle(Particle.EXPLOSION, f.chest(), 3, 1.5, 0.5, 1.5);
        f.sound(Sound.ENTITY_GENERIC_EXPLODE, 1.6f, 1.5f);
        f.sound(Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1.6f, 0.8f);
        for (LivingEntity e : targets()) {
            if (e.getLocation().distance(at) <= BLAST) hit(e, 16);
        }
    }

    /** From him, through each ghost, and on out the other side. */
    private void aimLines(int k) {
        if (!aims.isEmpty()) f.overrideYaw = BossFight.yawTo(at, aims.getFirst().toLocation(f.w));
        if (k % 2 != 0) return;
        Color c = k >= LAG ? RED : ORANGE;
        Location eye = f.eye();
        for (Vector a : aims) {
            Vector d = a.clone().subtract(eye.toVector());
            f.lineWarn(eye, eye.clone().add(d.clone().add(BossFight.unit(d).multiply(k >= LAG ? 6 : 0))), c);
        }
        if (k % 10 == 0) f.sound(Sound.BLOCK_TRIPWIRE_CLICK_OFF, 1f, 0.6f);
    }

    private void fire() {
        Location eye = f.eye();
        for (Vector a : aims) {
            Vector d = BossFight.unit(a.clone().subtract(eye.toVector()));
            for (double s = 0.5; s < 22; s += 0.7) f.w.spawnParticle(Particle.ELECTRIC_SPARK, eye.clone().add(d.clone().multiply(s)), 2, 0.05, 0.05, 0.05, 0);
            for (LivingEntity e : targets()) {
                Vector rel = BossFight.bodyCenter(e).toVector().subtract(eye.toVector());
                double along = Math.max(0, rel.dot(d));
                if (along < 24 && rel.subtract(d.clone().multiply(along)).length() < 0.95) hit(e, 16);
            }
        }
        f.sound(Sound.ENTITY_GENERIC_EXPLODE, 1.4f, 1.9f);
        f.sound(Sound.ITEM_TRIDENT_THROW, 1.4f, 1.6f);
    }

    private void swing() {
        f.w.spawnParticle(Particle.SWEEP_ATTACK, f.chest(), 8, 1.6, 0.5, 1.6, 0);
        f.sound(Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.6f, 0.6f);
        for (LivingEntity e : targets()) {
            if (e.getLocation().distance(at) <= 3.6) hit(e, 15);
        }
    }

    private void hit(LivingEntity e, double dmg) {
        if (!f.hurt(e, dmg)) return;
        Vector away = BossFight.unit(e.getLocation().toVector().subtract(at.toVector()).setY(0));
        e.setVelocity(away.multiply(0.6).setY(0.35));
        if (f.t < quietUntil) return;
        quietUntil = f.t + 90;
        f.say(BossFight.pick("skill issue", "I have 8 ping btw", "get better wifi", "works on my end", "not lag. you're just bad"));
    }

    // ================================================================ fire

    private void throwFire() {
        for (LivingEntity e : targets()) {
            Location spot = ground(e.getLocation());
            boolean covered = false;
            for (Location o : fires) if (o.distance(spot) < FIRE) covered = true;
            if (covered) continue;
            fires.add(spot);
            Location from = f.eye();
            int flight = 14;
            Vector out = spot.toVector().subtract(from.toVector()).multiply(1.0 / flight);
            BossFight.Shot s = f.shoot(from, out.setY(out.getY() + 0.05 * (flight + 1) / 2), 0, "fire_charge", 0.9);
            s.gravity = 0.05;
            s.life = flight;
            burn(spot, gap - since + LAG / 2, gap - since + LAG + WINDOW);
        }
        f.sound(Sound.ENTITY_WITCH_THROW, 1.5f, 0.6f);
        if (!fires.isEmpty()) f.say(BossFight.pick("molly out", "MOLLY. move"));
    }

    private static final double[][] FLAMES = {{0, 0}, {1.5, 0.4}, {-0.6, 1.5}, {-1.6, -0.5}, {0.5, -1.6}};

    /** A ring to stay out of, then it's on fire. Someone pulled back into it gets a moment to dash out. */
    private void burn(Location spot, int lit, int out) {
        List<Entity> flames = new ArrayList<>();
        f.add(new BossFight.Hazard() {
            int age;

            @Override
            public boolean tick() {
                age++;
                if (age % 3 == 0) ring(spot, FIRE, age < lit ? ORANGE : RED, 1.5f);
                if (age < lit) {
                    if (age > 14 && age % 2 == 0) f.w.spawnParticle(Particle.SMALL_FLAME, spot, 5, 1.2, 0.1, 1.2, 0.01);
                    return true;
                }
                if (age == lit) {
                    f.w.playSound(spot, Sound.ITEM_FIRECHARGE_USE, 1.4f, 0.8f);
                    for (double[] o : FLAMES) flames.add(flame(spot.clone().add(o[0], 0, o[1])));
                }
                if (age % 2 == 0) f.w.spawnParticle(Particle.FLAME, spot.clone().add(0, 0.4, 0), 8, 1.3, 0.3, 1.3, 0.02);
                for (LivingEntity e : targets()) {
                    Location l = e.getLocation();
                    Link k = links.get(e.getUniqueId());
                    if (k != null && f.t - k.landed < 10) continue;
                    if (Math.hypot(l.getX() - spot.getX(), l.getZ() - spot.getZ()) > FIRE || Math.abs(l.getY() - spot.getY()) > 2) continue;
                    if (f.hurt(e, 9)) f.w.playSound(l, Sound.ENTITY_PLAYER_HURT_ON_FIRE, 1f, 1f);
                }
                return age < out;
            }

            @Override
            public void remove() {
                for (Entity e : flames) e.remove();
            }
        });
    }

    private BlockDisplay flame(Location l) {
        l.setYaw(0);
        l.setPitch(0);
        return f.w.spawn(l, BlockDisplay.class, d -> {
            NpcBody.markOwned(d, "boss:" + f.friend.id);
            d.setBlock(Material.FIRE.createBlockData());
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(new Transformation(new Vector3f(-0.6f, 0, -0.6f), new AxisAngle4f(), new Vector3f(1.2f, 1.3f, 1.2f), new AxisAngle4f()));
        });
    }

    private boolean burning(Location l) {
        for (Location o : fires) if (Math.hypot(l.getX() - o.getX(), l.getZ() - o.getZ()) <= FIRE && Math.abs(l.getY() - o.getY()) <= 2) return true;
        return false;
    }

    /** What's under someone's feet, however far down. */
    private Location ground(Location l) {
        Location c = l.clone();
        RayTraceResult r = f.w.rayTraceBlocks(l.clone().add(0, 0.2, 0), new Vector(0, -1, 0), 30, FluidCollisionMode.NEVER, true);
        c.setY(r == null ? f.floorY : Math.max(f.floorY, r.getHitPosition().getY()));
        return c;
    }

    /** Next to them, but not in any of the fire: following him out is the way out. */
    private Location clearOfFire(Location tl) {
        Location best = at.clone();
        double score = -99;
        for (int i = 0; i < 12; i++) {
            double a = Math.PI * 2 * i / 12;
            Location c = tl.clone().add(Math.cos(a) * 2.6, 0, Math.sin(a) * 2.6);
            c.setY(at.getY());
            f.inside(c);
            double s = -c.distance(at) * 0.3;
            for (Location o : fires) s += Math.min(0, Math.hypot(c.getX() - o.getX(), c.getZ() - o.getZ()) - FIRE - 3.2) * 3;
            if (s > score) {
                score = s;
                best = c;
            }
        }
        for (Location o : fires) { // still too close to one: straight away from it
            Vector away = best.toVector().subtract(o.toVector()).setY(0);
            if (away.length() < FIRE + 3) best = o.clone().add(BossFight.unit(away).multiply(FIRE + 3.2));
        }
        best.setY(tl.getY());
        f.inside(best);
        return best;
    }

    // ================================================================ hitting him

    @Override
    double dealt(Player by, Entity what) {
        Link l = links.get(by.getUniqueId());
        if (l == null || l.window <= 0) {
            if (l != null && l.quiet == 0) {
                l.quiet = 50;
                f.kit.note(by, Component.text("hit didn't register. get him right after a snap", NamedTextColor.GRAY));
            }
            return CHIP;
        }
        l.window = 0;
        clip(by, l.power);
        return 0.8 + 2.2 * l.power;
    }

    private void clip(Player by, double power) {
        if (!jammed && (round == Round.PREFIRE || round == Round.CAMP)) f.sound(Sound.BLOCK_DISPENSER_FAIL, 1.5f, 0.7f);
        jammed = true;
        reel = 7;
        shove = BossFight.unit(at.toVector().subtract(by.getLocation().toVector()).setY(0)).multiply(0.5 + 0.4 * power);
        Screen.title(by, Title.title(
                Component.text(power >= 1 ? "CLIP THAT" : "clipped", power >= 1 ? NamedTextColor.GOLD : NamedTextColor.YELLOW).decorate(TextDecoration.BOLD),
                Component.text(f.friend.name() + ": ", f.color()).append(Component.text(BossFight.pick("that was lag", "my game FROZE", "I was tabbed out",
                        "broken hitboxes", "nah. desync", "I hit you first??", "my controller died", "reported"), NamedTextColor.WHITE)),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(750), Duration.ofMillis(250))));
        by.playSound(by, Sound.ENTITY_ARROW_HIT_PLAYER, 1f, 1f);
        by.playSound(by, Sound.ITEM_SPYGLASS_USE, 1f, 1.4f);
        f.sound(Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.6f, 0.7f);
        f.sound(Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.3f, 1f);
        f.w.spawnParticle(Particle.FIREWORK, f.chest(), (int) (10 + 25 * power), 0.4, 0.6, 0.4, 0.18);
    }

    // ================================================================ odds and ends

    private void tag(Component after) {
        f.body.customName(Component.text(f.friend.name(), f.color()).decorate(TextDecoration.BOLD).append(after));
    }

    private void ring(Location c, double r, Color color, float size) {
        int n = (int) (r * 6);
        Particle.DustOptions dust = new Particle.DustOptions(color, size);
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            f.w.spawnParticle(Particle.DUST, c.getX() + Math.cos(a) * r, c.getY() + 0.15, c.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0, dust);
        }
    }

    private TextDisplay sign(Location l, Component text, float size) {
        return f.w.spawn(l, TextDisplay.class, d -> {
            NpcBody.markOwned(d, "boss:" + f.friend.id);
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setSeeThrough(true);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(size, size, size), new AxisAngle4f()));
        });
    }

    private static void clear(Link l) {
        if (l.ghost != null) l.ghost.remove();
        if (l.sign != null) l.sign.remove();
        l.ghost = null;
        l.sign = null;
        l.back = null;
    }

    @Override
    void release(Player p) {
        Link l = links.remove(p.getUniqueId());
        if (l != null) clear(l);
        if (p.isOnline()) p.sendExperienceChange(p.getExp(), p.getLevel());
    }

    @Override
    void stop() {
        for (Link l : links.values()) clear(l);
        links.clear();
    }
}
