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
 * Derek, the Player. Cologne sprays, Mustang charges straight across the arena, and girlfriends.
 * Phase 2: hearts that fly out and come back, and three charges in a row. Phase 3: everyone's mad
 * at Derek, and while two or more girlfriends are around he hides behind them (shielded), and
 * spins a cross of breakup texts (beams).
 */
final class BossDerek extends BossFight {

    private static final Color PURPLE = Color.fromRGB(0x7A4BD0), RED = Color.fromRGB(0xFF2040), PINK = Color.fromRGB(0xFF80C0);

    private Location chargeTo;

    BossDerek(FriendNPCsPlugin plugin, Bosses bosses, Friend friend, Location center, double radius, UUID starter) {
        super(plugin, bosses, friend, center, radius, starter);
        scale = 1.75;
        contactDamage = 9;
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
        List<Move> m = new ArrayList<>(List.of(
                new Move("cologne", 60, 3), new Move("mustang", 50, 2), new Move("call", 30, 1)));
        if (phase >= 2) {
            m.add(new Move("heartbreak", 90, 2));
            m.add(new Move("mustang3", 130, 2));
        }
        if (phase >= 3) {
            m.add(new Move("breakup", 130, 2));
            m.add(new Move("call", 30, 2));
        }
        return m;
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        switch (move) {
            case "cologne" -> {
                hoverNear(tg, 3.5, 1.2, 0.2);
                if (at == 0) say(pick("*spray spray spray spray*", "smell that? that's confidence", "this one's called Rizz"));
                if (at > 8 && at % 3 == 0) {
                    LivingEntity ct = pickTarget(at / 12);
                    if (ct == null) ct = tg;
                    Location from = chest();
                    Vector dir = aim(from, ct, 0.5, false);
                    for (int i = 0; i < 3; i++) {
                        Vector v = dir.clone().rotateAroundY(Math.toRadians(rng().nextDouble(-28, 28)));
                        v.setY(v.getY() + rng().nextDouble(-0.05, 0.05));
                        Shot s = shoot(from, v, 4, "amethyst_shard", 0.45);
                        s.life = 22;
                    }
                    w.spawnParticle(Particle.DUST, from, 8, 0.4, 0.3, 0.4, 0, new Particle.DustOptions(PURPLE, 1.5f));
                    if (at % 6 == 0) sound(Sound.BLOCK_FIRE_EXTINGUISH, 1f, 2f);
                }
            }
            case "mustang" -> charge(tg, at, true);
            case "mustang3" -> {
                LivingEntity dt = pickTarget(at / 43);
                charge(dt != null ? dt : tg, at % 43, at == 0);
            }
            case "call" -> {
                hoverNear(tg, 7, 3, 0.15);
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

    /** Back off to the edge, warn, then floor it across the whole arena. */
    private void charge(LivingEntity tg, int a, boolean first) {
        if (a == 0) {
            if (first) say(pick("NOBODY touches the Mustang", "0 to 60 in you", "*revs*"));
            Location start = edgeOpposite(tg.getLocation(), pos);
            pos = start.clone();
            w.spawnParticle(Particle.LARGE_SMOKE, pos, 20, 0.5, 0.5, 0.5, 0.02);
            Vector d = tg.getLocation().toVector().subtract(pos.toVector()).setY(0);
            if (d.lengthSquared() < 0.01) d = new Vector(1, 0, 0);
            chargeTo = pos.clone().add(d.normalize().multiply(radius * 2 - 3));
            chargeTo.setY(floorY + 0.2);
            sound(Sound.ENTITY_HORSE_ANGRY, 2f, 0.6f);
        }
        if (chargeTo == null) return;
        if (a < 18) {
            lineWarn(pos.clone().add(0, 0.6, 0), chargeTo.clone().add(0, 0.6, 0), RED);
            w.spawnParticle(Particle.SMOKE, pos, 4, 0.3, 0.1, 0.3, 0.02);
        } else {
            dashing = true;
            if (glide(chargeTo, 1.4)) dashing = false;
            w.spawnParticle(Particle.FLAME, pos.clone().add(0, 0.3, 0), 6, 0.4, 0.1, 0.4, 0.01);
            if (a == 18) sound(Sound.ENTITY_HORSE_GALLOP, 3f, 0.7f);
        }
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
