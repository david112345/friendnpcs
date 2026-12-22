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
 * Cooper, the Farmhand. Big, mostly on the ground. Pitchfork fans, hay bales rolling down lanes,
 * and ground pounds whose shockwave you have to jump over. Phase 2 his dad shows up (Cooper takes
 * half damage while Dad's alive) and he lobs eggs. Phase 3 he spins into a tornado that drags you in.
 */
final class BossCooper extends BossFight {

    private static final Color HAY = Color.fromRGB(0xE0C040), BROWN = Color.fromRGB(0x8B5A2B), RED = Color.fromRGB(0xFF3030);

    private Location poundAt;
    private IronGolem dad;
    private boolean dadDied;

    BossCooper(FriendNPCsPlugin plugin, Bosses bosses, Friend friend, Location center, double radius, UUID starter) {
        super(plugin, bosses, friend, center, radius, starter);
        scale = 1.9;
        contactDamage = 11;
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
    void idle() {
        LivingEntity tg = target();
        if (tg == null) return;
        // Cooper walks. Slowly. Toward you.
        Location dest = floorAt(tg.getLocation());
        Vector d = dest.toVector().subtract(pos.toVector()).setY(0);
        if (d.length() > 3) glide(pos.clone().add(d.normalize().multiply(0.16)).add(0, floorY - pos.getY(), 0), 0.3);
        else glide(floorAt(pos), 0.3);
    }

    @Override
    List<Move> moves() {
        List<Move> m = new ArrayList<>(List.of(
                new Move("pitchfork", 50, 3), new Move("hay", 100, 2), new Move("pound", 70, 3)));
        if (phase >= 2) {
            m.add(new Move("eggs", 70, 2));
            m.add(new Move("pound2", 120, 2));
        }
        if (phase >= 3) {
            m.add(new Move("tornado", 140, 2));
            m.add(new Move("stampede", 110, 2));
        }
        return m;
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        switch (move) {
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
            case "pound" -> pound(tg, at, true);
            case "pound2" -> {
                LivingEntity pt = pickTarget(at / 60);
                pound(pt != null ? pt : tg, at % 60, at == 0);
            }
            case "eggs" -> {
                idle();
                if (at == 0) say(pick("the chickens are ON MY SIDE", "fresh eggs!", "*throws eggs*"));
                if (at % 8 == 0 && at < 64) {
                    LivingEntity et = randomTarget();
                    if (et == null) et = tg;
                    Location from = eye();
                    Location land = floorAt(et.getLocation()).add(rng().nextDouble(-3, 3), 0, rng().nextDouble(-3, 3));
                    // lob: pick a flight time, solve for the velocity
                    int ticks = 22;
                    double g = 0.06;
                    Vector v = land.toVector().subtract(from.toVector()).multiply(1.0 / ticks);
                    v.setY((land.getY() - from.getY() + 0.5 * g * ticks * ticks) / ticks);
                    Shot s = shoot(from, v, 6, "egg", 0.6);
                    s.gravity = g;
                    s.onLand = sh -> {
                        Location l = sh.loc();
                        w.spawnParticle(Particle.ITEM, l, 12, 0.5, 0.2, 0.5, 0.1, new org.bukkit.inventory.ItemStack(org.bukkit.Material.EGG));
                        for (LivingEntity e : targets()) {
                            if (Math.hypot(e.getLocation().getX() - l.getX(), e.getLocation().getZ() - l.getZ()) < 1.8
                                    && e.getLocation().getY() < floorY + 2) hurt(e, 7);
                        }
                        w.playSound(l, Sound.ENTITY_CHICKEN_EGG, 1.5f, 0.7f);
                    };
                    land.getWorld().spawnParticle(Particle.DUST, land.clone().add(0, 0.2, 0), 10, 0.6, 0, 0.6, 0,
                            new Particle.DustOptions(HAY, 1.2f));
                }
            }
            case "tornado" -> {
                if (at == 0) say(pick("I'M A TORNADO", "dad showed me this in the field", "*spins*"));
                Vector d = tg.getLocation().toVector().subtract(pos.toVector()).setY(0);
                if (d.lengthSquared() > 0.01) pos = pos.clone().add(d.normalize().multiply(0.17));
                pos.setY(floorY + Math.abs(Math.sin(at / 6.0)) * 0.6);
                dashing = true;
                for (int i = 0; i < 3; i++) {
                    double a = Math.toRadians(at * 37 + i * 120);
                    double r = 1.2 + i * 0.6;
                    w.spawnParticle(Particle.DUST, pos.getX() + Math.cos(a) * r, pos.getY() + 0.5 + i * 1.1,
                            pos.getZ() + Math.sin(a) * r, 3, 0.1, 0.2, 0.1, 0, new Particle.DustOptions(HAY, 1.6f));
                }
                for (LivingEntity e : targets()) {
                    Vector pull = pos.toVector().subtract(e.getLocation().toVector()).setY(0);
                    double dist = pull.length();
                    if (dist < 10 && dist > 1) e.setVelocity(e.getVelocity().add(pull.normalize().multiply(0.055)));
                }
                if (at % 20 == 10) ring(chest(), 8, 0.35, 6, "wheat", at * 13.0);
                if (at % 10 == 0) sound(Sound.ENTITY_BREEZE_WIND_BURST, 1f, 0.6f);
                if (at == 139) dashing = false;
            }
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

    /** Jump, hang, slam, shockwave. */
    private void pound(LivingEntity tg, int a, boolean talk) {
        if (tg == null) return;
        if (a == 0) {
            if (talk) say(pick("BODY SLAM", "watch this", "dad said don't do this indoors"));
            sound(Sound.ENTITY_RAVAGER_ROAR, 1.5f, 1.2f);
        }
        if (a < 18) {
            glide(floorAt(tg.getLocation()).add(0, 6, 0), 0.6);
            poundAt = floorAt(tg.getLocation());
        } else if (a == 18) {
            circle(poundAt, 3.5, 20, 13, RED, () -> {
                shockwave(poundAt, 0.42, radius, 8, BROWN);
                w.playSound(poundAt, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
            });
        } else if (a < 36) {
            glide(poundAt.clone().add(0, 6, 0), 0.4);
        } else if (a <= 40) {
            dashing = true;
            glide(poundAt, 1.6);
        } else {
            dashing = false;
        }
    }

    @Override
    void always() {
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
