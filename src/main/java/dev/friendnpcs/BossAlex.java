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
 * Alex, the House. He never chases you and never runs: he blinks from seat to seat round the table and deals.
 * His trick is three-card monte: he shuffles himself in among copies, and you have to have kept your eye on
 * the real one. Find him and he's stunned; pick wrong, or take too long, and the house collects.
 * Phase 2 puts a roulette wheel on the floor. Phase 3 is a whole deck of cards, and more copies.
 */
final class BossAlex extends BossFight {

    private static final Color ORANGE = Color.fromRGB(0xFFB347), EMERALD = Color.fromRGB(0x30E070),
            WHEEL_RED = Color.fromRGB(0xE02020), WHEEL_BLACK = Color.fromRGB(0x202020), GOLD = Color.fromRGB(0xFFD700);

    private boolean redHits;
    private double wheelOffset;
    private final List<Shot> deck = new ArrayList<>();
    private final List<Part> copies = new ArrayList<>();
    private int seat = -1, realSlot, stun;
    private int[] slots = new int[0];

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
        if (phase == 1) return List.of(new Move("chips", 80, 1), new Move("zynrain", 80, 1), new Move("monte", 170, 1), new Move("buzz", 70, 1));
        if (phase == 2) return List.of(new Move("roulette", 110, 1), new Move("chips", 80, 1), new Move("monte", 170, 1),
                new Move("jackpot", 75, 1), new Move("zynrain", 80, 1));
        return List.of(new Move("deck", 100, 1), new Move("monte", 160, 1), new Move("roulette", 110, 1),
                new Move("jackpot", 75, 1), new Move("buzz", 70, 1));
    }

    /** Eight seats round the table. */
    private Location seat(int i) {
        double a = Math.PI * 2 * i / 8;
        return center.clone().add(Math.cos(a) * radius * 0.6, 2.5 + (i % 3) * 1.3, Math.sin(a) * radius * 0.6);
    }

    /** Gone from here, sitting over there. */
    private void blink() {
        int next = rng().nextInt(8);
        if (next == seat) next = (next + 3) % 8;
        seat = next;
        w.spawnParticle(Particle.REVERSE_PORTAL, chest(), 40, 0.4, 0.8, 0.4, 0.1);
        pos = seat(seat);
        w.spawnParticle(Particle.DUST, chest(), 25, 0.5, 0.9, 0.5, 0, new Particle.DustOptions(EMERALD, 1.6f));
        sound(Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1.4f, 1.2f);
        dealAt = t + 7; // a moment to spot him, then a hand comes your way
    }

    private long dealAt = -1;

    /** Three cards (five later on), spread around where you're going to be. */
    private void deal() {
        LivingEntity tg = randomTarget();
        if (tg == null) return;
        int n = phase == 1 ? 3 : 5;
        for (int i = 0; i < n; i++) {
            Shot s = shoot(chest(), aim(chest(), tg, 0.85, true).rotateAroundY(Math.toRadians((i - (n - 1) / 2.0) * 11)), 5, "paper", 0.75);
            s.life = 60;
        }
        sound(Sound.ITEM_BOOK_PAGE_TURN, 1.5f, 1.5f);
    }

    /** He doesn't hover near anyone. He sits. */
    @Override
    void hoverNear(LivingEntity tg, double dist, double height, double speed) {
        if (seat < 0) blink();
        glide(seat(seat).add(0, Math.sin(t / 12.0) * 0.3, 0), 0.5);
    }

    @Override
    void idle() {
        if (stun > 0) {
            stun--;
            damageTaken = stun > 0 ? 1.75 : 1;
            glide(floorAt(pos), 0.4);
            w.spawnParticle(Particle.CRIT, pos.clone().add(0, scale * 2, 0), 2, 0.4, 0.1, 0.4, 0.05);
            return;
        }
        if (t % 16 == 0 || seat < 0) blink();
        hoverNear(null, 0, 0, 0);
    }

    @Override
    int restTicks() {
        return stun > 0 ? stun + 5 : super.restTicks();
    }

    // ---------------------------------------------------------------- three-card monte

    private static final int SHOW = 35, SWAP = 11;

    private void monte(int at) {
        int n = phase == 3 ? 6 : phase == 2 ? 5 : 4;
        if (at == 0) {
            say(pick("find the real one. easy.", "keep your eye on the ace", "watch closely. actually don't."));
            clearCopies();
            slots = new int[n];
            for (int i = 0; i < n; i++) slots[i] = i;
            realSlot = 0;
            for (int i = 1; i < n; i++) {
                copies.add(new Part(spawnLook(pos, Component.text(friend.name(), color())
                        .decorate(net.kyori.adventure.text.format.TextDecoration.BOLD), friend.look(), scale)));
            }
        }
        if (copies.isEmpty()) return; // solved
        int shuffleEnd = SHOW + SWAP * (3 + phase * 2);
        // he shows you which one he is...
        body.setGlowing(at < SHOW - 5);
        if (at < SHOW - 5 && at % 3 == 0) w.spawnParticle(Particle.DUST, pos.clone().add(0, scale * 2.1, 0), 6, 0.2, 0.2, 0.2, 0, new Particle.DustOptions(GOLD, 1.6f));
        // ...then trades places, two at a time
        if (at >= SHOW && at < shuffleEnd && (at - SHOW) % SWAP == 0) {
            int a = (at - SHOW) / SWAP % 2 == 0 ? 0 : rng().nextInt(n), b = (a + 1 + rng().nextInt(n - 1)) % n;
            int k = slots[a];
            slots[a] = slots[b];
            slots[b] = k;
            sound(Sound.ITEM_BOOK_PAGE_TURN, 1.6f, 0.9f + rng().nextFloat() * 0.5f);
        }
        double spin = t * 0.012;
        pos = toward(pos, monteSpot(slots[0], n, spin), 0.85);
        for (int i = 0; i < copies.size(); i++) copies.get(i).p = toward(copies.get(i).p, monteSpot(slots[i + 1], n, spin), 0.85);
        if (at == shuffleEnd) say(pick("so? which one.", "place your bet.", "take your time. (don't)"));
        if (at > shuffleEnd && at % 20 == 0) sound(Sound.BLOCK_NOTE_BLOCK_HAT, 1.5f, 1f + at / 170f);
        if (at == 155) { // nobody found him
            say(pick("time's up. house wins.", "should've watched the cards"));
            for (Part c : new ArrayList<>(copies)) ring(c.chest(), 8, 0.42, 7, "emerald", rng().nextDouble(45));
            ring(chest(), 14, 0.42, 7, "emerald", 0);
            for (LivingEntity e : targets()) buzzCloud(e);
            clearCopies();
        }
    }

    private Location monteSpot(int slot, int n, double spin) {
        double a = spin + Math.PI * 2 * slot / n;
        return center.clone().add(Math.cos(a) * 6.5, 0.6, Math.sin(a) * 6.5);
    }

    private void clearCopies() {
        for (Part c : copies) c.gone();
        copies.clear();
        if (phase < 3) body.setGlowing(false);
        else body.setGlowing(true);
    }

    @Override
    void hitBody(Player by, org.bukkit.entity.Entity what, double amount) {
        if (!copies.isEmpty()) {
            for (Part c : copies) {
                if (!c.e.equals(what)) continue;
                say(pick("wrong.", "nope.", "not even close"));
                ring(c.chest(), 12, 0.45, 6, "paper", rng().nextDouble(30));
                buzzCloud(by);
                c.gone();
                copies.remove(c);
                return;
            }
            say(pick("...lucky guess.", "you CHEATED", "okay how"));
            sound(Sound.ENTITY_ILLUSIONER_CAST_SPELL, 2f, 0.6f);
            clearCopies();
            stun = 60;
            damageTaken = 1.75;
            startMove(new Move("stunned", 1, 1));
        }
        super.hitBody(by, what, amount);
    }

    @Override
    void always() {
        if (t == dealAt && stun <= 0 && !exhausted && copies.isEmpty() && invuln <= 0) deal();
        for (Part c : copies) c.sync(target(), 0, false);
        if (stun <= 0 && !exhausted) damageTaken = 1;
    }

    @Override
    void onPhase(int ph) {
        clearCopies();
        stun = 0;
    }

    @Override
    void lastStand(int at) {
        clearIfAny();
        hoverNear(null, 0, 0, 0);
        if (at % 11 == 0) {
            blink();
            ring(chest(), 9, 0.42, 5, at % 22 == 0 ? "emerald" : "paper", at * 13);
        }
        if (at % 26 == 0) for (LivingEntity e : targets()) circle(e.getLocation(), 2.4, 20, 8, ORANGE, null);
    }

    private void clearIfAny() {
        if (!copies.isEmpty()) clearCopies();
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        switch (move) {
            case "zynrain" -> {
                hoverNear(tg, 7, 4, 0.15);
                if (at == 35) blink();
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
                if (at % 20 == 0) blink();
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
                        Screen.title(p, Title.title(Component.text(redHits ? "RED" : "BLACK", redHits ? NamedTextColor.RED : NamedTextColor.DARK_GRAY),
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
                if (at % 15 == 0) blink();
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
                hoverNear(tg, 7, 3, 0);
                if (at > 40 && at % 20 == 0) blink();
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
            case "monte" -> monte(at);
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
