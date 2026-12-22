package dev.friendnpcs;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The fever every finisher blows up into right before its last act: 8 bars of chorus where your own
 * execution gets scored. A rank climbs D to PSYCHO, a combo and score run away, a hype bar fills, the
 * whole cast dances round you, loot sprays on every beat. Halfway it fakes an ending, then drops back
 * in at double speed. Everything is timed to {@link ExecutionMusic}'s chorus: 8 ticks a beat, 32 a bar.
 */
final class FinisherFever {

    /** Where it cuts into the scripts: every one of them starts its final act here. */
    static final int AT = 276;
    private static final int BAR = 32;
    static final int TICKS = 8 * BAR;
    private static final int FAKEOUT = 4 * BAR - 16;
    private static final int BONUS = 4 * BAR;

    private static final TextColor[] NEON = {Finishers.Scene.HOT_PINK, Finishers.Scene.NEON_CYAN,
            Finishers.Scene.ACID_YELLOW, Finishers.Scene.TOXIC_LIME};
    private static final Color[] DUST = {Finishers.Scene.DUST_PINK, Finishers.Scene.DUST_CYAN,
            Finishers.Scene.DUST_YELLOW, Finishers.Scene.DUST_LIME};
    private static final String[] RANKS = {"D", "C", "B", "A", "S", "SS", "SSS", "PSYCHO"};
    private static final String[] RANK_SUBS = {"Dying!", "Cooked!", "Brutal!", "Absolutely done!",
            "SENSATIONAL!", "SO, SO DEAD!", "SOMEBODY STOP THIS!", "RANK OFF THE CHARTS!"};
    private static final String[] POPS = {"COMBO!", "WOW!", "OUCH!", "AGAIN!", "x2!", "JUICY!", "MORE!", "BONUS!"};

    private record Dancer(Entity e, Location home) {}

    private FinisherFever() {}

    private static String[] hype(String id) {
        return switch (id) {
            case "luke" -> new String[]{"360!", "720!!", "1080!!!", "CLIP THAT!", "HEADSHOT!", "EZ CLAP!", "CHAT, IS HE DEAD?", "GG GO NEXT!"};
            case "alex" -> new String[]{"CHERRY!", "DOUBLE BAR!", "TRIPLE 7s!!!", "RIVER CARD!", "ALL IN!", "RAKE IT!", "HOUSE EDGE!", "MEGA JACKPOT!"};
            case "derek" -> new String[]{"LEFT ON READ!", "BLOCKED!", "NEW NUMBER!", "WHO IS SHE?!", "SHIFT!", "THIRD GEAR!", "FULL SEND!", "IT'S OVER!"};
            case "cooper" -> new String[]{"MOO!", "YEEHAW!", "HAY HAY HAY!", "HARVEST TIME!", "GIDDY UP!", "COCK-A-DOODLE!", "CALL MY DAD!", "BUMPER CROP!"};
            case HoneyKeeper.ID -> new String[]{"DRIP!", "STICKY!", "GOLDEN!", "BZZZ!", "SWEET!", "POUR IT!", "ROYAL!", "FULL HARVEST!"};
            case JackedPig.ID -> new String[]{"ONE MORE!", "LIGHTWEIGHT!", "NO SPOTTER!", "ADD PLATES!", "PUMP!", "NEW PR!", "DEEPER!", "MAXED OUT!"};
            default -> new String[]{"TRENDING!", "LIKED!", "SHARED!", "FYP!", "WHO'S THAT?", "BEHIND YOU!", "VIRAL!", "10M VIEWS!"};
        };
    }

    private static Material loot(String id) {
        return switch (id) {
            case "luke" -> Material.REDSTONE;
            case "alex" -> Material.EMERALD;
            case "derek" -> Material.POPPY;
            case "cooper" -> Material.WHEAT;
            case HoneyKeeper.ID -> Material.HONEYCOMB;
            case JackedPig.ID -> Material.IRON_INGOT;
            default -> Material.PINK_DYE;
        };
    }

    static void play(Finishers.Scene s) {
        Location home = s.victim.getLocation();
        // whoever's on stage dances; they're put back exactly where they stood for the last act
        List<Dancer> cast = new ArrayList<>();
        for (Entity e : s.owned) {
            if (e == null || !e.isValid() || e.getWorld() != home.getWorld()) continue;
            double dx = e.getLocation().getX() - home.getX(), dz = e.getLocation().getZ() - home.getZ();
            if (dx * dx + dz * dz <= 14 * 14) cast.add(new Dancer(e, e.getLocation()));
        }
        double lift = s.clearHeadroom(home, 3) >= 3 ? 1.1 : 0;
        String[] hype = hype(s.f.id);
        ItemStack[] loot = {new ItemStack(loot(s.f.id)), new ItemStack(Material.GOLD_INGOT), new ItemStack(Material.DIAMOND)};

        List<TextDisplay> words = new ArrayList<>();
        for (int k = 0; k < 6; k++) {
            int n = k;
            TextDisplay td = home.getWorld().spawn(home.clone().add(0, 2, 0), TextDisplay.class, d -> {
                d.setBillboard(Display.Billboard.CENTER);
                d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                d.setShadowed(true);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTeleportDuration(2);
                d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(1.7f), new AxisAngle4f()));
                d.text(word(POPS[n], n));
            });
            s.own(td);
            words.add(td);
        }

        if (s.player != null) {
            s.hype = BossBar.bossBar(Component.text("HYPE", Finishers.Scene.HOT_PINK, TextDecoration.BOLD), 0f,
                    BossBar.Color.PINK, BossBar.Overlay.PROGRESS);
            s.player.showBossBar(s.hype);
        }
        if (s.music != null) s.music.fever();
        s.impact("button");
        s.impact("confetti");
        s.neonFlash("FEVER TIME!!", s.f.name().toUpperCase(Locale.ROOT) + " IS ON FIRE", Finishers.Scene.HOT_PINK, 700);
        jackpot(s, loot, 1);

        s.every(0, 1, TICKS, i -> {
            boolean fake = i >= FAKEOUT && i < BONUS, last = i == TICKS - 1;
            boolean bonus = i >= BONUS;
            move(s, home, cast, words, i, fake, last, lift);
            if (last) {
                for (TextDisplay td : words) td.remove();
                s.owned.removeAll(words);
                s.hideHype();
                if (s.music != null) s.music.feverOver();
                return;
            }
            if (i == FAKEOUT) {
                s.silence(BONUS - FAKEOUT);
                s.riser(BONUS - FAKEOUT);
                s.neonFlash("...", "is it over?", TextColor.color(0x888888), 750);
                s.actionBar("combo dropped...", TextColor.color(0x888888));
                if (s.hype != null) s.hype.progress(0.05f);
            }
            if (fake) return;
            if (i == BONUS) {
                s.neonFlash("NOPE!!", "BONUS ROUND  //  DOUBLE POINTS", Finishers.Scene.ACID_YELLOW, 750);
                s.impact("slam");
                s.impact("cheer");
                s.glitchWhip(30f, 10f);
                jackpot(s, loot, 3);
            }

            int combo = bonus ? (i - 16) * 2 : i;
            if (i % 2 == 0) {
                long score = 777L * (combo + 1) * (combo + 3);
                int c = i / 4 % 4;
                s.actionBar("x" + (combo + 1) + " COMBO   " + String.format(Locale.ROOT, "%,d", score) + " PTS" + (bonus ? "  (x2)" : ""), NEON[c]);
                s.confettiSpiral(s.chest(), i);
                if (s.hype != null) {
                    s.hype.progress(Math.min(1f, (i + 1f) / (TICKS - BAR)));
                    if (bonus) s.hype.color(i % 16 < 8 ? BossBar.Color.YELLOW : BossBar.Color.PINK);
                }
            }
            if (i % 8 == 0) beat(s, words, i / 8, loot, bonus);
            int bar = i / BAR;
            if (i % BAR == 0 && i != 0 && i != BONUS) {
                rankUp(s, bar, loot);
            } else if (i % BAR == 16) {
                s.neonFlash(hype[bar], bonus ? "UNSTOPPABLE" : "KEEP IT GOING", NEON[(bar + 1) % 4], 600);
            }
        });
    }

    /** The victim floats and bobs, the cast circles on the beat, the words circle the other way. */
    private static void move(Finishers.Scene s, Location home, List<Dancer> cast, List<TextDisplay> words,
                             int i, boolean fake, boolean last, double lift) {
        double p = i / (double) TICKS;
        double up = last ? 0 : lift * Math.min(1, Math.min(i, TICKS - 1 - i) / 12.0) * (0.8 + 0.2 * Math.sin(i * Math.PI / 8));
        s.suspendAt(home.clone().add(0, up, 0));
        if (last) {
            for (Dancer d : cast) if (d.e.isValid()) d.e.teleport(d.home);
            return;
        }
        if (fake || i % 2 != 0) return; // everyone freezes for the fake-out
        double angle = Math.PI * 2 * 5 * p;
        double hop = Math.abs(Math.sin(i * Math.PI / 8)) * 0.55;
        double cos = Math.cos(angle), sin = Math.sin(angle);
        for (Dancer d : cast) {
            if (!d.e.isValid()) continue;
            Vector o = d.home.toVector().subtract(home.toVector());
            Location to = home.clone().add(o.getX() * cos - o.getZ() * sin, o.getY() + hop, o.getX() * sin + o.getZ() * cos);
            to.setYaw(d.home.getYaw() + (float) Math.toDegrees(angle));
            to.setPitch(d.home.getPitch());
            d.e.teleport(to);
        }
        for (int k = 0; k < words.size(); k++) {
            double a = -angle * 0.8 + k * Math.PI * 2 / words.size();
            TextDisplay td = words.get(k);
            if (td.isValid()) td.teleport(home.clone().add(Math.cos(a) * 3.4, 1.4 + (k % 2) * 1.3 + hop, Math.sin(a) * 3.4));
        }
    }

    private static void beat(Finishers.Scene s, List<TextDisplay> words, int beat, ItemStack[] loot, boolean bonus) {
        Location c = s.chest();
        int col = beat % 4;
        s.shockRing(c.clone().add(0, -0.9, 0), 1.6 + (beat % 4) * 0.9, Particle.END_ROD, DUST[col]);
        if (bonus) s.shockRing(c.clone().add(0, 0.6, 0), 4.6 - (beat % 4) * 0.9, Particle.FIREWORK, DUST[(col + 2) % 4]);
        s.w.spawnParticle(Particle.ITEM, c.clone().add(0, 0.6, 0), bonus ? 26 : 14, 0.3, 0.3, 0.3, 0.28, loot[beat % loot.length]);
        for (int k = 0; k < words.size(); k++) {
            if (words.get(k).isValid()) words.get(k).text(word(POPS[(beat + k) % POPS.length], beat + k));
        }
        if (bonus && beat % 2 == 1) s.impact("air_hit");
    }

    private static void rankUp(Finishers.Scene s, int rank, ItemStack[] loot) {
        TextColor c = NEON[rank % 4];
        s.neonFlash(rank == RANKS.length - 1 ? "RANK: PSYCHO" : "RANK " + RANKS[rank], RANK_SUBS[rank], c, 700);
        if (s.hype != null) s.hype.name(Component.text("HYPE  //  RANK " + RANKS[rank], c, TextDecoration.BOLD));
        s.impact("rankup");
        s.glitchWhip(12f, 5f);
        jackpot(s, loot, 1 + rank / 3);
    }

    private static void jackpot(Finishers.Scene s, ItemStack[] loot, int size) {
        Location c = s.chest();
        s.neonBurst(c, 2.6 + size * 0.4);
        s.w.spawnParticle(Particle.TOTEM_OF_UNDYING, c, 40 * size, 0.5, 0.7, 0.5, 0.55);
        for (ItemStack it : loot) s.w.spawnParticle(Particle.ITEM, c.clone().add(0, 1, 0), 18 * size, 0.3, 0.3, 0.3, 0.4, it);
    }

    private static Component word(String text, int color) {
        return Component.text(text, NEON[Math.floorMod(color, 4)], TextDecoration.BOLD);
    }
}
