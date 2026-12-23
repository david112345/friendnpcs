package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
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
 * "I got you bro." He's spotting you and he won't take the bar.
 *
 * He carries a loaded barbell at someone. Walk under it and you start fresh at the top; run, and he drops it where you stand. Under it
 * you're sitting on a seat that goes down and up with the bar, so the squat is your own view, and your head is free. JUMP drives: at
 * the bottom, and again when the bar sticks half way. Every push costs air, so hammering it gets you crushed as surely as doing
 * nothing. Each rep swings the bar up into his chin, which is what hurts him.
 *
 * He can't count. The gold clips on the bar creep outward once per honest rep, and when they drop off the plates are loose: that's
 * when SNEAK throws the whole thing at him instead of dumping it on your own toes.
 */
final class LastPig extends LastPhase implements Listener {

    private static final Color PINK = Color.fromRGB(0xFF6B8B), GOLD = Color.fromRGB(0xFFCC44), RED = Color.fromRGB(0xFF3030);
    private static final double PUSH = 0.24;  // air a push costs, out of 1
    private static final int LONGEST = 440;   // ticks under the bar, whatever happens
    private static final int MOST_PLATES = 5;
    private static final double AHEAD = 1.25; // the bar, in front of the lifter's face

    private enum Do { COME, RAISE, SMASH, PICKUP, SPOT, THROWN, UNDER }

    private enum Stage { GRAB, TOP, DOWN, HOLE, UP, STUCK, LOCK }

    private Do now = Do.COME;
    private int a;                      // ticks in what he's doing now
    private Bar bar;
    private Lift lift;
    private LivingEntity victim;
    private Location spot;              // where the bar's coming down
    private Location from, barFrom;
    private Vector facing = new Vector(0, 0, 1);
    private UUID stepper;
    private int stepped;
    private int sets;
    private boolean paying, crushing;
    private final Map<UUID, Integer> turns = new HashMap<>();
    private final Set<UUID> learned = new HashSet<>();
    private final Map<UUID, boolean[]> keys = new HashMap<>(); // jump, sneak
    private final Map<UUID, Integer> helped = new HashMap<>();
    private final List<Owed> owed = new ArrayList<>();
    private final List<Owed> bruises = new ArrayList<>();

    private static final class Owed {
        final UUID who;
        final double amount;
        int tries;

        Owed(UUID who, double amount) {
            this.who = who;
            this.amount = amount;
        }
    }

    LastPig(BossJackedPig f) {
        super(f);
    }

    @Override
    String title() {
        return "I GOT YOU BRO";
    }

    @Override
    String subtitle() {
        return "Get under the bar. He won't take it.";
    }

    @Override
    void start() {
        Bukkit.getPluginManager().registerEvents(this, f.plugin);
        ((BossJackedPig) f).retireFists();
        f.contactDamage = 0; // he only wants to help
        LivingEntity tg = f.target();
        if (tg != null) face(tg.getLocation().toVector().subtract(f.pos.toVector()));
        bar = new Bar(carry(9), 2);
        // it lands in his hands while he's still untouchable
        f.add(new BossFight.Hazard() {
            int age;

            @Override
            public boolean tick() {
                if (bar == null || ++age > 48) return false;
                bar.at = carry(age < 24 ? 9 : Math.max(2.3, 9 - Math.pow((age - 24) / 7.0, 2) * 6.7));
                if (age == 31) {
                    clang(bar.at, 1.6f, 0.6f);
                    f.say("one more set. trust me.");
                }
                bar.show();
                return true;
            }
        });
    }

    @Override
    void stop() {
        HandlerList.unregisterAll(this);
        if (lift != null) letGo(new Vector());
        if (bar != null) bar.remove();
        bar = null;
        owed.clear();
        bruises.clear();
    }

    @Override
    void release(Player p) {
        if (lift != null && lift.p.equals(p)) {
            letGo(new Vector());
            go(Do.PICKUP);
        }
        keys.remove(p.getUniqueId());
        helped.remove(p.getUniqueId());
        bruises.removeIf(o -> o.who.equals(p.getUniqueId()));
    }

    /** Nobody's here: he stands there holding it. */
    void waiting() {
        if (bar == null) return;
        if (now != Do.COME) go(Do.COME);
        a = 0;
        bar.at = carry(2.3);
        bar.show();
    }

    // ================================================================ getting hit

    /** Under the bar, only the bar can hurt you. */
    boolean covered(LivingEntity e) {
        return !crushing && lift != null && lift.p.equals(e);
    }

    boolean lifting(Entity e) {
        return lift != null && lift.p.equals(e);
    }

    @Override
    double dealt(Player by, Entity what) {
        if (paying) return 1;
        return switch (now) {
            case UNDER -> 0.42;
            case SPOT, THROWN -> 0.15; // his hands are full
            case PICKUP -> 0.22;
            default -> 0;
        };
    }

    @Override
    String hint() {
        return "The bar's in the way. Get under it.";
    }

    /** Damage of our own. The engine takes one hit per player every 4 ticks, so what bounces off is tried again. */
    private void pay(Player p, double amount) {
        owed.add(new Owed(p.getUniqueId(), amount * f.maxHp / 600));
        settle();
    }

    private void settle() {
        for (int k = 0; k < owed.size() && !f.ended; ) {
            Owed o = owed.get(k);
            Player p = Bukkit.getPlayer(o.who);
            double before = f.hp;
            if (p != null) {
                f.damageTaken = 1;
                paying = true;
                f.damage(p, o.amount / 0.85, f.body); // 0.85: what the engine takes off in the last third
                paying = false;
            }
            if (f.ended) return;
            if (p == null || f.hp < before || ++o.tries > 12) owed.remove(k);
            else k++;
        }
    }

    /** A hit that waits for a dash to end, so sneaking out from under the bar isn't a way round it. */
    private void bruise(Player p, double amount) {
        bruises.add(new Owed(p.getUniqueId(), amount));
    }

    private void bruising() {
        for (Owed o : new ArrayList<>(bruises)) {
            Player p = Bukkit.getPlayer(o.who);
            if (p != null && ++o.tries < 6) continue;
            if (p != null && f.kit.safe(p) && o.tries < 40) continue;
            bruises.remove(o);
            if (p == null || !f.isFighter(p)) continue;
            clang(p.getLocation(), 1.2f, 0.7f);
            f.hurt(p, o.amount);
        }
    }

    // ================================================================ him

    @Override
    void tick(int at) {
        settle();
        if (f.ended) return;
        bruising();
        if (f.ended) return;
        if (lift != null && !lift.held()) {
            letGo(new Vector());
            go(Do.PICKUP);
        }
        Do was = now;
        switch (now) {
            case COME -> come();
            case RAISE -> raise();
            case SMASH -> smash();
            case PICKUP -> pickup();
            case SPOT -> lift.tick();
            case THROWN -> thrown();
            case UNDER -> under();
        }
        if (f.ended) return;
        if (now == was) a++;
        bar.show();
    }

    private void go(Do next) {
        now = next;
        a = 0;
        stepped = 0;
        f.dashing = false;
    }

    /** 0 when it starts, 1 when he's done. */
    private double tired() {
        return Math.max(0, Math.min(1, 1 - f.hp / (f.maxHp / 3)));
    }

    /** Whoever's had the fewest sets, then whoever's closest. */
    private LivingEntity next() {
        LivingEntity best = null;
        double least = Double.MAX_VALUE;
        for (LivingEntity e : targets()) {
            double k = turns.getOrDefault(e.getUniqueId(), 0) * 1000 + e.getLocation().distance(f.pos);
            if (k < least) {
                least = k;
                best = e;
            }
        }
        return best;
    }

    private void come() {
        if (a == 0) {
            victim = next();
            boolean more = sets++ > 0;
            bar.rack(more ? bar.plates + 1 : bar.plates, Math.min(4, 2 + sets));
            if (more) clang(bar.at, 1f, 1.1f);
            if (more) f.say(BossFight.pick("LIGHTWEIGHT. adding a plate.", "ok. OK. heavier.", "again. you're welcome.", "that was the warmup"));
            bar.board(null);
        }
        if (victim == null || !targets().contains(victim)) victim = next();
        if (victim == null) return;
        if (a == 2 && victim instanceof Player p && !learned.contains(p.getUniqueId())) {
            f.kit.note(p, Component.text("Walk into the bar, or he'll drop it on you.", NamedTextColor.GOLD));
        }
        Vector d = flat(victim.getLocation(), f.pos);
        double dist = d.length();
        face(d);
        Location ground = f.floorAt(f.pos);
        if (dist > 3.6) {
            Location to = f.floorAt(victim.getLocation()).subtract(facing.clone().multiply(3.6));
            f.glide(to, 0.27 + 0.12 * tired());
        } else {
            f.glide(ground, 0.4);
        }
        if (a % 8 == 0) f.sound(Sound.ENTITY_RAVAGER_STEP, 1.2f, 0.7f);
        bar.at = carry(2.3 + Math.abs(Math.sin(a / 8.0 * Math.PI)) * 0.2);
        if (a >= 16) { // not while he's still getting up next to you
            if (a % 3 == 0) ring(bar.at, 1.2, GOLD);
            if (steppedIn()) return;
        }
        if (a >= 30 && dist < 4.4 || a >= 66) go(Do.RAISE);
    }

    private void raise() {
        if (victim == null || !targets().contains(victim)) {
            go(Do.COME);
            a = 1;
            return;
        }
        if (a == 0) f.say(BossFight.pick("I got you. I GOT you.", "hands up. here it comes.", "come here. one more set."));
        if (a <= 8) {
            Location to = f.floorAt(victim.getLocation().add(f.kit.motion(victim).setY(0).multiply(5)));
            f.inside(to);
            spot = to;
            face(flat(spot, f.pos));
        }
        if (a == 8) {
            f.sound(Sound.ENTITY_BREEZE_INHALE, 1.4f, 0.8f);
            if (victim.getLocation().getY() > spot.getY() + 3) { // up out of reach: a plate comes up instead
                BossFight.Shot s = f.shoot(bar.at.clone(), f.aim(bar.at, victim, 0.6, true), 7, "heavy_core", 1.4);
                s.homing = 0.06;
                s.homingTarget = victim.getUniqueId();
                s.life = 90;
                f.say("get DOWN here");
                clang(bar.at, 1.2f, 1.3f);
                go(Do.COME);
                a = 1;
                return;
            }
        }
        bar.at = carry(2.3 + Math.min(1, a / 8.0) * 2.4);
        if (a % 2 == 0) ring(spot, 1.6, RED);
        if (steppedIn()) return;
        if (a >= 20) {
            from = f.pos.clone();
            barFrom = bar.at.clone();
            go(Do.SMASH);
        }
    }

    private void smash() {
        double k = Math.min(1, (a + 1) / 5.0);
        Location to = spot.clone().subtract(facing.clone().multiply(2.3));
        f.pos = from.clone().add(to.toVector().subtract(from.toVector()).multiply(k));
        bar.at = barFrom.clone().add(spot.toVector().add(new Vector(0, 0.55, 0)).subtract(barFrom.toVector()).multiply(k));
        if (k < 1) return;
        clang(spot, 1.8f, 0.5f);
        f.w.spawnParticle(Particle.EXPLOSION, spot.clone().add(0, 0.5, 0), 3, 0.8, 0.2, 0.8);
        List<LivingEntity> in = new ArrayList<>();
        for (LivingEntity e : targets()) {
            if (flat(e.getLocation(), spot).length() < 1.7 && e.getLocation().getY() < spot.getY() + 2.6) in.add(e);
        }
        in.sort(java.util.Comparator.comparingDouble(e -> e.getLocation().distanceSquared(spot)));
        Player under = null;
        for (LivingEntity e : in) {
            if (f.kit.safe(e)) {
                f.kit.missed(e);
            } else if (under == null && e instanceof Player p) {
                under = p;
            } else if (f.hurt(e, 7)) {
                e.setVelocity(BossFight.unit(flat(e.getLocation(), spot)).multiply(0.9).setY(0.4));
            }
        }
        if (f.ended) return;
        if (under != null) {
            grab(under, false);
            return;
        }
        f.shockwave(spot, 0.42, f.radius, 7, GOLD);
        f.say(BossFight.pick("my bad. my bad.", "you FLINCHED", "don't run from gains", "ok that one's on you"));
        go(Do.PICKUP);
    }

    /** Bent over, getting it off the floor again. */
    private void pickup() {
        Location floor = f.floorAt(bar.at);
        bar.at.setY(a < 26 ? Math.max(floor.getY() + 0.5, bar.at.getY() - 0.4) : floor.getY() + 0.5 + (a - 26) * 0.18);
        f.glide(f.floorAt(bar.at).subtract(facing.clone().multiply(1.6)), 0.4);
        if (a % 9 == 4 && a < 26) f.sound(Sound.BLOCK_CHAIN_STEP, 1.2f, 0.6f);
        if (a >= 36) go(Do.COME);
    }

    private void thrown() {
        double k = Math.min(1, (a + 1) / 8.0);
        Location to = f.pos.clone().add(0, 2.6, 0);
        bar.at = barFrom.clone().add(to.toVector().subtract(barFrom.toVector()).multiply(k)).add(0, Math.sin(k * Math.PI) * 1.4, 0);
        f.w.spawnParticle(Particle.CRIT, bar.at, 6, 0.6, 0.2, 0.6, 0.1);
        if (k < 1) return;
        clang(bar.at, 2f, 0.5f);
        f.sound(Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1.4f, 0.8f);
        f.sound(Sound.ENTITY_PIG_DEATH, 1.6f, 0.6f);
        f.w.spawnParticle(Particle.EXPLOSION_EMITTER, bar.at, 1);
        f.say(BossFight.pick("bro. spot me.", "bro. BRO. little help?", "ok I don't got it. I DON'T GOT IT.", "who TAUGHT you that"));
        go(Do.UNDER);
        Player by = victim instanceof Player p ? p : null;
        if (by != null) pay(by, 30);
    }

    /** Under his own bar. Nobody's spotting him. */
    private void under() {
        f.dashing = true; // lies him down flat
        Location to = f.floorAt(f.pos);
        if (a < 6) to.subtract(facing.clone().multiply(0.4));
        f.inside(to);
        f.glide(to, 0.5);
        bar.at = f.pos.clone().add(0, 1.55 + (a > 40 ? (a - 40) * 0.05 : 0) + Math.sin(a * 0.8) * 0.04, 0);
        if (a % 6 == 0) f.w.spawnParticle(Particle.FALLING_WATER, f.pos.clone().add(0, 1.4, 0), 6, 0.8, 0.1, 0.8, 0);
        if (a % 14 == 7) f.sound(Sound.ENTITY_PIG_HURT, 1.2f, 0.6f);
        if (a >= 52) {
            go(Do.COME);
        }
    }

    // ================================================================ under the bar

    /** Someone's standing under it while he carries it: two ticks running, so brushing past doesn't count. */
    private boolean steppedIn() {
        Player in = null;
        double best = 1.2;
        Location ground = f.floorAt(bar.at);
        for (LivingEntity e : targets()) {
            if (!(e instanceof Player p) || f.kit.safe(p)) continue;
            double d = flat(p.getLocation(), bar.at).length();
            if (d < best && Math.abs(p.getLocation().getY() - ground.getY()) < 2) {
                best = d;
                in = p;
            }
        }
        stepped = in == null ? 0 : in.getUniqueId().equals(stepper) ? stepped + 1 : 1;
        stepper = in == null ? null : in.getUniqueId();
        if (stepped < 2) return false;
        f.say(BossFight.pick("THAT'S MY GUY", "LET'S GOOO", "see? natural."));
        grab(in, true);
        return true;
    }

    private void grab(Player p, boolean willing) {
        if (p.isInsideVehicle()) p.leaveVehicle();
        Location at = onGround(p) ? p.getLocation() : f.floorAt(p.getLocation());
        double y = at.getY();
        f.inside(at);
        at.setY(y);
        // in front of them, whichever way they were running
        Vector fwd = BossFight.unit(flat(f.pos, at)), look = p.getLocation().getDirection().setY(0);
        if (look.lengthSquared() > 0.01 && look.normalize().dot(fwd) < 0.6) fwd = look;
        Location his = at.clone().add(fwd.clone().multiply(2.4));
        if (flat(his, f.center).length() > f.radius - 1) fwd = BossFight.unit(flat(f.center, at));
        victim = p;
        turns.merge(p.getUniqueId(), 1, Integer::sum);
        go(Do.SPOT);
        lift = new Lift(p, at, fwd, willing);
    }

    @SuppressWarnings("deprecation")
    private static boolean onGround(Player p) {
        return p.isOnGround();
    }

    /** Out from under it, on their feet where they were standing. */
    private void letGo(Vector push) {
        Lift l = lift;
        lift = null; // first: the dismount below asks
        if (l == null) return;
        bar.hands(0);
        boolean seated = l.seat != null && l.p.getVehicle() != null && l.p.getVehicle().equals(l.seat);
        if (l.seat != null) {
            l.seat.eject();
            l.seat.remove();
        }
        if (!seated || l.p.isDead() || l.p.getWorld() != f.w) return;
        Location to = l.at.clone();
        to.setYaw(l.p.getYaw());
        to.setPitch(l.p.getPitch());
        l.p.teleport(to);
        l.p.setFallDistance(0);
        l.p.setVelocity(push);
    }

    /** One person's set. */
    private final class Lift {
        final Player p;
        final Location at;
        final Vector fwd;
        final int need;
        final boolean teach;
        ItemDisplay seat;
        Stage stage = Stage.GRAB;
        int st, life, reps, presses, pins, helping, hang, topFor, fake = -1, unfake = -1;
        double y, v, air, stick, pop;
        boolean willing, messy, loose, push, dump;
        Player hand;                 // someone else on the bar
        String hud = "";
        int hudAge;

        Lift(Player p, Location at, Vector fwd, boolean willing) {
            this.p = p;
            this.at = at;
            this.fwd = fwd;
            this.willing = willing;
            this.need = bar.need;
            this.teach = !learned.contains(p.getUniqueId());
            y = willing ? 1 : 0.45;
            air = willing ? 1 : 0.65;
            if (sets > 1 && need > 2 && BossFight.rng().nextDouble() < 0.7) fake = 2 + BossFight.rng().nextInt(need - 2);
            face(fwd.clone().multiply(-1));
            bar.board("8/10");
            bar.hands(-0.42f);
            for (Player o : players()) {
                if (!o.equals(p)) f.kit.note(o, Component.text("Stand by the bar. JUMP when it hits bottom: it helps them.", NamedTextColor.GOLD));
            }
        }

        boolean held() {
            if (!p.isOnline() || p.isDead() || !f.isFighter(p)) return false;
            return stage == Stage.GRAB || seat != null && seat.isValid() && seat.equals(p.getVehicle());
        }

        void to(Stage s) {
            stage = s;
            st = 0;
        }

        void tick() {
            life++;
            f.glide(at.clone().add(fwd.clone().multiply(2.5 - 0.15 * Math.min(4, reps))), 0.6);
            face(fwd.clone().multiply(-1));
            if (stage == Stage.GRAB) {
                if (st == 0 && !onGround(p)) {
                    Location l = at.clone();
                    l.setYaw(p.getYaw());
                    l.setPitch(p.getPitch());
                    p.teleport(l);
                }
                if (st++ < 8 && !onGround(p)) {
                    place();
                    return;
                }
                sit();
                return;
            }
            st++;
            air = Math.min(1, air + switch (stage) {
                case TOP, DOWN -> 0.011;
                case HOLE -> 0.006;
                case STUCK -> 0.003;
                default -> 0;
            });
            if (dump && life > 10) {
                dump();
                return;
            }
            if (push) push(p);
            push = dump = false;
            if (hand != null) push(hand);
            hand = null;
            move();
            if (lift != this || f.ended) return;
            if (life > LONGEST) {
                fail("gym's closing. we'll finish tomorrow.");
                return;
            }
            if (unfake >= 0 && --unfake < 0 && !loose) count("9", BossFight.pick("wait. no. nine.", "I skipped one. nine.", "nah that's nine"));
            place();
            hud();
        }

        private void sit() {
            f.kit.remove(p.getUniqueId()); // JUMP and SNEAK mean something else under here. They're back once BossJackedPig.join lets them
            seat = f.w.spawn(seatAt(), ItemDisplay.class, d -> {
                own(d);
                d.setTeleportDuration(2);
            });
            if (!seat.addPassenger(p)) {
                letGo(new Vector());
                go(Do.PICKUP);
                return;
            }
            topFor = teach ? 26 : 14;
            to(willing ? Stage.TOP : Stage.DOWN);
            v = 0;
            count("8", "SQUAT IT. ALL YOU.");
            place();
        }

        private Location seatAt() {
            double shake = stage == Stage.STUCK ? BossFight.rng().nextDouble(-0.02, 0.02) : 0;
            return at.clone().add(0, 0.6 - 0.7 * (1 - y) + shake, 0);
        }

        private void place() {
            if (seat != null) seat.teleport(seatAt());
            pop = Math.max(0, pop - 0.11);
            double shake = stage == Stage.STUCK || loose ? BossFight.rng().nextDouble(-0.025, 0.025) : 0;
            bar.at = at.clone().add(fwd.clone().multiply(AHEAD)).add(0, 0.57 + 1.6 * y + Math.sin(pop * Math.PI) * 1.15 + shake, 0);
            bar.tilt = loose ? (float) (Math.sin(life * 0.9) * 2.5) : 0;
        }

        /** Someone gives it a shove. */
        private void push(Player by) {
            boolean mine = by == p;
            if (stage == Stage.TOP || stage == Stage.LOCK) return;
            double had = air;
            if (mine) {
                if (air < PUSH) { // nothing left, and trying costs you what little you got back
                    air = 0;
                    messy = true;
                    p.playSound(p, Sound.ENTITY_PLAYER_BREATH, 1f, 0.6f);
                    return;
                }
                air -= PUSH;
                presses++;
                p.playSound(p, Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.8f, 0.6f);
            } else {
                Integer cd = helped.get(by.getUniqueId());
                if (cd != null && f.t < cd) return;
                helped.put(by.getUniqueId(), (int) f.t + 16);
                had = 0.7;
                f.w.playSound(bar.at, Sound.ENTITY_PLAYER_ATTACK_STRONG, 1f, 0.8f);
            }
            switch (stage) {
                case DOWN -> {
                    if (y <= 0.3) drive(had);
                    else if (mine) { // fighting it on the way down
                        v *= 0.25;
                        messy = true;
                    }
                }
                case HOLE -> drive(had);
                case STUCK -> {
                    if (helping > 0 && mine) {
                        messy = true;
                        p.playSound(p, Sound.BLOCK_CHAIN_HIT, 1f, 0.6f);
                        return;
                    }
                    v = 0.075;
                    helping = 0;
                    bar.hands(-0.42f);
                    f.w.playSound(bar.at, Sound.ENTITY_RAVAGER_ATTACK, 0.8f, 1.5f);
                    to(Stage.LOCK);
                }
                default -> messy = messy || mine;
            }
        }

        private void drive(double had) {
            bottom();
            v = 0.04 + 0.045 * had;
            stick = BossFight.rng().nextDouble(0.44, 0.58);
            f.w.playSound(bar.at, Sound.ENTITY_RAVAGER_ATTACK, 0.7f, 1.2f);
            to(Stage.UP);
        }

        /** The weight arriving. The floor feels it, and so does everyone standing on it. */
        private void bottom() {
            if (stage == Stage.HOLE) return;
            f.w.playSound(bar.at, Sound.BLOCK_ANVIL_LAND, 0.5f, 0.6f);
            f.w.spawnParticle(Particle.DUST_PLUME, at, 14, 1, 0.1, 1, 0.03);
            if (targets().size() < 2) return;
            f.add(new BossFight.Hazard() { // fast and a beat late, so jumping on the thud clears it from right beside the bar
                int age;

                @Override
                public boolean tick() {
                    if (++age < 6) return true;
                    f.shockwave(at, 0.6, f.radius, 6, PINK);
                    return false;
                }
            });
        }

        private void move() {
            int kg = bar.plates;
            switch (stage) {
                case TOP -> {
                    y = Math.min(1, y + 0.05);
                    if (st >= topFor) {
                        v = 0;
                        to(Stage.DOWN);
                    }
                }
                case DOWN -> {
                    v = Math.max(v - 0.0020 - 0.0006 * kg, -0.036 - 0.007 * kg);
                    y = Math.max(0, y + v);
                    if (st % 7 == 3) f.w.playSound(bar.at, Sound.ITEM_CROSSBOW_LOADING_MIDDLE, 0.9f, 0.5f);
                    if (loose && y < 0.35) {
                        shed();
                    } else if (y <= 0) {
                        bottom();
                        to(Stage.HOLE);
                    }
                }
                case HOLE -> {
                    if (st == 6) p.playSound(p, Sound.ENTITY_WARDEN_HEARTBEAT, 1.5f, 1.2f);
                    if (st >= 14 - Math.min(2, kg - 2) && !f.kit.safe(p)) crush();
                }
                case UP -> {
                    v = v * 0.97 - 0.0022;
                    if (y >= stick) v *= 0.55;
                    y = Math.min(0.75, y + v);
                    if (y >= stick && v < 0.006) {
                        v = 0;
                        hang = teach && reps == 0 ? 40 : 20 - kg;
                        boolean help = teach ? reps == 1 : BossFight.rng().nextDouble() < 0.45 + 0.3 * tired();
                        helping = help ? 18 : 0;
                        if (help) {
                            bar.hands(0.2f);
                            clang(bar.at, 0.7f, 1.6f);
                            f.say(BossFight.pick("I GOT YOU I GOT YOU", "two fingers bro, that's all you", "barely touching it", "here lemme help"));
                        } else if (BossFight.rng().nextInt(3) == 0) {
                            f.say(BossFight.pick("BREATHE BRO", "it's all mental", "don't look at me, look at the bar", "this is where you GROW"));
                        }
                        to(Stage.STUCK);
                    } else if (v < 0) {
                        to(Stage.DOWN); // never had enough behind it
                    }
                }
                case STUCK -> {
                    if (st % 4 == 1) f.w.playSound(bar.at, Sound.ITEM_CROSSBOW_LOADING_START, 0.9f, 0.5f);
                    if (st % 3 == 0) f.w.spawnParticle(Particle.FALLING_WATER, p.getEyeLocation(), 3, 0.3, 0.1, 0.3, 0);
                    if (helping > 0) {
                        y = Math.max(0.3, y - 0.005);
                        if (--helping == 0) {
                            bar.hands(-0.42f);
                            f.w.playSound(bar.at, Sound.BLOCK_CHAIN_FALL, 1.2f, 1.6f);
                        }
                    } else if (--hang <= 0) {
                        v = 0;
                        messy = true;
                        to(Stage.DOWN);
                    }
                }
                case LOCK -> {
                    y = Math.min(1, y + v);
                    if (y >= 1) rep();
                }
                default -> {
                }
            }
        }

        /** Locked out: it swings up into his chin, and the clips move whatever he says. */
        private void rep() {
            boolean clean = !messy && presses <= 2;
            reps++;
            pop = 1;
            presses = 0;
            messy = false;
            topFor = 10;
            to(Stage.TOP);
            Location chin = at.clone().add(fwd.clone().multiply(1.6)).add(0, 3.3, 0);
            clang(chin, clean ? 1.6f : 1f, clean ? 1.2f : 0.9f);
            f.sound(Sound.ENTITY_PIG_HURT, 1.5f, 0.6f);
            f.w.spawnParticle(clean ? Particle.CRIT : Particle.SMOKE, chin, 20, 0.4, 0.3, 0.4, 0.3);
            bar.slide(reps);
            if (reps >= need) {
                loose = true;
                topFor = teach ? 34 : 14;
                bar.unclip();
                count("9", BossFight.pick("ONE MORE!!", "ONE MORE. FOR REAL.", "nine. ONE more."));
            } else if (reps == fake) {
                unfake = 24;
                count("10!!", "THAT'S IT! DROP IT!!");
            } else {
                count("9", reps == 1 ? BossFight.pick("ONE MORE BRO", "one left. easy.")
                        : BossFight.pick("still nine", "I blinked. nine.", "that was half. nine.", "nine. hips were high.", "nine and a HALF"));
            }
            if (reps == 2 && sets > 1 && !loose && bar.plates < MOST_PLATES) {
                bar.rack(bar.plates + 1, need);
                bar.slide(reps);
            }
            pay(p, clean ? 20 : 12);
        }

        private void count(String big, String small) {
            bar.board(big.replace("!", "") + "/10");
            Screen.title(p, Title.title(Component.text(big, JackedPig.PINK).decorate(TextDecoration.BOLD), Component.text(small, NamedTextColor.WHITE),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(750), Duration.ofMillis(200))));
            for (Player o : players()) {
                if (!o.equals(p)) Friend.showFightLine(o, Component.text(f.friend.name(), f.color()), big + ". " + small);
            }
        }

        private void crush() {
            st = -2;
            pins++;
            f.w.playSound(bar.at, Sound.ENTITY_IRON_GOLEM_DAMAGE, 1f, 0.6f);
            f.w.spawnParticle(Particle.DAMAGE_INDICATOR, p.getEyeLocation(), 6, 0.3, 0.2, 0.3, 0.1);
            if (pins < 3) f.say(BossFight.pick("take your time", "pain is just the pump", "you want a sip of water?", "you're so close bro", "I'm not even touching it. all you."));
            if (!hurt(6)) return;
            if (pins >= 3) fail(BossFight.pick("I had that whole thing btw", "that's on form, not me", "we'll call it nine"));
        }

        /** False when that was the last of them. */
        private boolean hurt(double dmg) {
            crushing = true;
            try {
                f.hurt(p, dmg);
            } finally {
                crushing = false;
            }
            if (lift != this || f.ended) return false; // died of it, and that let them go
            if (p.isDead() || f.brawl != null && p.getHealth() <= 1) { // about to be sent home
                letGo(new Vector());
                go(Do.PICKUP);
                return false;
            }
            return true;
        }

        private void fail(String line) {
            letGo(fwd.clone().multiply(-0.7).setY(0.3));
            clang(bar.at, 1.5f, 0.5f);
            f.say(line);
            go(Do.PICKUP);
        }

        /** You believed him: one rep past the clips, and the plates go. */
        private void shed() {
            f.w.spawnParticle(Particle.EXPLOSION, bar.at, 3, 1, 0.2, 1);
            if (!hurt(9)) return;
            fail(BossFight.pick("...ok that was ten", "who took the CLIPS off", "nine."));
        }

        private void dump() {
            if (!loose) {
                bruise(p, 7);
                fail(reps > 0 && unfake >= 0 ? "BRO. that was NINE." : BossFight.pick("one more was ALL I asked", "bro. my FLOOR.", "did you just RACK it"));
                return;
            }
            learned.add(p.getUniqueId());
            letGo(fwd.clone().multiply(-0.6).setY(0.25));
            f.w.playSound(at, Sound.ENTITY_RAVAGER_ROAR, 0.8f, 1.6f);
            barFrom = bar.at.clone();
            bar.tilt = 0;
            go(Do.THROWN);
        }

        /** Air, and on the first set what to do about it. */
        private void hud() {
            int bars = (int) Math.round(air * 10);
            String tip = "";
            boolean go = false;
            if (teach) {
                if (loose) {
                    tip = "CLIPS ARE OFF! SNEAK: throw it at him";
                    go = true;
                } else if (stage == Stage.HOLE || stage == Stage.DOWN && y <= 0.3) {
                    tip = "JUMP!";
                    go = true;
                } else if (stage == Stage.STUCK) {
                    go = helping <= 0;
                    tip = go ? "It's stuck. JUMP!" : "He's pushing DOWN. Wait for his hands";
                } else if (stage == Stage.TOP || stage == Stage.DOWN) {
                    tip = reps == 0 ? "Let it drop" : "He can't count. Watch the gold clips";
                }
            }
            String is = bars + tip;
            if (is.equals(hud) && ++hudAge < 20) return;
            hud = is;
            hudAge = 0;
            TextColor c = air < 0.4 ? NamedTextColor.RED : NamedTextColor.AQUA;
            f.kit.note(p, Component.text("AIR ", c).append(Component.text("|".repeat(bars), c))
                    .append(Component.text("|".repeat(10 - bars), NamedTextColor.DARK_GRAY))
                    .append(Component.text(tip.isEmpty() ? "" : "   " + tip, go ? NamedTextColor.GOLD : NamedTextColor.WHITE)));
        }
    }

    // ================================================================ input

    @EventHandler(priority = EventPriority.HIGH)
    public void onInput(PlayerInputEvent e) {
        Player p = e.getPlayer();
        if (!f.isFighter(p)) return;
        boolean[] k = keys.computeIfAbsent(p.getUniqueId(), id -> new boolean[2]);
        boolean jump = e.getInput().isJump() && !k[0], sneak = e.getInput().isSneak() && !k[1];
        k[0] = e.getInput().isJump();
        k[1] = e.getInput().isSneak();
        if (lift == null) return;
        if (lift.p.equals(p)) {
            lift.push |= jump;
            lift.dump |= sneak;
        } else if (jump && flat(p.getLocation(), lift.at).length() < 3.4) {
            lift.hand = p;
        }
    }

    /** Sneaking is how you throw the bar; it doesn't just let you off the seat. Anything else that takes them off it may. */
    @EventHandler(ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (lift != null && lift.p.equals(e.getEntity()) && e.getDismounted().equals(lift.seat) && !lift.p.isDead() && lift.p.isSneaking()) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        release(e.getPlayer());
    }

    // ================================================================ handy

    private static Vector flat(Location to, Location from) {
        return to.toVector().subtract(from.toVector()).setY(0);
    }

    private void face(Vector dir) {
        if (dir.setY(0).lengthSquared() < 0.01) return;
        facing = dir.clone().normalize();
        f.overrideYaw = (float) Math.toDegrees(Math.atan2(-facing.getX(), facing.getZ()));
    }

    /** Out in front of him, this high. */
    private Location carry(double up) {
        return f.pos.clone().add(facing.clone().multiply(1.6)).add(0, up, 0);
    }

    private void clang(Location l, float vol, float pitch) {
        f.w.playSound(l, Sound.BLOCK_ANVIL_LAND, vol, pitch);
        f.w.playSound(l, Sound.BLOCK_HEAVY_CORE_HIT, vol, pitch);
    }

    private void ring(Location at, double r, Color color) {
        Location c = f.floorAt(at).add(0, 0.12, 0);
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.2f);
        for (int k = 0; k < 16; k++) {
            double t = Math.PI * k / 8;
            f.w.spawnParticle(Particle.DUST, c.clone().add(Math.cos(t) * r, 0, Math.sin(t) * r), 1, 0, 0, 0, 0, dust);
        }
    }

    private void own(Entity e) {
        NpcBody.markOwned(e, "boss:" + f.friend.id);
        e.setPersistent(false);
    }

    /** The barbell, with his hands on it. Everything sits at one spot and turns with one yaw. */
    private final class Bar {

        private static final float END = 1.5f;
        private static final Material[] COLOURS = {Material.RED_CONCRETE, Material.BLUE_CONCRETE, Material.GREEN_CONCRETE,
                Material.WHITE_CONCRETE, Material.BLACK_CONCRETE};

        final List<BlockDisplay> discs = new ArrayList<>(), marks = new ArrayList<>();
        final BlockDisplay shaft;
        final BlockDisplay[] clips = new BlockDisplay[2], hands = new BlockDisplay[2];
        final TextDisplay board;
        Location at;
        float tilt;
        int plates, need = 3, slid;
        int clipsGone = -1;

        Bar(Location at, int plates) {
            this.at = at;
            shaft = part(Material.IRON_BLOCK);
            shaft.setTransformation(box(0, 0, 0, END * 2 + 0.1f, 0.1f, 0.1f, 0));
            for (int s = 0; s < 2; s++) hands[s] = part(Material.PINK_CONCRETE);
            hands(0);
            board = f.w.spawn(at, TextDisplay.class, d -> {
                own(d);
                d.setBillboard(Display.Billboard.CENTER);
                d.setBackgroundColor(Color.fromARGB(120, 0, 0, 0));
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTeleportDuration(3);
                d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(1.6f), new AxisAngle4f()));
            });
            rack(plates, need);
        }

        private BlockDisplay part(Material m) {
            return f.w.spawn(at, BlockDisplay.class, d -> {
                own(d);
                d.setBlock(m.createBlockData());
                d.setTeleportDuration(2);
                d.setBrightness(new Display.Brightness(15, 15));
            });
        }

        /** Loads it for a new set, clips back against the plates. */
        void rack(int want, int reps) {
            plates = Math.min(MOST_PLATES, want);
            need = reps;
            slid = 0;
            clipsGone = -1;
            for (int k = discs.size() / 4; k < plates; k++) {
                for (int s = -1; s <= 1; s += 2) {
                    for (int turn = 0; turn < 2; turn++) { // two squares make it round enough
                        BlockDisplay d = part(COLOURS[k]);
                        d.setTransformation(box(s * (0.545f + 0.09f * k), 0, 0, 0.08f, 0.92f, 0.92f, turn * (float) Math.PI / 4));
                        discs.add(d);
                    }
                }
            }
            for (int s = 0; s < 2; s++) if (clips[s] == null || !clips[s].isValid()) clips[s] = part(Material.GOLD_BLOCK);
            while (marks.size() < need * 2) marks.add(part(Material.BLACK_CONCRETE));
            while (marks.size() > need * 2) marks.removeLast().remove();
            for (int k = 0; k < need * 2; k++) marks.get(k).setTransformation(box((k % 2 * 2 - 1) * slot(k / 2 + 1), 0, 0, 0.03f, 0.2f, 0.2f, 0));
            slide(0);
        }

        /** Where the clip stands after this many reps: from the plates out to the end of the bar. */
        private float slot(int k) {
            float edge = 0.6f + 0.09f * plates;
            return edge + (END - edge) * k / need;
        }

        void slide(int reps) {
            slid = Math.min(need, reps);
            for (int s = 0; s < 2; s++) glide(clips[s], box((s * 2 - 1) * slot(slid), 0, 0, 0.11f, 0.32f, 0.32f, 0), 5);
            if (reps > 0) f.w.playSound(at, Sound.BLOCK_CHAIN_PLACE, 1.4f, 1.7f);
        }

        void unclip() {
            for (int s = 0; s < 2; s++) glide(clips[s], box((s * 2 - 1) * (END + 0.35f), -2.4f, 0, 0.11f, 0.32f, 0.32f, 1.5f), 12);
            clipsGone = 12;
            f.w.playSound(at, Sound.ENTITY_ITEM_BREAK, 1.4f, 1.2f);
            f.w.playSound(at, Sound.BLOCK_CHAIN_BREAK, 1.4f, 1.5f);
        }

        /** 0 = gripping it; above = pressing down on it; below = spotting, not touching. */
        void hands(float up) {
            for (int s = 0; s < 2; s++) glide(hands[s], box((s * 2 - 1) * 0.3f, up, 0, 0.26f, 0.26f, 0.3f, 0), 3);
        }

        void board(String says) {
            board.text(says == null ? Component.empty() : Component.text(says, JackedPig.PINK).decorate(TextDecoration.BOLD));
        }

        void show() {
            Location l = at.clone();
            l.setYaw((f.overrideYaw == null ? 0 : f.overrideYaw) + tilt);
            l.setPitch(0);
            shaft.teleport(l);
            for (BlockDisplay d : discs) d.teleport(l);
            for (BlockDisplay d : marks) d.teleport(l);
            for (BlockDisplay d : hands) d.teleport(l);
            for (BlockDisplay d : clips) if (d.isValid()) d.teleport(l);
            if (clipsGone > 0 && --clipsGone == 0) for (BlockDisplay d : clips) d.remove();
            if (clipsGone == 0 && lift != null && f.t % 4 == 0) f.w.playSound(at, Sound.BLOCK_CHAIN_HIT, 1.1f, 1.4f); // plates rattling
            board.teleport(f.pos.clone().add(facing.clone().multiply(0.75)).add(0, 2.75, 0));
        }

        void remove() {
            shaft.remove();
            board.remove();
            for (BlockDisplay d : discs) d.remove();
            for (BlockDisplay d : marks) d.remove();
            for (BlockDisplay d : hands) d.remove();
            for (BlockDisplay d : clips) d.remove();
        }

        private static void glide(BlockDisplay d, Transformation t, int ticks) {
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(ticks);
            d.setTransformation(t);
        }

        /** A box centred on a point, turned about the bar. */
        private static Transformation box(float x, float y, float z, float sx, float sy, float sz, float spin) {
            Quaternionf q = new Quaternionf().rotateX(spin);
            Vector3f corner = q.transform(new Vector3f(sx / 2, sy / 2, sz / 2));
            return new Transformation(new Vector3f(x, y, z).sub(corner), q, new Vector3f(sx, sy, sz), new Quaternionf());
        }
    }
}
