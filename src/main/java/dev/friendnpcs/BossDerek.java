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
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Vex;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Derek, the Player. He never stops driving. Chains of charges, each one leaving a strip of fire behind, broken
 * up by hot laps round the arena trailing cologne that hunts you, and burnouts that spin off into twisters.
 * Phase 2 charges five times in a row. Phase 3 the lights go out: he's gone, then he's right next to you.
 * While two or more girlfriends are around he hides behind them.
 */
final class BossDerek extends BossFight {

    private static final Color PURPLE = Color.fromRGB(0x7A4BD0), RED = Color.fromRGB(0xFF2040), PINK = Color.fromRGB(0xFF80C0);

    private final Dive dive = new Dive();
    private double lap;

    BossDerek(FriendNPCsPlugin plugin, Bosses bosses, Friend friend, Location center, double radius, UUID starter) {
        super(plugin, bosses, friend, center, radius, starter);
        scale = 1.75;
        contactDamage = 9;
        faceTravel = true;
    }

    @Override
    String epithet() {
        return "the Player";
    }

    @Override
    TextColor color() {
        return NamedTextColor.RED;
    }

    @Override
    BossBar.Color barColor() {
        return BossBar.Color.PINK;
    }

    @Override
    String[] openLines() {
        return new String[]{"four sprays minimum. let's go.", "you know how many girls I've told about this fight?"};
    }

    @Override
    List<Move> moves() {
        if (phase == 1) return List.of(new Move("charge", 31 * 3, 1), new Move("laps", 80, 1), new Move("charge", 31 * 3, 1),
                new Move("burnout", 55, 1), new Move("call", 25, 1));
        if (phase == 2) return List.of(new Move("charge", 25 * 5, 1), new Move("heartbreak", 80, 1), new Move("charge", 25 * 5, 1),
                new Move("burnout", 55, 1), new Move("laps", 90, 1), new Move("call", 25, 1));
        return List.of(new Move("lights", 20 * 7, 1), new Move("breakup", 130, 1), new Move("lights", 20 * 7, 1),
                new Move("burnout", 50, 1), new Move("call", 25, 1));
    }

    /** He doesn't hover. He drives round you. */
    @Override
    void hoverNear(LivingEntity tg, double dist, double height, double speed) {
        lap += 0.075;
        Location l = tg.getLocation().add(Math.cos(lap) * 9, 0, Math.sin(lap) * 9);
        l.setY(Math.max(floorY + 0.4, l.getY() + 0.6));
        drift(l, 0.95);
    }

    @Override
    int restTicks() {
        return phase == 1 ? 22 : phase == 2 ? 14 : 8;
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        switch (move) {
            case "charge" -> charge(at, phase == 1 ? 31 : 25);
            case "lights" -> lightsOut(at);
            case "laps" -> laps(at);
            case "burnout" -> burnout(at);
            case "call" -> {
                hoverNear(tg, 9, 2, 0);
                if (at == 0) {
                    int cap = phase == 3 ? 5 : 3;
                    int n = Math.min(phase == 3 ? 3 : 2, cap - addsAlive(Vex.class));
                    if (n <= 0) return;
                    say(pick("BABE. help.", "girls. get him.", "I'm calling all of them"));
                    List<String> names = plugin.getConfig().getStringList("friends.derek.girlfriend-names");
                    for (int i = 0; i < n; i++) {
                        String name = names.isEmpty() ? "Derek's girlfriend" : names.get(rng().nextInt(names.size()));
                        summon(Vex.class, chest().add(rng().nextDouble(-2, 2), 0, rng().nextDouble(-2, 2)), name, v -> {
                            var hpAttr = v.getAttribute(Attribute.MAX_HEALTH);
                            if (hpAttr != null) hpAttr.setBaseValue(18);
                            v.setHealth(18);
                            v.getEquipment().setItemInMainHandDropChance(0);
                        });
                    }
                    sound(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 2f, 0.5f);
                }
            }
            case "heartbreak" -> {
                glide(floorAt(tg.getLocation()).add(0, 2.5, 0), 0.08);
                if (at == 0) say(pick("you're breaking my heart", "it's not you. it's me. (it's you)"));
                if (at == 10 || (phase == 3 && at == 45)) {
                    Location c = chest();
                    double off = rng().nextDouble(30);
                    for (int i = 0; i < 14; i++) {
                        double a = Math.toRadians(off + 360.0 * i / 14);
                        Vector out = new Vector(Math.cos(a), 0, Math.sin(a));
                        Shot s = shoot(c, out.clone().multiply(0.45), 6, "red_dye", 0.7);
                        s.pierce = true;
                        s.life = 100;
                        s.each = sh -> {
                            if (sh.age == 26) sh.v.multiply(0); // stop...
                            if (sh.age == 36) sh.v = chest().toVector().subtract(sh.p).normalize().multiply(0.5); // ...and come back
                            if (sh.age > 36 && sh.p.distanceSquared(chest().toVector()) < 1) sh.life = 1;
                        };
                    }
                    sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 2f, 0.6f);
                }
            }
            case "breakup" -> {
                glide(center.clone().add(0, 1.5, 0), 0.4);
                if (at == 0) {
                    say(pick("we need to talk.", "*sends four breakup texts at once*", "it's over. all of them."));
                    double start = rng().nextDouble(90);
                    long t0 = t;
                    double dir = rng().nextBoolean() ? 1 : -1;
                    for (int i = 0; i < 4; i++) {
                        double base = start + i * 90;
                        beam(center.clone().add(0, 1.2, 0), () -> base + dir * (t - t0) * 1.6, radius + 1, 30, 95, 6, PINK);
                    }
                }
                if (at > 40 && at % 25 == 0) ring(chest(), 10, 0.3, 5, "red_dye", at);
            }
            default -> {
            }
        }
    }

    /** Lines up, floors it straight through you, leaves the road on fire. Again. */
    private void charge(int at, int len) {
        int a = at % len, wind = len - 14;
        if (at == 0) say(pick("NOBODY touches the Mustang", "0 to 60 in you", "*revs*"));
        if (a == 2) sound(Sound.ENTITY_RAVAGER_ROAR, 1.3f, 1.5f);
        drive(pickTarget(at / len), a, wind, 10, phase == 1 ? 1.4 : 1.6);
    }

    private void drive(LivingEntity tg, int a, int wind, double back, double speed) {
        dashing = a >= wind;
        pos = dive.step(pos, tg, a, wind, back, speed);
        if (!dashing) {
            w.spawnParticle(Particle.SMOKE, pos, 4, 0.3, 0.1, 0.3, 0.02);
            return;
        }
        if (a == wind) sound(Sound.ENTITY_HORSE_GALLOP, 3f, 0.7f);
        trail(chest());
        Shot fire = shoot(pos.clone().add(0, 0.7, 0), new Vector(), 5, "blaze_powder", 0.8);
        fire.life = 34;
        fire.each = sh -> {
            if (sh.age % 4 == 0) w.spawnParticle(Particle.FLAME, sh.loc(), 2, 0.25, 0.2, 0.25, 0.01);
        };
    }

    /** Dark. Gone. Next to you. */
    private void lightsOut(int at) {
        int a = at % 20;
        LivingEntity tg = pickTarget(at / 20);
        if (at == 0) {
            say(pick("*turns the headlights off*", "you up?", "can't text back what you can't see"));
            for (var p : players()) p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS, 160, 0, false, false));
        }
        if (a == 0) {
            w.spawnParticle(Particle.LARGE_SMOKE, chest(), 20, 0.5, 0.9, 0.5, 0.02);
            double ang = rng().nextDouble(Math.PI * 2);
            pos = tg.getLocation().add(Math.cos(ang) * 8, 0.8, Math.sin(ang) * 8);
            clampPos();
            w.spawnParticle(Particle.FLASH, chest(), 1, 0, 0, 0, 0, Color.WHITE);
            sound(Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 2f, 1.6f); // the horn
        }
        drive(tg, a, 9, 0, 1.7);
    }

    /** Hot laps round the edge, a cloud of cologne peeling off behind him. */
    private void laps(int at) {
        if (at == 0) {
            say(pick("*spray spray spray spray*", "smell that? that's confidence", "victory lap. early."));
            lap = Math.atan2(pos.getZ() - center.getZ(), pos.getX() - center.getX());
        }
        lap += 0.07;
        double r = radius * 0.75;
        glide(center.clone().add(Math.cos(lap) * r, 1 + Math.sin(at / 10.0) * 0.8, Math.sin(lap) * r), 1.2);
        if (at % (phase == 1 ? 6 : 4) == 0) {
            LivingEntity tg = randomTarget();
            Shot s = shoot(chest(), aim(chest(), tg, 0.2, false), 5, "amethyst_shard", 0.8);
            s.homing = 0.06;
            s.homingTarget = tg.getUniqueId();
            s.life = 110;
            s.each = sh -> {
                if (sh.age % 3 == 0) w.spawnParticle(Particle.DUST, sh.loc(), 2, 0.2, 0.2, 0.2, 0, new Particle.DustOptions(PURPLE, 1.4f));
            };
            sound(Sound.BLOCK_FIRE_EXTINGUISH, 0.8f, 2f);
        }
    }

    /** Donuts, and the smoke gets up and walks. */
    private void burnout(int at) {
        if (at == 0) say(pick("DONUTS", "tires are expensive you know", "*burnout*"));
        overrideYaw = at >= 54 ? null : (float) (at * 45 % 360);
        glide(floorAt(pos).add(0, 0.2, 0), 0.4);
        w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, pos, 3, 1, 0.1, 1, 0.02);
        if (at % 8 == 0) sound(Sound.ENTITY_RAVAGER_STEP, 1.5f, 0.5f);
        int n = phase == 1 ? 2 : 3;
        if (at == 25) for (int i = 0; i < n; i++) twister(pos.clone().add(Math.cos(i * 2.1) * 3, 0, Math.sin(i * 2.1) * 3), 0.10 + i * 0.03);
    }

    private void twister(Location start, double speed) {
        Location at = floorAt(start);
        add(new Hazard() {
            int age;

            @Override
            public boolean tick() {
                LivingEntity tg = nearestTarget(at);
                if (tg != null) {
                    Vector d = tg.getLocation().toVector().subtract(at.toVector()).setY(0);
                    if (d.lengthSquared() > 0.2) at.add(d.normalize().multiply(speed));
                }
                for (int i = 0; i < 7; i++) {
                    double a = age * 0.6 + i * 0.9, r = 0.4 + i * 0.22;
                    w.spawnParticle(Particle.DUST, at.getX() + Math.cos(a) * r, floorY + 0.3 + i * 0.9, at.getZ() + Math.sin(a) * r,
                            2, 0.1, 0.1, 0.1, 0, new Particle.DustOptions(i % 2 == 0 ? Color.GRAY : PURPLE, 2f));
                }
                if (age % 25 == 0) w.playSound(at, Sound.ENTITY_BREEZE_IDLE_GROUND, 1.2f, 0.6f);
                for (LivingEntity e : targets()) {
                    Location l = e.getLocation();
                    if (Math.hypot(l.getX() - at.getX(), l.getZ() - at.getZ()) < 1.5 && l.getY() < floorY + 6 && age % 4 == 0 && hurt(e, 7)) {
                        e.setVelocity(new Vector(0, 0.95, 0));
                    }
                }
                return ++age < 170;
            }
        });
    }

    @Override
    void lastStand(int at) {
        if (at == 25) for (var p : players()) p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS, 120, 0, false, false));
        lightsOut(at - 24);
    }

    @Override
    void always() {
        if (phase < 3) return;
        boolean wasShielded = shielded;
        shielded = addsAlive(Vex.class) >= 2;
        if (shielded && !wasShielded) say(pick("girls. protect me.", "you'll have to go through them"));
        if (!shielded && wasShielded) say(pick("wait come back", "...they left me."));
    }

    @Override
    String shieldHint() {
        return "Derek's hiding behind his girlfriends. Get rid of them first.";
    }

    @Override
    void onPhase(int ph) {
        if (ph == 3) startMove(new Move("call", 30, 1));
    }

    @Override
    String phaseLine(int ph) {
        return ph == 2 ? "okay now I'm actually trying. don't tell anyone" : "EVERYONE'S MAD AT DEREK";
    }

    @Override
    String winLine() {
        return pick("too easy. like my exes.", "and THAT'S why they all text me back");
    }

    @Override
    String loseLine() {
        return "...okay. you win. please don't tell any of them about this.";
    }
}
