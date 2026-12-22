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
 * Luke, the Tryhard. Ranged and twitchy: aimbot bursts, a controller that comes back, lag-spike
 * teleports. Phase 2 brings his duo, bullet spirals and a dash chain. Phase 3 he goes tryhard:
 * decoy clones (hit the wrong one and it bursts) and a tactical nuke you survive by finding a
 * safe circle.
 */
final class BossLuke extends BossFight {

    private static final Color AQUA = Color.fromRGB(0x55FFFF), RED = Color.fromRGB(0xFF3030), GREEN = Color.fromRGB(0x40FF60);

    private Location dashFrom, dashTo, blink;
    private final List<Location> safe = new ArrayList<>();
    private final List<Mannequin> clones = new ArrayList<>();
    private long clonesUntil;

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
    List<Move> moves() {
        List<Move> m = new ArrayList<>(List.of(
                new Move("burst", 60, 3), new Move("controller", 70, 2), new Move("lag", 50, 2)));
        if (phase >= 2) {
            m.add(new Move("spray", 80, 2));
            m.add(new Move("killstreak", 80, 2));
        }
        if (phase >= 3) {
            m.add(new Move("clones", 30, clones.isEmpty() ? 2 : 0));
            m.add(new Move("nuke", 110, 1));
        }
        return m;
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        switch (move) {
            case "burst" -> {
                hoverNear(tg, 7, 2.5, 0.2);
                if (at == 0) say(pick("aimbot on.", "headshot.", "don't move. it's easier"));
                int every = phase == 3 ? 10 : 15;
                if (at % every == 5) {
                    LivingEntity bt = pickTarget(at / 4);
                    if (bt == null) bt = tg;
                    LivingEntity aimTg = bt;
                    for (int i = 0; i < 3; i++) {
                        int d = i;
                        bosses.later(d * 2L, () -> {
                            if (ended) return;
                            Location from = eye();
                            shoot(from, aim(from, aimTg, 1.0, true), 6, "arrow", 0.6);
                            sound(Sound.ENTITY_ARROW_SHOOT, 1.2f, 1.6f);
                        });
                    }
                }
            }
            case "controller" -> {
                if (at == 0) say(pick("RAGE QUIT", "catch.", "*throws the controller*"));
                if (at == 10) {
                    int n = phase == 1 ? 1 : 3;
                    for (int i = 0; i < n; i++) boomerang(tg, (i - (n - 1) / 2.0) * 25);
                }
                if (at > 10) hoverNear(tg, 8, 3, 0.12);
            }
            case "lag" -> {
                int hops = phase == 3 ? 2 : 1;
                int len = 50 / hops, a = at % len;
                if (a == 0) {
                    LivingEntity bt = pickTarget(at / Math.max(1, len));
                    if (bt == null) bt = tg;
                    Vector back = bt.getLocation().getDirection().setY(0);
                    if (back.lengthSquared() < 0.01) back = new Vector(0, 0, 1);
                    blink = bt.getLocation().clone().subtract(back.normalize().multiply(3));
                    blink.setY(floorY);
                    say(pick("*lag spike*", "*teleports*", "packet loss lol"));
                }
                if (blink != null && a < len / 2) {
                    w.spawnParticle(Particle.PORTAL, blink.clone().add(0, 1, 0), 15, 0.4, 0.8, 0.4, 0.4);
                }
                if (blink != null && a == len / 2) {
                    w.spawnParticle(Particle.REVERSE_PORTAL, pos, 40, 0.5, 1, 0.5, 0.1);
                    pos = blink.clone();
                    sound(Sound.ENTITY_ENDERMAN_TELEPORT, 1.5f, 0.7f);
                    circle(pos, 3.2, 12, 11, AQUA, null);
                }
            }
            case "spray" -> {
                glide(center.clone().add(0, 3, 0), 0.4);
                if (at > 15 && at % 3 == 0) {
                    int arms = phase == 3 ? 4 : 2;
                    for (int i = 0; i < arms; i++) {
                        double a = Math.toRadians(at * 11 + 360.0 * i / arms);
                        shoot(chest(), new Vector(Math.cos(a), 0, Math.sin(a)).multiply(0.42), 5, "comparator", 0.5);
                    }
                    if (at % 6 == 0) sound(Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.8f);
                }
            }
            case "killstreak" -> {
                int a = at % 27;
                if (a == 0) {
                    LivingEntity dt = pickTarget(at / 27);
                    if (dt == null) dt = tg;
                    dashFrom = pos.clone();
                    Vector d = dt.getLocation().toVector().subtract(pos.toVector()).setY(0);
                    if (d.lengthSquared() < 0.01) d = new Vector(1, 0, 0);
                    dashTo = dt.getLocation().clone().add(d.normalize().multiply(4));
                    dashTo.setY(floorY + 0.5);
                    if (at == 0) say(pick("killstreak.", "triple kill incoming", "I'm cracked"));
                }
                if (a < 14 && dashTo != null) {
                    lineWarn(pos.clone().add(0, 1, 0), dashTo.clone().add(0, 1, 0), RED);
                } else if (dashTo != null) {
                    dashing = true;
                    if (glide(dashTo, 1.3)) dashing = false;
                    w.spawnParticle(Particle.CRIT, chest(), 6, 0.3, 0.5, 0.3, 0.1);
                }
            }
            case "clones" -> {
                if (at == 0) {
                    say(pick("which one's real? lol", "skill issue", "I'm literally everywhere"));
                    for (int i = 0; i < 3; i++) {
                        Location l = randomSpot(3).add(0, 2.5, 0);
                        Mannequin c = spawnLook(l, Component.text(friend.name(), color()), friend.look(), scale);
                        clones.add(c);
                        extraBodies.add(c);
                        w.spawnParticle(Particle.POOF, l, 30, 0.6, 1, 0.6, 0.05);
                    }
                    clonesUntil = t + 260;
                }
            }
            case "nuke" -> {
                glide(center.clone().add(0, 7, 0), 0.5);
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

    @Override
    void always() {
        if (clones.isEmpty()) return;
        boolean expired = t > clonesUntil;
        int idx = 0;
        for (var it = clones.iterator(); it.hasNext(); ) {
            Mannequin c = it.next();
            if (!c.isValid() || expired) {
                if (c.isValid()) {
                    w.spawnParticle(Particle.POOF, c.getLocation(), 20, 0.5, 1, 0.5, 0.05);
                    c.remove();
                }
                extraBodies.remove(c);
                it.remove();
                continue;
            }
            LivingEntity tg = pickTarget(idx + (int) (t / 60));
            idx++;
            if (tg == null) continue;
            Location l = c.getLocation();
            l.setYaw(yawTo(l, tg.getLocation()));
            c.teleport(l.add(Math.sin((t + l.getBlockX()) / 9.0) * 0.08, 0, Math.cos((t + l.getBlockZ()) / 9.0) * 0.08));
            if ((t + c.getEntityId()) % 30 == 0) {
                Location from = c.getLocation().add(0, 1.5 * scale, 0);
                shoot(from, aim(from, tg, 0.8, true), 5, "arrow", 0.6);
            }
        }
    }

    @Override
    void hitBody(org.bukkit.entity.Player by, Entity what, double amount) {
        if (!hitClone(what)) super.hitBody(by, what, amount);
    }

    /** Hitting a decoy: it pops, and punishes you a little. */
    private boolean hitClone(Entity e) {
        for (Mannequin c : clones) {
            if (c.equals(e)) {
                Location l = c.getLocation().add(0, scale, 0);
                ring(l, 10, 0.4, 5, "arrow", rng().nextDouble(36));
                w.spawnParticle(Particle.POOF, l, 30, 0.5, 1, 0.5, 0.05);
                w.playSound(l, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1.5f, 1f);
                c.remove();
                return true;
            }
        }
        return false;
    }

    @Override
    void onPhase(int ph) {
        if (ph == 2) {
            for (int i = 0; i < 2; i++) {
                summon(Skeleton.class, randomSpot(4).add(0, 1, 0), "Luke's Duo", s -> {
                    s.getEquipment().setHelmet(new ItemStack(Material.LEATHER_HELMET));
                    s.getEquipment().setHelmetDropChance(0);
                    s.getEquipment().setItemInMainHandDropChance(0);
                });
            }
        }
    }

    @Override
    String phaseLine(int ph) {
        return ph == 2 ? "okay. ranked mode. duo, get in here" : "I'm not even trying. ...I'm trying now.";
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
