package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Alex, the House. Zyn tins rain from the sky, a nic-buzz cloud follows you, emerald chips fan out. Phase 2
 * is a roulette wheel painted on the floor: stand on the colour that doesn't hit. Phase 3 he goes
 * all in: a deck of cards thrown one at a time, and charges that leave chips behind.
 */
final class BossAlex extends BossFight {

    private static final Color ORANGE = Color.fromRGB(0xFFB347), EMERALD = Color.fromRGB(0x30E070),
            WHEEL_RED = Color.fromRGB(0xE02020), WHEEL_BLACK = Color.fromRGB(0x202020), GOLD = Color.fromRGB(0xFFD700);

    private boolean redHits;
    private double wheelOffset;
    private final List<Shot> deck = new ArrayList<>();
    private Location dashTo;

    BossAlex(FriendNPCsPlugin plugin, Bosses bosses, Friend friend, Location center, double radius, UUID starter) {
        super(plugin, bosses, friend, center, radius, starter);
        contactDamage = 8;
    }

    @Override
    String epithet() {
        return "the House";
    }

    @Override
    TextColor color() {
        return NamedTextColor.GREEN;
    }

    @Override
    BossBar.Color barColor() {
        return BossBar.Color.GREEN;
    }

    @Override
    String[] openLines() {
        return new String[]{"place your bets.", "the house always wins. I'm the house."};
    }

    @Override
    List<Move> moves() {
        List<Move> m = new ArrayList<>(List.of(
                new Move("zynrain", 80, 3), new Move("buzz", 70, 2), new Move("chips", 60, 3)));
        if (phase >= 2) {
            m.add(new Move("roulette", 110, 3));
            m.add(new Move("jackpot", 70, 2));
        }
        if (phase >= 3) {
            m.add(new Move("deck", 100, 3));
            m.add(new Move("allin", 75, 2));
        }
        return m;
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        switch (move) {
            case "zynrain" -> {
                hoverNear(tg, 7, 4, 0.15);
                if (at == 0) say(pick("it's raining Zyn", "free pouches! (they're not free)", "cool mint or nothing"));
                int every = phase == 3 ? 3 : 5;
                if (at % every == 0 && at < 70) {
                    LivingEntity rt = randomTarget();
                    Location spot = rng().nextDouble() < 0.45 && rt != null ? floorAt(rt.getLocation()) : randomSpot(1);
                    int warn = 22;
                    circle(spot, 1.8, warn, 9, ORANGE, null);
                    // the tin itself, falling to land just as the circle goes off
                    Location sky = spot.clone().add(0, 0.5 + 0.35 * warn, 0);
                    Shot s = shoot(sky, new Vector(0, -0.35, 0), 0, "friendnpcs:nic_tin", 0.9);
                    s.life = warn;
                }
            }
            case "buzz" -> {
                hoverNear(tg, 6, 2.5, 0.15);
                if (at == 0) say(pick("*pops a fat snus* the buzz is coming for you", "you ever had a 50mg? you're about to", "head rush. for YOU."));
                if (at == 10 || at == 30 || (phase >= 2 && at == 50)) {
                    LivingEntity bt = pickTarget(at / 20);
                    buzzCloud(bt != null ? bt : tg);
                }
            }
            case "chips" -> {
                hoverNear(tg, 6, 2, 0.18);
                if (at % 20 == 5) {
                    LivingEntity ct = pickTarget(at / 20);
                    if (ct == null) ct = tg;
                    Location from = chest();
                    int n = phase == 1 ? 5 : 7;
                    fan(from, aim(from, ct, 0.55, false), n, 70, 0.55, 6, "emerald", 0.6);
                    sound(Sound.ENTITY_ITEM_PICKUP, 1.5f, 0.6f);
                }
            }
            case "roulette" -> {
                glide(center.clone().add(0, 6, 0), 0.4);
                if (at == 0) {
                    say("no more bets.");
                    redHits = rng().nextBoolean();
                    wheelOffset = rng().nextDouble(45);
                    sound(Sound.BLOCK_NOTE_BLOCK_CHIME, 2f, 1f);
                }
                if (at < 80 && at % 4 == 0) drawWheel(null);
                if (at == 60) {
                    for (Player p : players()) {
                        p.showTitle(Title.title(Component.text(redHits ? "RED" : "BLACK", redHits ? NamedTextColor.RED : NamedTextColor.DARK_GRAY),
                                Component.text("get off it!", NamedTextColor.GRAY),
                                Title.Times.times(Duration.ofMillis(50), Duration.ofMillis(900), Duration.ofMillis(200))));
                    }
                }
                if (at >= 60 && at < 85 && at % 2 == 0) drawWheel(redHits);
                if (at % 10 == 0 && at < 85) sound(Sound.BLOCK_NOTE_BLOCK_HAT, 1.5f, 1f + at / 100f);
                if (at == 85) {
                    sound(Sound.ENTITY_GENERIC_EXPLODE, 3f, 0.8f);
                    for (LivingEntity e : targets()) {
                        if (onRed(e.getLocation()) == redHits && e.getLocation().getY() < floorY + 3) {
                            hurt(e, 16);
                            w.spawnParticle(Particle.EXPLOSION, e.getLocation(), 2);
                        }
                    }
                }
            }
            case "jackpot" -> {
                hoverNear(tg, 4, 2, 0.1);
                if (at == 0) say(pick("JACKPOT", "777", "ding ding ding"));
                if (at % 15 == 5) {
                    ring(chest(), 16, 0.38, 6, "emerald", at * 7.0);
                    sound(Sound.BLOCK_NOTE_BLOCK_PLING, 2f, 1.5f);
                }
            }
            case "deck" -> {
                if (at == 0) {
                    say(pick("pick a card. any card.", "52 card pickup", "read 'em and weep"));
                    deck.clear();
                    for (int i = 0; i < 20; i++) {
                        Shot s = shoot(chest(), new Vector(), 0, "paper", 0.7);
                        s.life = 200;
                        s.pierce = true;
                        deck.add(s);
                    }
                }
                glide(floorAt(tg.getLocation()).add(0, 3, 0).add(pos.toVector().subtract(tg.getLocation().toVector())
                        .setY(0).normalize().multiply(7)), 0.12);
                // cards orbit him until thrown
                for (int i = 0; i < deck.size(); i++) {
                    Shot s = deck.get(i);
                    if (s.dmg > 0) continue;
                    double a = Math.toRadians(t * 9 + 360.0 * i / deck.size());
                    Vector want = chest().toVector().add(new Vector(Math.cos(a) * 3, Math.sin(a * 2) * 0.5, Math.sin(a) * 3));
                    s.v = want.subtract(s.p);
                    s.life = 200;
                }
                if (at >= 40 && at % 3 == 0) {
                    for (int i = 0; i < deck.size(); i++) {
                        Shot s = deck.get(i);
                        if (s.dmg > 0) continue;
                        LivingEntity ct = pickTarget(i);
                        if (ct == null) ct = tg;
                        s.dmg = 6;
                        s.pierce = false;
                        s.life = 80;
                        s.v = aim(s.loc(), ct, 0.85, true);
                        sound(Sound.ITEM_BOOK_PAGE_TURN, 1.5f, 1.5f);
                        break;
                    }
                }
            }
            case "allin" -> {
                int a = at % 37;
                if (a == 0) {
                    if (at == 0) say("ALL IN.");
                    LivingEntity dt = pickTarget(at / 37);
                    if (dt == null) dt = tg;
                    Vector d = dt.getLocation().toVector().subtract(pos.toVector()).setY(0);
                    if (d.lengthSquared() < 0.01) d = new Vector(1, 0, 0);
                    dashTo = dt.getLocation().clone().add(d.normalize().multiply(5));
                    dashTo.setY(floorY + 0.3);
                }
                if (dashTo == null) return;
                if (a < 15) {
                    lineWarn(pos.clone().add(0, 1, 0), dashTo.clone().add(0, 1, 0), GOLD);
                } else {
                    dashing = true;
                    if (glide(dashTo, 1.1)) dashing = false;
                    if (at % 3 == 0) {
                        Shot chip = shoot(chest(), new Vector(), 7, "emerald", 0.6);
                        chip.life = 60; // left lying around
                    }
                }
            }
            default -> {
            }
        }
    }

    private void buzzCloud(LivingEntity tg) {
        Location from = chest();
        Vector v = aim(from, tg, 0.13, false);
        Shot s = shoot(from, v, 0, null, 0);
        s.life = 160;
        s.homing = 0.03;
        s.homingTarget = tg.getUniqueId();
        s.each = sh -> {
            w.spawnParticle(Particle.DUST, sh.loc(), 12, 1.0, 0.6, 1.0, 0,
                    new Particle.DustOptions(ORANGE, 2.5f));
            w.spawnParticle(Particle.CLOUD, sh.loc(), 2, 0.8, 0.4, 0.8, 0.01);
            if (sh.age % 10 != 0) return;
            for (LivingEntity e : targets()) {
                if (bodyCenter(e).distanceSquared(sh.loc()) < 2.4 * 2.4) {
                    hurt(e, 4);
                    e.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1));
                }
            }
        };
        sound(Sound.BLOCK_FIRE_EXTINGUISH, 1.5f, 1.4f);
    }

    /** Which colour a floor spot is on: 8 wedges, alternating. */
    private boolean onRed(Location l) {
        double a = Math.toDegrees(Math.atan2(l.getZ() - center.getZ(), l.getX() - center.getX())) - wheelOffset;
        a = ((a % 360) + 360) % 360;
        return ((int) (a / 45)) % 2 == 0;
    }

    private void drawWheel(Boolean flash) {
        for (int k = 0; k < 8; k++) {
            boolean red = k % 2 == 0;
            if (flash != null && red != flash) continue;
            Color c = red ? WHEEL_RED : WHEEL_BLACK;
            Particle.DustOptions dust = new Particle.DustOptions(c, flash != null ? 2.0f : 1.2f);
            double a0 = Math.toRadians(wheelOffset + k * 45);
            // spokes + filled dots, sparse so the client keeps up
            for (double r = 1.5; r < radius - 0.5; r += 1.5) {
                for (int j = 0; j < 4; j++) {
                    double a = a0 + Math.toRadians(45) * (j + 0.5) / 4;
                    w.spawnParticle(Particle.DUST, center.getX() + Math.cos(a) * r, floorY + 0.15,
                            center.getZ() + Math.sin(a) * r, 1, 0.2, 0, 0.2, 0, dust);
                }
            }
        }
    }

    @Override
    String phaseLine(int ph) {
        return ph == 2 ? "okay. table games." : "I'm putting the whole Civic on this.";
    }

    @Override
    String winLine() {
        return pick("house wins. again.", "better luck next time. (there's no luck. it's rigged)");
    }

    @Override
    String loseLine() {
        return "...okay that's actually crazy. you broke the bank. take it. take everything.";
    }
}
