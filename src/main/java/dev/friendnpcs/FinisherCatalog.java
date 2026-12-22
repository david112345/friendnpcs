package dev.friendnpcs;

import dev.friendnpcs.ExecutionMusic.DropStyle;
import dev.friendnpcs.ExecutionMusic.Style;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Bee;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Vex;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * All 21 full 15-second (300-tick) psycho-pop scripted finisher choreographies (3 distinct scenes per NPC):
 *   0-44t:   Mandatory 8-bit GAME OVER arcade intro, title card, neon bursts & confetti spiral
 *   44-124t: Act 1 signature escalation / first dimension or sky launch
 *   124-206t: Act 2 intensify + buzzer fake-out or second realm hop
 *   206-276t: Act 3 overdrive climax + confetti spirals + rapid glitch whips
 *   (276t:    {@link FinisherFever} goes here and pushes everything below back by its length)
 *   276-298t: Act 4 breath-hold silence + tension riser + final punchline
 *   300t:    Sudden dead-stop music drop & lethal SONIC_BOOM kill
 */
final class FinisherCatalog {

    record Variant(String id, Style style, DropStyle dropStyle, Consumer<Finishers.Scene> play) {}

    private static final List<Variant> LUKE = List.of(
            new Variant("lag_switch", Style.PACKET_LOSS, DropStyle.GLITCH_CRASH, FinisherCatalog::lukeLagSwitch),
            new Variant("server_crash", Style.CRASH_DUMP, DropStyle.GLITCH_CRASH, FinisherCatalog::lukeServerCrash),
            new Variant("aerial_clip", Style.NO_CLIP, DropStyle.MACE_THUNDER, FinisherCatalog::lukeAerialClip)
    );
    private static final List<Variant> ALEX = List.of(
            new Variant("jackpot", Style.HOUSE_EDGE, DropStyle.HOLLOW_BELL, FinisherCatalog::alexJackpot),
            new Variant("hell_express", Style.HELL_EXPRESS, DropStyle.PORTAL_IMPLOSION, FinisherCatalog::alexHellExpress),
            new Variant("winning_streak", Style.REPO_MAN, DropStyle.PIANO_SLAM, FinisherCatalog::alexWinningStreak)
    );
    private static final List<Variant> DEREK = List.of(
            new Variant("exes_swarm", Style.GROUP_CHAT, DropStyle.HOLLOW_BELL, FinisherCatalog::derekExesSwarm),
            new Variant("mustang_launch", Style.REDLINE, DropStyle.MACE_THUNDER, FinisherCatalog::derekMustangLaunch),
            new Variant("heartbreak_rift", Style.LEFT_ON_READ, DropStyle.GLITCH_CRASH, FinisherCatalog::derekHeartbreakRift)
    );
    private static final List<Variant> COOPER = List.of(
            new Variant("tornado", Style.TWISTER, DropStyle.HOLLOW_BELL, FinisherCatalog::cooperTornado),
            new Variant("tractor_orbit", Style.TRACTOR_STOMP, DropStyle.MACE_THUNDER, FinisherCatalog::cooperTractorOrbit),
            new Variant("nether_barn", Style.BARN_WALTZ, DropStyle.PIANO_SLAM, FinisherCatalog::cooperNetherBarn)
    );
    private static final List<Variant> LANDON = List.of(
            new Variant("dont_turn_around", Style.SLUDGE, DropStyle.BREAKDOWN, FinisherCatalog::landonDontTurnAround),
            new Variant("doomscroll_void", Style.DJENT, DropStyle.BREAKDOWN, FinisherCatalog::landonDoomscrollVoid),
            new Variant("cloud_nine", Style.THRASH, DropStyle.BREAKDOWN, FinisherCatalog::landonCloudNine)
    );
    private static final List<Variant> HONEY = List.of(
            new Variant("royal_harvest", Style.ROYAL_JELLY, DropStyle.HOLLOW_BELL, FinisherCatalog::honeyRoyalHarvest),
            new Variant("hive_ascension", Style.QUEEN_BEE, DropStyle.PIANO_SLAM, FinisherCatalog::honeyHiveAscension),
            new Variant("nether_nectar", Style.SLOW_NECTAR, DropStyle.PORTAL_IMPLOSION, FinisherCatalog::honeyNetherNectar)
    );
    private static final List<Variant> PIG = List.of(
            new Variant("one_rep_max", Style.ONE_REP_MAX, DropStyle.MACE_THUNDER, FinisherCatalog::pigOneRepMax),
            new Variant("sky_superset", Style.SKY_SUPERSET, DropStyle.MACE_THUNDER, FinisherCatalog::pigSkySuperset),
            new Variant("multiverse_bench", Style.DROP_SET, DropStyle.MACE_THUNDER, FinisherCatalog::pigMultiverseBench)
    );

    private FinisherCatalog() {}

    static List<Variant> forFriend(String id) {
        return switch (id) {
            case "luke" -> LUKE;
            case "alex" -> ALEX;
            case "derek" -> DEREK;
            case "cooper" -> COOPER;
            case HoneyKeeper.ID -> HONEY;
            case JackedPig.ID -> PIG;
            default -> LANDON;
        };
    }

    static List<String> variantIds(String id) {
        List<String> out = new ArrayList<>();
        for (Variant v : forFriend(id)) out.add(v.id());
        return out;
    }

    // ================================================================ LUKE (3)

    private static void lukeLagSwitch(Finishers.Scene s) {
        s.psychoIntro("LAG SWITCH: ON", "ping: 999ms  //  NO MERCY", Finishers.Scene.HOT_PINK, "Luke has been found guilty!");
        s.hold();
        Mannequin luke = s.phantom(s.ring(4.2, 0, 1.0), s.f.nameComponent(), s.f.look());
        // Act 1 (44..119)
        s.every(44, 5, 16, i -> {
            Location from = luke.getLocation();
            Location to = s.ring(ThreadLocalRandom.current().nextDouble(2.5, 4.5),
                    ThreadLocalRandom.current().nextDouble(0, Math.PI * 2), ThreadLocalRandom.current().nextDouble(0.2, 2.2));
            if (i % 2 == 0) {
                Mannequin ghost = s.phantom(from, Component.empty(), s.f.look());
                ghost.setCustomNameVisible(false);
                ghost.setGlowing(true);
                s.after(6L, ghost::remove);
            }
            s.w.spawnParticle(Particle.PORTAL, from.clone().add(0, 1, 0), 22, 0.3, 0.8, 0.3, 0.5);
            luke.teleport(s.facing(to));
            s.w.spawnParticle(Particle.REVERSE_PORTAL, to.clone().add(0, 1, 0), 22, 0.3, 0.8, 0.3, 0.05);
            s.sound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f + i * 0.05f);
            s.snap(luke, 4); // every blink, wherever he comes out
            s.actionBar("ping: " + (400 + i * 60) + "ms  \u2582\u2581\u2581\u2581", Finishers.Scene.HOT_PINK);
            if (i % 3 == 2) s.glitchWhip(35f, 10f);
        });
        // Act 2 (126..198)
        List<Mannequin> four = new ArrayList<>();
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonBurst(s.chest(), 2.8);
            s.neonFlash("PACKET LOSS 99%", "don't blame the wifi", Finishers.Scene.NEON_CYAN, 950);
            luke.remove();
            for (int k = 0; k < 4; k++) {
                Location at = s.facing(s.ring(5.0, k * Math.PI / 2, 1.2));
                four.add(s.phantom(at, s.f.nameComponent(), s.f.look()));
                s.w.spawnParticle(Particle.REVERSE_PORTAL, at.clone().add(0, 1, 0), 28, 0.3, 0.8, 0.3, 0.05);
            }
            s.impact("glass");
        });
        s.every(130, 4, 18, i -> {
            for (int k = 0; k < four.size(); k++) {
                double a = i * 0.32 + k * Math.PI / 2;
                four.get(k).teleport(s.facing(s.ring(4.8 - i * 0.05, a, 1.2 + Math.sin(i * 0.5 + k) * 0.6)));
            }
            s.confettiSpiral(s.chest(), i);
            s.actionBar("RUBBER-BAND #" + (i + 1) + "  //  LOSS 99%", Finishers.Scene.NEON_CYAN);
            if (i % 4 == 3) s.glitchWhip(28f, 8f);
        });
        // Act 3 (206..270)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonBurst(s.chest(), 3.4);
            s.neonFlash("360 NO-SCOPE", "FINAL ROUND", Finishers.Scene.ACID_YELLOW, 900);
        });
        s.every(208, 2, 32, i -> {
            double r = Math.max(2.0, 3.9 - i * 0.06);
            for (int k = 0; k < four.size(); k++) {
                double a = i * 0.45 + k * Math.PI / 2;
                four.get(k).teleport(s.facing(s.ring(r, a, 1.4 + Math.cos(i * 0.4 + k) * 0.5)));
            }
            s.confettiSpiral(s.chest(), i + 20);
            if (i % 6 == 0) {
                s.glitchWhip(28f, 12f);
                s.impact("air_hit");
            }
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("360.");
        });
        s.after(294L, () -> {
            s.sayFriend("no scope.");
            for (Mannequin m : four) s.beam(m.getLocation().add(0, 1.5, 0), s.chest(), Particle.ELECTRIC_SPARK);
            s.impact("air_hit");
        });
        s.after(300L, () -> {
            s.neonBurst(s.chest(), 3.6);
            s.impact("slam");
            s.kill(" got 360 no-scoped by Luke");
        });
    }

    private static void lukeServerCrash(Finishers.Scene s) {
        s.psychoIntro("PACKET LOSS", "java.lang.SkillIssueException", Finishers.Scene.NEON_CYAN, "Time for Luke's punishment!");
        s.hold();
        // Act 1 (44..121): End server shard
        s.after(44L, () -> {
            Location endBase = s.enterRift(World.Environment.THE_END, Material.PURPUR_BLOCK, Material.OBSIDIAN, Particle.ELECTRIC_SPARK);
            s.sayFriend("lagged you straight into chunk 0,0.");
            List<Mannequin> clones = new ArrayList<>();
            for (int k = 0; k < 3; k++) {
                clones.add(s.phantom(s.ring(4.5, k * Math.PI * 2 / 3.0, 2.2), s.f.nameComponent(), s.f.look()));
            }
            s.every(2, 1, 76, i -> {
                s.suspendAt(endBase.clone().add(0, 2.5 + Math.sin(i * 0.35) * 1.4, 0));
                for (int k = 0; k < clones.size(); k++) {
                    double a = i * 0.22 + k * Math.PI * 2 / 3.0;
                    clones.get(k).teleport(s.facing(endBase.clone().add(Math.cos(a) * 3.8, 2.8 + Math.cos(i * 0.25 + k), Math.sin(a) * 3.8)));
                }
                if (i % 4 == 0) s.confettiSpiral(s.chest(), i);
                if (i % 14 == 0) {
                    s.slashArc(s.chest(), 2.4, i * 0.7, Particle.ELECTRIC_SPARK);
                    s.impact("air_hit");
                    s.actionBar("DESYNC #" + (i / 14 + 1) + " // packet dropped", Finishers.Scene.NEON_CYAN);
                }
            });
        });
        // Act 2 (126..198): Nether overheated GPU core
        s.after(126L, () -> {
            s.intensify();
            Location nethBase = s.enterRift(World.Environment.NETHER, Material.MAGMA_BLOCK, Material.REDSTONE_BLOCK, Particle.SOUL_FIRE_FLAME);
            s.impact("buzzer");
            s.neonFlash("GPU: 99\u00b0C", "BLUE SCREEN IMMINENT", Finishers.Scene.HOT_PINK, 950);
            s.sayFriend("bro my GPU is hitting 99\u00b0C.");
            Mannequin big = s.phantomScaled(nethBase.clone().add(0, 1.5, -3.5), s.f.nameComponent(), s.f.look(), 1.9);
            s.every(2, 2, 36, i -> {
                s.suspendAt(nethBase.clone().add(0, 1.8 + Math.sin(i * 0.28) * 1.0, 0));
                s.shockRing(s.chest(), 1.4 + (i % 8) * 0.35, Particle.FLAME, Finishers.Scene.DUST_PINK);
                s.confettiSpiral(s.chest(), i);
                big.teleport(s.facing(nethBase.clone().add(Math.sin(i * 0.45) * 2.6, 2.0, -3.0)));
                if (i % 6 == 0) {
                    s.impact("slash");
                    s.glitchWhip(22f, 10f);
                }
            });
        });
        // Act 3 (206..273): Overworld sky reconnect
        Location[] skyRef = new Location[1];
        s.after(206L, () -> {
            s.overdrive();
            s.returnToOrigin(0.0);
            Location sky = s.enterSkyStage(22);
            skyRef[0] = sky;
            s.impact("confetti");
            s.neonFlash("RECONNECTING...", "FATAL CRASH", Finishers.Scene.ACID_YELLOW, 900);
            s.neonBurst(sky.clone().add(0, 18, 0), 3.2);
            s.every(2, 1, 66, i -> {
                double y = 18.0 + Math.sin(i * 0.22) * 2.0;
                s.suspendAt(sky.clone().add(0, y, 0));
                if (i % 3 == 0) s.confettiSpiral(s.chest(), i);
                if (i % 10 == 0) {
                    s.neonBurst(s.chest(), 2.2);
                    s.glitchWhip(26f, 10f);
                    s.impact("air_hit");
                }
            });
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("reconnecting...");
        });
        s.every(282, 1, 16, i -> {
            Location sky = skyRef[0] != null ? skyRef[0] : s.anchor;
            double y = 18.0 * (1.0 - (i + 1) / 16.0);
            s.suspendAt(sky.clone().add(0, Math.max(0.2, y), 0));
            s.w.spawnParticle(Particle.REVERSE_PORTAL, s.victim.getLocation(), 8, 0.3, 0.4, 0.3, 0.05);
        });
        s.after(300L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.4, 0.2, 0.4, 0);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.6);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 4.4, Particle.ELECTRIC_SPARK, Finishers.Scene.DUST_CYAN);
            s.impact("slam");
            s.kill(" disconnected from reality (Luke threw them through the server shards)");
        });
    }

    private static void lukeAerialClip(Finishers.Scene s) {
        s.psychoIntro("MOM GET THE CAMERA", "skybox trickshot montage", Finishers.Scene.ACID_YELLOW, "Lights! Camera! Elimination!");
        s.hold();
        Location[] baseRef = new Location[1];
        List<Mannequin> four = new ArrayList<>();
        // Act 1 (44..121)
        s.after(44L, () -> {
            Location base = s.enterSkyStage(22);
            baseRef[0] = base;
            s.impact("braaam");
            s.launchUp(1.55);
            Location apex = base.clone().add(0, 16, 0);
            for (int k = 0; k < 4; k++) {
                four.add(s.phantom(apex.clone().add(Math.cos(k * Math.PI / 2) * 5.0, 2.0, Math.sin(k * Math.PI / 2) * 5.0),
                        s.f.nameComponent(), s.f.look()));
            }
            s.every(2, 1, 74, i -> {
                double y = i < 12 ? 2.0 + i * 1.15 : 16.0 + Math.sin(i * 0.25) * 0.8;
                Location cur = base.clone().add(0, y, 0);
                s.suspendAt(cur);
                for (int k = 0; k < four.size(); k++) {
                    double a = i * 0.14 + k * Math.PI / 2;
                    four.get(k).teleport(s.facing(cur.clone().add(Math.cos(a) * 4.8, 1.5 + Math.cos(i * 0.25 + k), Math.sin(a) * 4.8)));
                }
                if (i % 12 == 0) {
                    s.slashArc(s.chest(), 2.5, i * 0.5, Particle.CRIT);
                    s.impact("air_hit");
                }
            });
        });
        // Act 2 (126..201)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("HITMARKER x9", "WAIT \u2014 FAKEOUT!", Finishers.Scene.HOT_PINK, 950);
            s.neonBurst(s.chest(), 2.8);
        });
        s.every(130, 1, 72, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            Location cur = base.clone().add(0, 16.5 + Math.sin(i * 0.35) * 3.5, 0);
            s.suspendAt(cur);
            for (int k = 0; k < four.size(); k++) {
                double a = i * 0.22 + k * Math.PI / 2;
                four.get(k).teleport(s.facing(cur.clone().add(Math.cos(a) * 3.6, Math.sin(i * 0.3 + k), Math.sin(a) * 3.6)));
            }
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i);
            if (i % 10 == 0) {
                s.slashArc(s.chest(), 2.8, i * 0.7, Particle.END_ROD);
                s.impact("air_hit");
                s.glitchWhip(24f, 10f);
            }
        });
        // Act 3 (206..270)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("cheer");
            s.neonFlash("CLIP IT!!", "SUB TO LUKE", Finishers.Scene.NEON_CYAN, 900);
        });
        s.every(208, 2, 32, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            Location cur = base.clone().add(0, 16.0 + Math.sin(i * 0.4) * 1.2, 0);
            s.suspendAt(cur);
            double r = Math.max(2.2, 4.4 - i * 0.07);
            for (int k = 0; k < four.size(); k++) {
                double a = i * 0.35 + k * Math.PI / 2;
                four.get(k).teleport(s.facing(cur.clone().add(Math.cos(a) * r, 1.0, Math.sin(a) * r)));
            }
            s.confettiSpiral(s.chest(), i + 15);
            if (i % 6 == 0) s.neonBurst(s.chest(), 2.0);
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("clip it.");
            for (Mannequin m : four) s.beam(m.getLocation().add(0, 1.5, 0), s.chest(), Particle.END_ROD);
        });
        s.every(286, 1, 12, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            double y = 16.0 * (1.0 - (i + 1) / 12.0);
            s.suspendAt(base.clone().add(0, Math.max(0.2, y), 0));
            s.w.spawnParticle(Particle.GUST, s.victim.getLocation(), 2, 0.2, 0.2, 0.2, 0);
        });
        s.after(300L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.5, 0.3, 0.5, 0);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.6);
            s.shockRing(s.anchor.clone().add(0, 0.2, 0), 4.6, Particle.END_ROD, Finishers.Scene.DUST_YELLOW);
            s.impact("slam");
            s.kill(" became the highlight reel of Luke's aerial montage");
        });
    }

    // ================================================================ ALEX (3)

    private static void alexJackpot(Finishers.Scene s) {
        s.psychoIntro("\ud83c\udfb0  ALL IN  \ud83c\udfb0", "the house always wins", Finishers.Scene.TOXIC_LIME, "Alex hits the big button!");
        s.hold();
        List<String> names = s.pluginRef.friends().get("alex") instanceof dev.friendnpcs.friends.Alex a ? a.crewNames() : List.of();
        int n = 9;
        s.every(44, 5, n, i -> {
            Location at = s.facing(s.ring(6.0, i * Math.PI * 2 / n, 0));
            String name = names.isEmpty() ? "" : names.get(i % names.size());
            Mannequin girl = s.phantom(at, Component.text(name, NamedTextColor.LIGHT_PURPLE), NpcBody.Skin.of(null, "girl" + (1 + i % 3)));
            girl.setCustomNameVisible(!name.isEmpty());
            s.w.spawnParticle(Particle.REVERSE_PORTAL, at.clone().add(0, 1, 0), 20, 0.3, 0.8, 0.3, 0.05);
            s.sound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1.6f);
        });
        List<ItemDisplay> tins = spawnZynRing(s, 8);
        String[] reel = {"7", "\ud83c\udf52", "Zyn", "BAR", "\ud83d\udc8e", "\ud83d\udd14"};
        double[] angle = {0};
        // Act 1 (44..123)
        s.every(44, 1, 80, i -> {
            angle[0] += 0.06 + i * 0.002;
            double r = 4.2 - i * 0.012;
            for (int k = 0; k < tins.size(); k++) {
                double a = angle[0] + k * Math.PI / 4;
                tins.get(k).teleport(s.anchor.clone().add(Math.cos(a) * r, 1.1 + Math.sin(a * 2) * 0.3, Math.sin(a) * r));
            }
            if (i % Math.max(2, 6 - i / 20) == 0) s.sound(s.anchor, Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 0.85f + i * 0.01f);
            if (i % 3 == 0) {
                ThreadLocalRandom r2 = ThreadLocalRandom.current();
                s.actionBar("[ " + reel[r2.nextInt(reel.length)] + " | " + reel[r2.nextInt(reel.length)]
                        + " | " + reel[r2.nextInt(reel.length)] + " ]", Finishers.Scene.ACID_YELLOW);
            }
        });
        // Act 2 (126..201)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("\ud83c\udf52 | \ud83c\udf52 | 7", "SO CLOSE!! SPIN AGAIN!!", Finishers.Scene.ACID_YELLOW, 950);
            s.actionBar("[ \ud83c\udf52 | \ud83c\udf52 | 7 ]  FREE RESPIN!", Finishers.Scene.HOT_PINK);
            s.neonBurst(s.chest(), 2.8);
        });
        s.every(130, 1, 72, i -> {
            angle[0] += 0.16 + i * 0.003;
            double r = Math.max(2.6, 3.3 - i * 0.009);
            for (int k = 0; k < tins.size(); k++) {
                double a = angle[0] + k * Math.PI / 4;
                tins.get(k).teleport(s.anchor.clone().add(Math.cos(a) * r, 1.2 + Math.sin(a * 3) * 0.45, Math.sin(a) * r));
            }
            if (i % 2 == 0) s.sound(s.anchor, Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.3f + (i % 6) * 0.1f);
            if (i % 4 == 0) s.confettiSpiral(s.chest(), i);
        });
        // Act 3 (206..273)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("cheer");
            s.neonFlash("JACKPOT!!", "(for Alex)", Finishers.Scene.TOXIC_LIME, 950);
            s.neonBurst(s.chest(), 3.6);
            s.phantomScaled(s.facing(s.inFront(1.8)), s.f.nameComponent(), s.f.look(), 1.35);
        });
        s.every(208, 1, 66, i -> {
            angle[0] += 0.28;
            double r = Math.max(1.4, 2.6 - i * 0.015);
            for (int k = 0; k < tins.size(); k++) {
                double a = angle[0] + k * Math.PI / 4;
                tins.get(k).teleport(s.anchor.clone().add(Math.cos(a) * r, 1.1 + Math.cos(a * 2) * 0.5, Math.sin(a) * r));
            }
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 18);
            if (i % 12 == 0) s.glitchWhip(22f, 8f);
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.actionBar("[ 7 | 7 | 7 ]  JACKPOT", Finishers.Scene.TOXIC_LIME);
            s.sayFriend("cash out.");
        });
        s.every(288, 1, 10, i -> {
            for (ItemDisplay d : tins) {
                d.teleport(d.getLocation().add(s.chest().toVector().subtract(d.getLocation().toVector()).multiply(0.4)));
            }
        });
        s.after(300L, () -> {
            s.w.spawnParticle(Particle.HAPPY_VILLAGER, s.chest(), 70, 0.8, 0.8, 0.8);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.chest(), 1);
            s.neonBurst(s.chest(), 3.6);
            s.impact("slam");
            s.kill(" hit Alex's jackpot");
        });
    }

    private static void alexHellExpress(Finishers.Scene s) {
        s.psychoIntro("REPOSSESSED", "across every realm", Finishers.Scene.HOT_PINK, "The house collects in Hell!");
        s.hold();
        // Act 1 (44..121): Nether collections
        s.after(44L, () -> {
            Location neth = s.enterRift(World.Environment.NETHER, Material.GOLD_BLOCK, Material.NETHER_BRICKS, Particle.FLAME);
            s.sayFriend("welcome to collections.");
            List<Vex> girls = new ArrayList<>();
            for (int k = 0; k < 3; k++) {
                int idx = k + 1;
                Vex v = s.w.spawn(s.ring(4.2, k * Math.PI * 2 / 3.0, 2.2), Vex.class, x -> {
                    x.setAI(false);
                    x.setGravity(false);
                    x.setInvulnerable(true);
                    x.setCharging(true);
                    x.customName(Component.text("Vex #" + idx, NamedTextColor.LIGHT_PURPLE));
                    x.setCustomNameVisible(true);
                });
                s.own(v);
                girls.add(v);
            }
            s.every(2, 1, 76, i -> {
                s.suspendAt(neth.clone().add(0, 1.4 + Math.sin(i * 0.25) * 0.8, 0));
                for (int k = 0; k < girls.size(); k++) {
                    double a = i * 0.18 + k * Math.PI * 2 / 3.0;
                    girls.get(k).teleport(s.facing(neth.clone().add(Math.cos(a) * 3.4, 2.0 + Math.cos(i * 0.3 + k), Math.sin(a) * 3.4)));
                }
                if (i % 14 == 0) {
                    s.shockRing(s.chest(), 2.8, Particle.FLAME, Finishers.Scene.DUST_YELLOW);
                    s.impact("slash");
                }
            });
        });
        // Act 2 (126..201): End double-or-nothing
        s.after(126L, () -> {
            s.intensify();
            Location end = s.enterRift(World.Environment.THE_END, Material.EMERALD_BLOCK, Material.OBSIDIAN, Particle.SCULK_SOUL);
            s.impact("buzzer");
            s.neonFlash("DOUBLE OR NOTHING", "NO ESCAPE", Finishers.Scene.TOXIC_LIME, 950);
            s.phantomScaled(end.clone().add(0, 2.5, -3.5), s.f.nameComponent(), s.f.look(), 2.1);
            s.every(2, 1, 74, i -> {
                s.suspendAt(end.clone().add(0, 2.0 + Math.sin(i * 0.28) * 1.1, 0));
                if (i % 3 == 0) s.confettiSpiral(s.chest(), i);
                if (i % 8 == 0) s.portalRing(s.chest(), new Vector(0, 1, 0), 3.2 - (i % 16) * 0.1, Particle.REVERSE_PORTAL, Finishers.Scene.DUST_LIME);
            });
        });
        // Act 3 (206..273): Back to Nether liquidated vortex
        s.after(206L, () -> {
            s.overdrive();
            Location neth2 = s.enterRift(World.Environment.NETHER, Material.MAGMA_BLOCK, Material.GOLD_BLOCK, Particle.SOUL_FIRE_FLAME);
            s.impact("confetti");
            s.neonFlash("LIQUIDATED", "BANKRUPT!!", Finishers.Scene.ACID_YELLOW, 900);
            List<Vex> girls = new ArrayList<>();
            for (int k = 0; k < 3; k++) {
                int idx = k + 1;
                Vex v = s.w.spawn(s.ring(3.6, k * Math.PI * 2 / 3.0, 1.8), Vex.class, x -> {
                    x.setAI(false);
                    x.setGravity(false);
                    x.setInvulnerable(true);
                    x.setCharging(true);
                    x.customName(Component.text("Vex #" + idx, NamedTextColor.LIGHT_PURPLE));
                    x.setCustomNameVisible(true);
                });
                s.own(v);
                girls.add(v);
            }
            s.every(2, 1, 66, i -> {
                s.suspendAt(neth2.clone().add(0, 1.6 + Math.sin(i * 0.35) * 0.9, 0));
                for (int k = 0; k < girls.size(); k++) {
                    double a = i * 0.32 + k * Math.PI * 2 / 3.0;
                    double r = Math.max(1.5, 3.6 - i * 0.03);
                    girls.get(k).teleport(s.facing(neth2.clone().add(Math.cos(a) * r, 1.8, Math.sin(a) * r)));
                }
                if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 12);
                if (i % 12 == 0) s.glitchWhip(26f, 10f);
            });
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("DOUBLE OR NOTHING!");
        });
        s.after(300L, () -> {
            s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.5, 0.3, 0.5, 0);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.6);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 4.6, Particle.SOUL_FIRE_FLAME, Finishers.Scene.DUST_PINK);
            s.impact("slam");
            s.kill(" got liquidated by Alex across Hell and the End");
        });
    }

    /** He won't let you up while you're winning, and he's thrilled for you: you can't lose. It's your own hearts you're winning. */
    private static void alexWinningStreak(Finishers.Scene s) {
        s.psychoIntro("WINNING STREAK", "can't stop now", Finishers.Scene.TOXIC_LIME, "Alex pulls out a chair!");
        s.hold();
        CardTable[] ref = new CardTable[1];
        // Act 1 (44..121): you, him, a lamp
        s.after(44L, () -> {
            s.releaseHold();
            ref[0] = new CardTable(s);
            ref[0].lay();
            s.sayFriend("I topped you up. on me.");
        });
        s.every(45, 1, 229, i -> ref[0].tick(i));
        s.every(46, 6, (252 + s.gap) / 6, i -> ref[0].hearts()); // healing would give the game away
        s.after(62L, () -> ref[0].hand(3));
        s.after(82L, () -> s.sayFriend("twenty-one! look at you!"));
        s.after(96L, () -> ref[0].hand(3));
        s.after(114L, () -> s.sayFriend("again? yeah. again."));
        // Act 2 (126..201): the lamp flickers, and the other chairs aren't empty any more
        s.after(122L, () -> ref[0].lamp(false));
        s.after(126L, () -> {
            s.intensify();
            ref[0].lamp(true);
            ref[0].company();
            s.neonFlash("ON A HEATER", "these three never lost either", Finishers.Scene.ACID_YELLOW, 950);
        });
        for (long at : new long[]{146, 165, 184}) s.after(at, () -> ref[0].hand(2));
        s.after(172L, () -> s.sayFriend("don't stop now. you're HOT."));
        s.after(202L, () -> ref[0].lamp(false));
        // Act 3 (206..273)
        s.after(206L, () -> {
            s.overdrive();
            ref[0].lamp(true);
            ref[0].stare();
            s.neonFlash("YOU CAN'T LOSE", "so why stop", Finishers.Scene.HOT_PINK, 900);
        });
        for (long at : new long[]{218, 232, 245, 257}) s.after(at, () -> ref[0].hand(1));
        s.after(250L, () -> s.sayFriend("one more hand."));
        s.after(273L, () -> {
            ref[0].lamp(false);
            ref[0].fold();
        });
        // Act 4 (276..300): no bang. You win, and he turns the light off
        s.after(276L, () -> {
            s.silence(24);
            s.settle(ref[0].seat);
            ref[0].lay();
            ref[0].lean();
            ref[0].hand(2);
            s.sayFriend("last one. I swear.");
        });
        s.every(277, 1, 23, i -> ref[0].tick(i));
        s.after(298L, () -> ref[0].lamp(false));
        s.after(300L, () -> s.kill(" beat Alex ten hands in a row"));
    }

    /** Alex's card table: a lamp, a chair that won't let go of you, and the people who sat down before you did. */
    private static final class CardTable {
        private static final int HEARTS = 10;
        private static final double MID = 1.9; // how far the middle of the table is from your chair
        private static final String[] WINNERS = {"Dave (up 412)", "Tonya (up 97)", "Big Steve (up 1,806)"};
        private static final int[] CHAIRS = {62, -62, 116, -116};

        final Finishers.Scene s;
        final Location seat;
        private final FinisherEncore.Bit b;
        private final List<BlockDisplay> chair = new ArrayList<>();
        private final List<Mannequin> others = new ArrayList<>();
        private final List<TextDisplay> cards = new ArrayList<>();
        private TextDisplay exit;
        private int won, dragged = -100, stared;

        CardTable(Finishers.Scene s) {
            this.s = s;
            seat = s.anchor.clone();
            seat.setYaw(s.victim.getLocation().getYaw());
            seat.setPitch(0);
            b = new FinisherEncore.Bit(s, seat);
            s.settle(seat);
        }

        private static float rnd(double from, double to) {
            return (float) ThreadLocalRandom.current().nextDouble(from, to);
        }

        private BlockDisplay box(Location l, Material m, double x, double y, double z, double sx, double sy, double sz) {
            return b.block(l, m, new Vector3f((float) (x - sx / 2), (float) y, (float) (z - sz / 2)), new Vector3f((float) sx, (float) sy, (float) sz));
        }

        /** Round the table: 0 is Alex's side, 180 is yours. */
        private Location round(double angle, double r) {
            double a = Math.toRadians(angle);
            Location l = b.at(MID + Math.cos(a) * r, Math.sin(a) * r, 0);
            l.setDirection(b.at(MID, 0, 0).toVector().subtract(l.toVector()));
            return l;
        }

        /** Everything on it, with whatever you've won so far. */
        void lay() {
            Location mid = b.at(MID, 0, 0);
            for (int k = 0; k < 4; k++) { // four planks across each other make it eight-sided
                BlockDisplay rim = box(mid, Material.DARK_OAK_PLANKS, 0, 0.74 + k * 0.004, 0, 1.37, 0.12, 3.3);
                BlockDisplay felt = box(mid, Material.GREEN_WOOL, 0, 0.8 + k * 0.004, 0, 1.24, 0.1, 3);
                rim.setRotation(seat.getYaw() + k * 45, 0);
                felt.setRotation(seat.getYaw() + k * 45, 0);
            }
            box(mid, Material.DARK_OAK_LOG, 0, 0, 0, 0.5, 0.8, 0.5);
            box(mid, Material.BLACK_CONCRETE, 0, 3.55, 0, 0.06, 5, 0.06);
            for (int k = 0; k < 3; k++) box(mid, Material.GREEN_TERRACOTTA, 0, 3.1 + k * 0.15, 0, 1.5 - k * 0.45, 0.15, 1.5 - k * 0.45);
            box(mid, Material.SHROOMLIGHT, 0, 2.94, 0, 0.5, 0.2, 0.5);
            chair.clear();
            chair.addAll(stool(seat));
            for (int k = 0; k < WINNERS.length; k++) pile(round(CHAIRS[k], 1.05));
            s.phantomScaled(b.at(MID + 2.3, 0, 0), s.f.nameComponent(), s.f.look(), 1.25);
            box(b.at(-6, 0, 0), Material.POLISHED_BLACKSTONE, 0, 0, 0, 1.8, 2.7, 0.2);
            box(b.at(-6, 0, 0), Material.IRON_BLOCK, 0, 0, 0, 1.3, 2.4, 0.3);
            exit = b.text(b.at(-5.8, 0, 2.9), stared > 5 ? "MORE TABLES" : "EXIT", Finishers.Scene.TOXIC_LIME, 1.6f);
            for (int k = 0; k < won; k++) heart(slot(k), 1);
            s.sound(seat, Sound.BLOCK_LEVER_CLICK, 2f, 1.4f);
            s.sound(seat, Sound.BLOCK_WOODEN_DOOR_CLOSE, 1.4f, 0.6f);
        }

        private List<BlockDisplay> stool(Location at) {
            List<BlockDisplay> out = List.of(box(at, Material.DARK_OAK_PLANKS, 0, 0.42, 0, 0.7, 0.1, 0.7),
                    box(at, Material.DARK_OAK_PLANKS, 0, 0.42, -0.36, 0.7, 1.05, 0.08),
                    box(at, Material.RED_WOOL, 0, 0.5, 0, 0.6, 0.06, 0.6),
                    box(at, Material.DARK_OAK_LOG, 0, 0, 0, 0.14, 0.42, 0.14));
            for (BlockDisplay d : out) d.setRotation(at.getYaw(), 0);
            return out;
        }

        private void pile(Location at) {
            for (int k = 0; k < 3; k++) {
                box(at, k % 2 == 0 ? Material.RED_CONCRETE : Material.GOLD_BLOCK, k * 0.22 - 0.22, 0.9, rnd(-0.1, 0.1), 0.18, rnd(0.12, 0.7), 0.18);
            }
        }

        private TextDisplay heart(Location at, float size) {
            TextDisplay h = b.text(at, "\u2764", NamedTextColor.RED, size);
            h.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            return h;
        }

        /** Where the hearts you've won end up: two rows on the felt, in front of your cards. */
        private Location slot(int n) {
            return b.at(1.45 + n / 5 * 0.32, (n % 5 - 2) * 0.27, 0.93);
        }

        void lamp(boolean on) {
            s.sound(seat, Sound.BLOCK_LEVER_CLICK, 2f, on ? 1.4f : 0.6f);
            for (Entity e : b.props) if (e instanceof Display d && d != exit) d.setBrightness(new Display.Brightness(on ? 15 : 1, on ? 15 : 1));
            if (!on) s.victim.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 12, 0, false, false));
        }

        void fold() {
            for (Entity e : s.owned) e.remove();
            s.owned.clear();
            b.props.clear();
            others.clear();
            cards.clear();
        }

        /** They all won too. */
        void company() {
            for (int k = 0; k < CHAIRS.length; k++) {
                Location at = round(CHAIRS[k], 2.35);
                stool(at);
                if (k == WINNERS.length) {
                    b.text(at.clone().add(0, 1.7, 0), "RESERVED", Finishers.Scene.TOXIC_LIME, 0.8f);
                    continue;
                }
                Mannequin m = winner(k, at);
                m.teleport(at);
                ItemDisplay sit = s.w.spawn(at.clone().add(0, 0.6, 0), ItemDisplay.class);
                s.own(sit);
                sit.addPassenger(m);
            }
            s.sound(seat, Sound.ENTITY_SKELETON_AMBIENT, 1.6f, 0.6f);
        }

        private Mannequin winner(int k, Location at) {
            Mannequin m = s.phantom(at, Component.text(WINNERS[k], NamedTextColor.GRAY), NpcBody.Skin.of(null));
            m.getEquipment().setHelmet(new ItemStack(Material.SKELETON_SKULL));
            others.add(m);
            return m;
        }

        /** Now they're watching you instead of their cards. */
        void stare() {
            for (Mannequin m : others) {
                Location l = s.facing(m.getLocation());
                m.setRotation(l.getYaw(), l.getPitch());
            }
            s.sound(seat, Sound.ENTITY_SKELETON_HURT, 1.6f, 0.5f);
        }

        /** The last hand: they've got up to see it, and the empty chair has a name on it. */
        void lean() {
            winner(0, b.at(MID + 2, 1.5, 0));
            winner(1, b.at(MID + 2, -1.5, 0));
            winner(2, b.at(MID + 2.9, 0.9, 0));
            Location at = round(CHAIRS[WINNERS.length], 2.35);
            stool(at);
            b.text(at.clone().add(0, 1.7, 0), s.victim.getName() + " (up " + HEARTS + ")", Finishers.Scene.TOXIC_LIME, 0.8f);
        }

        /** Two cards for you, two for him. Yours always come to twenty-one. {@code beat} is how long he takes over it. */
        void hand(int beat) {
            for (TextDisplay c : cards) c.remove();
            s.owned.removeAll(cards);
            b.props.removeAll(cards);
            cards.clear();
            ThreadLocalRandom r = ThreadLocalRandom.current();
            String[] suits = {"\u2660", "\u2665", "\u2663", "\u2666"};
            String[] ranks = {"A", new String[]{"K", "Q", "J", "10"}[r.nextInt(4)], "" + r.nextInt(2, 10), "" + r.nextInt(2, 10)};
            String[] face = new String[4];
            for (int k = 0; k < 4; k++) {
                Location from = b.at(MID + 1.6, 0, 1.3), to = b.at(k < 2 ? 0.8 : 2.65, k % 2 == 0 ? -0.2 : 0.2, 0.92);
                for (Location l : new Location[]{from, to}) {
                    l.setYaw(seat.getYaw() + 180);
                    l.setPitch(-50);
                }
                face[k] = " " + ranks[k] + " \n" + suits[r.nextInt(4)];
                TextDisplay c = b.text(from, "    \n ", NamedTextColor.WHITE, 0.75f);
                c.setBillboard(Display.Billboard.FIXED);
                c.setShadowed(false);
                c.setBackgroundColor(Color.fromRGB(0xA01020));
                c.setTeleportDuration(3);
                cards.add(c);
                s.after(1, () -> c.teleport(to));
            }
            s.sound(seat, Sound.ITEM_BOOK_PAGE_TURN, 1.6f, 1.6f);
            List<TextDisplay> dealt = List.copyOf(cards);
            s.after(beat * 2L, () -> {
                for (int k = 0; k < 4; k++) {
                    boolean red = face[k].endsWith("\u2665") || face[k].endsWith("\u2666");
                    dealt.get(k).text(Component.text(face[k], red ? NamedTextColor.DARK_RED : NamedTextColor.BLACK, TextDecoration.BOLD));
                    dealt.get(k).setBackgroundColor(Color.fromRGB(0xF4F0E6));
                }
                s.sound(seat, Sound.ITEM_BOOK_PAGE_TURN, 1.8f, 0.8f);
            });
            s.after(beat * 3L, () -> win(beat));
        }

        /** Out of your chest, up past your face, and onto the pile. */
        private void win(int beat) {
            won++;
            hearts();
            s.impact(won % 3 == 0 ? "cheer" : "rankup");
            s.sound(seat, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 1.2f);
            s.neonFlash("YOU WIN", won == 1 ? "+1 heart" : won == 2 ? "+1 heart. one of yours." : won + " for " + won, Finishers.Scene.TOXIC_LIME, 550);
            TextDisplay h = heart(s.victim.getLocation().add(0, 1.1, 0), 2.4f);
            int up = 2 + beat * 2;
            h.setTeleportDuration(up);
            s.after(1, () -> h.teleport(b.at(0.8, 0, 1.75)));
            s.after(up, () -> h.setTeleportDuration(4));
            s.after(up + 1, () -> {
                h.setInterpolationDelay(0);
                h.setInterpolationDuration(4);
                h.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(1), new AxisAngle4f()));
                h.teleport(slot(won - 1));
            });
            s.after(up + 5, () -> s.sound(seat, Sound.BLOCK_DECORATED_POT_HIT, 1.6f, 0.8f + won * 0.08f));
            for (Mannequin m : others) { // a round of applause
                m.swingMainHand();
                s.after(3, m::swingOffHand);
                s.sound(m.getLocation(), Sound.BLOCK_BONE_BLOCK_HIT, 1.2f, rnd(1.2, 1.8));
            }
        }

        /** What's left on their health bar. Only on their screen: nothing really hits them until the end, and it never shows none. */
        void hearts() {
            if (s.player == null) return;
            var most = s.player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
            double full = s.player.isHealthScaled() ? s.player.getHealthScale() : most == null ? 20 : most.getValue();
            s.player.sendHealthUpdate(Math.max(1, full * (HEARTS - won) / HEARTS), s.player.getFoodLevel(), s.player.getSaturation());
        }

        /** Sits you there. Push away from the table and the chair brings you back; look at the way out and it isn't one. */
        void tick(int i) {
            s.suspendAt(seat);
            if (s.player == null) return;
            Location at = s.player.getLocation();
            at.setYaw(seat.getYaw());
            at.setPitch(0);
            for (BlockDisplay d : chair) if (d.isValid()) d.teleport(at);
            if (at.distanceSquared(seat) > 1.2 && i > dragged + 45) {
                dragged = i;
                s.settle(seat);
                s.sound(seat, Sound.BLOCK_BARREL_OPEN, 2f, 0.5f);
                s.sound(seat, Sound.BLOCK_GRINDSTONE_USE, 1.2f, 0.6f);
                String[] l = {"nobody walks off a streak.", "you're up! who leaves when they're up?", "you don't leave on a heater."};
                s.sayFriend(l[ThreadLocalRandom.current().nextInt(l.length)]);
            }
            if (exit == null || !exit.isValid() || stared > 5) return;
            Location eye = s.player.getEyeLocation();
            if (exit.getLocation().toVector().subtract(eye.toVector()).normalize().dot(eye.getDirection()) > 0.93 && ++stared > 5) {
                exit.text(Component.text("MORE TABLES", Finishers.Scene.TOXIC_LIME, TextDecoration.BOLD));
                s.sound(exit.getLocation(), Sound.BLOCK_COPPER_BULB_TURN_ON, 2f, 0.5f);
            }
        }
    }

    // ================================================================ DEREK (3)

    private static void derekExesSwarm(Finishers.Scene s) {
        s.psychoIntro("THEY ALL FOUND OUT", "and they blame you", Finishers.Scene.HOT_PINK, "Drama Court is in session!");
        s.hold();
        List<String> names = s.pluginRef.getConfig().getStringList("friends.derek.girlfriend-names");
        String[] lines = {"you said you'd text back", "who's Brianna??", "I SAW the Mustang at her house",
                "you're not even that tall", "my mom never liked you", "return my hoodie", "we were on a BREAK?",
                "I know about the others", "you're blocked. everywhere."};
        int n = 9;
        List<Vex> exes = new ArrayList<>();
        boolean[] dove = new boolean[n];
        double[] spin = {0};
        s.after(44L, () -> {
            for (int k = 0; k < n; k++) {
                String name = names.isEmpty() ? "Derek's ex" : names.get(k % names.size());
                Location at = s.ring(7.5, k * Math.PI * 2 / n, 2.0);
                Vex v = s.w.spawn(at, Vex.class, x -> {
                    x.setAI(false);
                    x.setGravity(false);
                    x.setInvulnerable(true);
                    x.setCharging(true);
                    x.setLimitedLifetimeTicks(20 * 20);
                    x.customName(Component.text(name, NamedTextColor.LIGHT_PURPLE));
                    x.setCustomNameVisible(true);
                    x.getEquipment().setItemInMainHand(new ItemStack(Material.PINK_TULIP));
                    x.getEquipment().setItemInMainHandDropChance(0);
                });
                s.own(v);
                exes.add(v);
                s.w.spawnParticle(Particle.SOUL, at, 10, 0.3, 0.3, 0.3, 0.02);
            }
            s.sound(s.anchor, Sound.ENTITY_VEX_CHARGE, 1.5f, 1.4f);
        });
        // Act 1 (46..121)
        s.every(46, 1, 76, i -> {
            spin[0] += 0.07;
            double r = Math.max(4.5, 7.5 - i * 0.035);
            for (int k = 0; k < exes.size(); k++) {
                Vex v = exes.get(k);
                if (dove[k] || !v.isValid()) continue;
                double a = spin[0] + k * Math.PI * 2 / n;
                v.teleport(s.facing(s.anchor.clone().add(Math.cos(a) * r, 1.3 + Math.sin(spin[0] * 3 + k) * 0.7, Math.sin(a) * r)));
            }
            if (i % 19 == 0 && i / 19 < 4 && i / 19 < exes.size()) {
                int idx = i / 19;
                s.whisper(exes.get(idx).customName(), lines[idx]);
            }
        });
        // Act 2 (126..201)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("WHO'S BRIANNA??", "CHECK THE TEXTS!", Finishers.Scene.ACID_YELLOW, 950);
            s.neonBurst(s.chest(), 2.8);
        });
        s.every(130, 1, 72, i -> {
            spin[0] += 0.13;
            double r = Math.max(2.6, 4.5 - i * 0.025);
            for (int k = 0; k < exes.size(); k++) {
                Vex v = exes.get(k);
                if (dove[k] || !v.isValid()) continue;
                double a = spin[0] + k * Math.PI * 2 / n;
                v.teleport(s.facing(s.anchor.clone().add(Math.cos(a) * r, 1.2 + Math.cos(spin[0] * 3 + k) * 0.8, Math.sin(a) * r)));
            }
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i);
            if (i % 18 == 0 && 4 + i / 18 < 8 && 4 + i / 18 < exes.size()) {
                int idx = 4 + i / 18;
                s.whisper(exes.get(idx).customName(), lines[idx]);
            }
        });
        // Act 3 (206..274): Overdrive & sequential dive bombs
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("BLOCKED EVERYWHERE", "FINAL VERDICT", Finishers.Scene.HOT_PINK, 900);
            if (exes.size() > 8) s.whisper(exes.get(8).customName(), lines[8]);
        });
        s.every(208, 2, 32, i -> {
            s.confettiSpiral(s.chest(), i + 10);
            if (i % 8 == 0) s.glitchWhip(24f, 10f);
        });
        for (int k = 0; k < n; k++) {
            int idx = k;
            long t = 208 + k * 7L;
            s.after(t, () -> dove[idx] = true);
            s.every(t, 1, 4, i -> {
                if (idx >= exes.size()) return;
                Vex v = exes.get(idx);
                if (!v.isValid()) return;
                if (i == 0) s.snap(v, 4); // each one, as she comes
                Location at = v.getLocation();
                Vector to = s.chest().toVector().subtract(at.toVector());
                v.teleport(s.facing(at.add(to.multiply(i == 3 ? 1.0 : 0.4))));
                if (i == 3) {
                    s.w.spawnParticle(Particle.HEART, s.chest(), 5, 0.4, 0.4, 0.4);
                    s.sound(s.anchor, Sound.ENTITY_VEX_HURT, 1f, 1.2f + idx * 0.05f);
                    s.w.spawnParticle(Particle.SOUL, v.getLocation(), 12, 0.2, 0.2, 0.2, 0.05);
                    v.remove();
                }
            });
        }
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("bro... my bad.");
        });
        s.after(300L, () -> {
            s.neonBurst(s.chest(), 3.6);
            s.impact("slam");
            s.kill(" got ghosted by all of Derek's exes at once");
        });
    }

    private static void derekMustangLaunch(Finishers.Scene s) {
        s.psychoIntro("HIGHWAY TO HEAVEN", "yellow Mustang uppercut", Finishers.Scene.ACID_YELLOW, "Derek revs the V8!");
        s.hold();
        Location[] baseRef = new Location[1];
        List<BlockDisplay>[] mustangRef = new List[1];
        Mannequin[] derek = new Mannequin[1];
        // Act 1 (44..121)
        s.after(44L, () -> {
            Location base = s.enterSkyStage(22);
            baseRef[0] = base;
            List<BlockDisplay> mustang = s.spawnCar(base.clone().add(-9, 0, 0), Material.YELLOW_CONCRETE, Material.BLACK_CONCRETE, -90f);
            mustangRef[0] = mustang;
            s.impact("braaam");
            s.impact("car");
            s.every(0, 1, 18, i -> {
                double x = -9.0 + i * 0.5;
                s.moveCar(mustang, base.clone().add(x, 0, 0), -90f);
                s.w.spawnParticle(Particle.FLAME, base.clone().add(x - 1.6, 0.4, 0), 3, 0.2, 0.1, 0.2, 0.02);
            });
            s.after(18L, () -> {
                s.launchUp(1.6);
                derek[0] = s.phantomScaled(base.clone().add(0, 15, -2.6), s.f.nameComponent(), s.f.look(), 1.45);
                s.every(0, 1, 58, i -> {
                    double y = i < 12 ? 2.0 + i * 1.2 : 16.0 + Math.sin(i * 0.35) * 1.1;
                    Location cur = base.clone().add(0, y, 0);
                    s.suspendAt(cur);
                    if (i >= 12 && i % 10 == 0 && derek[0] != null) {
                        double a = i * 1.1;
                        Location dPos = cur.clone().add(Math.cos(a) * 2.4, 0.5, Math.sin(a) * 2.4);
                        derek[0].teleport(s.facing(dPos));
                        s.slashArc(s.chest(), 2.6, i * 0.7, Particle.ELECTRIC_SPARK);
                        s.faceTowards(dPos);
                        s.impact("air_hit");
                    }
                });
            });
        });
        // Act 2 (126..201)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("SECOND GEAR", "BURNOUT IN THE CLOUDS", Finishers.Scene.HOT_PINK, 950);
        });
        s.every(128, 1, 74, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            Location cur = base.clone().add(0, 16.5 + Math.sin(i * 0.3) * 1.4, 0);
            s.suspendAt(cur);
            if (mustangRef[0] != null) {
                double a = i * 0.16;
                s.moveCar(mustangRef[0], base.clone().add(Math.cos(a) * 4.5, 13.0, Math.sin(a) * 4.5), (float) Math.toDegrees(-a));
            }
            if (derek[0] != null && i % 12 == 0) {
                Location dp = cur.clone().add(Math.cos(i) * 2.5, 0.3, Math.sin(i) * 2.5);
                derek[0].teleport(s.facing(dp));
                s.slashArc(s.chest(), 2.8, i * 0.9, Particle.FLAME);
                s.impact("slash");
            }
            if (i % 4 == 0) s.confettiSpiral(s.chest(), i);
        });
        // Act 3 (206..273)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("REDLINE FINALE", "V8 OVERDRIVE", Finishers.Scene.NEON_CYAN, 900);
        });
        s.every(208, 1, 66, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            s.suspendAt(base.clone().add(0, 16.5 + Math.sin(i * 0.4) * 0.8, 0));
            if (derek[0] != null) derek[0].teleport(s.facing(base.clone().add(0, 17.6, -3.2)));
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 12);
            if (i % 12 == 0) {
                s.neonBurst(s.chest(), 2.4);
                s.glitchWhip(24f, 10f);
            }
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("tell 'em Derek sent you.");
        });
        s.every(284, 1, 14, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            double y = 16.0 * (1.0 - (i + 1) / 14.0);
            s.suspendAt(base.clone().add(0, Math.max(0.2, y), 0));
            if (derek[0] != null) derek[0].teleport(s.facing(base.clone().add(0, y + 1.6, -2.4)));
            s.w.spawnParticle(Particle.FLAME, s.victim.getLocation(), 5, 0.25, 0.25, 0.25, 0.02);
        });
        s.after(300L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.5, 0.3, 0.5, 0);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.6);
            s.shockRing(s.anchor.clone().add(0, 0.25, 0), 4.8, Particle.FLAME, Finishers.Scene.DUST_YELLOW);
            s.impact("slam");
            s.kill(" got juggled through the stratosphere by Derek and his Mustang");
        });
    }

    private static void derekHeartbreakRift(Finishers.Scene s) {
        s.psychoIntro("MIRROR DIMENSION", "four sprays too many", Finishers.Scene.HOT_PINK, "Shattered by Eau de Derek!");
        s.hold();
        // Act 1 (44..121)
        s.after(44L, () -> {
            Location end = s.enterRift(World.Environment.THE_END, Material.AMETHYST_BLOCK, Material.MAGENTA_STAINED_GLASS, Particle.WITCH);
            s.sayFriend("yeah... I definitely sprayed too much.");
            List<Mannequin> four = new ArrayList<>();
            for (int k = 0; k < 4; k++) {
                four.add(s.phantom(s.ring(4.8, k * Math.PI / 2, 2.0), s.f.nameComponent(), s.f.look()));
            }
            s.every(2, 2, 38, i -> {
                s.suspendAt(end.clone().add(0, 1.5 + Math.sin(i * 0.3) * 0.8, 0));
                double r = Math.max(2.6, 5.2 - i * 0.06);
                for (int k = 0; k < four.size(); k++) {
                    double a = i * 0.18 + k * Math.PI / 2;
                    four.get(k).teleport(s.facing(end.clone().add(Math.cos(a) * r, 2.0 + Math.cos(i * 0.25 + k), Math.sin(a) * r)));
                }
                s.portalRing(s.chest(), new Vector(0, 1, 0), r * 0.65, Particle.CHERRY_LEAVES, Finishers.Scene.DUST_PINK);
                if (i % 8 == 0) s.impact("glass");
            });
        });
        // Act 2 (126..199)
        s.after(126L, () -> {
            s.intensify();
            Location neth = s.enterRift(World.Environment.NETHER, Material.MAGENTA_CONCRETE, Material.AMETHYST_BLOCK, Particle.CHERRY_LEAVES);
            s.impact("buzzer");
            s.neonFlash("SPRAY #5", "TOXIC CLOUD!", Finishers.Scene.ACID_YELLOW, 950);
            s.every(2, 2, 36, i -> {
                s.suspendAt(neth.clone().add(0, 1.6 + Math.sin(i * 0.35) * 0.8, 0));
                s.confettiSpiral(s.chest(), i);
                if (i % 6 == 0) {
                    s.impact("glass");
                    s.glitchWhip(22f, 10f);
                }
            });
        });
        // Act 3 (206..272)
        List<Mannequin> finalFour = new ArrayList<>();
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("HEARTBREAK SHATTER", "ZERO TEXTS BACK", Finishers.Scene.NEON_CYAN, 900);
            for (int k = 0; k < 4; k++) {
                finalFour.add(s.phantom(s.ring(4.0, k * Math.PI / 2, 2.0), s.f.nameComponent(), s.f.look()));
            }
        });
        s.every(208, 2, 32, i -> {
            double r = Math.max(1.8, 4.0 - i * 0.06);
            for (int k = 0; k < finalFour.size(); k++) {
                double a = i * 0.3 + k * Math.PI / 2;
                finalFour.get(k).teleport(s.facing(s.ring(r, a, 2.0)));
            }
            s.confettiSpiral(s.chest(), i + 14);
            if (i == 28) {
                for (Mannequin m : finalFour) s.beam(m.getLocation().add(0, 1.4, 0), s.chest(), Particle.WITCH);
                s.impact("glass");
            }
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("definitely sprayed too much.");
        });
        s.after(300L, () -> {
            s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 1, 0.4, 0.4, 0.4, 0);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.6);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 4.2, Particle.WITCH, Finishers.Scene.DUST_PINK);
            s.impact("glass");
            s.kill(" shattered inside Derek's Cologne Mirror Dimension");
        });
    }

    // ================================================================ COOPER (3)

    private static void cooperTornado(Finishers.Scene s) {
        s.psychoIntro("TORNADO WARNING", "dad said this would happen", Finishers.Scene.ACID_YELLOW, "Cue the barn sirens!");
        s.hold();
        List<Entity> debris = new ArrayList<>();
        Location base = s.anchor.clone();
        double[] spin = {0};
        s.after(44L, () -> {
            s.releaseHold();
            s.sound(s.anchor, Sound.ITEM_ELYTRA_FLYING, 1.5f, 0.6f);
            for (int k = 0; k < 6; k++) {
                Chicken c = s.w.spawn(s.anchor, Chicken.class, x -> {
                    x.setAI(false);
                    x.setInvulnerable(true);
                    x.setGravity(false);
                    x.setAdult();
                });
                s.own(c);
                debris.add(c);
            }
            for (int k = 0; k < 4; k++) {
                BlockDisplay b = s.w.spawn(s.anchor, BlockDisplay.class, x -> {
                    x.setBlock((ThreadLocalRandom.current().nextBoolean() ? Material.HAY_BLOCK : Material.PUMPKIN).createBlockData());
                    x.setTeleportDuration(2);
                    x.setTransformation(new Transformation(new Vector3f(-0.35f, -0.35f, -0.35f), new AxisAngle4f(),
                            new Vector3f(0.7f, 0.7f, 0.7f), new AxisAngle4f()));
                });
                s.own(b);
                debris.add(b);
            }
        });
        // Act 1 (44..121)
        s.every(44, 1, 78, i -> {
            Location here = s.victim.getLocation();
            double lift = i < 45 ? 0.36 : 0.02;
            Vector pull = base.toVector().subtract(here.toVector()).setY(0).multiply(0.3);
            s.victim.setVelocity(pull.setY(lift));
            s.victim.setFallDistance(0);
            spin[0] += 0.3;
            orbitDebris(debris, here, spin[0]);
            if (i % 4 == 0) s.w.spawnParticle(Particle.CLOUD, here, 3, 0.8, 0.6, 0.8, 0.02);
            if (i % 14 == 0) s.sound(here, Sound.ENTITY_CHICKEN_HURT, 1f, 0.8f + i * 0.008f);
        });
        // Act 2 (126..199)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("EF-5 UPGRADE", "CHICKEN OVERDRIVE", Finishers.Scene.HOT_PINK, 950);
        });
        s.every(128, 1, 72, i -> {
            Location here = s.victim.getLocation();
            s.victim.setVelocity(new Vector(0, Math.sin(i * 0.25) * 0.12, 0));
            s.victim.setFallDistance(0);
            spin[0] += 0.45;
            orbitDebris(debris, here, spin[0]);
            if (i % 4 == 0) s.confettiSpiral(here, i);
            if (i % 14 == 0) s.sound(here, Sound.ENTITY_CHICKEN_HURT, 1.1f, 1.3f);
        });
        // Act 3 (206..270)
        BlockDisplay[] anvil = new BlockDisplay[1];
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("INCOMING ANVIL", "HEADS UP!!", Finishers.Scene.NEON_CYAN, 900);
            Location top = s.victim.getLocation().add(0, 15, 0);
            anvil[0] = s.w.spawn(top, BlockDisplay.class, x -> {
                x.setBlock(Material.ANVIL.createBlockData());
                x.setTeleportDuration(1);
                x.setTransformation(new Transformation(new Vector3f(-1.5f, 0, -1.5f), new AxisAngle4f(),
                        new Vector3f(3f, 3f, 3f), new AxisAngle4f()));
            });
            s.own(anvil[0]);
            s.whisper(Component.text(s.pluginRef.getConfig().getString("friends.cooper.dad-name", "Cooper's Dad"), NamedTextColor.DARK_GREEN), "HEADS UP");
        });
        s.every(208, 1, 64, i -> {
            Location here = s.victim.getLocation();
            s.victim.setVelocity(new Vector(0, 0, 0));
            s.victim.setFallDistance(0);
            spin[0] += 0.52;
            orbitDebris(debris, here, spin[0]);
            if (i % 3 == 0) s.confettiSpiral(here, i + 8);
            if (i % 12 == 0) s.glitchWhip(24f, 10f);
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("dad taught me this one.");
        });
        s.every(284, 1, 14, i -> {
            s.victim.setVelocity(new Vector(0, 0, 0));
            s.victim.setFallDistance(0);
            if (anvil[0] == null) return;
            Location head = s.victim.getLocation().add(0, 1.9, 0);
            Location a = anvil[0].getLocation();
            double gap = a.getY() - head.getY();
            if (gap > 0.1) anvil[0].teleport(a.subtract(0, Math.min(gap, 0.4 + i * 0.12), 0));
        });
        s.after(300L, () -> {
            s.sound(s.victim.getLocation(), Sound.BLOCK_ANVIL_LAND, 2f, 0.5f);
            s.neonBurst(s.victim.getLocation().add(0, 1.0, 0), 3.6);
            s.impact("slam");
            for (Entity e : debris) {
                if (!e.isValid()) continue;
                e.getWorld().spawnParticle(Particle.POOF, e.getLocation(), 8, 0.2, 0.2, 0.2, 0.03);
                e.remove();
            }
            s.kill(" got hit by Cooper's tornado and then his dad's anvil");
        });
    }

    private static void orbitDebris(List<Entity> debris, Location here, double spin) {
        for (int k = 0; k < debris.size(); k++) {
            Entity e = debris.get(k);
            if (!e.isValid()) continue;
            double a = spin + k * Math.PI * 2 / debris.size();
            double r = 2.0 + (k % 3) * 0.6;
            double y = (k % 4) * 0.7 - 0.5;
            Location at = here.clone().add(Math.cos(a) * r, y, Math.sin(a) * r);
            at.setYaw((float) Math.toDegrees(a));
            e.teleport(at);
        }
    }

    private static void cooperTractorOrbit(Finishers.Scene s) {
        s.psychoIntro("HARVEST LAUNCH", "Cooper's Dad enters the chat", Finishers.Scene.TOXIC_LIME, "Stay off his lawn!");
        s.hold();
        String dadName = s.pluginRef.getConfig().getString("friends.cooper.dad-name", "Cooper's Dad");
        Location[] baseRef = new Location[1];
        IronGolem[] dadRef = new IronGolem[1];
        // Act 1 (44..121)
        s.after(44L, () -> {
            Location base = s.enterSkyStage(24);
            baseRef[0] = base;
            IronGolem dad = base.getWorld().spawn(base.clone().add(0, 0, -3.0), IronGolem.class, g -> {
                g.setAI(false);
                g.setGravity(false);
                g.setInvulnerable(true);
                g.setSilent(true);
                g.customName(Component.text(dadName, NamedTextColor.DARK_GREEN));
                g.setCustomNameVisible(true);
                var sc = g.getAttribute(org.bukkit.attribute.Attribute.SCALE);
                if (sc != null) sc.setBaseValue(2.2);
            });
            s.own(dad);
            dadRef[0] = dad;
            s.impact("braaam");
            s.whisper(Component.text(dadName, NamedTextColor.DARK_GREEN), "GET OFF MY LAWN.");
            s.launchUp(1.65);
            s.every(2, 1, 74, i -> {
                double y = i < 12 ? 2.0 + i * 1.4 : 18.8 + Math.sin(i * 0.3) * 0.8;
                Location cur = base.clone().add(0, y, 0);
                s.suspendAt(cur);
                if (i >= 12 && i % 10 == 0) {
                    Location dp = cur.clone().add(Math.cos(i) * 2.6, 0.2, Math.sin(i) * 2.6);
                    dad.teleport(s.facing(dp));
                    s.slashArc(s.chest(), 2.8, i * 0.8, Particle.GUST);
                    s.impact("air_hit");
                }
            });
        });
        // Act 2 (126..201)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("FIELD TRIP!", "EXTRA CHORES!", Finishers.Scene.ACID_YELLOW, 950);
        });
        s.every(128, 1, 74, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            Location cur = base.clone().add(0, 18.5 + Math.sin(i * 0.35) * 1.4, 0);
            s.suspendAt(cur);
            if (dadRef[0] != null && i % 9 == 0) {
                Location dp = cur.clone().add(Math.cos(i * 0.8) * 2.8, 0.2, Math.sin(i * 0.8) * 2.8);
                dadRef[0].teleport(s.facing(dp));
                s.slashArc(s.chest(), 3.0, i * 0.7, Particle.GUST);
                s.impact("air_hit");
            }
            if (i % 4 == 0) s.confettiSpiral(s.chest(), i);
        });
        // Act 3 (206..273)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("HARVEST TIME!!", "FINAL SPIKE", Finishers.Scene.HOT_PINK, 900);
        });
        s.every(208, 1, 66, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            s.suspendAt(base.clone().add(0, 18.5 + Math.sin(i * 0.4) * 0.8, 0));
            if (dadRef[0] != null) dadRef[0].teleport(s.facing(base.clone().add(0, 22.0, 0)));
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 16);
            if (i % 12 == 0) s.glitchWhip(24f, 10f);
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.whisper(Component.text(dadName, NamedTextColor.DARK_GREEN), "HARVEST TIME.");
        });
        s.every(284, 1, 14, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            double y = 18.0 * (1.0 - (i + 1) / 14.0);
            s.suspendAt(base.clone().add(0, Math.max(0.2, y), 0));
            if (dadRef[0] != null) dadRef[0].teleport(s.facing(base.clone().add(0, y + 2.8, 0)));
        });
        s.after(300L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.6, 0.3, 0.6, 0);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.6);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 5.0, Particle.CLOUD, Finishers.Scene.DUST_LIME);
            s.impact("slam");
            s.kill(" got spiked into the crops by Cooper's Dad");
        });
    }

    private static void cooperNetherBarn(Finishers.Scene s) {
        s.psychoIntro("SCARECROW FIELD", "don't step on the pumpkins", Finishers.Scene.ACID_YELLOW, "Wrong barn, pal!");
        s.hold();
        List<Phantom> birds = new ArrayList<>();
        Location[] nethRef = new Location[1];
        // Act 1 (44..121)
        s.after(44L, () -> {
            s.victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 20 * 14, 0));
            Location neth = s.enterRift(World.Environment.NETHER, Material.SOUL_SAND, Material.JACK_O_LANTERN, Particle.SOUL);
            nethRef[0] = neth;
            s.sayFriend("uh... wrong barn.");
            for (int k = 0; k < 4; k++) {
                Phantom ph = s.w.spawn(s.ring(4.8, k * Math.PI / 2, 3.0), Phantom.class, x -> {
                    x.setAI(false);
                    x.setGravity(false);
                    x.setInvulnerable(true);
                    x.customName(Component.text("Farm Crow", NamedTextColor.DARK_GRAY));
                });
                s.own(ph);
                birds.add(ph);
            }
            s.every(2, 1, 76, i -> {
                s.suspendAt(neth.clone().add(0, 1.2 + Math.sin(i * 0.22) * 0.6, 0));
                for (int k = 0; k < birds.size(); k++) {
                    double a = i * 0.14 + k * Math.PI / 2;
                    birds.get(k).teleport(s.facing(neth.clone().add(Math.cos(a) * 4.4, 2.2 + Math.sin(i * 0.25 + k), Math.sin(a) * 4.4)));
                }
                if (i % 16 == 0) {
                    s.shockRing(s.chest(), 2.6, Particle.SOUL_FIRE_FLAME, Finishers.Scene.DUST_YELLOW);
                    s.sound(s.anchor, Sound.ENTITY_PHANTOM_SWOOP, 1.2f, 0.7f);
                }
            });
        });
        // Act 2 (126..201)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("MIDNIGHT HARVEST", "MANIC PIANO TIME", Finishers.Scene.HOT_PINK, 950);
        });
        s.every(128, 1, 74, i -> {
            Location neth = nethRef[0] != null ? nethRef[0] : s.anchor;
            s.suspendAt(neth.clone().add(0, 1.5 + Math.sin(i * 0.3) * 0.7, 0));
            double r = Math.max(2.2, 4.4 - i * 0.03);
            for (int k = 0; k < birds.size(); k++) {
                double a = i * 0.24 + k * Math.PI / 2;
                birds.get(k).teleport(s.facing(neth.clone().add(Math.cos(a) * r, 2.0 + Math.cos(i * 0.35 + k), Math.sin(a) * r)));
            }
            if (i % 4 == 0) s.confettiSpiral(s.chest(), i);
            if (i % 20 == 0) s.w.strikeLightningEffect(s.anchor);
        });
        // Act 3 (206..273)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("JACK-O-EXECUTION", "RUN!!", Finishers.Scene.NEON_CYAN, 900);
        });
        s.every(208, 1, 66, i -> {
            Location neth = nethRef[0] != null ? nethRef[0] : s.anchor;
            s.suspendAt(neth.clone().add(0, 1.8 + Math.sin(i * 0.45) * 0.6, 0));
            for (int k = 0; k < birds.size(); k++) {
                double a = i * 0.38 + k * Math.PI / 2;
                birds.get(k).teleport(s.facing(neth.clone().add(Math.cos(a) * 2.1, 1.8, Math.sin(a) * 2.1)));
            }
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 18);
            if (i % 14 == 0) {
                s.w.strikeLightningEffect(s.anchor);
                s.glitchWhip(24f, 10f);
            }
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("uh... wrong barn.");
            s.w.strikeLightningEffect(s.anchor);
        });
        s.after(300L, () -> {
            s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 1, 0.4, 0.3, 0.4, 0);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.6);
            s.impact("slam");
            s.kill(" wandered into Cooper's haunted Nether pumpkin patch");
        });
    }

    // ================================================================ LANDON (3)

    private static void landonDontTurnAround(Finishers.Scene s) {
        s.psychoIntro("???", "don't turn around", Finishers.Scene.TOXIC_LIME, "The algorithm chose you!");
        s.hold();
        Mannequin[] bfRef = new Mannequin[1];
        Mannequin[] landonRef = new Mannequin[1];
        double[] dist = {9.0};
        s.after(44L, () -> {
            s.victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 20 * 14, 0));
            bfRef[0] = s.phantom(s.behind(9), Component.text("???", NamedTextColor.DARK_PURPLE), NpcBody.Skin.of(
                    s.pluginRef.getConfig().getString("friends.landon.boyfriend-skin", ""), "landon_bf"));
            Mannequin l = s.phantom(s.ring(5, 0, 2.5), s.f.nameComponent(), s.f.look());
            l.setGlowing(true);
            landonRef[0] = l;
        });
        // Act 1 (44..121)
        s.every(44, 2, 39, i -> {
            double r = Math.max(2.6, 5.2 - i * 0.06);
            for (int k = 0; k < 12; k++) {
                double a = k * Math.PI / 6 + i * 0.1;
                s.w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, s.anchor.clone().add(Math.cos(a) * r, 0.3, Math.sin(a) * r), 1, 0, 0.05, 0, 0.005);
            }
            if (landonRef[0] != null) landonRef[0].teleport(s.facing(s.ring(4.8, i * 0.16, 2.5 + Math.sin(i * 0.3) * 0.4)));
        });
        s.every(44, 16, 5, i -> {
            if (bfRef[0] == null) return;
            dist[0] = Math.max(1.8, dist[0] - 1.4);
            Location from = bfRef[0].getLocation();
            s.w.spawnParticle(Particle.LARGE_SMOKE, from.clone().add(0, 1, 0), 18, 0.3, 0.8, 0.3, 0.02);
            bfRef[0].teleport(s.facing(s.behind(dist[0])));
            s.sound(s.anchor, Sound.ENTITY_WARDEN_HEARTBEAT, 1.5f, 1f + i * 0.1f);
            s.actionBar("? ".repeat(i + 1).trim(), Finishers.Scene.HOT_PINK);
        });
        // Act 2 (126..199)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("IT'S BEHIND YOU", "DON'T BLINK", Finishers.Scene.HOT_PINK, 950);
        });
        s.every(128, 2, 36, i -> {
            if (landonRef[0] != null) landonRef[0].teleport(s.facing(s.ring(3.6, i * 0.28, 2.2 + Math.cos(i * 0.35) * 0.6)));
            if (bfRef[0] != null && i % 6 == 0) {
                double a = (i % 12 == 0 ? 0.6 : -0.6) + Math.PI;
                bfRef[0].teleport(s.facing(s.anchor.clone().add(Math.sin(a) * 2.1, 0.0, Math.cos(a) * 2.1)));
                s.sound(s.anchor, Sound.ENTITY_WARDEN_HEARTBEAT, 1.5f, 1.5f);
                s.snap(bfRef[0], 6);
                s.glitchWhip(22f, 8f);
            }
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i);
        });
        // Act 3 (206..271)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("NO ESCAPE", "FINAL SCROLL", Finishers.Scene.ACID_YELLOW, 900);
        });
        s.every(208, 2, 32, i -> {
            double r = Math.max(1.1, 3.0 - i * 0.06);
            if (landonRef[0] != null) landonRef[0].teleport(s.facing(s.ring(r, i * 0.4, 2.0)));
            s.confettiSpiral(s.chest(), i + 12);
            if (i % 8 == 0) s.glitchWhip(26f, 12f);
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("babe. finish it.");
            if (bfRef[0] != null) {
                Location face = s.facing(s.inFront(0.9));
                bfRef[0].teleport(face);
                s.snap(bfRef[0], 22);
                s.w.spawnParticle(Particle.LARGE_SMOKE, face.clone().add(0, 1.5, 0), 50, 0.4, 0.4, 0.4, 0.05);
            }
            s.sound(s.anchor, Sound.ENTITY_ENDERMAN_SCREAM, 1.5f, 0.6f);
            s.victim.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 35, 0));
        });
        s.after(300L, () -> {
            s.neonBurst(s.chest(), 3.6);
            s.impact("slam");
            s.kill(" turned around. ??? was right there");
        });
    }

    private static void landonDoomscrollVoid(Finishers.Scene s) {
        s.psychoIntro("FOR YOU PAGE", "swiped into the void", Finishers.Scene.HOT_PINK, "Infinite scroll enabled!");
        s.hold();
        Mannequin[] bfRef = new Mannequin[1];
        Location[] endRef = new Location[1];
        // Act 1 (44..121)
        s.after(44L, () -> {
            Location end = s.enterRift(World.Environment.THE_END, Material.PINK_CONCRETE, Material.END_ROD, Particle.CHERRY_LEAVES);
            endRef[0] = end;
            s.sayFriend("watch this clip. wait\u2014");
            s.phantomScaled(end.clone().add(0, 4.8, -3.5), s.f.nameComponent(), s.f.look(), 1.6);
            Mannequin bf = s.phantomScaled(end.clone().add(4.0, 2.0, 0), Component.text("???", NamedTextColor.DARK_PURPLE),
                    NpcBody.Skin.of(s.pluginRef.getConfig().getString("friends.landon.boyfriend-skin", ""), "landon_bf"), 1.25);
            bfRef[0] = bf;
            s.every(2, 1, 76, i -> {
                s.suspendAt(end.clone().add(0, 2.0 + Math.sin(i * 0.22) * 0.8, 0));
                s.w.spawnParticle(Particle.CHERRY_LEAVES, s.chest(), 4, 2.5, 1.5, 2.5, 0.02);
                if (i % 12 == 0) {
                    double a = i * 1.3;
                    bf.teleport(s.facing(s.chest().add(Math.cos(a) * 2.8, Math.sin(i) * 0.6, Math.sin(a) * 2.8)));
                    s.slashArc(s.chest(), 3.0, i * 0.9, Particle.SCULK_SOUL);
                    s.impact("slash");
                }
            });
        });
        // Act 2 (126..201)
        s.after(126L, () -> {
            s.intensify();
            Location neth = s.enterRift(World.Environment.NETHER, Material.MAGENTA_CONCRETE, Material.END_ROD, Particle.REVERSE_PORTAL);
            endRef[0] = neth;
            s.impact("buzzer");
            s.neonFlash("SHADOWBANNED", "ZERO VIEWS", Finishers.Scene.NEON_CYAN, 950);
            Mannequin bf = s.phantomScaled(neth.clone().add(3.5, 2.0, 0), Component.text("???", NamedTextColor.DARK_PURPLE),
                    NpcBody.Skin.of(s.pluginRef.getConfig().getString("friends.landon.boyfriend-skin", ""), "landon_bf"), 1.35);
            bfRef[0] = bf;
            s.every(2, 1, 74, i -> {
                s.suspendAt(neth.clone().add(0, 2.0 + Math.sin(i * 0.3) * 0.9, 0));
                if (i % 3 == 0) s.confettiSpiral(s.chest(), i);
                if (i % 10 == 0) {
                    double a = i * 1.6;
                    bf.teleport(s.facing(s.chest().add(Math.cos(a) * 2.5, 0.3, Math.sin(a) * 2.5)));
                    s.slashArc(s.chest(), 3.2, i * 1.1, Particle.CHERRY_LEAVES);
                    s.impact("slash");
                }
            });
        });
        // Act 3 (206..273)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("ALGORITHM OVERLOAD", "RATIOED FOREVER", Finishers.Scene.ACID_YELLOW, 900);
        });
        s.every(208, 1, 66, i -> {
            Location base = endRef[0] != null ? endRef[0] : s.anchor;
            s.suspendAt(base.clone().add(0, 2.0 + Math.sin(i * 0.4) * 0.6, 0));
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 18);
            if (i % 10 == 0) {
                s.portalRing(s.chest(), new Vector(Math.sin(i * 0.2), 1, Math.cos(i * 0.2)), 2.8, Particle.REVERSE_PORTAL, Finishers.Scene.DUST_PINK);
                s.glitchWhip(24f, 10f);
            }
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("watch this clip. wait\u2014");
            if (bfRef[0] != null) bfRef[0].teleport(s.facing(s.inFront(1.1)));
        });
        s.after(300L, () -> {
            s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.CHERRY_LEAVES, s.anchor.clone().add(0, 1.0, 0), 40, 1.5, 1.0, 1.5, 0.05);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.6);
            s.impact("slam");
            s.kill(" got swiped into the void by Landon's algorithm");
        });
    }

    private static void landonCloudNine(Finishers.Scene s) {
        s.psychoIntro("CLOUD NINE", "zero gravity vibes", Finishers.Scene.NEON_CYAN, "No brakes on this vibe!");
        s.hold();
        Location[] baseRef = new Location[1];
        Mannequin[] bfRef = new Mannequin[1];
        // Act 1 (44..121)
        s.after(44L, () -> {
            Location base = s.enterSkyStage(20);
            baseRef[0] = base;
            s.launchUp(1.35);
            bfRef[0] = s.phantom(base.clone().add(0, 15, -4), Component.text("???", NamedTextColor.DARK_PURPLE),
                    NpcBody.Skin.of(s.pluginRef.getConfig().getString("friends.landon.boyfriend-skin", ""), "landon_bf"));
            s.every(2, 1, 74, i -> {
                double y = i < 14 ? 2.0 + i * 0.95 : 15.5 + Math.sin(i * 0.2) * 0.9;
                s.suspendAt(base.clone().add(0, y, 0));
                s.portalRing(s.chest(), new Vector(Math.sin(i * 0.12), 1, Math.cos(i * 0.12)), 3.8,
                        Particle.END_ROD, i % 2 == 0 ? Finishers.Scene.DUST_PINK : Finishers.Scene.DUST_CYAN);
                if (i % 14 == 0) s.impact("glass");
            });
        });
        // Act 2 (126..201)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("HYPERVIBE", "TOO HIGH!!", Finishers.Scene.HOT_PINK, 950);
        });
        s.every(128, 1, 74, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            Location apex = base.clone().add(0, 16.0 + Math.sin(i * 0.28) * 1.1, 0);
            s.suspendAt(apex);
            if (bfRef[0] != null && i % 9 == 0) {
                double a = i * 0.9;
                bfRef[0].teleport(s.facing(apex.clone().add(Math.cos(a) * 3.0, 0.2, Math.sin(a) * 3.0)));
                s.impact("glass");
            }
            if (i % 4 == 0) s.confettiSpiral(s.chest(), i);
        });
        // Act 3 (206..273)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("MAX AESTHETIC", "POP!", Finishers.Scene.ACID_YELLOW, 900);
        });
        s.every(208, 1, 66, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            s.suspendAt(base.clone().add(0, 16.0 + Math.sin(i * 0.4) * 0.8, 0));
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 10);
            if (i % 14 == 0) {
                s.neonBurst(s.chest(), 2.4);
                s.glitchWhip(24f, 10f);
            }
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("aesthetic.");
            s.shockRing(s.chest(), 1.2, Particle.CAMPFIRE_COSY_SMOKE, Finishers.Scene.DUST_PINK);
        });
        s.after(300L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 1, 0.4, 0.4, 0.4, 0);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.6);
            s.impact("slam");
            s.kill(" floated too high with Landon and ???");
        });
    }

    // ================================================================ HONEY KEEPER (3)

    private static void honeyRoyalHarvest(Finishers.Scene s) {
        s.psychoIntro("THE ROYAL HARVEST", "sealed in amber", Finishers.Scene.ACID_YELLOW, "Sovereign's sweet verdict!");
        s.hold();
        Villager[] sovRef = new Villager[1];
        List<Bee> bees = new ArrayList<>();
        s.after(44L, () -> {
            Location over = s.anchor.clone().add(0, 3.8, 0);
            Villager sovereign = s.w.spawn(over, Villager.class, v -> {
                v.customName(s.f.nameComponent());
                v.setCustomNameVisible(true);
                v.setProfession(Villager.Profession.FARMER);
                v.setVillagerType(Villager.Type.PLAINS);
                v.setVillagerLevel(5);
                v.setAI(false);
                v.setGravity(false);
                v.setSilent(true);
                v.setInvulnerable(true);
                v.setCollidable(false);
                var sc = v.getAttribute(org.bukkit.attribute.Attribute.SCALE);
                if (sc != null) sc.setBaseValue(2.0);
            });
            s.own(sovereign);
            sovRef[0] = sovereign;
            bees.addAll(spawnBeeRing(s, 6, 4.4, 2.0));
        });
        // Act 1 (44..121)
        s.every(44, 2, 39, i -> {
            double rad = Math.max(2.6, 4.4 - i * 0.04);
            double angBase = i * 0.24;
            for (int k = 0; k < bees.size(); k++) {
                Location to = s.facing(s.ring(rad, angBase + k * Math.PI / 3.0, 1.4 + Math.sin(i * 0.3 + k) * 0.5));
                bees.get(k).teleport(to);
                s.w.spawnParticle(Particle.FALLING_HONEY, to, 2, 0.15, 0.15, 0.15, 0);
            }
            s.shockRing(s.anchor.clone().add(0, 0.8 + (i % 4) * 0.35, 0), rad, Particle.WAX_ON, null);
            if (i % 6 == 0) s.sound(s.anchor, Sound.BLOCK_HONEY_BLOCK_SLIDE, 0.9f, 0.8f + i * 0.02f);
        });
        // Act 2 (126..199)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("EXTRA STICKY", "SUGAR DENIED!", Finishers.Scene.HOT_PINK, 950);
        });
        s.every(128, 2, 36, i -> {
            double rad = Math.max(1.5, 2.8 - i * 0.035);
            double angBase = i * 0.36;
            for (int k = 0; k < bees.size(); k++) {
                bees.get(k).teleport(s.facing(s.ring(rad, angBase + k * Math.PI / 3.0, 1.5 + Math.cos(i * 0.3 + k) * 0.6)));
            }
            if (sovRef[0] != null) sovRef[0].teleport(s.facing(s.anchor.clone().add(0, 2.8 + Math.sin(i * 0.25) * 0.4, 0)));
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i);
            if (i % 10 == 0) s.impact("honey");
        });
        // Act 3 (206..271)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("cheer");
            s.neonFlash("PURE NECTAR", "GLAZED FOREVER", Finishers.Scene.NEON_CYAN, 900);
        });
        s.every(208, 2, 32, i -> {
            double rad = Math.max(0.85, 1.8 - i * 0.025);
            double angBase = i * 0.5;
            for (int k = 0; k < bees.size(); k++) {
                bees.get(k).teleport(s.facing(s.ring(rad, angBase + k * Math.PI / 3.0, 1.3)));
            }
            s.confettiSpiral(s.chest(), i + 20);
            if (i % 8 == 0) s.glitchWhip(22f, 8f);
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("sweet dreams, darling.");
            for (Bee bee : bees) if (bee.isValid()) s.beam(bee.getLocation(), s.chest(), Particle.FALLING_HONEY);
        });
        s.after(300L, () -> {
            s.w.spawnParticle(Particle.FALLING_HONEY, s.chest(), 65, 0.8, 1.0, 0.8, 0);
            s.w.spawnParticle(Particle.WAX_ON, s.chest(), 45, 0.8, 0.9, 0.8, 0);
            s.neonBurst(s.chest(), 3.6);
            s.impact("honey");
            s.kill(" was sealed in amber by " + s.f.name());
        });
    }

    private static void honeyHiveAscension(Finishers.Scene s) {
        s.psychoIntro("AMBER COFFIN", "slow and golden", Finishers.Scene.ACID_YELLOW, "Candles lit. Waltz begins.");
        s.hold();
        Location[] baseRef = new Location[1];
        Villager[] giantRef = new Villager[1];
        List<BlockDisplay> slabs = new ArrayList<>();
        // Act 1 (44..121)
        s.after(44L, () -> {
            Location base = s.enterSkyStage(20);
            baseRef[0] = base;
            s.victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 20 * 14, 0));
            Villager giant = base.getWorld().spawn(base.clone().add(0, 14, -4.2), Villager.class, v -> {
                v.customName(s.f.nameComponent());
                v.setCustomNameVisible(true);
                v.setProfession(Villager.Profession.FARMER);
                v.setVillagerLevel(5);
                v.setAI(false);
                v.setGravity(false);
                v.setInvulnerable(true);
                v.setSilent(true);
                var sc = v.getAttribute(org.bukkit.attribute.Attribute.SCALE);
                if (sc != null) sc.setBaseValue(2.8);
            });
            s.own(giant);
            giantRef[0] = giant;
            for (int k = 0; k < 4; k++) {
                BlockDisplay bd = base.getWorld().spawn(base.clone().add(0, 15, 0), BlockDisplay.class, d -> {
                    d.setBlock(Material.HONEY_BLOCK.createBlockData());
                    d.setTeleportDuration(2);
                    d.setTransformation(new Transformation(new Vector3f(-0.9f, -1.6f, -0.35f), new AxisAngle4f(),
                            new Vector3f(1.8f, 3.2f, 0.7f), new AxisAngle4f()));
                });
                s.own(bd);
                slabs.add(bd);
            }
            s.every(2, 1, 74, i -> {
                double y = Math.min(15.0, 1.5 + i * 0.25);
                Location cur = base.clone().add(0, y, 0);
                s.suspendAt(cur);
                for (int k = 0; k < slabs.size(); k++) {
                    double a = k * Math.PI / 2 + i * 0.05;
                    Location st = cur.clone().add(Math.cos(a) * 4.2, 1.0, Math.sin(a) * 4.2);
                    st.setYaw((float) Math.toDegrees(Math.atan2(-Math.cos(a), -Math.sin(a))));
                    slabs.get(k).teleport(st);
                }
                giant.teleport(s.facing(cur.clone().add(0, 0.5, -4.0)));
                if (i % 14 == 0) s.impact("honey");
            });
        });
        // Act 2 (126..201)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("CLOSING IN", "HOLD STILL, BABY", Finishers.Scene.HOT_PINK, 950);
        });
        s.every(128, 1, 74, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            Location cur = base.clone().add(0, 15.0 + Math.sin(i * 0.25) * 0.6, 0);
            s.suspendAt(cur);
            double dist = Math.max(1.4, 4.2 - i * 0.036);
            for (int k = 0; k < slabs.size(); k++) {
                double a = k * Math.PI / 2 + i * 0.1;
                Location st = cur.clone().add(Math.cos(a) * dist, 1.0, Math.sin(a) * dist);
                st.setYaw((float) Math.toDegrees(Math.atan2(-Math.cos(a), -Math.sin(a))));
                slabs.get(k).teleport(st);
            }
            if (giantRef[0] != null) giantRef[0].teleport(s.facing(cur.clone().add(0, 0.5, -3.8)));
            if (i % 4 == 0) s.confettiSpiral(s.chest(), i);
        });
        // Act 3 (206..273)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("SEALED SHUT", "GOLDEN HOUR", Finishers.Scene.NEON_CYAN, 900);
        });
        s.every(208, 1, 66, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            Location cur = base.clone().add(0, 15.0, 0);
            s.suspendAt(cur);
            for (int k = 0; k < slabs.size(); k++) {
                double a = k * Math.PI / 2 + i * 0.22;
                Location st = cur.clone().add(Math.cos(a) * 0.9, 1.0, Math.sin(a) * 0.9);
                st.setYaw((float) Math.toDegrees(Math.atan2(-Math.cos(a), -Math.sin(a))));
                slabs.get(k).teleport(st);
            }
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 10);
            if (i % 12 == 0) s.glitchWhip(22f, 10f);
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("come closer. slow.");
        });
        s.every(284, 1, 14, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            double y = 15.0 * (1.0 - (i + 1) / 14.0);
            s.suspendAt(base.clone().add(0, Math.max(0.2, y), 0));
        });
        s.after(300L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.FALLING_HONEY, s.anchor.clone().add(0, 1, 0), 80, 1.0, 1.0, 1.0, 0);
            s.neonBurst(s.anchor.clone().add(0, 1, 0), 3.6);
            s.impact("honey");
            s.impact("slam");
            s.kill(" was lifted into the sky and entombed in amber by " + s.f.name());
        });
    }

    private static void honeyNetherNectar(Finishers.Scene s) {
        s.psychoIntro("CARAMELIZED", "slow burn in the Nether", Finishers.Scene.ACID_YELLOW, "Cr\u00e8me br\u00fbl\u00e9e time!");
        s.hold();
        // Act 1 (44..121)
        s.after(44L, () -> {
            Location neth = s.enterRift(World.Environment.NETHER, Material.HONEY_BLOCK, Material.HONEYCOMB_BLOCK, Particle.FLAME);
            s.sayFriend("warmed you right up, baby.");
            List<Bee> bees = spawnBeeRing(s, 6, 3.8, 2.0);
            s.every(2, 1, 76, i -> {
                s.suspendAt(neth.clone().add(0, 1.4 + Math.sin(i * 0.22) * 0.8, 0));
                for (int k = 0; k < bees.size(); k++) {
                    double a = i * 0.2 + k * Math.PI / 3.0;
                    bees.get(k).teleport(s.facing(neth.clone().add(Math.cos(a) * 3.2, 1.6 + Math.cos(i * 0.3 + k), Math.sin(a) * 3.2)));
                }
                if (i % 14 == 0) {
                    s.shockRing(s.chest(), 2.8, Particle.FLAME, Finishers.Scene.DUST_YELLOW);
                    s.impact("honey");
                }
            });
        });
        // Act 2 (126..201)
        Location[] endRef = new Location[1];
        List<Bee> bees2 = new ArrayList<>();
        s.after(126L, () -> {
            s.intensify();
            Location end = s.enterRift(World.Environment.THE_END, Material.HONEYCOMB_BLOCK, Material.OBSIDIAN, Particle.FALLING_HONEY);
            endRef[0] = end;
            s.impact("buzzer");
            s.neonFlash("GLAZED & FLASHED", "EXTRA CRISPY", Finishers.Scene.HOT_PINK, 950);
            bees2.addAll(spawnBeeRing(s, 6, 3.6, 1.8));
            s.every(2, 1, 74, i -> {
                s.suspendAt(end.clone().add(0, 1.8 + Math.sin(i * 0.3) * 0.9, 0));
                for (int k = 0; k < bees2.size(); k++) {
                    double a = i * 0.26 + k * Math.PI / 3.0;
                    bees2.get(k).teleport(s.facing(end.clone().add(Math.cos(a) * 2.8, 1.8, Math.sin(a) * 2.8)));
                }
                if (i % 4 == 0) s.confettiSpiral(s.chest(), i);
            });
        });
        // Act 3 (206..273)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("ROYAL CRUNCH", "SWEETEST END", Finishers.Scene.TOXIC_LIME, 900);
        });
        s.every(208, 1, 66, i -> {
            Location end = endRef[0] != null ? endRef[0] : s.anchor;
            s.suspendAt(end.clone().add(0, 1.8 + Math.sin(i * 0.4) * 0.6, 0));
            for (int k = 0; k < bees2.size(); k++) {
                double a = i * 0.4 + k * Math.PI / 3.0;
                double r = Math.max(1.1, 2.8 - i * 0.025);
                bees2.get(k).teleport(s.facing(end.clone().add(Math.cos(a) * r, 1.8, Math.sin(a) * r)));
            }
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 14);
            if (i % 12 == 0) s.glitchWhip(24f, 10f);
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("warmed you right up, baby.");
        });
        s.after(300L, () -> {
            s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.FALLING_HONEY, s.anchor.clone().add(0, 1, 0), 60, 0.9, 1.0, 0.9, 0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 1, 0.4, 0.3, 0.4, 0);
            s.neonBurst(s.anchor.clone().add(0, 1, 0), 3.6);
            s.impact("slam");
            s.kill(" got caramelized in the Nether apiary by " + s.f.name());
        });
    }

    // ================================================================ JACKED PIG (3)

    private static void pigOneRepMax(Finishers.Scene s) {
        s.psychoIntro("THE ONE-REP MAX", "crushed under the bar", Finishers.Scene.HOT_PINK, "NO SPOTTER ALLOWED!");
        s.hold();
        Mannequin[] titanRef = new Mannequin[1];
        List<BlockDisplay> bar = new ArrayList<>();
        s.after(44L, () -> {
            Location over = s.anchor.clone().add(0, 4.8, 0);
            titanRef[0] = s.phantomScaled(over, s.f.nameComponent(), s.f.look(), 3.0);
            BlockDisplay shaft = s.w.spawn(over, BlockDisplay.class, d -> {
                d.setBlock(Material.IRON_BLOCK.createBlockData());
                d.setTeleportDuration(2);
                d.setTransformation(new Transformation(new Vector3f(-2.6f, 0f, -0.18f), new AxisAngle4f(),
                        new Vector3f(5.2f, 0.36f, 0.36f), new AxisAngle4f()));
            });
            s.own(shaft);
            bar.add(shaft);
            for (float px : new float[]{-2.7f, -2.25f, 1.85f, 2.3f}) {
                BlockDisplay plate = s.w.spawn(over, BlockDisplay.class, d -> {
                    d.setBlock(Material.POLISHED_BLACKSTONE.createBlockData());
                    d.setTeleportDuration(2);
                    d.setTransformation(new Transformation(new Vector3f(px, -0.75f, -0.95f), new AxisAngle4f(),
                            new Vector3f(0.4f, 1.9f, 1.9f), new AxisAngle4f()));
                });
                s.own(plate);
                bar.add(plate);
            }
        });
        // Act 1 (44..121)
        s.every(44, 2, 39, i -> {
            double yOff = 4.8 + Math.sin(i * 0.3) * 1.4;
            Location at = s.anchor.clone().add(0, yOff, 0);
            for (BlockDisplay part : bar) part.teleport(at);
            if (titanRef[0] != null) titanRef[0].teleport(s.facing(s.anchor.clone().add(0, 4.0, -3.2)));
            if (i % 6 == 0) {
                s.sound(at, Sound.BLOCK_ANVIL_PLACE, 0.75f, 0.6f + i * 0.015f);
                s.w.spawnParticle(Particle.FLAME, at, 8, 1.8, 0.2, 0.5, 0.02);
            }
        });
        // Act 2 (126..199)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("ADD FOUR PLATES!!", "LIGHTWEIGHT BABY!", Finishers.Scene.ACID_YELLOW, 950);
        });
        s.every(128, 2, 36, i -> {
            double yOff = 5.4 + Math.sin(i * 0.45) * 1.6;
            Location at = s.anchor.clone().add(0, yOff, 0);
            for (BlockDisplay part : bar) part.teleport(at);
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i);
            if (i % 6 == 0) s.sound(at, Sound.BLOCK_ANVIL_PLACE, 0.9f, 0.55f);
        });
        // Act 3 (206..271)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("confetti");
            s.neonFlash("FAILURE REP!!", "DROP THE BAR!", Finishers.Scene.NEON_CYAN, 900);
        });
        s.every(208, 2, 32, i -> {
            double yOff = 6.2 + Math.sin(i * 1.1) * 0.35;
            Location at = s.anchor.clone().add(0, yOff, 0);
            for (BlockDisplay part : bar) part.teleport(at);
            s.confettiSpiral(s.chest(), i + 16);
            if (i % 8 == 0) s.glitchWhip(24f, 10f);
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("no spotter.");
        });
        s.every(284, 1, 14, i -> {
            double yOff = Math.max(0.4, 6.2 - (i + 1) * 0.42);
            Location at = s.anchor.clone().add(0, yOff, 0);
            for (BlockDisplay part : bar) part.teleport(at);
        });
        s.after(300L, () -> {
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor.clone().add(0, 0.5, 0), 2, 0.6, 0.3, 0.6, 0);
            s.w.spawnParticle(Particle.CRIT, s.anchor.clone().add(0, 0.8, 0), 40, 1.2, 0.5, 1.2, 0.25);
            s.neonBurst(s.anchor.clone().add(0, 0.8, 0), 3.6);
            s.sound(s.anchor, Sound.BLOCK_ANVIL_LAND, 1.8f, 0.5f);
            s.impact("slam");
            s.kill(" failed to rack the weight against " + s.f.name());
        });
    }

    private static void pigSkySuperset(Finishers.Scene s) {
        s.psychoIntro("SKY SUPERSET", "no rest between sets", Finishers.Scene.HOT_PINK, "Cardio in the stratosphere!");
        s.hold();
        Location[] baseRef = new Location[1];
        Mannequin[] titanRef = new Mannequin[1];
        // Act 1 (44..121)
        s.after(44L, () -> {
            Location base = s.enterSkyStage(24);
            baseRef[0] = base;
            Mannequin titan = s.phantomScaled(base.clone().add(0, 0, -2.5), s.f.nameComponent(), s.f.look(), 2.8);
            titanRef[0] = titan;
            s.impact("braaam");
            s.launchUp(1.65);
            s.every(2, 1, 74, i -> {
                double y = i < 12 ? 2.0 + i * 1.5 : 20.0 + Math.sin(i * 0.3) * 0.8;
                Location cur = base.clone().add(0, y, 0);
                s.suspendAt(cur);
                if (i >= 12 && i % 10 == 0) {
                    double a = i * 1.45;
                    Location tp = cur.clone().add(Math.cos(a) * 3.0, 0.4, Math.sin(a) * 3.0);
                    titan.teleport(s.facing(tp));
                    s.slashArc(s.chest(), 3.2, i * 0.85, Particle.CRIT);
                    s.faceTowards(tp);
                    s.impact("air_hit");
                }
            });
        });
        // Act 2 (126..201)
        s.after(126L, () -> {
            s.intensify();
            s.impact("buzzer");
            s.neonFlash("DROP SET!!", "KEEP GOING!", Finishers.Scene.ACID_YELLOW, 950);
        });
        s.every(128, 1, 74, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            Location cur = base.clone().add(0, 20.0 + Math.sin(i * 0.38) * 1.6, 0);
            s.suspendAt(cur);
            if (titanRef[0] != null && i % 8 == 0) {
                double a = i * 1.6;
                Location tp = cur.clone().add(Math.cos(a) * 3.2, 0.4, Math.sin(a) * 3.2);
                titanRef[0].teleport(s.facing(tp));
                s.slashArc(s.chest(), 3.4, i * 0.7, Particle.FLAME);
                s.impact("air_hit");
            }
            if (i % 4 == 0) s.confettiSpiral(s.chest(), i);
        });
        // Act 3 (206..273)
        s.after(206L, () -> {
            s.overdrive();
            s.impact("cheer");
            s.neonFlash("MAX PR MODE!!", "TO FAILURE!!", Finishers.Scene.NEON_CYAN, 900);
        });
        s.every(208, 1, 66, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            s.suspendAt(base.clone().add(0, 20.0 + Math.sin(i * 0.45) * 0.7, 0));
            if (titanRef[0] != null) titanRef[0].teleport(s.facing(base.clone().add(0, 23.2, 0)));
            if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 12);
            if (i % 12 == 0) s.glitchWhip(24f, 10f);
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("FAILURE REP.");
        });
        s.every(284, 1, 14, i -> {
            Location base = baseRef[0] != null ? baseRef[0] : s.anchor;
            double y = 20.0 * (1.0 - (i + 1) / 14.0);
            s.suspendAt(base.clone().add(0, Math.max(0.2, y), 0));
            if (titanRef[0] != null) titanRef[0].teleport(s.facing(base.clone().add(0, y + 3.0, 0)));
            s.w.spawnParticle(Particle.FLAME, s.victim.getLocation(), 6, 0.3, 0.3, 0.3, 0.03);
        });
        s.after(300L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.6, 0.3, 0.6, 0);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.6);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 5.2, Particle.FLAME, Finishers.Scene.DUST_PINK);
            s.impact("slam");
            s.kill(" got piledriven from low orbit by " + s.f.name());
        });
    }

    private static void pigMultiverseBench(Finishers.Scene s) {
        s.psychoIntro("MULTIVERSE BENCH", "punched across dimensions", Finishers.Scene.HOT_PINK, "Set 1 of 3 \u2014 BRACE YOURSELF!");
        s.hold();
        // Act 1 (44..121): Set 1 — Hell
        s.after(44L, () -> {
            s.impact("glass");
            s.impact("slam");
            Location neth = s.enterRift(World.Environment.NETHER, Material.IRON_BLOCK, Material.MAGMA_BLOCK, Particle.FLAME);
            s.sayFriend("SET ONE: HELL.");
            Mannequin nPig = s.phantomScaled(neth.clone().add(0, 0.5, -3.5), s.f.nameComponent(), s.f.look(), 2.6);
            s.every(2, 1, 76, i -> {
                s.suspendAt(neth.clone().add(0, 1.5 + Math.sin(i * 0.3) * 0.8, 0));
                nPig.teleport(s.facing(neth.clone().add(Math.sin(i * 0.35) * 2.5, 1.0, -3.2)));
                if (i % 12 == 0) {
                    s.slashArc(s.chest(), 3.0, i * 0.6, Particle.FLAME);
                    s.impact("air_hit");
                }
            });
        });
        // Act 2 (126..201): Set 2 — The Void
        s.after(126L, () -> {
            s.intensify();
            s.impact("glass");
            s.impact("buzzer");
            Location end = s.enterRift(World.Environment.THE_END, Material.POLISHED_BLACKSTONE, Material.IRON_BLOCK, Particle.ELECTRIC_SPARK);
            s.neonFlash("SET TWO: THE VOID", "NO REST TIMER!", Finishers.Scene.NEON_CYAN, 950);
            s.sayFriend("SET TWO: THE VOID.");
            Mannequin ePig = s.phantomScaled(end.clone().add(0, 2.0, -3.5), s.f.nameComponent(), s.f.look(), 2.8);
            s.every(2, 1, 74, i -> {
                s.suspendAt(end.clone().add(0, 2.0 + Math.sin(i * 0.3) * 0.9, 0));
                ePig.teleport(s.facing(end.clone().add(Math.cos(i * 0.25) * 2.8, 2.0, Math.sin(i * 0.25) * 2.8)));
                if (i % 4 == 0) s.confettiSpiral(s.chest(), i);
                if (i % 12 == 0) {
                    s.portalRing(s.chest(), new Vector(0, 1, 0), 3.0, Particle.PORTAL, Finishers.Scene.DUST_PINK);
                    s.impact("slash");
                }
            });
        });
        // Act 3 (206..273): Set 3 — Earth sky
        Location[] skyRef = new Location[1];
        s.after(206L, () -> {
            s.overdrive();
            s.returnToOrigin(0.0);
            Location sky = s.enterSkyStage(22);
            skyRef[0] = sky;
            s.impact("confetti");
            s.neonFlash("SET THREE: EARTH", "FINAL REP!!", Finishers.Scene.ACID_YELLOW, 900);
            s.every(2, 1, 66, i -> {
                s.suspendAt(sky.clone().add(0, 20.0 + Math.sin(i * 0.4) * 0.8, 0));
                if (i % 3 == 0) s.confettiSpiral(s.chest(), i + 18);
                if (i % 12 == 0) {
                    s.neonBurst(s.chest(), 2.4);
                    s.glitchWhip(26f, 12f);
                }
            });
        });
        // Act 4 (276..300)
        s.after(276L, () -> {
            s.silence(16);
            s.riser(18);
            s.sayFriend("SET THREE: EARTH.");
        });
        s.every(284, 1, 14, i -> {
            Location sky = skyRef[0] != null ? skyRef[0] : s.anchor;
            double y = 20.0 * (1.0 - (i + 1) / 14.0);
            s.suspendAt(sky.clone().add(0, Math.max(0.2, y), 0));
            s.w.spawnParticle(Particle.EXPLOSION, s.victim.getLocation(), 1, 0.3, 0.3, 0.3, 0);
        });
        s.after(300L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 3, 0.8, 0.4, 0.8, 0);
            s.neonBurst(s.anchor.clone().add(0, 1.0, 0), 3.8);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 5.5, Particle.FLAME, Finishers.Scene.DUST_PINK);
            s.sound(s.anchor, Sound.BLOCK_ANVIL_LAND, 2.0f, 0.5f);
            s.impact("slam");
            s.kill(" was punched through the Nether, the End, and back by " + s.f.name());
        });
    }

    // ================================================================ shared props

    private static List<ItemDisplay> spawnZynRing(Finishers.Scene s, int count) {
        List<ItemDisplay> tins = new ArrayList<>();
        ItemStack tin = new ItemStack(Material.SNOWBALL);
        ItemMeta meta = tin.getItemMeta();
        meta.setItemModel(new NamespacedKey("friendnpcs", "nic_tin"));
        tin.setItemMeta(meta);
        for (int k = 0; k < count; k++) {
            ItemDisplay d = s.w.spawn(s.anchor.clone().add(0, 1, 0), ItemDisplay.class, x -> {
                x.setItemStack(tin);
                x.setBillboard(Display.Billboard.CENTER);
                x.setTeleportDuration(2);
                x.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(1.3f, 1.3f, 1.3f), new AxisAngle4f()));
            });
            s.own(d);
            tins.add(d);
        }
        return tins;
    }

    private static List<Bee> spawnBeeRing(Finishers.Scene s, int count, double radius, double yOff) {
        List<Bee> bees = new ArrayList<>();
        for (int k = 0; k < count; k++) {
            Location at = s.ring(radius, k * Math.PI * 2.0 / count, yOff);
            Bee bee = s.w.spawn(at, Bee.class, b -> {
                b.setAI(false);
                b.setGravity(false);
                b.setInvulnerable(true);
                b.setSilent(true);
                b.setHasStung(false);
            });
            s.own(bee);
            bees.add(bee);
        }
        return bees;
    }
}
