package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import org.bukkit.entity.Mannequin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Skeleton;
import org.bukkit.inventory.ItemStack;
import org.bukkit.Material;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.UUID;

/**
 * Luke, the Tryhard, and his alt account: two of him from the first second, sharing one health bar. One hangs
 * back on your flank and shoots while the other throws himself at you, then they swap. Phase 2 the alt gets a
 * flamethrower and the shooter goes full auto. For the last third he kicks the alt and your connection dies: {@link LastLuke}.
 */
final class BossLuke extends BossFight {

    private static final TextColor RED_TEXT = TextColor.color(0xFF5555);

    private Part alt;
    private final Dive dive = new Dive();

    BossLuke(FriendNPCsPlugin plugin, Bosses bosses, Friend friend, Location center, double radius, UUID starter) {
        super(plugin, bosses, friend, center, radius, starter);
        contactDamage = 8;
    }

    @Override
    String epithet() {
        return "the Tryhard";
    }

    @Override
    TextColor color() {
        return NamedTextColor.AQUA;
    }

    @Override
    BossBar.Color barColor() {
        return BossBar.Color.BLUE;
    }

    @Override
    String[] openLines() {
        return new String[]{"1v1 me. no items. ...okay fine, items.", "I've been practising for this. for years."};
    }

    @Override
    protected void onBodySpawned() {
        alt = new Part(spawnLook(pos.clone().add(3, 0, 0), Component.text("xX_" + friend.name() + "_Xx", RED_TEXT), friend.look(), scale));
    }

    @Override
    List<Move> moves() {
        if (phase == 1) return List.of(new Move("snipe", 100, 1), new Move("altdives", 90, 1),
                new Move("controller", 60, 1), new Move("dives", 90, 1));
        return List.of(new Move("fullauto", 110, 1), new Move("altdives", 100, 1),
                new Move("controller", 60, 1), new Move("dives", 100, 1), new Move("orbit", 90, 1));
    }

    @Override
    LastPhase lastPhase() {
        Part kicked = alt;
        alt = null;
        return new LastLuke(this, kicked);
    }

    /** Hangs level with you, off to one side, matching you step for step. */
    private Location flank(LivingEntity tg, double side, double dist, double up) {
        double a = Math.toRadians(t * 0.35);
        Location l = tg.getLocation().add(Math.cos(a) * dist * side, 0, Math.sin(a) * dist * side);
        l.setY(Math.max(floorY + 1.5, l.getY() + up + Math.sin(t / 9.0 + side) * 0.8));
        return l;
    }

    @Override
    void hoverNear(LivingEntity tg, double dist, double height, double speed) {
        drift(flank(tg, 1, 9, height), 0.75);
    }

    @Override
    void idle() {
        LivingEntity tg = target();
        if (tg == null) return;
        hoverNear(tg, 9, 2.5, 0);
        alt.drift(flank(tg, -1, 8, 1.5), 0.7);
    }

    private void bullet(Location from, LivingEntity tg, double spread) {
        Vector v = aim(from, tg, 1.0, true).rotateAroundY(Math.toRadians(rng().nextDouble(-spread, spread + 0.01)));
        shoot(from, v, 5, "arrow", 0.7);
        w.playSound(from, Sound.ENTITY_ARROW_SHOOT, 1.1f, 1.7f);
    }

    /** The alt's breath: short, wide, and it lingers. */
    private void breathe(LivingEntity tg) {
        Location from = alt.chest();
        Vector v = aim(from, tg, 0.62, false).rotateAroundY(Math.toRadians(rng().nextDouble(-10, 10)));
        Shot s = shoot(from, v, 4, "blaze_powder", 0.6);
        s.life = 15;
        s.pierce = true;
        s.each = sh -> w.spawnParticle(Particle.FLAME, sh.loc(), 3, 0.2, 0.2, 0.2, 0.02);
        if (t % 6 == 0) w.playSound(from, Sound.ENTITY_BLAZE_SHOOT, 0.8f, 0.8f);
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        altFast = false;
        switch (move) {
            case "snipe" -> { // he shoots, the alt spits
                idle();
                if (at == 0) say(pick("aimbot on.", "headshot.", "don't move. it's easier"));
                if (at % 14 == 6) bullet(eye(), pickTarget(at / 14), 0);
                if (at % 40 >= 20 && at % 3 == 0) breathe(tg);
            }
            case "fullauto" -> { // he sprays, the alt runs you down breathing fire
                hoverNear(tg, 9, 3, 0);
                alt.drift(tg.getLocation().add(0, 0.5, 0).add(unit(alt.p.toVector().subtract(tg.getLocation().toVector())).multiply(4)), 0.42);
                if (at == 0) say(pick("okay full auto", "clip it. CLIP IT.", "I'm cracked"));
                if (at % 30 < 18 && at % 3 == 0) bullet(eye(), pickTarget(at / 30), 5);
                if (at > 15 && at % 2 == 0) breathe(tg);
            }
            case "altdives" -> {
                int len = phase == 1 ? 30 : 25, a = at % len;
                hoverNear(tg, 10, 4.5, 0);
                altFast = a >= len - 13;
                alt.dive(pickTarget(at / len), a, len - 13, 8, 1.3);
                if (altFast) trail(alt.chest());
                if (a == 4) bullet(eye(), tg, 0);
            }
            case "dives" -> {
                int len = phase == 1 ? 30 : 25, a = at % len;
                if (at == 0) say(pick("killstreak.", "triple kill incoming"));
                alt.drift(flank(tg, -1, 9, 3), 0.75);
                dashing = a >= len - 13;
                pos = dive.step(pos, pickTarget(at / len), a, len - 13, 8, 1.35);
                if (dashing) trail(chest());
                if (at % 12 == 3) breathe(tg);
            }
            case "orbit" -> { // both of them circling, everything pointed at you
                if (at == 0) say(pick("strafe. strafe. strafe.", "you can't track this"));
                circleUp(tg, at, 0.08);
                if (at > 12 && at % 7 == 0) {
                    bullet(eye(), tg, 0);
                    bullet(alt.chest(), tg, 0);
                }
            }
            case "controller" -> {
                if (at == 0) say(pick("RAGE QUIT", "catch.", "*throws the controller*"));
                if (at == 10) {
                    int n = phase == 1 ? 1 : 3;
                    for (int i = 0; i < n; i++) boomerang(tg, (i - (n - 1) / 2.0) * 25);
                }
                idle();
            }
            default -> {
            }
        }
    }

    /** The controller flies out, slows, and comes back to Luke. */
    private void boomerang(LivingEntity tg, double offsetDeg) {
        Location from = chest();
        Vector v = aim(from, tg, 0.9, false).rotateAroundY(Math.toRadians(offsetDeg));
        Shot s = shoot(from, v, 9, "comparator", 1.1);
        s.pierce = true;
        s.life = 120;
        s.each = sh -> {
            if (sh.age < 22) {
                sh.v.multiply(0.95);
            } else {
                Vector back = chest().toVector().subtract(sh.p);
                if (back.length() < 1.2) sh.life = 1;
                sh.v = back.normalize().multiply(Math.min(1.1, 0.3 + (sh.age - 22) * 0.04));
            }
            if (sh.age % 4 == 0) w.spawnParticle(Particle.ELECTRIC_SPARK, sh.loc(), 2, 0.1, 0.1, 0.1, 0);
        };
        sound(Sound.ENTITY_WITCH_THROW, 1.5f, 0.6f);
    }

    private boolean altFast;

    private void circleUp(LivingEntity tg, int at, double turn) {
        double a = at * turn;
        for (int i = 0; i < 2; i++) {
            Location l = tg.getLocation().add(Math.cos(a + i * Math.PI) * 8, 0, Math.sin(a + i * Math.PI) * 8);
            l.setY(Math.max(floorY + 1, l.getY() + 1.5));
            if (i == 0) glide(l, 0.95);
            else alt.p = toward(alt.p, l, 0.95);
        }
    }

    @Override
    void always() {
        if (alt == null || !alt.e.isValid()) return;
        if (invuln > 0) { // they spin up into the next phase
            overrideYaw = (float) (t * 40 % 360);
            alt.p = toward(alt.p, pos.clone().add(3, 0, 0), 0.5);
            w.spawnParticle(Particle.ELECTRIC_SPARK, alt.chest(), 4, 0.5, 1, 0.5, 0.1);
            if (invuln == 1) overrideYaw = null;
            altFast = false;
        }
        alt.sync(target(), contactDamage, altFast);
    }

    @Override
    void hitBody(org.bukkit.entity.Player by, Entity what, double amount) {
        super.hitBody(by, what, amount); // one health bar between them
        if (alt != null && what.equals(alt.e)) alt.e.playHurtAnimation(0);
    }

    @Override
    String phaseLine(int ph) {
        return "okay. ranked mode. alt, get the flamethrower";
    }

    @Override
    String winLine() {
        return pick("gg ez", "get good", "that's going in the montage");
    }

    @Override
    String loseLine() {
        return "...lag. that was lag. ...fine. gg. good game.";
    }
}
