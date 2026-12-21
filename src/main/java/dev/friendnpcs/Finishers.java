package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vex;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntConsumer;

/**
 * How each friend kills you when you push them too far. Every one is a short scripted scene: they
 * teleport around you, fly around you, send ghosts, and then you die. Nothing here breaks blocks.
 * Everything spawned belongs to the victim ("summon:fx:<uuid>"), so /friends calm ends a scene.
 */
final class Finishers {

    private final FriendNPCsPlugin plugin;
    private final Map<UUID, Integer> running = new HashMap<>();
    private int nextToken;

    /** Called with the victim's death message right before the kill, so the death event can use it. */
    interface Killer {
        void killing(UUID victim, String deathMessage);
    }

    private final Killer killer;

    Finishers(FriendNPCsPlugin plugin, Killer killer) {
        this.plugin = plugin;
        this.killer = killer;
    }

    /** True while a finisher is landing its own killing blow (so it isn't intercepted). */
    private boolean killing;

    boolean killing() {
        return killing;
    }

    boolean busy(UUID victim) {
        return running.containsKey(victim);
    }

    /** Stops a scene in progress (its pieces are removed by the next step or by /friends calm). */
    void cancel(UUID victim) {
        running.remove(victim);
    }

    void run(Friend f, LivingEntity victim, String line) {
        if (running.containsKey(victim.getUniqueId())) return;
        Scene s = new Scene(f, victim, ++nextToken);
        running.put(victim.getUniqueId(), s.token);
        if (f.isSpawned()) f.say(line);
        if (plugin.getConfig().getBoolean("retaliation.finisher-music", true)) {
            ExecutionMusic.Theme theme = switch (f.id) {
                case "luke" -> ExecutionMusic.Theme.LUKE;
                case "alex" -> ExecutionMusic.Theme.ALEX;
                case "derek" -> ExecutionMusic.Theme.DEREK;
                case "cooper" -> ExecutionMusic.Theme.COOPER;
                case HoneyKeeper.ID -> ExecutionMusic.Theme.HONEY;
                case JackedPig.ID -> ExecutionMusic.Theme.PIG;
                default -> ExecutionMusic.Theme.LANDON;
            };
            s.music = ExecutionMusic.start(plugin, () -> s.anchor, s::musicListeners, theme, 0.9f);
        }
        switch (f.id) {
            case "luke" -> luke(s);
            case "alex" -> alex(s);
            case "derek" -> derek(s);
            case "cooper" -> cooper(s);
            case HoneyKeeper.ID -> honeykeeper(s);
            case JackedPig.ID -> jackedpig(s);
            default -> landon(s);
        }
        // whatever happens, everything's gone after 14 seconds
        Bukkit.getScheduler().runTaskLater(plugin, s::end, 20L * 14);
    }

    // ================================================================ Jacked Pig: the one-rep max

    private void jackedpig(Scene s) {
        s.title("THE ONE-REP MAX", "crushed under the bar", NamedTextColor.LIGHT_PURPLE);
        s.hold();
        Location over = s.anchor.clone().add(0, 4.8, 0);
        Mannequin titan = s.w.spawn(over, Mannequin.class, m -> {
            m.customName(s.f.nameComponent());
            m.setCustomNameVisible(true);
            m.setDescription(null);
            m.setImmovable(true);
            m.setGravity(false);
            m.setSilent(true);
            m.setInvulnerable(true);
            var prof = s.f.look().profile();
            if (prof != null) m.setProfile(prof);
            var sc = m.getAttribute(org.bukkit.attribute.Attribute.SCALE);
            if (sc != null) sc.setBaseValue(3.0);
        });
        s.own(titan);

        // Giant barbell built from BlockDisplays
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

        // Tension rise, then heavy barbell drop
        s.every(0, 2, 34, i -> {
            double yOff = i < 16 ? 4.8 + i * 0.14 : Math.max(0.6, 7.04 - (i - 16) * 0.39);
            Location at = s.anchor.clone().add(0, yOff, 0);
            for (BlockDisplay part : bar) part.teleport(at);
            titan.teleport(s.facing(s.anchor.clone().add(0, Math.max(1.2, 4.2 - i * 0.08), -3.2)));
            if (i % 5 == 0) {
                s.sound(at, Sound.BLOCK_ANVIL_PLACE, 0.75f, 0.6f + i * 0.02f);
                s.w.spawnParticle(Particle.FLAME, at, 8, 1.8, 0.2, 0.5, 0.02);
            }
        });

        s.after(70L, () -> {
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.anchor.clone().add(0, 0.5, 0), 2, 0.6, 0.3, 0.6, 0);
            s.w.spawnParticle(Particle.CRIT, s.anchor.clone().add(0, 0.8, 0), 40, 1.2, 0.5, 1.2, 0.25);
            s.sound(s.anchor, Sound.BLOCK_ANVIL_LAND, 1.8f, 0.5f);
            s.kill(" failed to rack the weight against " + s.f.name());
        });
    }

    // ================================================================ Honey Keeper: the royal harvest

    private void honeykeeper(Scene s) {
        s.title("THE ROYAL HARVEST", "sealed in amber", NamedTextColor.GOLD);
        s.hold();
        Location over = s.anchor.clone().add(0, 3.6, 0);
        org.bukkit.entity.Villager sovereign = s.w.spawn(over, org.bukkit.entity.Villager.class, v -> {
            v.customName(s.f.nameComponent());
            v.setCustomNameVisible(true);
            v.setProfession(org.bukkit.entity.Villager.Profession.FARMER);
            v.setVillagerType(org.bukkit.entity.Villager.Type.PLAINS);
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

        List<org.bukkit.entity.Bee> bees = new ArrayList<>();
        for (int k = 0; k < 6; k++) {
            Location at = s.ring(4.2, k * Math.PI / 3.0, 2.0);
            org.bukkit.entity.Bee bee = s.w.spawn(at, org.bukkit.entity.Bee.class, b -> {
                b.setAI(false);
                b.setGravity(false);
                b.setInvulnerable(true);
                b.setSilent(true);
                b.setHasStung(false);
            });
            s.own(bee);
            bees.add(bee);
        }

        // Orbiting bees and amber rings tighten around the victim
        s.every(0, 2, 34, i -> {
            double rad = Math.max(0.8, 4.2 - i * 0.10);
            double angBase = i * 0.28;
            for (int k = 0; k < bees.size(); k++) {
                Location to = s.facing(s.ring(rad, angBase + k * Math.PI / 3.0, 1.4 + Math.sin(i * 0.3 + k) * 0.5));
                bees.get(k).teleport(to);
                s.w.spawnParticle(Particle.FALLING_HONEY, to, 2, 0.15, 0.15, 0.15, 0);
            }
            for (int k = 0; k < 12; k++) {
                double a = angBase + k * Math.PI / 6.0;
                Location ringAt = s.anchor.clone().add(Math.cos(a) * rad, 0.6 + (i % 4) * 0.35, Math.sin(a) * rad);
                s.w.spawnParticle(Particle.WAX_ON, ringAt, 1, 0, 0, 0, 0);
            }
            if (i % 4 == 0) s.sound(s.anchor, Sound.BLOCK_HONEY_BLOCK_SLIDE, 0.9f, 0.8f + i * 0.02f);
            if (i % 6 == 0) s.sound(s.anchor, Sound.BLOCK_BEEHIVE_DRIP, 1.0f, 0.9f + i * 0.02f);
            sovereign.teleport(s.facing(s.anchor.clone().add(0, Math.max(1.8, 3.6 - i * 0.05), 0)));
        });

        s.after(70L, () -> {
            for (org.bukkit.entity.Bee bee : bees) {
                if (bee.isValid()) s.beam(bee.getLocation(), s.chest(), Particle.FALLING_HONEY);
            }
            s.w.spawnParticle(Particle.FALLING_HONEY, s.chest(), 65, 0.8, 1.0, 0.8, 0);
            s.w.spawnParticle(Particle.WAX_ON, s.chest(), 45, 0.8, 0.9, 0.8, 0);
            s.sound(s.anchor, Sound.BLOCK_HONEY_BLOCK_FALL, 1.5f, 0.65f);
            s.sound(s.anchor, Sound.ENTITY_BEE_LOOP_AGGRESSIVE, 1.4f, 1.2f);
            s.kill(" was sealed in amber by " + s.f.name());
        });
    }

    // ================================================================ Luke: lag switch

    private void luke(Scene s) {
        s.title("LAG SWITCH: ON", "ping: 999ms", NamedTextColor.RED);
        s.hold();
        Mannequin luke = s.phantom(s.ring(4, 0, 1), s.f.nameComponent(), s.f.look());
        // he blinks around you, leaving afterimages, faster and faster
        s.every(0, 5, 14, i -> {
            Location from = luke.getLocation();
            Location to = s.ring(ThreadLocalRandom.current().nextDouble(2.5, 4.5),
                    ThreadLocalRandom.current().nextDouble(0, Math.PI * 2), ThreadLocalRandom.current().nextDouble(0, 2.2));
            if (i % 2 == 0) {
                Mannequin ghost = s.phantom(from, Component.text(""), s.f.look());
                ghost.setCustomNameVisible(false);
                ghost.setGlowing(true);
                s.after(6L, ghost::remove);
            }
            s.w.spawnParticle(Particle.PORTAL, from.clone().add(0, 1, 0), 30, 0.3, 0.8, 0.3, 0.5);
            luke.teleport(s.facing(to));
            s.w.spawnParticle(Particle.REVERSE_PORTAL, to.clone().add(0, 1, 0), 30, 0.3, 0.8, 0.3, 0.05);
            s.sound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f + i * 0.05f);
            if (s.player != null) {
                s.player.sendActionBar(Component.text("ping: " + (400 + i * 60) + "ms  ▂▁▁▁", NamedTextColor.RED));
                if (i % 3 == 2) { // rubber-banding: your camera snaps around
                    Location l = s.anchor.clone();
                    l.setYaw(s.player.getYaw() + ThreadLocalRandom.current().nextFloat(-40f, 40f));
                    l.setPitch(s.player.getPitch());
                    s.player.teleport(l);
                }
            }
        });
        // four of him, all around you, spinning
        List<Mannequin> four = new ArrayList<>();
        s.after(72L, () -> {
            luke.remove();
            for (int k = 0; k < 4; k++) {
                Location at = s.facing(s.ring(5, k * Math.PI / 2, 1.2));
                four.add(s.phantom(at, s.f.nameComponent(), s.f.look()));
                s.w.spawnParticle(Particle.REVERSE_PORTAL, at.clone().add(0, 1, 0), 40, 0.3, 0.8, 0.3, 0.05);
            }
            s.sound(s.anchor, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1.2f, 1f);
            if (s.f.isSpawned()) s.f.say("360.");
        });
        s.every(74, 1, 10, i -> {
            for (Mannequin m : four) {
                Location l = m.getLocation();
                l.setYaw(l.getYaw() + 36f);
                m.teleport(l);
            }
        });
        s.after(86L, () -> {
            if (s.f.isSpawned()) s.f.say("no scope.");
            for (Mannequin m : four) s.beam(m.getLocation().add(0, 1.5, 0), s.chest(), Particle.CRIT);
            s.sound(s.anchor, Sound.ENTITY_ARROW_HIT_PLAYER, 1.5f, 0.6f);
            s.kill(" got 360 no-scoped by Luke");
        });
    }

    // ================================================================ Alex: jackpot

    private void alex(Scene s) {
        s.title("🎰  ALL IN  🎰", "the house always wins", NamedTextColor.GREEN);
        s.hold();
        // his 9 blink in around you, one by one
        List<String> names = plugin.friends().get("alex") instanceof dev.friendnpcs.friends.Alex a ? a.crewNames() : List.of();
        int n = 9;
        s.every(0, 4, n, i -> {
            Location at = s.facing(s.ring(6, i * Math.PI * 2 / n, 0));
            String name = names.isEmpty() ? "" : names.get(i % names.size());
            Mannequin girl = s.phantom(at, Component.text(name, NamedTextColor.LIGHT_PURPLE), NpcBody.Skin.of(null, "girl" + (1 + i % 3)));
            girl.setCustomNameVisible(!name.isEmpty());
            s.w.spawnParticle(Particle.REVERSE_PORTAL, at.clone().add(0, 1, 0), 25, 0.3, 0.8, 0.3, 0.05);
            s.sound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1.6f);
        });
        // a roulette wheel of Zyn tins, spinning in and speeding up
        List<ItemDisplay> tins = new ArrayList<>();
        ItemStack tin = new ItemStack(Material.SNOWBALL);
        ItemMeta meta = tin.getItemMeta();
        meta.setItemModel(new NamespacedKey("friendnpcs", "nic_tin"));
        tin.setItemMeta(meta);
        for (int k = 0; k < 8; k++) {
            ItemDisplay d = s.w.spawn(s.anchor.clone().add(0, 1, 0), ItemDisplay.class, x -> {
                x.setItemStack(tin);
                x.setBillboard(Display.Billboard.CENTER);
                x.setTeleportDuration(2);
                x.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(1.3f, 1.3f, 1.3f), new AxisAngle4f()));
            });
            s.own(d);
            tins.add(d);
        }
        String[] reel = {"7", "🍒", "Zyn", "BAR", "💎", "🔔"};
        double[] angle = {0};
        s.every(0, 1, 80, i -> {
            double speed = 0.05 + i * 0.004;
            angle[0] += speed;
            double r = 4.0 - i * 0.035;
            for (int k = 0; k < tins.size(); k++) {
                double a = angle[0] + k * Math.PI / 4;
                tins.get(k).teleport(s.anchor.clone().add(Math.cos(a) * r, 1.1 + Math.sin(a * 2) * 0.3, Math.sin(a) * r));
            }
            int clickEvery = Math.max(1, 6 - i / 15);
            if (i % clickEvery == 0) s.sound(s.anchor, Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 0.8f + i * 0.012f);
            if (s.player != null && i % 3 == 0) {
                ThreadLocalRandom r2 = ThreadLocalRandom.current();
                s.player.sendActionBar(Component.text("[ " + reel[r2.nextInt(reel.length)] + " | " + reel[r2.nextInt(reel.length)]
                        + " | " + reel[r2.nextInt(reel.length)] + " ]", NamedTextColor.GOLD));
            }
        });
        s.after(82L, () -> {
            if (s.player != null) {
                s.player.sendActionBar(Component.text("[ 7 | 7 | 7 ]", NamedTextColor.GREEN));
                s.title("JACKPOT", "(for Alex)", NamedTextColor.GREEN);
            }
            Location front = s.facing(s.inFront(1.6));
            s.phantom(front, s.f.nameComponent(), s.f.look());
            s.w.spawnParticle(Particle.REVERSE_PORTAL, front.clone().add(0, 1, 0), 40, 0.3, 0.8, 0.3, 0.05);
            s.sound(s.anchor, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.4f);
            if (s.f.isSpawned()) s.f.say("cash out.");
        });
        s.every(86, 1, 6, i -> {
            for (ItemDisplay d : tins) d.teleport(d.getLocation().add(s.chest().toVector().subtract(d.getLocation().toVector()).multiply(0.45)));
        });
        s.after(93L, () -> {
            s.w.spawnParticle(Particle.HAPPY_VILLAGER, s.chest(), 80, 0.8, 0.8, 0.8);
            s.w.spawnParticle(Particle.EXPLOSION_EMITTER, s.chest(), 1);
            s.sound(s.anchor, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 1.2f);
            s.kill(" hit Alex's jackpot");
        });
    }

    // ================================================================ Derek: every ex at once

    private void derek(Scene s) {
        s.title("THEY ALL FOUND OUT", "and they blame you", NamedTextColor.LIGHT_PURPLE);
        s.hold();
        List<String> names = plugin.getConfig().getStringList("friends.derek.girlfriend-names");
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
                x.setSilent(false);
                x.setCharging(true);
                x.setLimitedLifetimeTicks(20 * 13);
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
        // a spiral that tightens around you
        double[] spin = {0};
        boolean[] dove = new boolean[n];
        s.every(0, 1, 120, i -> {
            spin[0] += 0.09;
            double r = Math.max(2.2, 8 - i * 0.08);
            for (int k = 0; k < n; k++) {
                Vex v = exes.get(k);
                if (dove[k] || !v.isValid()) continue;
                double a = spin[0] + k * Math.PI * 2 / n;
                Location at = s.anchor.clone().add(Math.cos(a) * r, 1.2 + Math.sin(spin[0] * 3 + k) * 0.8, Math.sin(a) * r);
                v.teleport(s.facing(at));
            }
            if (i % 9 == 0 && i / 9 < n) {
                int k = i / 9;
                s.whisper(exes.get(k).customName(), lines[k % lines.length]);
            }
        });
        // one by one they dive at you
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
                    if (idx < n - 1) {
                        s.victim.damage(1.5);
                        s.victim.setNoDamageTicks(0);
                    }
                    s.w.spawnParticle(Particle.SOUL, v.getLocation(), 12, 0.2, 0.2, 0.2, 0.05);
                    v.remove();
                }
            });
        }
        s.after(70 + (n - 1) * 6L + 4, () -> s.kill(" got ghosted by all of Derek's exes at once"));
    }

    // ================================================================ Cooper: tornado

    private void cooper(Scene s) {
        s.title("TORNADO WARNING", "dad said this would happen", NamedTextColor.GOLD);
        s.sound(s.anchor, Sound.ITEM_ELYTRA_FLYING, 1.5f, 0.6f);
        // a twister of chickens and hay around you, carrying you up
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
                Entity e = debris.get(k);
                Location at = here.clone().add(Math.cos(a) * r, y, Math.sin(a) * r);
                at.setYaw((float) Math.toDegrees(a));
                e.teleport(at);
            }
            if (i % 3 == 0) {
                for (double y = 0; y < 6; y += 1.5) {
                    s.w.spawnParticle(Particle.CLOUD, base.clone().add(Math.cos(spin[0] + y) * 1.5, (here.getY() - base.getY()) * y / 6, Math.sin(spin[0] + y) * 1.5), 2, 0.2, 0.2, 0.2, 0.01);
                }
            }
            if (i % 10 == 0) s.sound(here, Sound.ENTITY_CHICKEN_HURT, 1f, 0.8f + i * 0.01f);
        });
        // at the top: Cooper's dad drops an anvil on you
        BlockDisplay[] anvil = new BlockDisplay[1];
        s.after(52L, () -> {
            if (s.f.isSpawned()) s.f.say("dad taught me this one.");
            Location top = s.victim.getLocation().add(0, 14, 0);
            anvil[0] = s.w.spawn(top, BlockDisplay.class, x -> {
                x.setBlock(Material.ANVIL.createBlockData());
                x.setTeleportDuration(1);
                x.setTransformation(new Transformation(new Vector3f(-1.5f, 0, -1.5f), new AxisAngle4f(),
                        new Vector3f(3f, 3f, 3f), new AxisAngle4f()));
            });
            s.own(anvil[0]);
            s.whisper(Component.text(plugin.getConfig().getString("friends.cooper.dad-name", "Cooper's Dad"), NamedTextColor.DARK_GREEN), "HEADS UP");
        });
        s.every(60, 1, 30, i -> {
            s.victim.setVelocity(new Vector(0, 0, 0));
            s.victim.setFallDistance(0);
            if (anvil[0] == null) return;
            Location head = s.victim.getLocation().add(0, 1.9, 0);
            Location a = anvil[0].getLocation();
            double gap = a.getY() - head.getY();
            if (gap <= 0.1) return;
            anvil[0].teleport(a.subtract(0, Math.min(gap, 0.3 + i * 0.09), 0));
        });
        s.after(74L, () -> {
            s.sound(s.victim.getLocation(), Sound.BLOCK_ANVIL_LAND, 2f, 0.5f);
            for (Entity e : debris) {
                s.w.spawnParticle(Particle.POOF, e.getLocation(), 8, 0.2, 0.2, 0.2, 0.03);
                s.w.spawnParticle(Particle.ITEM, e.getLocation(), 10, 0.2, 0.2, 0.2, 0.1, new ItemStack(Material.FEATHER));
                e.remove();
            }
            s.kill(" got hit by Cooper's tornado and then his dad's anvil");
            if (!s.victim.isDead()) s.victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 20 * 15, 0));
        });
    }

    // ================================================================ Landon: ???

    private void landon(Scene s) {
        s.title("???", "don't turn around", NamedTextColor.DARK_GREEN);
        s.hold();
        s.victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 20 * 7, 0));
        Mannequin bf = s.phantom(s.behind(9), Component.text("???", NamedTextColor.DARK_PURPLE), NpcBody.Skin.of(
                plugin.getConfig().getString("friends.landon.boyfriend-skin", ""), "landon_bf"));
        Mannequin landon = s.phantom(s.ring(5, 0, 2.5), s.f.nameComponent(), s.f.look());
        landon.setGlowing(true);
        // a ring of smoke closing in, and ??? always right behind you, closer every time
        s.every(0, 2, 50, i -> {
            double r = Math.max(1.2, 5 - i * 0.08);
            for (int k = 0; k < 16; k++) {
                double a = k * Math.PI / 8 + i * 0.1;
                s.w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, s.anchor.clone().add(Math.cos(a) * r, 0.3, Math.sin(a) * r), 1, 0, 0.05, 0, 0.005);
            }
            Location l = s.ring(5, i * 0.12, 2.5 + Math.sin(i * 0.3) * 0.4);
            landon.teleport(s.facing(l));
        });
        double[] dist = {9};
        s.every(0, 14, 7, i -> {
            dist[0] = Math.max(0.9, dist[0] - 1.3);
            Location from = bf.getLocation();
            Location to = s.facing(s.behind(dist[0]));
            s.w.spawnParticle(Particle.LARGE_SMOKE, from.clone().add(0, 1, 0), 20, 0.3, 0.8, 0.3, 0.02);
            bf.teleport(to);
            s.sound(s.anchor, Sound.ENTITY_WARDEN_HEARTBEAT, 1.5f, 1f + i * 0.1f);
            if (s.player != null) {
                s.player.sendActionBar(Component.text("? ".repeat(i + 1).trim(), NamedTextColor.DARK_PURPLE));
            }
        });
        s.after(100L, () -> {
            if (s.f.isSpawned()) s.f.say("babe. finish it.");
            Location face = s.facing(s.inFront(0.8));
            bf.teleport(face);
            s.w.spawnParticle(Particle.LARGE_SMOKE, face.clone().add(0, 1.5, 0), 60, 0.4, 0.4, 0.4, 0.05);
            s.sound(s.anchor, Sound.ENTITY_ENDERMAN_SCREAM, 1.5f, 0.6f);
            s.victim.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 30, 0));
        });
        s.after(108L, () -> s.kill(" turned around. ??? was right there"));
    }

    // ================================================================ the scene toolkit

    private final class Scene {
        final Friend f;
        final LivingEntity victim;
        final Player player;
        final int token;
        final World w;
        final Location anchor;
        final List<Entity> owned = new ArrayList<>();
        final List<BukkitTask> tasks = new ArrayList<>();
        ExecutionMusic.Track music;
        boolean ended;

        java.util.Collection<Player> musicListeners() {
            List<Player> out = new ArrayList<>();
            for (Player pl : w.getPlayers()) {
                if (pl.getLocation().distanceSquared(anchor) <= 24 * 24) out.add(pl);
            }
            if (player != null && player.isOnline() && !out.contains(player)) out.add(player);
            return out;
        }

        Scene(Friend f, LivingEntity victim, int token) {
            this.f = f;
            this.victim = victim;
            this.player = victim instanceof Player p ? p : null;
            this.token = token;
            this.w = victim.getWorld();
            this.anchor = victim.getLocation();
        }

        boolean alive() {
            Integer t = running.get(victim.getUniqueId());
            boolean ok = t != null && t == token && victim.isValid() && !victim.isDead() && victim.getWorld() == w
                    && (player == null || player.isOnline());
            if (!ok && !ended) end();
            return ok;
        }

        void after(long ticks, Runnable r) {
            tasks.add(Bukkit.getScheduler().runTaskLater(plugin, Friend.carry(() -> {
                if (alive()) r.run();
            }), ticks));
        }

        void every(long start, long period, int times, IntConsumer step) {
            BukkitRunnable br = new BukkitRunnable() {
                int i;

                @Override
                public void run() {
                    if (i >= times || !alive()) {
                        cancel();
                        return;
                    }
                    step.accept(i++);
                }
            };
            tasks.add(br.runTaskTimer(plugin, Math.max(0, start), Math.max(1, period)));
        }

        /** Keeps them from running off: anything past 1.5 blocks snaps back (they can still look around). */
        void hold() {
            victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20 * 10, 4, false, false));
            every(0, 1, 20 * 12, i -> {
                Location l = victim.getLocation();
                if (l.distanceSquared(anchor) > 1.5 * 1.5) {
                    Location back = anchor.clone();
                    back.setYaw(l.getYaw());
                    back.setPitch(l.getPitch());
                    victim.teleport(back);
                }
            });
        }

        void own(Entity e) {
            NpcBody.markOwned(e, "summon:fx:" + victim.getUniqueId());
            owned.add(e);
        }

        Mannequin phantom(Location at, Component name, NpcBody.Skin look) {
            Mannequin m = w.spawn(facing(at), Mannequin.class, x -> {
                NpcBody.markOwned(x, "summon:fx:" + victim.getUniqueId());
                x.customName(name);
                x.setCustomNameVisible(true);
                x.setDescription(null);
                x.setImmovable(true);
                x.setGravity(false);
                x.setSilent(true);
                x.setInvulnerable(true);
                x.setCollidable(false);
                var profile = look.profile();
                if (profile != null) x.setProfile(profile);
            });
            owned.add(m);
            return m;
        }

        /** A point on a circle around where they stood. */
        Location ring(double r, double angle, double up) {
            return anchor.clone().add(Math.cos(angle) * r, up, Math.sin(angle) * r);
        }

        Location chest() {
            return victim.getLocation().add(0, 1.1, 0);
        }

        private Vector look() {
            Vector d = victim.getLocation().getDirection().setY(0);
            return d.lengthSquared() < 1e-4 ? new Vector(0, 0, 1) : d.normalize();
        }

        Location behind(double d) {
            return victim.getLocation().subtract(look().multiply(d));
        }

        Location inFront(double d) {
            return victim.getLocation().add(look().multiply(d));
        }

        /** The same spot, turned to look at the victim. */
        Location facing(Location at) {
            Location l = at.clone();
            Vector d = chest().toVector().subtract(l.toVector().add(new Vector(0, 1.5, 0)));
            if (d.lengthSquared() > 1e-4) l.setDirection(d);
            return l;
        }

        void beam(Location from, Location to, Particle p) {
            Vector d = to.toVector().subtract(from.toVector());
            double len = d.length();
            d.normalize().multiply(0.4);
            Location at = from.clone();
            for (double t = 0; t < len; t += 0.4) {
                w.spawnParticle(p, at, 1, 0, 0, 0, 0);
                at.add(d);
            }
        }

        void sound(Location at, Sound s, float vol, float pitch) {
            w.playSound(at, s, vol, pitch);
        }

        void title(String big, String small, NamedTextColor c) {
            if (player == null) return;
            player.showTitle(Title.title(Component.text(big, c), Component.text(small, NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(2200), Duration.ofMillis(400))));
        }

        /** A line only the victim sees, from someone in the scene. */
        void whisper(Component who, String line) {
            if (player == null || who == null) return;
            player.sendMessage(Component.text("<", NamedTextColor.GRAY).append(who)
                    .append(Component.text("> ", NamedTextColor.GRAY)).append(Component.text(line, NamedTextColor.WHITE)));
        }

        void kill(String how) {
            if (music != null) {
                music.drop(victim.getLocation(), musicListeners());
                music = null;
            }
            String name = player != null ? player.getName() : victim.getName();
            killer.killing(victim.getUniqueId(), name + how);
            victim.setNoDamageTicks(0);
            killing = true;
            try {
                victim.damage(Math.max(1000, victim.getHealth() * 10), f.isSpawned() ? f.damageSource() : null);
            } finally {
                killing = false;
            }
            if (!victim.isDead() && f.isSpawned()) f.say("...a totem? fine. you live. this time.");
            end();
        }

        void end() {
            if (ended) return;
            ended = true;
            if (music != null) {
                music.stop();
                music = null;
            }
            Integer t = running.get(victim.getUniqueId());
            if (t != null && t == token) running.remove(victim.getUniqueId());
            for (BukkitTask t2 : tasks) t2.cancel();
            for (Entity e : owned) {
                if (e.isValid()) {
                    w.spawnParticle(Particle.POOF, e.getLocation().add(0, 0.8, 0), 6, 0.2, 0.4, 0.2, 0.02);
                    e.remove();
                }
            }
            victim.removePotionEffect(PotionEffectType.SLOWNESS);
        }
    }
}
