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
import org.bukkit.entity.Skeleton;
import org.bukkit.inventory.ItemStack;
import org.bukkit.Material;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Luke, the Tryhard, and his alt account: two of him from the first second, sharing one health bar. One hangs
 * back on your flank and shoots while the other throws himself at you, then they swap. Phase 2 the alt gets a
 * flamethrower and the shooter goes full auto. Phase 3 they dive at you from both sides at once.
 */
final class BossLuke extends BossFight {

    private static final Color GREEN = Color.fromRGB(0x40FF60);
    private static final TextColor RED_TEXT = TextColor.color(0xFF5555);

    private Part alt;
    private final Dive dive = new Dive();
    private final List<Location> safe = new ArrayList<>();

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
        if (phase == 2) return List.of(new Move("fullauto", 110, 1), new Move("altdives", 100, 1),
                new Move("controller", 60, 1), new Move("dives", 100, 1), new Move("orbit", 90, 1));
        return List.of(new Move("cross", 132, 1), new Move("fullauto", 90, 1), new Move("cross", 132, 1),
                new Move("orbit", 90, 1), new Move("nuke", 110, 1));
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
            case "cross" -> { // one from each side, half a beat apart
                int len = 33, a = at % len, b = (at + len - 9) % len;
                if (at == 0) say(pick("1v2. good luck", "we're BOTH me", "watch your six"));
                if (a == 0) { // blinks to a fresh angle
                    w.spawnParticle(Particle.REVERSE_PORTAL, chest(), 30, 0.4, 0.8, 0.4, 0.1);
                    pos = tg.getLocation().add(unit(alt.p.toVector().subtract(tg.getLocation().toVector()).setY(0)).rotateAroundY(Math.PI / 2).multiply(-8)).add(0, 2, 0);
                    sound(Sound.ENTITY_ENDERMAN_TELEPORT, 1.2f, 0.8f);
                }
                dashing = a >= 20;
                pos = dive.step(pos, tg, a, 20, 9, 1.45);
                if (at >= 9) {
                    altFast = b >= 20;
                    alt.dive(tg, b, 20, 9, 1.45);
                }
                if (dashing) trail(chest());
                if (altFast) trail(alt.chest());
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
            case "nuke" -> {
                glide(center.clone().add(0, 7, 0), 0.5);
                alt.drift(center.clone().add(0, 4, 0), 0.5);
                if (at == 0) {
                    say("TACTICAL NUKE INCOMING");
                    for (var p : players()) p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 110, 0, false, false));
                    sound(Sound.BLOCK_BEACON_ACTIVATE, 3f, 0.5f);
                    safe.clear();
                    for (int i = 0; i < 3; i++) safe.add(randomSpot(3));
                }
                if (at % 3 == 0) for (Location s : safe) ringParticles(s, 2.5, GREEN, 1.4f);
                if (at % 20 == 0 && at < 90) sound(Sound.BLOCK_NOTE_BLOCK_PLING, 2f, 0.5f + at / 100f);
                if (at == 95) {
                    w.spawnParticle(Particle.EXPLOSION_EMITTER, center.clone().add(0, 1, 0), 8, radius / 2, 1, radius / 2);
                    sound(Sound.ENTITY_GENERIC_EXPLODE, 4f, 0.5f);
                    for (LivingEntity e : targets()) {
                        boolean ok = false;
                        for (Location s : safe) {
                            if (Math.hypot(e.getLocation().getX() - s.getX(), e.getLocation().getZ() - s.getZ()) <= 2.6) ok = true;
                        }
                        if (!ok) hurt(e, 22);
                    }
                    safe.clear();
                }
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
    void lastStand(int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        circleUp(tg, at, 0.12);
        altFast = false;
        if (at % 5 == 0) bullet(eye(), tg, 3);
        if (at % 5 == 2) bullet(alt.chest(), tg, 3);
        if (at % 35 == 0) ring(chest(), 14, 0.45, 5, "arrow", at);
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
        if (exhausted) alt.p = toward(alt.p, floorAt(pos).add(2.5, 0, 0), 0.3);
        alt.sync(exhausted ? null : target(), exhausted ? 0 : contactDamage, altFast);
    }

    @Override
    void hitBody(org.bukkit.entity.Player by, Entity what, double amount) {
        super.hitBody(by, what, amount); // one health bar between them
        if (alt != null && what.equals(alt.e)) alt.e.playHurtAnimation(0);
    }

    @Override
    String phaseLine(int ph) {
        return ph == 2 ? "okay. ranked mode. alt, get the flamethrower" : "I'm not even trying. ...I'm trying now.";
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
