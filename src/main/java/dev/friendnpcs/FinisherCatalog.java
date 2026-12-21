package dev.friendnpcs;

import dev.friendnpcs.ExecutionMusic.DropStyle;
import dev.friendnpcs.ExecutionMusic.Style;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
 * All 21 scripted finisher choreographies (3 distinct scenes per NPC):
 * blends Marvel-style aerial beatdowns, multiverse/dimension throws (Nether, End, Sky),
 * Danganronpa-style psycho-pop spectacles, scary-piano dread, hyperpop glitches, and phonk-metal drops.
 */
final class FinisherCatalog {

    record Variant(String id, Style style, DropStyle dropStyle, Consumer<Finishers.Scene> play) {}

    private static final List<Variant> LUKE = List.of(
            new Variant("lag_switch", Style.PSYCHO_POP, DropStyle.GLITCH_CRASH, FinisherCatalog::lukeLagSwitch),
            new Variant("server_crash", Style.HYPERPOP, DropStyle.GLITCH_CRASH, FinisherCatalog::lukeServerCrash),
            new Variant("aerial_clip", Style.MARVEL_CINEMA, DropStyle.MACE_THUNDER, FinisherCatalog::lukeAerialClip)
    );
    private static final List<Variant> ALEX = List.of(
            new Variant("jackpot", Style.PSYCHO_POP, DropStyle.HOLLOW_BELL, FinisherCatalog::alexJackpot),
            new Variant("hell_express", Style.VOID_RIFT, DropStyle.PORTAL_IMPLOSION, FinisherCatalog::alexHellExpress),
            new Variant("civic_airstrike", Style.HYPERPOP, DropStyle.MACE_THUNDER, FinisherCatalog::alexCivicAirstrike)
    );
    private static final List<Variant> DEREK = List.of(
            new Variant("exes_swarm", Style.SCARY_PIANO, DropStyle.PIANO_SLAM, FinisherCatalog::derekExesSwarm),
            new Variant("mustang_launch", Style.MARVEL_CINEMA, DropStyle.MACE_THUNDER, FinisherCatalog::derekMustangLaunch),
            new Variant("heartbreak_rift", Style.HYPERPOP, DropStyle.GLITCH_CRASH, FinisherCatalog::derekHeartbreakRift)
    );
    private static final List<Variant> COOPER = List.of(
            new Variant("tornado", Style.PSYCHO_POP, DropStyle.HOLLOW_BELL, FinisherCatalog::cooperTornado),
            new Variant("tractor_orbit", Style.MARVEL_CINEMA, DropStyle.MACE_THUNDER, FinisherCatalog::cooperTractorOrbit),
            new Variant("nether_barn", Style.SCARY_PIANO, DropStyle.PIANO_SLAM, FinisherCatalog::cooperNetherBarn)
    );
    private static final List<Variant> LANDON = List.of(
            new Variant("dont_turn_around", Style.SCARY_PIANO, DropStyle.PIANO_SLAM, FinisherCatalog::landonDontTurnAround),
            new Variant("doomscroll_void", Style.VOID_RIFT, DropStyle.PORTAL_IMPLOSION, FinisherCatalog::landonDoomscrollVoid),
            new Variant("cloud_nine", Style.HYPERPOP, DropStyle.GLITCH_CRASH, FinisherCatalog::landonCloudNine)
    );
    private static final List<Variant> HONEY = List.of(
            new Variant("royal_harvest", Style.PSYCHO_POP, DropStyle.HOLLOW_BELL, FinisherCatalog::honeyRoyalHarvest),
            new Variant("hive_ascension", Style.SCARY_PIANO, DropStyle.PIANO_SLAM, FinisherCatalog::honeyHiveAscension),
            new Variant("nether_nectar", Style.VOID_RIFT, DropStyle.PORTAL_IMPLOSION, FinisherCatalog::honeyNetherNectar)
    );
    private static final List<Variant> PIG = List.of(
            new Variant("one_rep_max", Style.PHONK_METAL, DropStyle.MACE_THUNDER, FinisherCatalog::pigOneRepMax),
            new Variant("sky_superset", Style.MARVEL_CINEMA, DropStyle.MACE_THUNDER, FinisherCatalog::pigSkySuperset),
            new Variant("multiverse_bench", Style.PHONK_METAL, DropStyle.MACE_THUNDER, FinisherCatalog::pigMultiverseBench)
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
        s.title("LAG SWITCH: ON", "ping: 999ms", NamedTextColor.RED);
        s.hold();
        Mannequin luke = s.phantom(s.ring(4, 0, 1), s.f.nameComponent(), s.f.look());
        s.every(0, 5, 14, i -> {
            Location from = luke.getLocation();
            Location to = s.ring(ThreadLocalRandom.current().nextDouble(2.5, 4.5),
                    ThreadLocalRandom.current().nextDouble(0, Math.PI * 2), ThreadLocalRandom.current().nextDouble(0, 2.2));
            if (i % 2 == 0) {
                Mannequin ghost = s.phantom(from, Component.empty(), s.f.look());
                ghost.setCustomNameVisible(false);
                ghost.setGlowing(true);
                s.after(6L, ghost::remove);
            }
            s.w.spawnParticle(Particle.PORTAL, from.clone().add(0, 1, 0), 28, 0.3, 0.8, 0.3, 0.5);
            luke.teleport(s.facing(to));
            s.w.spawnParticle(Particle.REVERSE_PORTAL, to.clone().add(0, 1, 0), 28, 0.3, 0.8, 0.3, 0.05);
            s.sound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f + i * 0.05f);
            if (s.player != null) {
                s.player.sendActionBar(Component.text("ping: " + (400 + i * 60) + "ms  \u2582\u2581\u2581\u2581", NamedTextColor.RED));
                if (i % 3 == 2) {
                    Location l = s.anchor.clone();
                    l.setYaw(s.player.getYaw() + ThreadLocalRandom.current().nextFloat(-40f, 40f));
                    l.setPitch(s.player.getPitch());
                    s.player.teleport(l);
                }
            }
        });
        List<Mannequin> four = new ArrayList<>();
        s.after(70L, () -> {
            s.intensify();
            s.riser(16);
            luke.remove();
            for (int k = 0; k < 4; k++) {
                Location at = s.facing(s.ring(5, k * Math.PI / 2, 1.2));
                four.add(s.phantom(at, s.f.nameComponent(), s.f.look()));
                s.w.spawnParticle(Particle.REVERSE_PORTAL, at.clone().add(0, 1, 0), 36, 0.3, 0.8, 0.3, 0.05);
            }
            s.impact("glass");
            s.sayFriend("360.");
        });
        s.every(74, 1, 10, i -> {
            for (Mannequin m : four) {
                Location l = m.getLocation();
                l.setYaw(l.getYaw() + 36f);
                m.teleport(l);
            }
        });
        s.after(86L, () -> {
            s.sayFriend("no scope.");
            for (Mannequin m : four) s.beam(m.getLocation().add(0, 1.5, 0), s.chest(), Particle.ELECTRIC_SPARK);
            s.impact("air_hit");
            s.kill(" got 360 no-scoped by Luke");
        });
    }

    private static void lukeServerCrash(Finishers.Scene s) {
        s.title("PACKET LOSS", "java.lang.SkillIssueException", NamedTextColor.AQUA);
        s.hold();
        s.impact("glass");
        s.after(16L, () -> {
            // Dimension 1: End server shard
            Location endBase = s.enterRift(World.Environment.THE_END, Material.PURPUR_BLOCK, Material.OBSIDIAN, Particle.ELECTRIC_SPARK);
            s.sayFriend("lagged you straight into chunk 0,0.");
            s.intensify();
            List<Mannequin> clones = new ArrayList<>();
            for (int k = 0; k < 3; k++) {
                clones.add(s.phantom(s.ring(4.5, k * Math.PI * 2 / 3.0, 2.2), s.f.nameComponent(), s.f.look()));
            }
            s.every(2, 1, 32, i -> {
                Location hang = endBase.clone().add(0, 2.5 + Math.sin(i * 0.45) * 1.4, 0);
                s.suspendAt(hang);
                for (int k = 0; k < clones.size(); k++) {
                    double a = i * 0.25 + k * Math.PI * 2 / 3.0;
                    clones.get(k).teleport(s.facing(endBase.clone().add(Math.cos(a) * 3.8, 2.8 + Math.cos(i * 0.3 + k), Math.sin(a) * 3.8)));
                }
                if (i % 8 == 0) {
                    s.slashArc(s.chest(), 2.2, i * 0.7, Particle.ELECTRIC_SPARK);
                    s.impact("air_hit");
                    if (s.player != null) s.player.sendActionBar(Component.text("DESYNC #" + (i / 8 + 1) + " // packet dropped", NamedTextColor.AQUA));
                }
            });
        });
        s.after(52L, () -> {
            // Dimension 2: Nether overheated GPU core
            Location nethBase = s.enterRift(World.Environment.NETHER, Material.MAGMA_BLOCK, Material.REDSTONE_BLOCK, Particle.SOUL_FIRE_FLAME);
            s.sayFriend("bro my GPU is hitting 99\u00b0C.");
            s.riser(24);
            Mannequin big = s.phantomScaled(nethBase.clone().add(0, 1.5, -3.5), s.f.nameComponent(), s.f.look(), 1.8);
            s.every(2, 2, 12, i -> {
                s.suspendAt(nethBase.clone().add(0, 1.8 + i * 0.12, 0));
                s.shockRing(s.chest(), 1.2 + i * 0.25, Particle.FLAME, Color.fromRGB(0xFF4466));
                big.teleport(s.facing(nethBase.clone().add(Math.sin(i * 0.6) * 2.5, 2.0, -3.0)));
                if (i % 4 == 0) s.impact("slash");
            });
        });
        s.after(80L, () -> {
            // Rubber-band 24 blocks above origin and meteor slam
            s.returnToOrigin(0.0);
            Location sky = s.enterSkyStage(22);
            Location high = sky.clone().add(0, 20, 0);
            s.silence(8);
            s.sayFriend("reconnecting...");
            s.every(0, 1, 14, i -> {
                double y = 20.0 - (i * i) * 0.11;
                s.suspendAt(sky.clone().add(0, Math.max(0.2, y), 0));
                s.w.spawnParticle(Particle.REVERSE_PORTAL, s.victim.getLocation(), 8, 0.3, 0.4, 0.3, 0.05);
            });
            s.w.spawnParticle(Particle.ELECTRIC_SPARK, high, 30, 0.8, 0.8, 0.8, 0.2);
        });
        s.after(96L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.4, 0.2, 0.4, 0);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 4.2, Particle.ELECTRIC_SPARK, Color.fromRGB(0x33FFEE));
            s.impact("slam");
            s.kill(" disconnected from reality (Luke threw them through the server shards)");
        });
    }

    private static void lukeAerialClip(Finishers.Scene s) {
        s.title("MOM GET THE CAMERA", "skybox trickshot", NamedTextColor.GOLD);
        s.impact("braaam");
        Location base = s.enterSkyStage(22);
        s.launchUp(1.5);
        List<Mannequin> four = new ArrayList<>();
        s.after(14L, () -> {
            Location apex = base.clone().add(0, 16, 0);
            s.suspendAt(apex);
            for (int k = 0; k < 4; k++) {
                four.add(s.phantom(apex.clone().add(Math.cos(k * Math.PI / 2) * 5.0, 2.0, Math.sin(k * Math.PI / 2) * 5.0),
                        s.f.nameComponent(), s.f.look()));
            }
            s.intensify();
            s.riser(34);
            s.every(0, 1, 36, i -> {
                s.suspendAt(apex.clone().add(0, Math.sin(i * 0.2) * 0.5, 0));
                for (int k = 0; k < four.size(); k++) {
                    double a = i * 0.16 + k * Math.PI / 2;
                    double r = Math.max(2.6, 5.5 - i * 0.08);
                    four.get(k).teleport(s.facing(apex.clone().add(Math.cos(a) * r, 1.5 + Math.cos(i * 0.25 + k), Math.sin(a) * r)));
                }
                if (i % 10 == 0) {
                    s.slashArc(s.chest(), 2.5, i * 0.5, Particle.CRIT);
                    s.impact("air_hit");
                }
            });
        });
        s.after(52L, () -> {
            s.silence(12);
            s.sayFriend("clip it.");
            s.w.spawnParticle(Particle.END_ROD, s.chest(), 28, 0.5, 0.5, 0.5, 0.2);
        });
        s.after(64L, () -> {
            for (Mannequin m : four) s.beam(m.getLocation().add(0, 1.5, 0), s.chest(), Particle.END_ROD);
            s.every(0, 1, 10, i -> {
                double frac = (i + 1) / 10.0;
                s.suspendAt(base.clone().add(0, 16.0 * (1.0 - frac), 0));
                s.w.spawnParticle(Particle.GUST, s.victim.getLocation(), 2, 0.2, 0.2, 0.2, 0);
            });
        });
        s.after(75L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.5, 0.3, 0.5, 0);
            s.shockRing(s.anchor.clone().add(0, 0.2, 0), 4.5, Particle.END_ROD, Color.fromRGB(0xFFCC44));
            s.impact("slam");
            s.kill(" became the highlight reel of Luke's aerial montage");
        });
    }

    // ================================================================ ALEX (3)

    private static void alexJackpot(Finishers.Scene s) {
        s.title("\ud83c\udfb0  ALL IN  \ud83c\udfb0", "the house always wins", NamedTextColor.GREEN);
        s.hold();
        List<String> names = s.pluginRef.friends().get("alex") instanceof dev.friendnpcs.friends.Alex a ? a.crewNames() : List.of();
        int n = 9;
        s.every(0, 4, n, i -> {
            Location at = s.facing(s.ring(6, i * Math.PI * 2 / n, 0));
            String name = names.isEmpty() ? "" : names.get(i % names.size());
            Mannequin girl = s.phantom(at, Component.text(name, NamedTextColor.LIGHT_PURPLE), NpcBody.Skin.of(null, "girl" + (1 + i % 3)));
            girl.setCustomNameVisible(!name.isEmpty());
            s.w.spawnParticle(Particle.REVERSE_PORTAL, at.clone().add(0, 1, 0), 24, 0.3, 0.8, 0.3, 0.05);
            s.sound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1.6f);
        });
        List<ItemDisplay> tins = spawnZynRing(s, 8);
        String[] reel = {"7", "\ud83c\udf52", "Zyn", "BAR", "\ud83d\udc8e", "\ud83d\udd14"};
        double[] angle = {0};
        s.every(0, 1, 80, i -> {
            angle[0] += 0.05 + i * 0.004;
            double r = 4.0 - i * 0.035;
            for (int k = 0; k < tins.size(); k++) {
                double a = angle[0] + k * Math.PI / 4;
                tins.get(k).teleport(s.anchor.clone().add(Math.cos(a) * r, 1.1 + Math.sin(a * 2) * 0.3, Math.sin(a) * r));
            }
            if (i % Math.max(1, 6 - i / 15) == 0) s.sound(s.anchor, Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 0.8f + i * 0.012f);
            if (s.player != null && i % 3 == 0) {
                ThreadLocalRandom r2 = ThreadLocalRandom.current();
                s.player.sendActionBar(Component.text("[ " + reel[r2.nextInt(reel.length)] + " | " + reel[r2.nextInt(reel.length)]
                        + " | " + reel[r2.nextInt(reel.length)] + " ]", NamedTextColor.GOLD));
            }
        });
        s.after(78L, () -> s.riser(14));
        s.after(82L, () -> {
            s.intensify();
            if (s.player != null) s.player.sendActionBar(Component.text("[ 7 | 7 | 7 ]", NamedTextColor.GREEN));
            s.title("JACKPOT", "(for Alex)", NamedTextColor.GREEN);
            Location front = s.facing(s.inFront(1.6));
            s.phantom(front, s.f.nameComponent(), s.f.look());
            s.w.spawnParticle(Particle.REVERSE_PORTAL, front.clone().add(0, 1, 0), 40, 0.3, 0.8, 0.3, 0.05);
            s.sound(s.anchor, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.4f);
            s.sayFriend("cash out.");
        });
        s.every(86, 1, 6, i -> {
            for (ItemDisplay d : tins) d.teleport(d.getLocation().add(s.chest().toVector().subtract(d.getLocation().toVector()).multiply(0.45)));
        });
        s.after(93L, () -> {
            s.w.spawnParticle(Particle.HAPPY_VILLAGER, s.chest(), 70, 0.8, 0.8, 0.8);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.chest(), 1);
            s.impact("slam");
            s.kill(" hit Alex's jackpot");
        });
    }

    private static void alexHellExpress(Finishers.Scene s) {
        s.title("REPOSSESSED", "across every realm", NamedTextColor.DARK_RED);
        s.hold();
        s.portalRing(s.anchor.clone().add(0, 0.3, 0), new Vector(0, 1, 0), 2.5, Particle.SOUL_FIRE_FLAME, Color.fromRGB(0xFF2244));
        s.impact("braaam");
        s.after(14L, () -> {
            Location neth = s.enterRift(World.Environment.NETHER, Material.GOLD_BLOCK, Material.NETHER_BRICKS, Particle.FLAME);
            s.sayFriend("welcome to collections.");
            s.intensify();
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
            s.every(0, 1, 34, i -> {
                s.suspendAt(neth.clone().add(0, 1.4 + Math.sin(i * 0.25) * 0.8, 0));
                for (int k = 0; k < girls.size(); k++) {
                    double a = i * 0.22 + k * Math.PI * 2 / 3.0;
                    girls.get(k).teleport(s.facing(neth.clone().add(Math.cos(a) * 3.4, 2.0 + Math.cos(i * 0.35 + k), Math.sin(a) * 3.4)));
                }
                if (i % 10 == 0) {
                    s.shockRing(s.chest(), 2.8, Particle.FLAME, Color.fromRGB(0xFFCC22));
                    s.impact("slash");
                }
            });
        });
        s.after(52L, () -> {
            Location end = s.enterRift(World.Environment.THE_END, Material.EMERALD_BLOCK, Material.OBSIDIAN, Particle.SCULK_SOUL);
            s.silence(10);
            s.sayFriend("DOUBLE OR NOTHING!");
            s.phantomScaled(end.clone().add(0, 2.5, -3.5), s.f.nameComponent(), s.f.look(), 2.0);
            s.riser(18);
            s.every(2, 1, 18, i -> {
                s.suspendAt(end.clone().add(0, 2.2 + i * 0.2, 0));
                s.portalRing(s.chest(), new Vector(0, 1, 0), 3.2 - i * 0.12, Particle.REVERSE_PORTAL, Color.fromRGB(0x22FF88));
            });
        });
        s.after(74L, () -> {
            s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.5, 0.3, 0.5, 0);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 4.5, Particle.SOUL_FIRE_FLAME, Color.fromRGB(0xFF3355));
            s.impact("slam");
            s.kill(" got liquidated by Alex across Hell and the End");
        });
    }

    private static void alexCivicAirstrike(Finishers.Scene s) {
        s.title("VTEC JUST KICKED IN", "watch the bumper", NamedTextColor.BLUE);
        Location base = s.enterSkyStage(20);
        List<BlockDisplay> civic = s.spawnCar(base.clone().add(-8, 0, 0), Material.BLUE_CONCRETE, Material.LIGHT_BLUE_CONCRETE, -90f);
        s.impact("car");
        // Civic drifts straight into the victim
        s.every(0, 1, 16, i -> {
            double x = -8.0 + i * 0.5;
            s.moveCar(civic, base.clone().add(x, 0, 0), -90f);
            s.w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, base.clone().add(x - 1.5, 0.3, 0), 3, 0.3, 0.1, 0.3, 0.01);
        });
        s.after(16L, () -> {
            s.launchUp(1.45);
            s.sayFriend("later bro.");
            s.intensify();
            List<ItemDisplay> tins = spawnZynRing(s, 6);
            s.every(0, 1, 36, i -> {
                double y = Math.min(18.0, 2.0 + i * 0.65);
                Location cur = base.clone().add(0, y, 0);
                s.suspendAt(cur);
                for (int k = 0; k < tins.size(); k++) {
                    double a = i * 0.3 + k * Math.PI / 3.0;
                    tins.get(k).teleport(cur.clone().add(Math.cos(a) * 2.4, 0.6, Math.sin(a) * 2.4));
                }
                if (i % 9 == 0) {
                    s.w.spawnParticle(Particle.FIREWORK, cur, 18, 0.6, 0.6, 0.6, 0.15);
                    s.impact("air_hit");
                }
            });
        });
        s.after(54L, () -> {
            s.silence(10);
            s.riser(12);
            s.every(0, 1, 12, i -> {
                double cy = 22.0 - i * 1.8;
                double vy = 18.0 - i * 1.45;
                s.moveCar(civic, base.clone().add(0, Math.max(0.4, cy), 0), (i * 22f) % 360f);
                s.suspendAt(base.clone().add(0, Math.max(0.2, vy), 0));
            });
        });
        s.after(68L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.5, 0.4, 0.5, 0);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 4.6, Particle.COPPER_FIRE_FLAME, Color.fromRGB(0x3399FF));
            s.impact("slam");
            s.kill(" got T-boned in mid-air by Alex's Civic");
        });
    }

    // ================================================================ DEREK (3)

    private static void derekExesSwarm(Finishers.Scene s) {
        s.title("THEY ALL FOUND OUT", "and they blame you", NamedTextColor.LIGHT_PURPLE);
        s.hold();
        List<String> names = s.pluginRef.getConfig().getStringList("friends.derek.girlfriend-names");
        String[] lines = {"you said you'd text back", "who's Brianna??", "I SAW the Mustang at her house",
                "you're not even that tall", "my mom never liked you", "return my hoodie", "we were on a BREAK?",
                "I know about the others", "you're blocked. everywhere."};
        int n = 9;
        List<Vex> exes = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            String name = names.isEmpty() ? "Derek's ex" : names.get(k % names.size());
            Location at = s.ring(8, k * Math.PI * 2 / n, 2);
            Vex v = s.w.spawn(at, Vex.class, x -> {
                x.setAI(false);
                x.setGravity(false);
                x.setInvulnerable(true);
                x.setCharging(true);
                x.setLimitedLifetimeTicks(20 * 14);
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
        double[] spin = {0};
        boolean[] dove = new boolean[n];
        s.every(0, 1, 120, i -> {
            spin[0] += 0.09;
            double r = Math.max(2.2, 8 - i * 0.08);
            for (int k = 0; k < n; k++) {
                Vex v = exes.get(k);
                if (dove[k] || !v.isValid()) continue;
                double a = spin[0] + k * Math.PI * 2 / n;
                v.teleport(s.facing(s.anchor.clone().add(Math.cos(a) * r, 1.2 + Math.sin(spin[0] * 3 + k) * 0.8, Math.sin(a) * r)));
            }
            if (i % 9 == 0 && i / 9 < n) {
                int k = i / 9;
                s.whisper(exes.get(k).customName(), lines[k % lines.length]);
            }
        });
        s.after(64L, () -> s.intensify());
        for (int k = 0; k < n; k++) {
            int idx = k;
            long t = 70 + k * 6L;
            s.after(t, () -> dove[idx] = true);
            s.every(t, 1, 4, i -> {
                Vex v = exes.get(idx);
                if (!v.isValid()) return;
                Location at = v.getLocation();
                Vector to = s.chest().toVector().subtract(at.toVector());
                v.teleport(s.facing(at.add(to.multiply(i == 3 ? 1.0 : 0.4))));
                if (i == 3) {
                    s.w.spawnParticle(Particle.HEART, s.chest(), 4, 0.4, 0.4, 0.4);
                    s.sound(s.anchor, Sound.ENTITY_VEX_HURT, 1f, 1.2f + idx * 0.05f);
                    s.w.spawnParticle(Particle.SOUL, v.getLocation(), 12, 0.2, 0.2, 0.2, 0.05);
                    v.remove();
                }
            });
        }
        s.after(70 + (n - 1) * 6L + 4, () -> s.kill(" got ghosted by all of Derek's exes at once"));
    }

    private static void derekMustangLaunch(Finishers.Scene s) {
        s.title("HIGHWAY TO HEAVEN", "yellow Mustang uppercut", NamedTextColor.YELLOW);
        Location base = s.enterSkyStage(22);
        List<BlockDisplay> mustang = s.spawnCar(base.clone().add(-9, 0, 0), Material.YELLOW_CONCRETE, Material.BLACK_CONCRETE, -90f);
        s.impact("braaam");
        s.impact("car");
        s.every(0, 1, 16, i -> {
            double x = -9.0 + i * 0.56;
            s.moveCar(mustang, base.clone().add(x, 0, 0), -90f);
            s.w.spawnParticle(Particle.FLAME, base.clone().add(x - 1.6, 0.4, 0), 3, 0.2, 0.1, 0.2, 0.02);
        });
        Mannequin[] derek = new Mannequin[1];
        s.after(16L, () -> {
            s.launchUp(1.55);
            derek[0] = s.phantomScaled(base.clone().add(0, 15, -2.6), s.f.nameComponent(), s.f.look(), 1.4);
            s.intensify();
            s.every(0, 1, 42, i -> {
                double y = i < 10 ? 2.0 + i * 1.4 : 16.0 + Math.sin(i * 0.35) * 1.1;
                Location cur = base.clone().add(0, y, 0);
                s.suspendAt(cur);
                if (i >= 10 && i % 8 == 0) {
                    double a = i * 1.1;
                    Location dPos = cur.clone().add(Math.cos(a) * 2.2, 0.5, Math.sin(a) * 2.2);
                    derek[0].teleport(s.facing(dPos));
                    s.slashArc(s.chest(), 2.6, i * 0.7, Particle.ELECTRIC_SPARK);
                    s.faceTowards(dPos);
                    s.impact("air_hit");
                }
            });
        });
        s.after(60L, () -> {
            s.silence(12);
            s.riser(12);
            s.sayFriend("tell 'em Derek sent you.");
            if (derek[0] != null) derek[0].teleport(s.facing(base.clone().add(0, 19.5, 0)));
        });
        s.after(72L, () -> {
            s.every(0, 1, 10, i -> {
                double y = 16.0 * (1.0 - (i + 1) / 10.0);
                s.suspendAt(base.clone().add(0, Math.max(0.2, y), 0));
                if (derek[0] != null) derek[0].teleport(s.facing(base.clone().add(0, y + 2.2, 0)));
                s.w.spawnParticle(Particle.FLAME, s.victim.getLocation(), 5, 0.25, 0.25, 0.25, 0.02);
            });
        });
        s.after(84L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.5, 0.3, 0.5, 0);
            s.shockRing(s.anchor.clone().add(0, 0.25, 0), 4.8, Particle.FLAME, Color.fromRGB(0xFFDD22));
            s.impact("slam");
            s.kill(" got juggled through the stratosphere by Derek and his Mustang");
        });
    }

    private static void derekHeartbreakRift(Finishers.Scene s) {
        s.title("MIRROR DIMENSION", "four sprays too many", NamedTextColor.LIGHT_PURPLE);
        s.hold();
        s.impact("glass");
        s.after(14L, () -> {
            Location end = s.enterRift(World.Environment.THE_END, Material.AMETHYST_BLOCK, Material.MAGENTA_STAINED_GLASS, Particle.WITCH);
            s.sayFriend("yeah... I definitely sprayed too much.");
            List<Mannequin> four = new ArrayList<>();
            for (int k = 0; k < 4; k++) {
                four.add(s.phantom(s.ring(4.8, k * Math.PI / 2, 2.0), s.f.nameComponent(), s.f.look()));
            }
            s.intensify();
            s.riser(36);
            s.every(0, 2, 22, i -> {
                s.suspendAt(end.clone().add(0, 1.5 + Math.sin(i * 0.35) * 0.8, 0));
                double r = Math.max(2.6, 5.2 - i * 0.12);
                for (int k = 0; k < four.size(); k++) {
                    double a = i * 0.2 + k * Math.PI / 2;
                    four.get(k).teleport(s.facing(end.clone().add(Math.cos(a) * r, 2.0 + Math.cos(i * 0.3 + k), Math.sin(a) * r)));
                }
                s.portalRing(s.chest(), new Vector(0, 1, 0), r * 0.6, Particle.CHERRY_LEAVES, Color.fromRGB(0xFF66EE));
                if (i % 6 == 0) s.impact("glass");
            });
            s.after(46L, () -> {
                for (Mannequin m : four) s.beam(m.getLocation().add(0, 1.4, 0), s.chest(), Particle.WITCH);
                s.impact("glass");
            });
        });
        s.after(64L, () -> {
            s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 1, 0.4, 0.4, 0.4, 0);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 4.0, Particle.WITCH, Color.fromRGB(0xCC44FF));
            s.impact("glass");
            s.kill(" shattered inside Derek's Cologne Mirror Dimension");
        });
    }

    // ================================================================ COOPER (3)

    private static void cooperTornado(Finishers.Scene s) {
        s.title("TORNADO WARNING", "dad said this would happen", NamedTextColor.GOLD);
        s.sound(s.anchor, Sound.ITEM_ELYTRA_FLYING, 1.5f, 0.6f);
        List<Entity> debris = new ArrayList<>();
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
        Location base = s.anchor.clone();
        double[] spin = {0};
        s.every(0, 1, 60, i -> {
            Location here = s.victim.getLocation();
            double lift = i < 50 ? 0.42 : 0.0;
            Vector pull = base.toVector().subtract(here.toVector()).setY(0).multiply(0.3);
            s.victim.setVelocity(pull.setY(lift));
            s.victim.setFallDistance(0);
            spin[0] += 0.35;
            for (int k = 0; k < debris.size(); k++) {
                double a = spin[0] + k * Math.PI * 2 / debris.size();
                double r = 2.0 + (k % 3) * 0.6;
                double y = (k % 4) * 0.7 - 0.5;
                Location at = here.clone().add(Math.cos(a) * r, y, Math.sin(a) * r);
                at.setYaw((float) Math.toDegrees(a));
                debris.get(k).teleport(at);
            }
            if (i % 3 == 0) s.w.spawnParticle(Particle.CLOUD, here, 3, 0.8, 0.6, 0.8, 0.02);
            if (i % 10 == 0) s.sound(here, Sound.ENTITY_CHICKEN_HURT, 1f, 0.8f + i * 0.01f);
        });
        BlockDisplay[] anvil = new BlockDisplay[1];
        s.after(52L, () -> {
            s.intensify();
            s.riser(20);
            s.sayFriend("dad taught me this one.");
            Location top = s.victim.getLocation().add(0, 14, 0);
            anvil[0] = s.w.spawn(top, BlockDisplay.class, x -> {
                x.setBlock(Material.ANVIL.createBlockData());
                x.setTeleportDuration(1);
                x.setTransformation(new Transformation(new Vector3f(-1.5f, 0, -1.5f), new AxisAngle4f(),
                        new Vector3f(3f, 3f, 3f), new AxisAngle4f()));
            });
            s.own(anvil[0]);
            s.whisper(Component.text(s.pluginRef.getConfig().getString("friends.cooper.dad-name", "Cooper's Dad"), NamedTextColor.DARK_GREEN), "HEADS UP");
        });
        s.every(60, 1, 30, i -> {
            s.victim.setVelocity(new Vector(0, 0, 0));
            s.victim.setFallDistance(0);
            if (anvil[0] == null) return;
            Location head = s.victim.getLocation().add(0, 1.9, 0);
            Location a = anvil[0].getLocation();
            double gap = a.getY() - head.getY();
            if (gap > 0.1) anvil[0].teleport(a.subtract(0, Math.min(gap, 0.3 + i * 0.09), 0));
        });
        s.after(74L, () -> {
            s.sound(s.victim.getLocation(), Sound.BLOCK_ANVIL_LAND, 2f, 0.5f);
            s.impact("slam");
            for (Entity e : debris) {
                if (!e.isValid()) continue;
                e.getWorld().spawnParticle(Particle.POOF, e.getLocation(), 8, 0.2, 0.2, 0.2, 0.03);
                e.remove();
            }
            s.kill(" got hit by Cooper's tornado and then his dad's anvil");
        });
    }

    private static void cooperTractorOrbit(Finishers.Scene s) {
        s.title("HARVEST LAUNCH", "Cooper's Dad enters the chat", NamedTextColor.DARK_GREEN);
        Location base = s.enterSkyStage(24);
        String dadName = s.pluginRef.getConfig().getString("friends.cooper.dad-name", "Cooper's Dad");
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
        s.impact("braaam");
        s.whisper(Component.text(dadName, NamedTextColor.DARK_GREEN), "GET OFF MY LAWN.");
        s.after(14L, () -> {
            s.launchUp(1.6);
            s.intensify();
            s.every(0, 1, 38, i -> {
                double y = i < 12 ? 2.0 + i * 1.4 : 18.8 + Math.sin(i * 0.35) * 0.8;
                Location cur = base.clone().add(0, y, 0);
                s.suspendAt(cur);
                if (i >= 12 && i % 9 == 0) {
                    Location dp = cur.clone().add(Math.cos(i) * 2.5, 0.2, Math.sin(i) * 2.5);
                    dad.teleport(s.facing(dp));
                    s.slashArc(s.chest(), 2.8, i * 0.8, Particle.GUST);
                    s.impact("air_hit");
                }
            });
        });
        s.after(54L, () -> {
            s.silence(10);
            s.riser(12);
            s.whisper(Component.text(dadName, NamedTextColor.DARK_GREEN), "HARVEST TIME.");
            dad.teleport(s.facing(base.clone().add(0, 22.0, 0)));
        });
        s.after(64L, () -> {
            s.every(0, 1, 10, i -> {
                double y = 18.0 * (1.0 - (i + 1) / 10.0);
                s.suspendAt(base.clone().add(0, Math.max(0.2, y), 0));
                dad.teleport(s.facing(base.clone().add(0, y + 2.8, 0)));
            });
        });
        s.after(76L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.6, 0.3, 0.6, 0);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 5.0, Particle.CLOUD, Color.fromRGB(0xCC9933));
            s.impact("slam");
            s.kill(" got spiked into the crops by Cooper's Dad");
        });
    }

    private static void cooperNetherBarn(Finishers.Scene s) {
        s.title("SCARECROW FIELD", "don't step on the pumpkins", NamedTextColor.GOLD);
        s.hold();
        s.victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 20 * 6, 0));
        s.after(16L, () -> {
            Location neth = s.enterRift(World.Environment.NETHER, Material.SOUL_SAND, Material.JACK_O_LANTERN, Particle.SOUL);
            s.sayFriend("uh... wrong barn.");
            List<Phantom> birds = new ArrayList<>();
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
            s.intensify();
            s.every(0, 1, 44, i -> {
                s.suspendAt(neth.clone().add(0, 1.2 + Math.sin(i * 0.25) * 0.6, 0));
                for (int k = 0; k < birds.size(); k++) {
                    double a = i * 0.16 + k * Math.PI / 2;
                    double r = Math.max(1.8, 4.8 - i * 0.06);
                    birds.get(k).teleport(s.facing(neth.clone().add(Math.cos(a) * r, 2.2 + Math.sin(i * 0.3 + k), Math.sin(a) * r)));
                }
                if (i % 12 == 0) {
                    s.shockRing(s.chest(), 2.6, Particle.SOUL_FIRE_FLAME, Color.fromRGB(0xFF8800));
                    s.sound(s.anchor, Sound.ENTITY_PHANTOM_SWOOP, 1.2f, 0.7f);
                }
            });
            s.after(46L, () -> {
                s.silence(10);
                s.riser(12);
                s.w.strikeLightningEffect(s.anchor);
            });
        });
        s.after(74L, () -> {
            s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 1, 0.4, 0.3, 0.4, 0);
            s.impact("slam");
            s.kill(" wandered into Cooper's haunted Nether pumpkin patch");
        });
    }

    // ================================================================ LANDON (3)

    private static void landonDontTurnAround(Finishers.Scene s) {
        s.title("???", "don't turn around", NamedTextColor.DARK_GREEN);
        s.hold();
        s.victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 20 * 7, 0));
        Mannequin bf = s.phantom(s.behind(9), Component.text("???", NamedTextColor.DARK_PURPLE), NpcBody.Skin.of(
                s.pluginRef.getConfig().getString("friends.landon.boyfriend-skin", ""), "landon_bf"));
        Mannequin landon = s.phantom(s.ring(5, 0, 2.5), s.f.nameComponent(), s.f.look());
        landon.setGlowing(true);
        s.every(0, 2, 50, i -> {
            double r = Math.max(1.2, 5 - i * 0.08);
            for (int k = 0; k < 14; k++) {
                double a = k * Math.PI / 7 + i * 0.1;
                s.w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, s.anchor.clone().add(Math.cos(a) * r, 0.3, Math.sin(a) * r), 1, 0, 0.05, 0, 0.005);
            }
            landon.teleport(s.facing(s.ring(5, i * 0.12, 2.5 + Math.sin(i * 0.3) * 0.4)));
        });
        double[] dist = {9};
        s.every(0, 14, 7, i -> {
            dist[0] = Math.max(0.9, dist[0] - 1.3);
            Location from = bf.getLocation();
            Location to = s.facing(s.behind(dist[0]));
            s.w.spawnParticle(Particle.LARGE_SMOKE, from.clone().add(0, 1, 0), 18, 0.3, 0.8, 0.3, 0.02);
            bf.teleport(to);
            s.sound(s.anchor, Sound.ENTITY_WARDEN_HEARTBEAT, 1.5f, 1f + i * 0.1f);
            if (i == 4) s.intensify();
            if (s.player != null) s.player.sendActionBar(Component.text("? ".repeat(i + 1).trim(), NamedTextColor.DARK_PURPLE));
        });
        s.after(100L, () -> {
            s.sayFriend("babe. finish it.");
            Location face = s.facing(s.inFront(0.8));
            bf.teleport(face);
            s.w.spawnParticle(Particle.LARGE_SMOKE, face.clone().add(0, 1.5, 0), 50, 0.4, 0.4, 0.4, 0.05);
            s.sound(s.anchor, Sound.ENTITY_ENDERMAN_SCREAM, 1.5f, 0.6f);
            s.victim.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 30, 0));
        });
        s.after(108L, () -> s.kill(" turned around. ??? was right there"));
    }

    private static void landonDoomscrollVoid(Finishers.Scene s) {
        s.title("FOR YOU PAGE", "swiped into the void", NamedTextColor.LIGHT_PURPLE);
        s.hold();
        s.portalRing(s.anchor.clone().add(0, 1.5, 0), new Vector(0, 1, 0), 2.8, Particle.CHERRY_LEAVES, Color.fromRGB(0xFF77DD));
        s.after(14L, () -> {
            Location end = s.enterRift(World.Environment.THE_END, Material.PINK_CONCRETE, Material.END_ROD, Particle.CHERRY_LEAVES);
            s.sayFriend("watch this clip. wait\u2014");
            s.phantomScaled(end.clone().add(0, 4.8, -3.5), s.f.nameComponent(), s.f.look(), 1.6);
            Mannequin bf = s.phantomScaled(end.clone().add(4.0, 2.0, 0), Component.text("???", NamedTextColor.DARK_PURPLE),
                    NpcBody.Skin.of(s.pluginRef.getConfig().getString("friends.landon.boyfriend-skin", ""), "landon_bf"), 1.2);
            s.intensify();
            s.every(0, 1, 48, i -> {
                s.suspendAt(end.clone().add(0, 2.0 + Math.sin(i * 0.25) * 0.8, 0));
                s.w.spawnParticle(Particle.CHERRY_LEAVES, s.chest(), 4, 2.5, 1.5, 2.5, 0.02);
                if (i % 9 == 0) {
                    double a = i * 1.3;
                    Location bp = s.chest().add(Math.cos(a) * 2.8, Math.sin(i) * 0.6, Math.sin(a) * 2.8);
                    bf.teleport(s.facing(bp));
                    s.slashArc(s.chest(), 3.0, i * 0.9, Particle.SCULK_SOUL);
                    s.impact("slash");
                }
            });
            s.after(48L, () -> {
                s.silence(10);
                s.riser(12);
                bf.teleport(s.facing(s.inFront(1.1)));
            });
        });
        s.after(74L, () -> {
            s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.CHERRY_LEAVES, s.anchor.clone().add(0, 1.0, 0), 40, 1.5, 1.0, 1.5, 0.05);
            s.impact("slam");
            s.kill(" got swiped into the void by Landon's algorithm");
        });
    }

    private static void landonCloudNine(Finishers.Scene s) {
        s.title("CLOUD NINE", "zero gravity vibes", NamedTextColor.AQUA);
        Location base = s.enterSkyStage(20);
        s.launchUp(1.3);
        Mannequin bf = s.phantom(base.clone().add(0, 14, -4), Component.text("???", NamedTextColor.DARK_PURPLE),
                NpcBody.Skin.of(s.pluginRef.getConfig().getString("friends.landon.boyfriend-skin", ""), "landon_bf"));
        s.after(12L, () -> {
            Location apex = base.clone().add(0, 15, 0);
            s.intensify();
            s.riser(42);
            s.every(0, 1, 44, i -> {
                s.suspendAt(apex.clone().add(0, Math.sin(i * 0.18) * 0.8, 0));
                double r = Math.max(1.0, 4.2 - i * 0.07);
                s.portalRing(s.chest(), new Vector(Math.sin(i * 0.12), 1, Math.cos(i * 0.12)), r,
                        Particle.END_ROD, i % 2 == 0 ? Color.fromRGB(0xFF77CC) : Color.fromRGB(0x55EEFF));
                if (i % 7 == 0) {
                    double a = i * 0.9;
                    bf.teleport(s.facing(apex.clone().add(Math.cos(a) * r, 0.2, Math.sin(a) * r)));
                    s.impact("glass");
                }
            });
        });
        s.after(58L, () -> {
            s.silence(10);
            s.sayFriend("aesthetic.");
            s.shockRing(s.chest(), 1.2, Particle.CAMPFIRE_COSY_SMOKE, Color.fromRGB(0xFF77CC));
        });
        s.after(68L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 1, 0.4, 0.4, 0.4, 0);
            s.impact("slam");
            s.kill(" floated too high with Landon and ???");
        });
    }

    // ================================================================ HONEY KEEPER (3)

    private static void honeyRoyalHarvest(Finishers.Scene s) {
        s.title("THE ROYAL HARVEST", "sealed in amber", NamedTextColor.GOLD);
        s.hold();
        Location over = s.anchor.clone().add(0, 3.6, 0);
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
        List<Bee> bees = spawnBeeRing(s, 6, 4.2, 2.0);
        s.every(0, 2, 34, i -> {
            double rad = Math.max(0.8, 4.2 - i * 0.10);
            double angBase = i * 0.28;
            for (int k = 0; k < bees.size(); k++) {
                Location to = s.facing(s.ring(rad, angBase + k * Math.PI / 3.0, 1.4 + Math.sin(i * 0.3 + k) * 0.5));
                bees.get(k).teleport(to);
                s.w.spawnParticle(Particle.FALLING_HONEY, to, 2, 0.15, 0.15, 0.15, 0);
            }
            s.shockRing(s.anchor.clone().add(0, 0.8 + (i % 4) * 0.35, 0), rad, Particle.WAX_ON, null);
            if (i % 4 == 0) s.sound(s.anchor, Sound.BLOCK_HONEY_BLOCK_SLIDE, 0.9f, 0.8f + i * 0.02f);
            if (i == 22) s.intensify();
            sovereign.teleport(s.facing(s.anchor.clone().add(0, Math.max(1.8, 3.6 - i * 0.05), 0)));
        });
        s.after(70L, () -> {
            for (Bee bee : bees) if (bee.isValid()) s.beam(bee.getLocation(), s.chest(), Particle.FALLING_HONEY);
            s.w.spawnParticle(Particle.FALLING_HONEY, s.chest(), 65, 0.8, 1.0, 0.8, 0);
            s.w.spawnParticle(Particle.WAX_ON, s.chest(), 45, 0.8, 0.9, 0.8, 0);
            s.impact("honey");
            s.kill(" was sealed in amber by " + s.f.name());
        });
    }

    private static void honeyHiveAscension(Finishers.Scene s) {
        s.title("AMBER COFFIN", "slow and golden", NamedTextColor.GOLD);
        Location base = s.enterSkyStage(20);
        s.victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 20 * 5, 0));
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
        List<BlockDisplay> slabs = new ArrayList<>();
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
        s.sayFriend("come closer, darling. slow.");
        s.every(0, 1, 52, i -> {
            double y = Math.min(15.0, 1.5 + i * 0.42);
            Location cur = base.clone().add(0, y, 0);
            s.suspendAt(cur);
            double dist = Math.max(0.85, 4.5 - i * 0.08);
            for (int k = 0; k < slabs.size(); k++) {
                double a = k * Math.PI / 2 + i * 0.04;
                Location st = cur.clone().add(Math.cos(a) * dist, 1.0, Math.sin(a) * dist);
                st.setYaw((float) Math.toDegrees(Math.atan2(-Math.cos(a), -Math.sin(a))));
                slabs.get(k).teleport(st);
            }
            giant.teleport(s.facing(cur.clone().add(0, 0.5, -4.0)));
            if (i == 28) {
                s.intensify();
                s.riser(24);
            }
            if (i % 10 == 0) s.impact("honey");
        });
        s.after(54L, () -> {
            s.silence(10);
            s.every(0, 1, 10, i -> {
                double y = 15.0 * (1.0 - (i + 1) / 10.0);
                s.suspendAt(base.clone().add(0, Math.max(0.2, y), 0));
            });
        });
        s.after(66L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.FALLING_HONEY, s.anchor.clone().add(0, 1, 0), 80, 1.0, 1.0, 1.0, 0);
            s.impact("honey");
            s.impact("slam");
            s.kill(" was lifted into the sky and entombed in amber by " + s.f.name());
        });
    }

    private static void honeyNetherNectar(Finishers.Scene s) {
        s.title("CARAMELIZED", "slow burn in the Nether", NamedTextColor.GOLD);
        s.hold();
        s.portalRing(s.anchor.clone().add(0, 0.4, 0), new Vector(0, 1, 0), 2.5, Particle.FALLING_HONEY, Color.fromRGB(0xFFAA22));
        s.after(14L, () -> {
            Location neth = s.enterRift(World.Environment.NETHER, Material.HONEY_BLOCK, Material.HONEYCOMB_BLOCK, Particle.FLAME);
            s.sayFriend("warmed you right up, baby.");
            List<Bee> bees = spawnBeeRing(s, 6, 3.8, 2.0);
            s.intensify();
            s.riser(36);
            s.every(0, 1, 40, i -> {
                s.suspendAt(neth.clone().add(0, 1.4 + Math.sin(i * 0.2) * 0.8, 0));
                for (int k = 0; k < bees.size(); k++) {
                    double a = i * 0.22 + k * Math.PI / 3.0;
                    bees.get(k).teleport(s.facing(neth.clone().add(Math.cos(a) * (3.6 - i * 0.05), 1.6 + Math.cos(i * 0.3 + k), Math.sin(a) * (3.6 - i * 0.05))));
                }
                if (i % 10 == 0) {
                    s.shockRing(s.chest(), 2.8, Particle.FLAME, Color.fromRGB(0xFFAA00));
                    s.impact("honey");
                }
            });
        });
        s.after(60L, () -> {
            s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.FALLING_HONEY, s.anchor.clone().add(0, 1, 0), 60, 0.9, 1.0, 0.9, 0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 1, 0.4, 0.3, 0.4, 0);
            s.impact("slam");
            s.kill(" got caramelized in the Nether apiary by " + s.f.name());
        });
    }

    // ================================================================ JACKED PIG (3)

    private static void pigOneRepMax(Finishers.Scene s) {
        s.title("THE ONE-REP MAX", "crushed under the bar", NamedTextColor.LIGHT_PURPLE);
        s.hold();
        Location over = s.anchor.clone().add(0, 4.8, 0);
        Mannequin titan = s.phantomScaled(over, s.f.nameComponent(), s.f.look(), 3.0);

        List<BlockDisplay> bar = new ArrayList<>();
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

        s.every(0, 2, 34, i -> {
            double yOff = i < 16 ? 4.8 + i * 0.14 : Math.max(0.6, 7.04 - (i - 16) * 0.39);
            Location at = s.anchor.clone().add(0, yOff, 0);
            for (BlockDisplay part : bar) part.teleport(at);
            titan.teleport(s.facing(s.anchor.clone().add(0, Math.max(1.2, 4.2 - i * 0.08), -3.2)));
            if (i == 16) {
                s.intensify();
                s.riser(18);
            }
            if (i % 5 == 0) {
                s.sound(at, Sound.BLOCK_ANVIL_PLACE, 0.75f, 0.6f + i * 0.02f);
                s.w.spawnParticle(Particle.FLAME, at, 8, 1.8, 0.2, 0.5, 0.02);
            }
        });
        s.after(70L, () -> {
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor.clone().add(0, 0.5, 0), 2, 0.6, 0.3, 0.6, 0);
            s.w.spawnParticle(Particle.CRIT, s.anchor.clone().add(0, 0.8, 0), 40, 1.2, 0.5, 1.2, 0.25);
            s.sound(s.anchor, Sound.BLOCK_ANVIL_LAND, 1.8f, 0.5f);
            s.impact("slam");
            s.kill(" failed to rack the weight against " + s.f.name());
        });
    }

    private static void pigSkySuperset(Finishers.Scene s) {
        s.title("SKY SUPERSET", "no rest between sets", NamedTextColor.LIGHT_PURPLE);
        Location base = s.enterSkyStage(24);
        Mannequin titan = s.phantomScaled(base.clone().add(0, 0, -2.5), s.f.nameComponent(), s.f.look(), 2.8);
        s.impact("braaam");
        s.after(10L, () -> {
            s.launchUp(1.6);
            s.intensify();
            s.every(0, 1, 44, i -> {
                double y = i < 12 ? 2.0 + i * 1.5 : 20.0 + Math.sin(i * 0.35) * 0.8;
                Location cur = base.clone().add(0, y, 0);
                s.suspendAt(cur);
                if (i >= 12 && i % 8 == 0) {
                    double a = i * 1.45;
                    Location tp = cur.clone().add(Math.cos(a) * 3.0, 0.4, Math.sin(a) * 3.0);
                    titan.teleport(s.facing(tp));
                    s.slashArc(s.chest(), 3.2, i * 0.85, Particle.CRIT);
                    s.faceTowards(tp);
                    s.impact("air_hit");
                }
            });
        });
        s.after(56L, () -> {
            s.silence(12);
            s.riser(12);
            s.sayFriend("FAILURE REP.");
            titan.teleport(s.facing(base.clone().add(0, 23.0, 0)));
        });
        s.after(68L, () -> {
            s.every(0, 1, 10, i -> {
                double y = 20.0 * (1.0 - (i + 1) / 10.0);
                s.suspendAt(base.clone().add(0, Math.max(0.2, y), 0));
                titan.teleport(s.facing(base.clone().add(0, y + 3.0, 0)));
                s.w.spawnParticle(Particle.FLAME, s.victim.getLocation(), 6, 0.3, 0.3, 0.3, 0.03);
            });
        });
        s.after(80L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 2, 0.6, 0.3, 0.6, 0);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 5.2, Particle.FLAME, Color.fromRGB(0xFF4477));
            s.impact("slam");
            s.kill(" got piledriven from low orbit by " + s.f.name());
        });
    }

    private static void pigMultiverseBench(Finishers.Scene s) {
        s.title("MULTIVERSE BENCH", "punched across dimensions", NamedTextColor.RED);
        s.hold();
        s.phantomScaled(s.inFront(2.8), s.f.nameComponent(), s.f.look(), 2.8);
        s.impact("braaam");
        s.after(14L, () -> {
            // Punch 1: Straight into The Nether
            s.impact("glass");
            s.impact("slam");
            Location neth = s.enterRift(World.Environment.NETHER, Material.IRON_BLOCK, Material.MAGMA_BLOCK, Particle.FLAME);
            s.sayFriend("SET ONE: HELL.");
            s.intensify();
            Mannequin nPig = s.phantomScaled(neth.clone().add(0, 0.5, -3.5), s.f.nameComponent(), s.f.look(), 2.6);
            s.every(0, 1, 24, i -> {
                s.suspendAt(neth.clone().add(0, 1.4 + Math.sin(i * 0.4) * 0.7, 0));
                nPig.teleport(s.facing(neth.clone().add(Math.sin(i * 0.45) * 2.5, 1.0, -3.2)));
                if (i % 8 == 0) {
                    s.slashArc(s.chest(), 3.0, i * 0.6, Particle.FLAME);
                    s.impact("air_hit");
                }
            });
        });
        s.after(42L, () -> {
            // Punch 2: Blasted straight into The End
            s.impact("glass");
            s.impact("slam");
            Location end = s.enterRift(World.Environment.THE_END, Material.POLISHED_BLACKSTONE, Material.IRON_BLOCK, Particle.ELECTRIC_SPARK);
            s.sayFriend("SET TWO: THE VOID.");
            s.riser(24);
            Mannequin ePig = s.phantomScaled(end.clone().add(0, 2.0, -3.5), s.f.nameComponent(), s.f.look(), 2.8);
            s.every(0, 1, 24, i -> {
                s.suspendAt(end.clone().add(0, 2.0 + i * 0.12, 0));
                ePig.teleport(s.facing(end.clone().add(Math.cos(i * 0.35) * 2.8, 2.0, Math.sin(i * 0.35) * 2.8)));
                s.portalRing(s.chest(), new Vector(0, 1, 0), 3.4 - i * 0.08, Particle.PORTAL, Color.fromRGB(0xFF3366));
                if (i % 8 == 0) s.impact("slash");
            });
        });
        s.after(70L, () -> {
            // Punch 3: Spiked back through the Overworld sky
            s.returnToOrigin(0.0);
            Location sky = s.enterSkyStage(22);
            s.silence(10);
            s.sayFriend("SET THREE: EARTH.");
            s.every(0, 1, 10, i -> {
                double y = 20.0 * (1.0 - (i + 1) / 10.0);
                s.suspendAt(sky.clone().add(0, Math.max(0.2, y), 0));
                s.w.spawnParticle(Particle.EXPLOSION, s.victim.getLocation(), 1, 0.3, 0.3, 0.3, 0);
            });
        });
        s.after(82L, () -> {
            if (s.inRift) s.returnToOrigin(0.0);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor, 3, 0.8, 0.4, 0.8, 0);
            s.shockRing(s.anchor.clone().add(0, 0.3, 0), 5.5, Particle.FLAME, Color.fromRGB(0xFF2255));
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
