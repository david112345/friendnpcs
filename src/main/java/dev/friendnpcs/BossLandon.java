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
 * Landon, the Algorithm. Doomscroll walls of bullets with one gap, smoke rings, homing hearts.
 * Phase 2 ??? shows up (shared health, hit either) and dashes at you while Landon shoots. Phase 3
 * is a hotbox: the whole arena hurts except one patch of clean air that wanders around.
 */
final class BossLandon extends BossFight {

    private static final Color PINK = Color.fromRGB(0xFF7AD9), SMOKE = Color.fromRGB(0x7FBF7F), CLEAN = Color.fromRGB(0xB0F0FF),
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

    @Override
    List<Move> moves() {
        List<Move> m = new ArrayList<>(List.of(
                new Move("scroll", 110, 3), new Move("smoke", 70, 2), new Move("ratio", 60, 2)));
        if (phase >= 2) m.add(new Move("feed", 90, 2));
        return m;
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        switch (move) {
            case "scroll" -> {
                glide(center.clone().add(0, 7, 0), 0.3);
                if (at == 0) {
                    say(pick("*doomscrolls*", "the algorithm knows you", "keep scrolling"));
                }
                int every = phase == 3 ? 22 : 30;
                if (at % every == 0 && at < 90) wall();
            }
            case "smoke" -> {
                hoverNear(tg, 6, 2, 0.15);
                if (at == 0) say(pick("*blows smoke rings*", "hit this", "relax. RELAX."));
                if (at % 20 == 5) {
                    Location c = pos.clone();
                    shockwave(c, 0.32, radius + 1, 7, SMOKE);
                    w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, chest(), 20, 0.5, 0.5, 0.5, 0.02);
                    sound(Sound.BLOCK_FIRE_EXTINGUISH, 1.5f, 0.6f);
                }
            }
            case "ratio" -> {
                hoverNear(tg, 7, 3, 0.15);
                if (at == 0) say(pick("ratio.", "you just got ratioed", "L + ratio + no rizz"));
                if (at % 8 == 0 && at < 48) {
                    LivingEntity rt = pickTarget(at / 8);
                    if (rt == null) rt = tg;
                    Location from = chest();
                    Vector v = aim(from, rt, 0.45, false).rotateAroundY(Math.toRadians(rng().nextDouble(-60, 60)));
                    v.setY(0.2);
                    Shot s = shoot(from, v, 5, "pink_dye", 0.7);
                    s.homing = 0.06;
                    s.homingTarget = rt.getUniqueId();
                    s.life = 110;
                    sound(Sound.ENTITY_ALLAY_ITEM_THROWN, 1.5f, 1.2f);
                }
            }
            case "feed" -> {
                glide(center.clone().add(0, 3, 0), 0.4);
                if (at == 0) say(pick("for you page", "the feed never ends", "*refreshes*"));
                if (at > 10 && at % 4 == 0) {
                    for (int i = 0; i < 3; i++) {
                        double a = Math.toRadians(-at * 9 + i * 120);
                        shoot(chest(), new Vector(Math.cos(a), 0, Math.sin(a)).multiply(0.36), 5, "pink_dye", 0.55);
                    }
                }
            }
            default -> {
            }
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
        if (phase == 3) hotbox();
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
                    hurt(e, 12);
                    e.setVelocity(e.getLocation().toVector().subtract(bfPos.toVector()).setY(0).normalize().multiply(1.1).setY(0.4));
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
        if (t % 3 == 0) ringParticles(clean, 4.5, CLEAN, 1.4f);
        if (t % 4 == 0) {
            for (int i = 0; i < 6; i++) {
                Location l = randomSpot(0.5).add(0, rng().nextDouble(0.2, 3), 0);
                if (l.distanceSquared(clean) > 25) w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, l, 1, 0.2, 0.2, 0.2, 0.005);
            }
        }
        if (t % 20 == 0) {
            for (LivingEntity e : targets()) {
                Location l = e.getLocation();
                if (Math.hypot(l.getX() - clean.getX(), l.getZ() - clean.getZ()) > 4.5) {
                    hurt(e, 3);
                    if (e instanceof Player p) p.sendActionBar(Component.text("Get to the clean air!", NamedTextColor.GREEN));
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
