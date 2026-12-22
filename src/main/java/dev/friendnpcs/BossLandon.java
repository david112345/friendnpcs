package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import org.bukkit.entity.Mannequin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Landon, the Algorithm. Floats over your head and makes patterns: hearts that drift out and then remember
 * where you are, glowing lines that turn into lances, petals that open and close, rays that sweep the room, and
 * a long dash from one side with your feed trailing behind. Phase 2 ??? joins in (shared health, hit either).
 * Phase 3 is a hotbox: stay in the patch of clean air while all of that goes on.
 */
final class BossLandon extends BossFight {

    private static final Color PINK = Color.fromRGB(0xFF7AD9), CLEAN = Color.fromRGB(0xB0F0FF),
            RED = Color.fromRGB(0xFF3030);

    private Mannequin bf;
    private Location bfPos, bfDash;
    private int bfAt;
    private Location clean;
    private Vector cleanDrift;

    BossLandon(FriendNPCsPlugin plugin, Bosses bosses, Friend friend, Location center, double radius, UUID starter) {
        super(plugin, bosses, friend, center, radius, starter);
        contactDamage = 8;
    }

    @Override
    String epithet() {
        return "the Algorithm";
    }

    @Override
    TextColor color() {
        return NamedTextColor.LIGHT_PURPLE;
    }

    @Override
    BossBar.Color barColor() {
        return BossBar.Color.PURPLE;
    }

    @Override
    String[] openLines() {
        return new String[]{"okay this is going on my story", "you're so toxic. it's fine. I'll fix you."};
    }

    private final Dive dive = new Dive();

    @Override
    List<Move> moves() {
        if (phase == 1) return List.of(new Move("ratio", 60, 1), new Move("glideby", 40, 1), new Move("petals", 85, 1),
                new Move("lances", 90, 1), new Move("glideby", 40, 1), new Move("rays", 105, 1));
        if (phase == 2) return List.of(new Move("scroll", 100, 1), new Move("glideby", 80, 1), new Move("lances", 90, 1),
                new Move("petals", 85, 1), new Move("ratio", 55, 1), new Move("rays", 105, 1));
        return List.of(new Move("glideby", 80, 1), new Move("lances", 100, 1), new Move("rays", 105, 1),
                new Move("ratio", 55, 1), new Move("petals", 85, 1));
    }

    /** Always above you, always swaying. */
    @Override
    void hoverNear(LivingEntity tg, double dist, double height, double speed) {
        Location l = tg.getLocation().add(Math.sin(t / 14.0) * 5, 0, Math.cos(t / 23.0) * 4);
        l.setY(Math.max(floorY, l.getY()) + 5.5 + Math.sin(t / 9.0) * 0.6);
        drift(l, 0.7);
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        switch (move) {
            case "glideby" -> { // appears beside you, crosses the room, leaves everything it passed glowing
                int a = at % 40;
                if (a == 0) {
                    w.spawnParticle(Particle.CHERRY_LEAVES, chest(), 40, 0.6, 1, 0.6, 0.1);
                    double side = rng().nextBoolean() ? 1 : -1, ang = rng().nextDouble(Math.PI);
                    pos = tg.getLocation().add(Math.cos(ang) * 11 * side, 0.3, Math.sin(ang) * 11 * side);
                    inside(pos);
                    w.spawnParticle(Particle.CHERRY_LEAVES, chest(), 40, 0.6, 1, 0.6, 0.1);
                    sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 2f, 1.4f);
                }
                dashing = a >= 20 && a < 36;
                if (a < 36) pos = dive.step(pos, tg, a, 20, 0, 1.5);
                if (dashing && a % 2 == 0) { // the trail breaks into petals a moment later
                    Vector out = new Vector(rng().nextDouble(-1, 1), rng().nextDouble(-0.1, 0.4), rng().nextDouble(-1, 1)).normalize().multiply(0.35);
                    Shot s = shoot(chest(), new Vector(), 5, "pink_petals", 0.8);
                    s.life = 70;
                    s.each = sh -> {
                        if (sh.age == 18) sh.v = out;
                    };
                }
                if (dashing) trail(chest());
            }
            case "lances" -> {
                hoverNear(tg, 0, 0, 0);
                if (at == 0) say(pick("targeted ads", "I know exactly where you are", "location: on"));
                int every = phase == 1 ? 8 : phase == 2 ? 6 : 5;
                if (at % every == 0 && at < 80) {
                    double a = at * 0.22 + (at / every % 2) * Math.PI;
                    Location c = bodyCenter(tg);
                    Location from = c.clone().add(Math.cos(a) * 10, 0.4, Math.sin(a) * 10);
                    Vector d = c.clone().add(kit.motion(tg).setY(0).multiply(phase >= 2 ? 10 : 5)).toVector().subtract(from.toVector());
                    lance(from, d, 18, 7, "end_rod");
                    sound(Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1f, 0.8f + at / 100f);
                }
            }
            case "petals" -> { // a flower that opens past you and then closes again
                glide(center.clone().add(0, 1.2, 0), 0.6);
                if (at == 0) say(pick("*refreshes*", "for you page", "it's so aesthetic though"));
                if (at == 18 || at == 34 || (phase == 3 && at == 50)) {
                    Vector c = center.toVector().add(new Vector(0, 1.3, 0));
                    int n = phase == 1 ? 12 : 16;
                    double dir = at == 34 ? -1 : 1;
                    for (int i = 0; i < n; i++) {
                        double a0 = Math.PI * 2 * i / n;
                        Shot s = shoot(c.toLocation(w), new Vector(), 6, i % 2 == 0 ? "pink_dye" : "magenta_dye", 0.8);
                        s.pierce = true;
                        s.life = 84;
                        s.each = sh -> {
                            double k = sh.age / 80.0, r = Math.sin(Math.min(1, k) * Math.PI) * (radius - 1), a = a0 + dir * k * 2.6;
                            sh.v = c.clone().add(new Vector(Math.cos(a) * r, 0, Math.sin(a) * r)).subtract(sh.p);
                            if (sh.age % 2 == 0) w.spawnParticle(Particle.DUST, sh.loc(), 1, 0, 0, 0, 0, new Particle.DustOptions(PINK, 1.3f));
                        };
                    }
                    sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 2f, dir > 0 ? 0.8f : 1.2f);
                }
            }
            case "rays" -> {
                glide(center.clone().add(0, 4, 0), 0.5);
                if (at == 0) {
                    say(pick("golden hour", "ring light: on", "find your light"));
                    rays(phase == 1 ? 5 : 6, 28, 65, 1.15);
                }
                if (phase >= 2 && at > 40 && at % 16 == 0) heart(tg);
            }
            case "scroll" -> {
                glide(center.clone().add(0, 7, 0), 0.3);
                if (at == 0) {
                    say(pick("*doomscrolls*", "the algorithm knows you", "keep scrolling"));
                }
                int every = phase == 3 ? 22 : 30;
                if (at % every == 0 && at < 90) wall();
            }
            case "ratio" -> {
                hoverNear(tg, 0, 0, 0);
                if (at == 0) say(pick("ratio.", "you just got ratioed", "L + ratio + no rizz"));
                if (at % 4 == 0 && at < 44) heart(pickTarget(at / 4));
            }
            default -> {
            }
        }
    }

    /** Floats off somewhere, thinks about it, then comes for you. */
    private void heart(LivingEntity tg) {
        if (tg == null) return;
        double a = rng().nextDouble(Math.PI * 2);
        Shot s = shoot(chest(), new Vector(Math.cos(a) * 0.4, 0.15, Math.sin(a) * 0.4), 5, "pink_dye", 0.7);
        s.homingTarget = tg.getUniqueId();
        s.life = 115;
        s.each = sh -> {
            if (sh.age < 16) sh.v.multiply(0.92);
            if (sh.age == 16) {
                sh.v = aim(sh.loc(), tg, 0.5, false);
                sh.homing = 0.08;
            }
            if (sh.age > 75) sh.homing = 0;
            if (sh.age % 2 == 0) w.spawnParticle(Particle.DUST, sh.loc(), 1, 0, 0, 0, 0, new Particle.DustOptions(PINK, 1.2f));
        };
        sound(Sound.ENTITY_ALLAY_ITEM_THROWN, 1.2f, 1.2f);
    }

    private void rays(int n, int warn, int fire, double turn) {
        double start = rng().nextDouble(360), dir = rng().nextBoolean() ? turn : -turn;
        long t0 = t;
        for (int i = 0; i < n; i++) {
            double base = start + i * 360.0 / n;
            beam(center.clone().add(0, 1.2, 0), () -> base + dir * (t - t0), radius + 1, warn, fire, 7, PINK);
        }
    }

    @Override
    void lastStand(int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        glide(center.clone().add(0, 4, 0), 0.5);
        if (at == 26) rays(4, 24, 78, 1.4);
        if (at % 9 == 0) heart(randomTarget());
        if (at % 14 == 0) {
            double a = at;
            Location c = bodyCenter(tg);
            lance(c.clone().add(Math.cos(a) * 10, 0.4, Math.sin(a) * 10), new Vector(-Math.cos(a), -0.04, -Math.sin(a)), 20, 7, "end_rod");
        }
    }

    /** A wall of bullets sweeping across the arena, two rows high, with one gap. */
    private void wall() {
        double dirA = Math.toRadians(rng().nextInt(4) * 90 + rng().nextDouble(-20, 20));
        Vector dir = new Vector(Math.cos(dirA), 0, Math.sin(dirA));
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());
        double gapAt = rng().nextDouble(-radius + 3, radius - 3);
        double speed = phase == 3 ? 0.4 : 0.32;
        for (double s = -radius; s <= radius; s += 1.4) {
            if (Math.abs(s - gapAt) < 1.8) continue;
            for (double h : new double[]{0.9, 2.3}) {
                Location start = center.clone().add(side.clone().multiply(s)).subtract(dir.clone().multiply(radius + 1)).add(0, h, 0);
                Shot sh = shoot(start, dir.clone().multiply(speed), 6, "pink_stained_glass_pane", 0.7);
                sh.life = (int) ((radius * 2 + 2) / speed);
            }
        }
        // mark the gap so it can be found
        Location g = center.clone().add(side.clone().multiply(gapAt)).subtract(dir.clone().multiply(radius - 1));
        w.spawnParticle(Particle.END_ROD, g.add(0, 1.5, 0), 15, 0.3, 0.8, 0.3, 0.01);
        sound(Sound.ITEM_BOOK_PAGE_TURN, 2f, 0.6f);
    }

    @Override
    void always() {
        if (bf != null) tickBf();
        if (phase == 3 && !exhausted) hotbox();
    }

    /** ??? hovers on the far side of you, then dashes straight through. */
    private void tickBf() {
        if (!bf.isValid()) {
            bf = null;
            return;
        }
        LivingEntity tg = secondaryTarget();
        if (tg == null) return;
        bfAt++;
        int cycle = phase == 3 ? 55 : 75;
        int a = bfAt % cycle;
        Location tl = tg.getLocation();
        if (a < cycle - 30) {
            Vector off = pos.toVector().subtract(tl.toVector()).setY(0);
            if (off.lengthSquared() < 0.01) off = new Vector(1, 0, 0);
            Location want = tl.clone().subtract(off.normalize().multiply(6));
            want.setY(floorY + 2);
            bfPos = moveTowards(bfPos, want, 0.25);
        } else if (a == cycle - 30) {
            Vector d = tl.toVector().subtract(bfPos.toVector()).setY(0);
            if (d.lengthSquared() < 0.01) d = new Vector(1, 0, 0);
            bfDash = tl.clone().add(d.normalize().multiply(5));
            bfDash.setY(floorY + 0.4);
        } else if (a < cycle - 14) {
            lineWarn(bfPos.clone().add(0, 1, 0), bfDash.clone().add(0, 1, 0), RED);
        } else if (bfDash != null) {
            bfPos = moveTowards(bfPos, bfDash, 1.2);
            for (LivingEntity e : targets()) {
                if (e.getLocation().distanceSquared(bfPos) < 2.2 && a % 4 == 0) {
                    if (hurt(e, 12)) e.setVelocity(e.getLocation().toVector().subtract(bfPos.toVector()).setY(0).normalize().multiply(1.1).setY(0.4));
                }
            }
        }
        clamp(bfPos);
        Location to = bfPos.clone();
        to.setYaw(yawTo(bfPos, tl));
        bf.teleport(to);
    }

    private Location moveTowards(Location from, Location to, double speed) {
        Vector v = to.toVector().subtract(from.toVector());
        double d = v.length();
        if (d <= speed) return to.clone();
        return from.clone().add(v.multiply(speed / d));
    }

    private void clamp(Location l) {
        double dx = l.getX() - center.getX(), dz = l.getZ() - center.getZ();
        double d = Math.sqrt(dx * dx + dz * dz), max = radius - 1;
        if (d > max) {
            l.setX(center.getX() + dx / d * max);
            l.setZ(center.getZ() + dz / d * max);
        }
        if (l.getY() < floorY) l.setY(floorY);
    }

    /** Smoke everywhere except one drifting patch of clean air. */
    private void hotbox() {
        if (clean == null) {
            clean = center.clone();
            cleanDrift = new Vector(0.07, 0, 0.05);
        }
        clean.add(cleanDrift);
        double dx = clean.getX() - center.getX(), dz = clean.getZ() - center.getZ();
        if (Math.hypot(dx, dz) > radius - 5) {
            cleanDrift = new Vector(-dx, 0, -dz).normalize().multiply(0.08).rotateAroundY(Math.toRadians(rng().nextDouble(-50, 50)));
        }
        if (t % 3 == 0) ringParticles(clean, 5.5, CLEAN, 1.4f);
        if (t % 4 == 0) {
            for (int i = 0; i < 6; i++) {
                Location l = randomSpot(0.5).add(0, rng().nextDouble(0.2, 3), 0);
                if (l.distanceSquared(clean) > 36) w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, l, 1, 0.2, 0.2, 0.2, 0.005);
            }
        }
        if (t % 20 == 0) {
            for (LivingEntity e : targets()) {
                Location l = e.getLocation();
                if (Math.hypot(l.getX() - clean.getX(), l.getZ() - clean.getZ()) > 5.5) {
                    hurt(e, 3);
                    if (e instanceof Player p) kit.note(p, Component.text("Get to the clean air!", NamedTextColor.GREEN));
                }
            }
        }
    }

    @Override
    void onPhase(int ph) {
        if (ph == 2 && bf == null) {
            bfPos = pos.clone().add(3, 0, 0);
            bf = spawnLook(bfPos, Component.text("???", NamedTextColor.DARK_PURPLE), bfLook(), 1.5);
            extraBodies.add(bf);
            say("babe. handle this.");
        }
        if (ph == 3) {
            say("*lights up*");
            clean = null;
        }
    }

    private NpcBody.Skin bfLook() {
        var sec = plugin.getConfig().getConfigurationSection("friends.landon");
        String user = sec == null ? null : sec.getString("boyfriend-skin", null);
        return NpcBody.Skin.of(user == null ? "" : user, "landon_bf");
    }

    @Override
    void hitBody(Player by, Entity what, double amount) {
        super.hitBody(by, what, amount); // shared health: hitting ??? counts
        if (bf != null && what.equals(bf)) bf.playHurtAnimation(0);
    }

    @Override
    String phaseLine(int ph) {
        return ph == 2 ? "he doesn't talk. but he WILL fight you." : "hotbox. nobody leaves.";
    }

    @Override
    String winLine() {
        return pick("you just got ratioed. permanently.", "posting this.");
    }

    @Override
    String loseLine() {
        return "okay. okay. you win. he says gg. (he didn't say anything)";
    }
}
