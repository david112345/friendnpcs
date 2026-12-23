package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.WorldBorder;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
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
 * Don't turn around. Every player has their own ??? standing behind them that nobody else can see. He takes a step closer with each
 * heartbeat; hitting Landon sends him back. He follows your view round, but slower than you can turn: swing round fast and he's on
 * your screen, and while he's on your screen he comes straight at you. Landon spends the whole time getting you to turn.
 *
 * He's kept as a direction from the player and a distance, never as a spot in the world, so knockback, dashes and hooks can't put
 * him in view. Only turning can. His shadow falls past you: it always points at where he isn't, and the closer he is the
 * further ahead of you its head gets.
 */
final class LastLandon extends LastPhase {

    /** Distances in blocks: where he starts, and how close he has to be. */
    private static final double FAR = 9, TOUCH = 1;
    /** Degrees off the middle of your view: closer than SEEN he's on screen, closer than EDGE you get warned. */
    private static final double SEEN = 55, EDGE = 100;
    private static final double ORBIT = 3.1;
    private static final Color PINK = Color.fromRGB(0xFF7AD9), HOT = Color.fromRGB(0xFF2E93);
    /** His shadow, feet to head: sideways offset, width, where it starts and ends counted from his feet. The last two are the eyes. */
    private static final double[][] SHADOW = {{-0.3, 0.38, 0.2, 4.8}, {0.3, 0.38, 0.2, 4.8}, {0, 1.3, 4.8, 8.6}, {-0.95, 0.36, 4.4, 8.5},
            {0.95, 0.36, 4.4, 8.5}, {0, 1.15, 8.75, 11}, {-0.28, 0.24, 9.7, 10.1}, {0.28, 0.24, 9.7, 10.1}};

    private enum Trick { CIRCLE, POST, BLINK, DIVE }

    private static final Trick[] ROUTINE = {Trick.CIRCLE, Trick.BLINK, Trick.POST, Trick.BLINK, Trick.DIVE,
            Trick.CIRCLE, Trick.BLINK, Trick.BLINK, Trick.DIVE};

    /** One ???, and his shadow. */
    private static final class Shade {
        Mannequin body;
        final List<TextDisplay> shadow = new ArrayList<>();
        double yaw;           // which way he is from the player
        double want = FAR, dist = FAR;
        double y, ground;
        double cut = 99;      // where the floor under his shadow ends
        int beat = 30, grace = 20, seen, away, face;
        double rush;
        boolean edge, toldTurn, toldClose, toldHard, off, blind, glare;
        int red;
        int rim;              // how long they've had their back to the edge
        WorldBorder border;
        Location was;
        Location sent;
    }

    private final Map<UUID, Shade> shades = new HashMap<>();
    private final List<BossFight.Shot> posts = new ArrayList<>();
    private final BossLandon landon;

    private LivingEntity mark;
    private int routine = -1, trickAt, trickLen, calm, blinks;
    private double spin = 1;
    private BossFight.Dive dive;
    private final Set<UUID> struck = new HashSet<>();
    private double swing = 10;     // how hard the hit being counted right now was
    private long quietUntil = Long.MAX_VALUE; // until it's been explained

    // the ending
    private boolean over;
    private int overAt, turnAt = -1;
    private UUID finisher;
    private Shade his;
    private BukkitTask hush;

    LastLandon(BossLandon f) {
        super(f);
        landon = f;
    }

    @Override
    String title() {
        return "DON'T TURN AROUND";
    }

    @Override
    String subtitle() {
        return "he's right behind you";
    }

    @Override
    void start() {
        f.contactDamage = 0; // sliding round him is the point; only his dives hurt
    }

    /** 0 when it starts, 1 when he's nearly beaten. */
    private double rage() {
        return Math.max(0, Math.min(1, 1 - f.hp / f.maxHp * 3));
    }

    private static double mix(double from, double to, double k) {
        return from + (to - from) * k;
    }

    // ================================================================ the tick

    @Override
    void tick(int at) {
        shades.entrySet().removeIf(en -> {
            Player p = Bukkit.getPlayer(en.getKey());
            if (p != null && !p.isDead() && players().contains(p)) return false;
            clear(p, en.getValue());
            return true;
        });
        if (over) {
            ending(overAt++);
            return;
        }
        if (f.hp <= f.maxHp * 0.05) {
            finale();
            return;
        }
        for (Player p : players()) if (!p.isDead()) haunt(p, shade(p));
        if (at == 6) {
            quietUntil = f.t + 60;
            for (Player p : players()) words(p, null, Component.text("hit Landon to push him back", NamedTextColor.WHITE), 1500);
        }
        tricks();
    }

    // ================================================================ ???

    private Shade shade(Player p) {
        return shades.computeIfAbsent(p.getUniqueId(), k -> {
            Shade s = new Shade();
            s.yaw = p.getYaw() + 180;
            s.y = s.ground = p.getLocation().getY();
            Location at = spot(p, s);
            s.body = him(at, p);
            s.shadow.addAll(shadow(at, p));
            f.w.spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, 1, 0), 18, 0.3, 0.8, 0.3, 0.02);
            return s;
        });
    }

    /** {@code only} is who can see him, or null for everyone. */
    private Mannequin him(Location at, Player only) {
        Mannequin b = f.w.spawn(at, Mannequin.class, m -> {
            NpcBody.markOwned(m, "boss:" + f.friend.id);
            if (only != null) m.setVisibleByDefault(false);
            m.setPersistent(false);
            m.customName(Component.text("???", NamedTextColor.DARK_PURPLE));
            m.setCustomNameVisible(true);
            m.setDescription(null);
            m.setImmovable(true);
            m.setGravity(false);
            m.setSilent(true);
            m.setInvulnerable(true);
            m.setCollidable(false);
            m.setRemoveWhenFarAway(false);
            var profile = landon.bfLook().profile();
            if (profile != null) m.setProfile(profile);
        });
        if (only != null) only.showEntity(f.plugin, b);
        return b;
    }

    private List<TextDisplay> shadow(Location at, Player only) {
        List<TextDisplay> l = new ArrayList<>();
        for (int i = 0; i < SHADOW.length; i++) {
            int part = i;
            TextDisplay d = f.w.spawn(at, TextDisplay.class, t -> {
                NpcBody.markOwned(t, "boss:" + f.friend.id);
                if (only != null) t.setVisibleByDefault(false);
                t.setPersistent(false);
                t.text(Component.text(" "));
                t.setBackgroundColor(part < SHADOW.length - 2 ? Color.fromARGB(205, 8, 0, 14) : PINK);
                t.setBrightness(new Display.Brightness(15, 15));
                t.setTeleportDuration(2);
                t.setInterpolationDuration(2);
                t.setTransformation(piece(part, 99));
            });
            if (only != null) only.showEntity(f.plugin, d);
            l.add(d);
        }
        return l;
    }

    /** One strip of the shadow, flat on the floor. The background of a single space is 1/8 by 1/4 of a block and 0.1 off centre. */
    private static Transformation piece(int i, double cut) {
        double[] s = SHADOW[i];
        double from = Math.min(s[2], cut), len = Math.max(0.001, Math.min(s[3], cut) - from);
        float lift = i < SHADOW.length - 2 ? 0.04f : 0.055f;
        return new Transformation(new Vector3f((float) (s[0] - 0.1 * s[1]), lift, (float) -from), new AxisAngle4f((float) (-Math.PI / 2), 1, 0, 0),
                new Vector3f((float) (8 * s[1]), (float) (4 * len), 1), new AxisAngle4f());
    }

    private static Vector dir(double yaw) {
        double a = Math.toRadians(yaw);
        return new Vector(-Math.sin(a), 0, Math.cos(a));
    }

    private static double wrap(double deg) {
        double d = deg % 360;
        return d >= 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    private static double clamp(double v, double max) {
        return Math.max(-max, Math.min(max, v));
    }

    private Location spot(Player p, Shade s) {
        Location l = p.getLocation().add(dir(s.yaw).multiply(s.dist));
        l.setY(s.y);
        l.setYaw((float) wrap(s.yaw + 180));
        l.setPitch(0);
        return l;
    }

    private void haunt(Player p, Shade s) {
        Location l = p.getLocation();
        double view = l.getYaw();
        // moved by something that isn't them (a teleport can turn you too): he's simply behind them again
        if (s.was != null && (s.was.getWorld() != l.getWorld() || s.was.distanceSquared(l) > 16)) s.yaw = view + 180;
        s.was = l;
        double feet = l.getY();
        if (((Entity) p).isOnGround()) s.ground = feet;
        s.y += clamp((feet - s.ground > 3 || feet < s.ground ? feet : s.ground) - s.y, 0.5);

        if (s.face > 0) { // he's got them: in their face wherever they look, for half a second
            s.face--;
            s.yaw = view;
            s.dist = 0.95;
            place(p, s);
            if (s.face == 0) {
                f.w.spawnParticle(Particle.LARGE_SMOKE, spot(p, s).add(0, 1, 0), 25, 0.3, 0.8, 0.3, 0.02);
                s.yaw = view + 180;
                s.dist = s.want = FAR;
            }
            return;
        }
        if (s.grace > 0) s.grace--;

        rim(p, s);
        if (shades.get(p.getUniqueId()) != s) return; // that killed them

        double angle = angle(p, s);
        boolean sees = angle < SEEN && s.grace == 0;
        if (sees) {
            if (s.seen == 0) caughtSight(p, s);
            s.seen++;
            s.away = 0;
            s.want -= s.rush;
            s.dist = Math.min(s.dist, s.want);
            if (s.seen % 4 == 0) heartbeat(p, s, 1.7f);
            if (s.want <= TOUCH) {
                s.want = s.dist = TOUCH;
                if (!f.kit.safe(p)) { // no dashing out of it while still staring at him
                    looked(p, s);
                    return;
                }
            }
        } else {
            if (s.seen > 0 && ++s.away > 10) s.seen = 0;
            s.yaw += clamp(wrap(view + 180 - s.yaw), s.grace > 0 ? 14 : mix(4.2, 3, rage()));
            s.dist += s.want > s.dist ? Math.min(0.9, s.want - s.dist) : Math.max(-0.4, s.want - s.dist);
            boolean edge = angle < EDGE;
            if (edge && !s.edge && s.grace == 0) {
                p.playSound(spot(p, s).add(0, 1.5, 0), Sound.PARTICLE_SOUL_ESCAPE, SoundCategory.HOSTILE, 3f, 0.6f);
                heartbeat(p, s, 1.6f);
                if (!s.toldTurn) {
                    s.toldTurn = true;
                    f.kit.note(p, Component.text("slow down. turn that fast and you'll see him", NamedTextColor.RED));
                }
            }
            s.edge = edge;
            if (--s.beat <= 0) beat(p, s);
            if (shades.get(p.getUniqueId()) != s) return; // that killed them
        }
        boolean glare = s.want < 3.5;
        if (glare != s.glare) {
            s.glare = glare;
            for (int i = SHADOW.length - 2; i < SHADOW.length; i++) s.shadow.get(i).setBackgroundColor(glare ? Color.RED : PINK);
        }
        redden(p, s, sees ? 0.85 : Math.max(s.grace > 0 ? 0 : Math.min(1, (EDGE - angle) / (EDGE - SEEN)) * 0.6, (4 - s.want) / 4 * 0.6));
        place(p, s);
        boolean off = Math.abs(bearing(p)) > 70;
        if (off != s.off) {
            s.off = off;
            meter(p, s);
        }
    }

    /** Degrees between the middle of their view and his chest. */
    private double angle(Player p, Shade s) {
        Location eye = p.getEyeLocation();
        Vector to = spot(p, s).add(0, 1.2, 0).toVector().subtract(eye.toVector());
        return Math.toDegrees(eye.getDirection().angle(to));
    }

    private void place(Player p, Shade s) {
        Location at = spot(p, s);
        if (s.sent != null && s.sent.distanceSquared(at) < 0.0004 && Math.abs(wrap(s.sent.getYaw() - at.getYaw())) < 0.4) return;
        s.sent = at;
        s.body.teleport(at);
        cast(s, at, s.ground);
    }

    /** Lays the shadow from his feet toward and past whoever he's facing, stopping where the arena does. */
    private void cast(Shade s, Location at, double ground) {
        Vector along = dir(at.getYaw()), o = at.toVector().subtract(f.center.toVector()).setY(0);
        double b = o.dot(along), in = b * b - o.lengthSquared() + Math.pow(f.radius + 0.4, 2);
        double cut = Math.min(11.1, in <= 0 ? 0 : Math.max(0, -b + Math.sqrt(in)));
        boolean trim = Math.abs(cut - s.cut) > 0.3 && Math.min(cut, s.cut) < 11;
        if (trim) s.cut = cut;
        Location to = at.clone();
        to.setY(ground);
        to.setYaw((float) wrap(at.getYaw() + 180));
        for (int i = 0; i < s.shadow.size(); i++) {
            TextDisplay d = s.shadow.get(i);
            if (trim) {
                d.setInterpolationDelay(0);
                d.setTransformation(piece(i, cut));
            }
            d.teleport(to);
        }
    }

    /** One step. On the last one he's got you, unless you dash through it. */
    private void beat(Player p, Shade s) {
        s.beat = (int) Math.round(mix(20, 14, rage()) * (1 + 0.3 * (players().size() - 1)));
        if (s.grace > 0) return;
        if (s.want <= TOUCH) {
            grab(p, s);
            return;
        }
        s.want = Math.max(TOUCH, s.want - mix(1.4, 1.8, rage()));
        heartbeat(p, s, (float) mix(0.8, 1.4, closeness(s)));
        Location ear = spot(p, s).add(0, 1.6, 0);
        if (s.want < 5) p.playSound(ear, Sound.ENTITY_PLAYER_BREATH, SoundCategory.HOSTILE, s.want < 3 ? 1.5f : 0.7f, 0.55f);
        if (s.want <= TOUCH) {
            p.playSound(ear, Sound.ENTITY_WARDEN_NEARBY_CLOSEST, SoundCategory.HOSTILE, 1.5f, 1.2f);
            f.kit.note(p, Component.text(s.toldClose ? "RIGHT BEHIND YOU" : "RIGHT BEHIND YOU. hit Landon, or dash on the next beat", NamedTextColor.RED));
            s.toldClose = true;
        } else {
            meter(p, s);
        }
    }

    private void heartbeat(Player p, Shade s, float pitch) {
        p.playSound(spot(p, s).add(0, 1, 0), Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.HOSTILE, 2.5f, pitch);
    }

    /** Which way Landon is from the middle of their view: minus is left. */
    private double bearing(Player p) {
        return wrap(BossFight.yawTo(p.getLocation(), f.pos) - p.getYaw());
    }

    /** The finisher's row of question marks, and which way Landon went when he isn't in front of you. */
    private void meter(Player p, Shade s) {
        int n = (int) Math.round(closeness(s) * 6);
        if (n < 3 && !s.off) return; // the moves readout can have the space
        double b = bearing(p);
        Component c = Component.text("? ".repeat(n).trim(), n > 4 ? NamedTextColor.RED : Finishers.Scene.HOT_PINK);
        if (s.off) {
            c = b < 0 ? Component.text("<< Landon   ", NamedTextColor.LIGHT_PURPLE).append(c)
                    : c.append(Component.text("   Landon >>", NamedTextColor.LIGHT_PURPLE));
        }
        f.kit.note(p, c);
    }

    private void caughtSight(Player p, Shade s) {
        s.rush = Math.max(0.01, s.want - TOUCH) / mix(22, 17, rage());
        Location at = spot(p, s).add(0, 1.6, 0);
        p.playSound(at, Sound.ENTITY_ENDERMAN_STARE, SoundCategory.HOSTILE, 1.4f, 0.7f);
        heartbeat(p, s, 1.7f);
        words(p, Component.text("LOOK AWAY", NamedTextColor.RED), Component.empty(), 500);
    }

    private void looked(Player p, Shade s) {
        s.face = 11;
        s.grace = 60;
        s.seen = 0;
        s.beat = 40;
        s.edge = false;
        redden(p, s, 0);
        f.hurt(p, 20);
        if (!p.isDead()) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 26, 0, false, false, false));
            s.blind = true;
        }
        Location face = p.getEyeLocation().add(p.getEyeLocation().getDirection());
        p.playSound(face, Sound.ENTITY_ENDERMAN_SCREAM, SoundCategory.HOSTILE, 1.5f, 0.6f);
        p.playSound(face, Sound.ENTITY_WARDEN_ATTACK_IMPACT, SoundCategory.HOSTILE, 1.5f, 0.6f);
        words(p, Component.text("YOU LOOKED", Finishers.Scene.HOT_PINK), line(BossFight.pick("that's going on my story", "omg the comments on this", "everyone looks. it's fine")), 1100);
        // he films it, and it does numbers
        f.hp = Math.max(f.hp, Math.min(f.maxHp * 0.33, f.hp + f.maxHp * 0.045 / Math.max(1, players().size())));
        f.w.spawnParticle(Particle.HEART, f.chest(), 14, 0.8, 1, 0.8, 0);
        f.w.playSound(f.chest(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.HOSTILE, 1.5f, 1.9f);
        laugh(p);
    }

    /** He reached you from behind. A dash as he does it is an ordinary perfect dodge. */
    /** At the edge everything comes from the front and there's never a reason to turn. But that's also where he's standing. */
    private void rim(Player p, Shade s) {
        Vector in = f.center.toVector().subtract(p.getLocation().toVector()).setY(0);
        if (in.length() < Math.max(f.radius - 5, f.radius * 0.6)) {
            s.rim = Math.max(0, s.rim - 3);
            return;
        }
        if (++s.rim == 35) {
            f.kit.note(p, Component.text("he's leaning over the edge behind you. get to the middle", NamedTextColor.RED));
            p.playSound(spot(p, s).add(0, 1.5, 0), Sound.ENTITY_PLAYER_BREATH, SoundCategory.HOSTILE, 2f, 0.5f);
            heartbeat(p, s, 1.5f);
        }
        if (s.rim < 75) return;
        s.rim = 0;
        if (!f.hurt(p, 7)) return;
        s.grace = Math.max(s.grace, 15);
        p.setVelocity(BossFight.unit(in).multiply(1.5).setY(0.4));
        p.playSound(p.getEyeLocation(), Sound.ENTITY_WARDEN_ATTACK_IMPACT, SoundCategory.HOSTILE, 1.5f, 1.1f);
        words(p, Component.text("SHOVED", Finishers.Scene.HOT_PINK), line(BossFight.pick("he wants you out there", "he hates corners", "back in you go")), 900);
    }

    private void grab(Player p, Shade s) {
        boolean hit = f.hurt(p, 12);
        s.want = 6;
        if (!hit) return;
        s.grace = 25;
        p.setVelocity(dir(s.yaw + 180).multiply(0.9).setY(0.35));
        p.playSound(p.getEyeLocation(), Sound.ENTITY_WARDEN_ATTACK_IMPACT, SoundCategory.HOSTILE, 1.5f, 0.8f);
        p.playSound(p.getEyeLocation(), Sound.ENTITY_PLAYER_BREATH, SoundCategory.HOSTILE, 2f, 0.5f);
        f.w.spawnParticle(Particle.LARGE_SMOKE, p.getLocation().add(0, 1.2, 0), 16, 0.3, 0.5, 0.3, 0.03);
        words(p, Component.text("GOT YOU", Finishers.Scene.HOT_PINK), line(BossFight.pick("he's a hugger", "aw. he likes you", "say hi")), 900);
    }

    /** Landon stops to enjoy it, so nobody gets hit while they can't see. */
    private void laugh(Player p) {
        if (mark != null && !mark.equals(p)) return;
        calm = 34;
        quietUntil = f.t + 60;
        f.dashing = false;
    }

    /** Red round the edge of the screen: a world border miles away that only they have, with a very long warning distance. */
    private void redden(Player p, Shade s, double k) {
        int red = (int) Math.round(Math.max(0, k) * 12);
        if (red == s.red) return;
        s.red = red;
        if (s.border == null) {
            s.border = Bukkit.createWorldBorder();
            s.border.setCenter(f.center);
            s.border.setSize(4000);
            s.border.setWarningTime(0);
        }
        s.border.setWarningDistance(red == 0 ? 0 : (int) (1980 / (1 - red / 12.5)));
        p.setWorldBorder(red == 0 ? null : s.border);
        if (red == 0) s.border = null;
    }

    // ================================================================ hitting Landon

    /** Told what a hit is worth just before it's counted. Leaves him standing for the ending however hard it was. */
    double swing(Player by, double amount) {
        swing = amount;
        double per = 0.85 * f.damageTaken * f.kit.power(by) * f.gear(by) * f.plugin.progress().dealing(by, f.friend.id) * part(by);
        return over ? amount : Math.min(amount, Math.max(1, (f.hp - 1) / Math.max(0.01, per)));
    }

    /** 0 as far off as he gets, 1 with his hand on your shoulder. */
    private static double closeness(Shade s) {
        return Math.max(0, Math.min(1, (FAR - s.want) / (FAR - TOUCH)));
    }

    /** The closer he is, the harder you hit. */
    private double part(Player by) {
        Shade s = shades.get(by.getUniqueId());
        // a signed arena fight has far more health: a longer phase there, but not three times as long
        return Math.sqrt(Math.max(1, f.health() / 600)) * (s == null ? 1 : s.seen > 0 ? 0.3 : mix(0.6, 1.4, closeness(s)));
    }

    @Override
    double dealt(Player by, Entity what) {
        finisher = by.getUniqueId();
        if (over) {
            if (turnAt < 0 && overAt > 74) turnAt = overAt;
            return turnAt >= 0 && overAt > turnAt + 14 ? 1 : 0;
        }
        double part = part(by);
        Shade s = shades.get(by.getUniqueId());
        if (s != null && s.seen == 0 && s.face == 0) {
            boolean close = s.want < 3.5;
            // and the further back he jumps, so he's never pinned at the far end
            s.want = Math.min(FAR, s.want + mix(0.5, 2.1, closeness(s)) * Math.max(0.3, Math.min(1, swing / 10)));
            by.playSound(spot(by, s).add(0, 1, 0), Sound.ENTITY_WARDEN_STEP, SoundCategory.HOSTILE, 1.5f, 0.6f);
            if (close) by.playSound(f.chest(), Sound.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.HOSTILE, 1f, 0.8f);
            if (close && !s.toldHard) {
                s.toldHard = true;
                f.kit.note(by, Component.text("the closer he gets, the harder you hit", NamedTextColor.GOLD));
            }
        }
        return part;
    }

    @Override
    String hint() {
        return turnAt < 0 ? "..." : "he's turning around";
    }

    // ================================================================ Landon

    private void tricks() {
        if (mark == null || !targets().contains(mark)) mark = f.target();
        if (mark == null) return;
        f.overrideYaw = BossFight.yawTo(f.pos, mark.getLocation());
        if (calm > 0) {
            f.dashing = false;
            orbit(6, 0);
            if (--calm == 0) next();
            return;
        }
        if (routine < 0 || trickAt >= trickLen) next();
        int at = trickAt++;
        double k = rage();
        switch (ROUTINE[routine]) {
            case CIRCLE, POST -> {
                // every so often he whips round you, to pull your eyes after him
                boolean whip = at % 34 >= 22 && at % 34 < 31;
                if (at % 34 == 21) {
                    if (BossFight.rng().nextInt(3) == 0) spin = -spin;
                    f.w.playSound(f.pos, Sound.ENTITY_BREEZE_CHARGE, SoundCategory.HOSTILE, 1.2f, 1.6f);
                }
                orbit(ORBIT, spin * (whip ? mix(8, 12, k) : mix(2.2, 3.4, k)));
                if (whip) f.trail(f.chest());
                if (ROUTINE[routine] == Trick.POST && at % 26 == 6) {
                    for (Player p : players()) post(p);
                }
                if (at == 0) {
                    if (ROUTINE[routine] == Trick.POST) chat("tagged you. go look", "posted you. behind you", "omg look behind you");
                    else chat("eyes on me", "he's shy. don't stare", "he just likes you");
                }
            }
            case BLINK -> {
                if (at == 0) blink();
                else f.glide(f.pos.clone().add(0, Math.sin(f.t / 6.0) * 0.03, 0), 0.1);
                if (f.pos.distanceSquared(mark.getLocation()) > 64) trickAt = trickLen; // left him there: he comes to you
            }
            case DIVE -> {
                if (at == 0) {
                    dive = f.new Dive();
                    struck.clear();
                }
                f.pos = dive.step(f.pos, mark, at, 20, 0, 1.5);
                f.dashing = at >= 20;
                if (f.dashing) {
                    f.trail(f.chest());
                    ram();
                }
            }
        }
    }

    private void next() {
        routine = (routine + 1) % ROUTINE.length;
        trickAt = 0;
        f.dashing = false;
        f.rotateTarget();
        LivingEntity tg = f.target();
        if (tg != null) mark = tg;
        spin = BossFight.rng().nextBoolean() ? 1 : -1;
        double k = rage();
        trickLen = switch (ROUTINE[routine]) {
            case CIRCLE -> 68;
            case POST -> 82;
            case BLINK -> (int) mix(52, 36, k);
            case DIVE -> 33;
        };
    }

    /** Round the mark from wherever he is now, so going past him really does put him on the other side of you. */
    private void orbit(double r, double turn) {
        Location c = mark.getLocation();
        double yaw = c.distanceSquared(f.pos) < 0.05 ? c.getYaw() : BossFight.yawTo(c, f.pos);
        Location to = c.clone().add(dir(yaw + turn).multiply(r));
        to.setY(Math.max(f.floorY, c.getY()) + 0.25 + Math.sin(f.t / 8.0) * 0.15);
        rein(to, Math.max(f.radius - 6, f.radius * 0.55));
        f.glide(to, 0.3 + Math.abs(Math.toRadians(turn)) * r);
    }

    /** He stays off the rim: with your back to the edge there'd be nowhere to make you turn. */
    private void rein(Location l, double max) {
        double x = l.getX() - f.center.getX(), z = l.getZ() - f.center.getZ(), d = Math.hypot(x, z);
        if (d <= max) return;
        l.setX(f.center.getX() + x / d * max);
        l.setZ(f.center.getZ() + z / d * max);
    }

    /** Gone, and then somewhere beside or behind you, saying your name. */
    private void blink() {
        Location c = mark.getLocation(), from = f.pos.clone(), to = null;
        double max = f.radius - 4;
        for (int i = 0; i < 2 && to == null; i++, spin = -spin) {
            double yaw = c.getYaw() + spin * (blinks == 0 ? 105 : mix(138, 162, rage()) + BossFight.rng().nextDouble(-10, 10));
            Location l = c.clone().add(dir(yaw).multiply(ORBIT));
            if (Math.hypot(l.getX() - f.center.getX(), l.getZ() - f.center.getZ()) <= max) to = l;
        }
        if (to == null) { // backed up against the edge: come out and get him
            Vector out = BossFight.unit(c.toVector().subtract(f.center.toVector()).setY(0));
            to = f.center.clone().subtract(out.multiply(Math.min(6, f.radius * 0.35)));
        }
        to.setY(Math.max(f.floorY, c.getY()) + 0.2);
        f.w.spawnParticle(Particle.CHERRY_LEAVES, f.chest(), 30, 0.5, 0.9, 0.5, 0.1);
        // the way he went, drawn round you
        double a = BossFight.yawTo(c, from), turn = wrap(BossFight.yawTo(c, to) - a);
        double r0 = Math.hypot(from.getX() - c.getX(), from.getZ() - c.getZ()), r1 = Math.hypot(to.getX() - c.getX(), to.getZ() - c.getZ());
        for (int i = 0; i <= 20; i++) {
            Location l = c.clone().add(dir(a + turn * i / 20).multiply(mix(r0, r1, i / 20.0))).add(0, 1.3, 0);
            f.w.spawnParticle(Particle.DUST, l, 2, 0.05, 0.05, 0.05, 0, new Particle.DustOptions(PINK, 1.6f));
        }
        blinks++;
        f.pos = to;
        f.w.spawnParticle(Particle.CHERRY_LEAVES, f.chest(), 30, 0.5, 0.9, 0.5, 0.1);
        f.w.playSound(f.chest(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.HOSTILE, 1.6f, 1.6f);
        f.w.playSound(f.chest(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.HOSTILE, 2f, 1.4f);
        if (mark instanceof Player p) {
            String n = p.getName();
            whisper(p, BossFight.pick("over here", "hey. " + n, n + "? look", "turn around real quick", "he's waving at you", "look who's here"));
        }
    }

    private void ram() {
        for (LivingEntity e : targets()) {
            Location l = e.getLocation();
            if (Math.hypot(l.getX() - f.pos.getX(), l.getZ() - f.pos.getZ()) > 1.5 || Math.abs(l.getY() - f.pos.getY()) > 2.6) continue;
            if (!struck.add(e.getUniqueId()) || !f.hurt(e, 11)) continue;
            e.setVelocity(BossFight.unit(l.toVector().subtract(f.pos.toVector()).setY(0)).multiply(0.9).setY(0.4));
        }
    }

    /** Something with your name on it, from behind. The line it'll take runs through you and out the front, where you can see it. */
    private void post(Player p) {
        Shade s = shades.get(p.getUniqueId());
        if (p.isDead() || s == null || s.grace > 0) return;
        Location to = BossFight.bodyCenter(p);
        Location from = to.clone().add(dir(p.getYaw() + 180 + BossFight.rng().nextDouble(-22, 22)).multiply(9));
        Vector d = to.toVector().subtract(from.toVector()).normalize();
        int warn = (int) mix(24, 17, rage());
        p.playSound(from, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.HOSTILE, 1.6f, 0.8f);
        f.add(new BossFight.Hazard() {
            int age;

            @Override
            public boolean tick() {
                if (over) return false;
                if (age % 3 == 0) f.lineWarn(from, from.clone().add(d.clone().multiply(20)), HOT);
                if (++age < warn) return true;
                BossFight.Shot shot = f.shoot(from, d.clone().multiply(1.4), 8, "pink_dye", 1.2);
                shot.life = 16;
                posts.add(shot);
                f.w.playSound(from, Sound.ENTITY_BREEZE_SHOOT, SoundCategory.HOSTILE, 1.2f, 1.6f);
                return false;
            }
        });
    }

    // ================================================================ the ending: his turn

    private void finale() {
        over = true;
        f.dashing = false;
        for (BossFight.Shot s : posts) {
            s.dmg = 0;
            s.life = 1;
        }
        for (Map.Entry<UUID, Shade> en : shades.entrySet()) clear(Bukkit.getPlayer(en.getKey()), en.getValue());
        shades.clear();
        for (Player p : players()) p.stopAllSounds();
        // the fight's music keeps playing underneath; this runs after it every tick, so none of it gets heard
        hush = Bukkit.getScheduler().runTaskTimer(f.plugin, () -> {
            for (Player p : players()) {
                p.stopSound(SoundCategory.MASTER);
                p.stopSound(SoundCategory.RECORDS);
            }
        }, 0, 1);
    }

    /** Whoever hit him last, or whoever's closest. */
    private Player finisher() {
        Player best = null;
        for (Player p : players()) {
            if (p.isDead()) continue;
            if (p.getUniqueId().equals(finisher)) return p;
            if (best == null || p.getLocation().distanceSquared(f.pos) < best.getLocation().distanceSquared(f.pos)) best = p;
        }
        return best;
    }

    private void ending(int at) {
        Player p = finisher();
        if (p == null) return;
        Location floor = f.floorAt(f.pos);
        rein(floor, f.radius - 5);
        if (turnAt < 0) f.glide(floor, 0.35);
        if (at == 0) f.overrideYaw = BossFight.yawTo(f.pos, p.getLocation());
        if (his == null) f.overrideYaw = BossFight.yawTo(f.pos, p.getLocation());
        if (at == 16) f.say("babe. finish it.");
        if (at == 48) {
            his = new Shade();
            his.yaw = f.overrideYaw + 180;
            his.want = 5;
            Location l = behindHim();
            his.body = him(l, null);
            his.shadow.addAll(shadow(l, null));
            pulse(0.8f);
            for (Player q : players()) words(q, null, Component.text("he's not behind you", NamedTextColor.WHITE), 1300);
        }
        if (at == 70) f.say("...babe?");
        if (his == null || at == 48) return;
        if (turnAt < 0) {
            if (at % 13 == 9 && his.want > 1.2) {
                his.want = Math.max(1.2, his.want - 1);
                pulse((float) mix(1.5, 0.8, his.want / 5));
            } else if (at % 13 == 9) {
                turnAt = at;
            }
            stepBehind(behindHim());
            return;
        }
        int t = at - turnAt;
        if (t <= 10) { // round he goes
            f.overrideYaw = (float) wrap(his.yaw + 180 + 18 * t);
            if (t == 0) f.w.playSound(f.pos, Sound.ENTITY_PLAYER_BREATH, SoundCategory.HOSTILE, 2f, 1.3f);
            if (t == 6) his.want = 1;
            stepBehind(behindHim());
        }
        if (t == 10) {
            Location l = his.body.getLocation().add(0, 1.4, 0);
            f.w.playSound(l, Sound.ENTITY_ENDERMAN_SCREAM, SoundCategory.HOSTILE, 2f, 0.6f);
            f.w.spawnParticle(Particle.LARGE_SMOKE, l, 50, 0.4, 0.5, 0.4, 0.05);
            for (Player q : players()) words(q, Component.text("HE TURNED AROUND", Finishers.Scene.HOT_PINK), Component.empty(), 1300);
        }
        if (t > 14) {
            f.damage(p, (f.hp + 2) / Math.max(0.01, 0.85 * f.damageTaken * f.kit.power(p) * f.gear(p) * f.plugin.progress().dealing(p, f.friend.id)), f.body);
        }
    }

    private Location behindHim() {
        Location l = f.pos.clone().add(dir(his.yaw).multiply(his.want));
        l.setY(f.floorY);
        l.setYaw((float) wrap(his.yaw + 180));
        l.setPitch(0);
        return l;
    }

    private void stepBehind(Location l) {
        Location now = BossFight.toward(his.body.getLocation(), l, 0.45);
        now.setYaw(l.getYaw());
        his.body.teleport(now);
        cast(his, now, f.floorY);
    }

    private void pulse(float pitch) {
        for (Player p : players()) p.playSound(f.chest(), Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.HOSTILE, 3f, pitch);
    }

    // ================================================================ talking

    private Component line(String s) {
        return Component.text(f.friend.name() + ": ", f.color()).append(Component.text(s, NamedTextColor.WHITE));
    }

    /** For everyone, unless he's said something a moment ago. */
    private void chat(String... lines) {
        if (f.t < quietUntil) return;
        quietUntil = f.t + 70;
        f.say(BossFight.pick(lines));
    }

    private void whisper(Player p, String s) {
        if (f.t < quietUntil) return;
        quietUntil = f.t + 30;
        Friend.showFightLine(p, Component.text(f.friend.name(), f.color()), s);
    }

    private static void words(Player p, Component big, Component small, int ms) {
        Screen.title(p, Title.title(big == null ? Component.empty() : big, small,
                Title.Times.times(Duration.ofMillis(50), Duration.ofMillis(ms), Duration.ofMillis(250))));
    }

    // ================================================================ putting it all back

    private void clear(Player p, Shade s) {
        if (s.body != null) s.body.remove();
        for (TextDisplay d : s.shadow) d.remove();
        if (p == null) return;
        if (s.border != null) p.setWorldBorder(null);
        if (s.blind) p.removePotionEffect(PotionEffectType.BLINDNESS);
    }

    @Override
    void release(Player p) {
        Shade s = shades.remove(p.getUniqueId());
        if (s != null) clear(p, s);
    }

    @Override
    void stop() {
        for (Map.Entry<UUID, Shade> en : shades.entrySet()) clear(Bukkit.getPlayer(en.getKey()), en.getValue());
        shades.clear();
        if (his != null) clear(null, his);
        if (hush != null) hush.cancel();
    }
}
