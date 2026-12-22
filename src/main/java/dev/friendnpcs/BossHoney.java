package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Villager;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Honey Keeper, the Sovereign of the Hive. Lines up level with you and flies straight across, back and forth,
 * then parks right over your head and rains honey while the bees come out. Every phase adds another pass.
 * Phase 2 brings the sweeping serenade beams; phase 3 the nectar storm, and passes that leave honey behind.
 */
final class BossHoney extends BossFight {

    private static final TextColor GOLD_TEXT = TextColor.color(0xF2B233);
    private static final Color AMBER = Color.fromRGB(0xF2B233), DARK_HONEY = Color.fromRGB(0xC97A00),
            CREAM = Color.fromRGB(0xFFE082);

    private Location passTo;
    private double axis, side = 1;

    BossHoney(FriendNPCsPlugin plugin, Bosses bosses, Friend friend, Location center, double radius, UUID starter) {
        super(plugin, bosses, friend, center, radius, starter);
        scale = 2.0;
        contactDamage = 8;
    }

    @Override
    protected LivingEntity createBody(Location at) {
        return w.spawn(at, Villager.class, v -> {
            NpcBody.markOwned(v, "boss:" + friend.id);
            v.customName(Component.text(friend.name(), GOLD_TEXT).decorate(TextDecoration.BOLD));
            v.setCustomNameVisible(true);
            v.setProfession(Villager.Profession.FARMER);
            v.setVillagerType(Villager.Type.PLAINS);
            v.setVillagerLevel(5);
            v.setVillagerExperience(250);
            v.setAI(false);
            v.setGravity(false);
            v.setSilent(true);
            v.setRemoveWhenFarAway(false);
            v.setCanPickupItems(false);
            v.setRecipes(List.of());
            AttributeInstance sc = v.getAttribute(Attribute.SCALE);
            if (sc != null) sc.setBaseValue(scale);
        });
    }

    @Override
    String epithet() {
        return "the Sovereign of the Hive";
    }

    @Override
    TextColor color() {
        return GOLD_TEXT;
    }

    @Override
    BossBar.Color barColor() {
        return BossBar.Color.YELLOW;
    }

    @Override
    String[] openLines() {
        return new String[]{
                "You brought sixteen blocks of honey just to fight me? Oh, I'm blushing.",
                "Candles lit. Hives humming. Let's make this sweet and slow."
        };
    }

    @Override
    List<Move> moves() {
        if (phase == 1) return List.of(new Move("passes", 34 * 3, 1), new Move("comb_fan", 75, 1), new Move("passes", 34 * 3, 1),
                new Move("swarm", 35, 1), new Move("honey_drip", 80, 1));
        if (phase == 2) return List.of(new Move("passes", 30 * 4, 1), new Move("serenade", 110, 1), new Move("passes", 30 * 4, 1),
                new Move("comb_fan", 75, 1), new Move("swarm", 35, 1), new Move("slow_jam", 85, 1));
        return List.of(new Move("passes", 26 * 5, 1), new Move("nectar_storm", 100, 1), new Move("passes", 26 * 5, 1),
                new Move("swarm", 30, 1), new Move("honey_drip", 80, 1), new Move("serenade", 110, 1));
    }

    /** Parked right over your head. */
    @Override
    void hoverNear(LivingEntity tg, double dist, double height, double speed) {
        Location l = tg.getLocation().add(Math.sin(t / 18.0) * 1.8, 0, Math.cos(t / 18.0) * 1.8);
        l.setY(Math.max(floorY, l.getY()) + 6.5 + Math.sin(t / 8.0) * 0.4);
        drift(l, 0.6);
    }

    /** Level with you, straight across, stop on the far side, straight back. */
    private void passes(int at, int len) {
        int a = at % len, wind = len - 16;
        LivingEntity tg = pickTarget(at / len);
        if (at == 0) {
            say(pick("Coming through! Try not to stick!", "Back and forth, baby.", "Beeline."));
            Vector d = pos.toVector().subtract(tg.getLocation().toVector());
            axis = Math.atan2(d.getZ(), d.getX());
            side = 1;
        }
        dashing = a >= wind;
        if (a < wind) {
            Location l = tg.getLocation().add(Math.cos(axis) * 11 * side, 0, Math.sin(axis) * 11 * side);
            l.setY(Math.max(floorY, l.getY() - 0.6));
            inside(l);
            // matches your height until the last moment: change it and she sails over
            glide(l, 0.85);
            passTo = tg.getLocation().add(-Math.cos(axis) * 11 * side, 0, -Math.sin(axis) * 11 * side);
            passTo.setY(pos.getY());
            if (a > wind - 9) lineWarn(chest(), passTo.clone().add(0, scale, 0), AMBER);
            if (a == wind - 6) sound(Sound.ENTITY_BEE_LOOP_AGGRESSIVE, 2f, 1.6f);
            return;
        }
        if (a == wind) sound(Sound.ENTITY_PHANTOM_SWOOP, 1.8f, 0.8f);
        glide(passTo, phase == 3 ? 1.75 : 1.5);
        trail(chest());
        if (phase == 3 && a % 4 == 0) {
            Shot mine = shoot(chest(), new Vector(), 6, "honey_block", 0.65);
            mine.life = 60;
        }
        if (a == len - 1) {
            side = -side;
            dashing = false;
        }
    }

    @Override
    void lastStand(int at) {
        passes((at - 25) % 100, 20);
        LivingEntity tg = randomTarget();
        if (at % 8 == 0) {
            Location sky = tg.getLocation().add(rng().nextDouble(-4, 4), 0, rng().nextDouble(-4, 4));
            sky.setY(floorY + 12);
            shoot(sky, new Vector(0, -0.6, 0), 6, "honey_bottle", 0.9);
        }
    }

    @Override
    void step(String move, int at) {
        LivingEntity tg = target();
        if (tg == null) return;
        switch (move) {
            case "comb_fan" -> {
                hoverNear(tg, 6.5, 2.5, 0.17);
                if (at > 10 && at % (phase == 1 ? 7 : 5) == 0) { // straight down on you
                    Location from = pos.clone();
                    shoot(from, aim(from, tg, 0.6, true), 5, "honeycomb", 0.6);
                    sound(Sound.BLOCK_BEEHIVE_DRIP, 1.2f, 1.4f);
                }
                if (at == 0) say(pick("Fresh from the comb, baby.", "Catch these. Sticky on purpose.", "Wax on, dodge off."));
                if (at % 24 == 5) {
                    LivingEntity ct = pickTarget(at / 18);
                    if (ct == null) ct = tg;
                    Location from = chest();
                    int n = phase == 1 ? 5 : phase == 2 ? 7 : 9;
                    fan(from, aim(from, ct, 0.52, phase >= 2), n, 65, 0.52, 6, "honeycomb", 0.65);
                    sound(Sound.BLOCK_BEEHIVE_WORK, 1.4f, 1.0f);
                }
            }
            case "honey_drip" -> {
                hoverNear(tg, 7, 3.8, 0.14);
                if (at == 0) say(pick("Dripping slow... watch your step.", "It clings. Like me.", "Don't get stuck now."));
                int every = phase == 3 ? 10 : 14;
                if (at % every == 0 && at < 70) {
                    LivingEntity rt = randomTarget();
                    Location spot = rng().nextDouble() < 0.55 && rt != null ? floorAt(rt.getLocation()) : randomSpot(1.5);
                    double r = phase == 3 ? 2.6 : 2.2;
                    circle(spot, r, 24, 8, AMBER, () -> {
                        w.spawnParticle(Particle.FALLING_HONEY, spot.clone().add(0, 0.6, 0), 30, r * 0.6, 0.3, r * 0.6, 0);
                        w.playSound(spot, Sound.BLOCK_HONEY_BLOCK_FALL, 1.2f, 0.8f);
                        for (LivingEntity e : targets()) {
                            double dx = e.getLocation().getX() - spot.getX(), dz = e.getLocation().getZ() - spot.getZ();
                            if (dx * dx + dz * dz <= (r + 0.5) * (r + 0.5) && e.getLocation().getY() < floorY + 3.0) {
                                e.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
                            }
                        }
                    });
                    Location drop = spot.clone().add(0, 6.5, 0);
                    Shot s = shoot(drop, new Vector(0, -0.26, 0), 0, "honey_bottle", 0.8);
                    s.life = 24;
                }
            }
            case "swarm" -> {
                hoverNear(tg, 8, 3.5, 0.15);
                if (at == 0) {
                    int cap = phase == 3 ? 6 : 4;
                    int n = Math.min(phase == 3 ? 3 : 2, cap - addsAlive(Bee.class));
                    if (n <= 0) return;
                    say(pick("Ladies, show them to the door.", "Working hard for me, right?", "Royal guard, buzz in!"));
                    for (int i = 0; i < n; i++) {
                        Location atBee = chest().add(rng().nextDouble(-2, 2), 0.5, rng().nextDouble(-2, 2));
                        summon(Bee.class, atBee, "Royal Worker Bee", bee -> {
                            var hpAttr = bee.getAttribute(Attribute.MAX_HEALTH);
                            if (hpAttr != null) hpAttr.setBaseValue(16);
                            bee.setHealth(16);
                            bee.setAnger(400);
                            bee.setHasStung(false);
                        });
                    }
                    sound(Sound.ENTITY_BEE_LOOP_AGGRESSIVE, 1.8f, 1.0f);
                }
            }
            case "serenade" -> {
                glide(center.clone().add(0, 2.0, 0), 0.35);
                if (at == 0) {
                    say(pick("*sings in falsetto* Golden beam, baby, turn it slow...", "Lights down low. Beams up high."));
                    double start = rng().nextDouble(360);
                    double dir = rng().nextBoolean() ? 1.0 : -1.0;
                    long t0 = t;
                    for (int i = 0; i < 2; i++) {
                        double base = start + i * 180.0;
                        beam(center.clone().add(0, 1.3, 0), () -> base + dir * (t - t0) * 1.9, radius + 1.0, 26, 80, 7, CREAM);
                    }
                }
                if (at % 12 == 0) {
                    float[] riff = {0.595f, 0.707f, 0.794f, 0.891f, 1.059f};
                    sound(Sound.BLOCK_NOTE_BLOCK_HARP, 1.1f, riff[(at / 12) % riff.length]);
                    sound(Sound.ENTITY_VILLAGER_AMBIENT, 0.9f, 1.35f + (at % 24 == 0 ? 0.25f : 0f));
                }
            }
            case "slow_jam" -> {
                glide(center.clone().add(0, 2.2, 0), 0.25);
                if (at == 0) say(pick("Feel that bass? Jump with me, honey.", "Slow jam. Keep the rhythm."));
                int every = phase == 3 ? 20 : 26;
                if (at % every == 6) {
                    shockwave(center, phase == 3 ? 0.42 : 0.34, radius + 0.5, 9, AMBER);
                    sound(Sound.BLOCK_NOTE_BLOCK_BASS, 1.6f, 0.6f + (at % 2 == 0 ? 0.1f : 0f));
                    sound(Sound.BLOCK_HONEY_BLOCK_SLIDE, 1.2f, 0.8f);
                }
            }
            case "nectar_storm" -> {
                glide(center.clone().add(0, 3.0, 0), 0.22);
                if (at == 0) say(pick("FULL HARVEST! Nobody leaves dry!", "Golden hour, all night long!"));
                if (at % 14 == 0) {
                    ring(chest(), 14, 0.36, 7, at % 28 == 0 ? "honey_bottle" : "honeycomb", at * 9.0);
                    sound(Sound.BLOCK_BEEHIVE_DRIP, 1.5f, 0.9f + rng().nextFloat() * 0.4f);
                }
                if (at % 25 == 10) {
                    List<LivingEntity> ts = targets();
                    int hits = Math.min(3, ts.size());
                    int startIdx = at / 25;
                    for (int i = 0; i < hits; i++) {
                        LivingEntity target = ts.get(Math.floorMod(startIdx + i, ts.size()));
                        circle(floorAt(target.getLocation()), 2.3, 22, 9, DARK_HONEY, null);
                    }
                }
            }
            case "passes" -> passes(at, phase == 1 ? 34 : phase == 2 ? 30 : 26);
            default -> {
            }
        }
    }

    @Override
    void always() {
        if (t % 4 == 0 && body != null) {
            w.spawnParticle(Particle.DRIPPING_HONEY, pos.clone().add(0, scale * 1.4, 0), 3, 0.6, 0.3, 0.6, 0);
        }
        if (t % 20 == 0) {
            for (Entity e : adds) {
                if (e instanceof Bee bee && bee.isValid()) {
                    bee.setHasStung(false);
                    bee.setAnger(200);
                    if (bee.getTarget() == null || !isFighter(bee.getTarget())) {
                        LivingEntity bt = spreadAddTarget(bee);
                        if (bt != null) bee.setTarget(bt);
                    }
                }
            }
        }
    }

    @Override
    String phaseLine(int ph) {
        return ph == 2
                ? "Oh, you're warming me up. Cue the slow jams."
                : "Lights off. Jars open. Sovereign mode.";
    }

    @Override
    String winLine() {
        return pick("Sweet dreams, baby. Bring me a bottle next time.", "Nobody out-pours the Sovereign.");
    }

    @Override
    String loseLine() {
        return "...Mmm. Okay. You earned the crown. Take care of my bees.";
    }
}
