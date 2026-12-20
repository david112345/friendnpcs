package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.Trident;
import org.bukkit.entity.Vex;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The boys fight back.
 *
 * Every hit on a friend adds to that friend's grudge against you. The first couple of hits get a
 * warning. After that they hit back, each in their own way, harder the angrier they are. Push it
 * (or come back for more after knocking them out) and they smite you: a wind-up, then lightning,
 * then you're dead. Grudges cool off over time. Nothing here breaks blocks.
 */
public final class Retaliation implements Listener {

    private final FriendNPCsPlugin plugin;
    private final Map<String, Grudge> grudges = new HashMap<>();
    private final Map<UUID, String> smitten = new HashMap<>();
    private final NamespacedKey damageKey;

    private static final class Grudge {
        double rage;
        long lastMs;
        long nextAttackMs;
        int warned;
    }

    public Retaliation(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        this.damageKey = new NamespacedKey(plugin, "retaliation_damage");
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("retaliation.enabled", true);
    }

    private Grudge grudge(Friend f, Player p) {
        Grudge g = grudges.computeIfAbsent(f.id + ":" + p.getUniqueId(), k -> new Grudge());
        long now = System.currentTimeMillis();
        double perMin = 1.0 / Math.max(0.1, plugin.getConfig().getDouble("retaliation.cool-off-minutes-per-point", 2));
        if (g.lastMs > 0) g.rage = Math.max(0, g.rage - (now - g.lastMs) / 60_000.0 * perMin);
        if (g.rage == 0) g.warned = 0;
        g.lastMs = now;
        return g;
    }

    /** How angry a friend is at a player right now (for /friends). */
    public int rage(Friend f, Player p) {
        return (int) Math.floor(grudge(f, p).rage);
    }

    /** Called on every hit a friend takes from a player. */
    public void onHit(Friend f, Player p) {
        if (!enabled() || !f.isSpawned()) return;
        Grudge g = grudge(f, p);
        g.rage += 1;
        int warnings = plugin.getConfig().getInt("retaliation.warnings", 2);
        int smiteAt = plugin.getConfig().getInt("retaliation.smite-at", 10);
        if (g.warned < warnings) {
            g.warned++;
            boolean last = g.warned == warnings;
            f.say(pick(last ? lastWarning(f.id) : warning(f.id)));
            p.sendActionBar(Component.text(last
                    ? "LAST WARNING. Hit " + f.name() + " again and they fight back."
                    : f.name() + " is getting mad. Keep it up and they'll fight back.", NamedTextColor.RED));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.5f);
            return;
        }
        long now = System.currentTimeMillis();
        if (g.rage >= smiteAt) {
            g.rage = 0;
            g.warned = 0;
            smite(f, p);
            return;
        }
        if (now < g.nextAttackMs) return;
        g.nextAttackMs = now + 1200;
        boolean big = g.rage >= smiteAt * 0.6;
        attack(f, p, big);
    }

    /**
     * Ends everything the friends are doing to a player: forgets every grudge against them, removes
     * the girlfriends/dad/bees/clouds sent after them, and clears harmful effects. Returns how many
     * summons were removed.
     */
    public int calm(Player p) {
        String uid = p.getUniqueId().toString();
        grudges.keySet().removeIf(k -> k.endsWith(":" + uid));
        smitten.remove(p.getUniqueId());
        int removed = 0;
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                String owner = NpcBody.ownerOf(e);
                if (owner != null && owner.startsWith("summon:") && owner.endsWith(":" + uid)) {
                    e.remove();
                    removed++;
                }
            }
        }
        for (PotionEffect e : p.getActivePotionEffects()) {
            if (e.getType().getEffectCategory() == PotionEffectType.Category.HARMFUL) {
                p.removePotionEffect(e.getType());
            }
        }
        p.setFireTicks(0);
        return removed;
    }

    /** Knocking someone out doesn't end it. They come back furious. */
    public void onKnockout(Friend f, Player p) {
        if (!enabled()) return;
        Grudge g = grudge(f, p);
        g.rage += plugin.getConfig().getDouble("retaliation.knockout-rage", 4);
        g.warned = plugin.getConfig().getInt("retaliation.warnings", 2);
    }

    // ================================================================ attacks

    private void attack(Friend f, Player p, boolean big) {
        Location from = f.body().location().add(0, 1.4, 0);
        World w = from.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (f.id) {
            case "luke" -> {
                if (!big) {
                    f.say(pick("RAGE QUIT", "you're actually so annoying", "uninstall"));
                    throwAt(from, p, Material.COMPARATOR, 6, 1.4); // the controller
                } else {
                    f.say(pick("aimbot on.", "no scope", "get headshot"));
                    for (int i = 0; i < 5; i++) {
                        int d = i;
                        later(d * 4L, () -> arrowAt(from, p, 5, 2.6)); // perfect aim, every time
                    }
                    p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 100, 0)); // wallhacks
                }
            }
            case "alex" -> {
                if (!big) {
                    f.say(pick("pop a Zyn and calm down", "you want a snus? here. take a FAT one", "*shoves a 50mg in your lip*"));
                    cloud(from, p, Color.fromRGB(0x8FE3D0), 100,
                            new PotionEffect(PotionEffectType.NAUSEA, 160, 0),
                            new PotionEffect(PotionEffectType.POISON, 80, 1));
                } else {
                    f.say(pick("jackpot. for me", "the house always wins", "*throws a handful of Zyn tins*"));
                    for (int i = 0; i < 4; i++) {
                        int d = i;
                        later(d * 5L, () -> throwAt(from, p, Material.BLAZE_ROD, 5, 1.6));
                    }
                    later(25L, () -> boom(p.getLocation(), 2.5f));
                }
            }
            case "derek" -> {
                if (!big) {
                    f.say(pick("four sprays minimum", "smell THIS", "*sprays cologne in your eyes*"));
                    cloud(from, p, Color.fromRGB(0x3B2A6B), 80,
                            new PotionEffect(PotionEffectType.BLINDNESS, 80, 0),
                            new PotionEffect(PotionEffectType.POISON, 80, 1));
                    p.damage(4, f.body().skin());
                } else {
                    f.say(pick("BABE. HE'S BOTHERING ME", "girls. get him", "I'm calling all of them"));
                    List<String> names = plugin.getConfig().getStringList("friends.derek.girlfriend-names");
                    for (int i = 0; i < 3; i++) {
                        String name = names.isEmpty() ? "Derek's girlfriend" : names.get(r.nextInt(names.size()));
                        summon(f, p, from, Vex.class, name, 25);
                    }
                }
            }
            case "cooper" -> {
                if (!big) {
                    f.say(pick("HYAH", "pitchfork time", "I'm not that dumb"));
                    tridentAt(from, p, 7);
                } else {
                    f.say(pick("DAAAAD", "DAD THEY'RE HITTING ME", "I'm telling dad"));
                    summon(f, p, from, IronGolem.class, "Cooper's Dad", 20);
                    for (int i = 0; i < 4; i++) summon(f, p, from, Bee.class, "Farm Bee", 20);
                }
            }
            default -> { // landon
                if (!big) {
                    f.say(pick("you're so toxic", "here. relax.", "*blows smoke in your face*"));
                    cloud(from, p, Color.fromRGB(0x7FBF7F), 120,
                            new PotionEffect(PotionEffectType.NAUSEA, 200, 1),
                            new PotionEffect(PotionEffectType.SLOWNESS, 120, 2),
                            new PotionEffect(PotionEffectType.HUNGER, 200, 3));
                    p.damage(3, f.body().skin());
                } else {
                    f.say(pick("babe. handle this.", "he doesn't talk but he WILL fight you", "you just got ratioed"));
                    summon(f, p, from, Vex.class, "???", 25);
                    summon(f, p, from, Vex.class, "???", 25);
                    throwAt(from, p, Material.COOKIE, 6, 1.5); // a "brownie"
                }
            }
        }
    }

    /** Wind-up, then lightning, then you're dead. */
    private void smite(Friend f, Player p) {
        World w = p.getWorld();
        f.say(pick(smiteLine(f.id)));
        p.showTitle(Title.title(Component.text("⚡ " + f.name().toUpperCase() + " ⚡", NamedTextColor.RED),
                Component.text("you were warned", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1800), Duration.ofMillis(400))));
        p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_CHARGE, 1f, 0.8f);
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 6));
        p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 30, 1));
        w.spawnParticle(Particle.ELECTRIC_SPARK, p.getLocation().add(0, 1, 0), 60, 0.6, 1, 0.6, 0.1);
        later(40L, () -> {
            if (!p.isOnline() || p.isDead()) return;
            Location l = p.getLocation();
            for (int i = 0; i < 3; i++) l.getWorld().strikeLightningEffect(l);
            l.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, l, 1);
            l.getWorld().playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
            smitten.put(p.getUniqueId(), f.name());
            p.setNoDamageTicks(0);
            p.damage(Math.max(1000, p.getHealth() * 10), f.isSpawned() ? f.body().skin() : null);
            if (!p.isDead()) { // a totem saved them. respect.
                f.say("...a totem? fine. you live. this time.");
            }
            later(60L, () -> smitten.remove(p.getUniqueId()));
        });
    }

    // ================================================================ building blocks

    private void later(long ticks, Runnable r) {
        Bukkit.getScheduler().runTaskLater(plugin, Friend.carry(r), ticks);
    }

    private static Vector aim(Location from, Player p, double speed) {
        Location target = p.getLocation().add(0, 1.1, 0).add(p.getVelocity().clone().multiply(4));
        Vector v = target.toVector().subtract(from.toVector());
        double dist = v.length();
        v.normalize().multiply(speed);
        v.setY(v.getY() + dist * 0.012); // a little arc
        return v;
    }

    private void throwAt(Location from, Player p, Material look, double damage, double speed) {
        if (!p.isOnline() || p.getWorld() != from.getWorld()) return;
        Vector v = aim(from, p, speed);
        Snowball s = from.getWorld().spawn(from.clone().add(v.clone().normalize()), Snowball.class, b -> {
            b.setItem(new ItemStack(look));
            b.setVelocity(v);
            b.getPersistentDataContainer().set(damageKey, PersistentDataType.DOUBLE, damage);
        });
        from.getWorld().playSound(from, Sound.ENTITY_WITCH_THROW, 1f, 0.8f);
        s.setPersistent(false);
    }

    private void arrowAt(Location from, Player p, double damage, double speed) {
        if (!p.isOnline() || p.getWorld() != from.getWorld()) return;
        Vector v = aim(from, p, speed);
        from.getWorld().spawn(from.clone().add(v.clone().normalize()), Arrow.class, a -> {
            a.setVelocity(v);
            a.setDamage(damage / 2.6);
            a.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            a.setPersistent(false);
            a.getPersistentDataContainer().set(damageKey, PersistentDataType.DOUBLE, 0.0);
        });
        from.getWorld().playSound(from, Sound.ENTITY_ARROW_SHOOT, 1f, 1.4f);
    }

    private void tridentAt(Location from, Player p, double damage) {
        if (p.getWorld() != from.getWorld()) return;
        Vector v = aim(from, p, 2.0);
        from.getWorld().spawn(from.clone().add(v.clone().normalize()), Trident.class, t -> {
            t.setVelocity(v);
            t.setDamage(damage);
            t.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            t.setPersistent(false);
            t.getPersistentDataContainer().set(damageKey, PersistentDataType.DOUBLE, 0.0);
        });
        from.getWorld().playSound(from, Sound.ITEM_TRIDENT_THROW, 1f, 1f);
    }

    /**
     * A puff of smoke/cologne on the player. The effects land once, straight on them. The cloud is
     * only for show (it carries no effects), so nothing keeps re-applying them and /effect clear
     * or milk works right away.
     */
    private void cloud(Location from, Player p, Color color, int ticks, PotionEffect... effects) {
        Location at = p.getLocation();
        for (PotionEffect e : effects) p.addPotionEffect(e);
        AreaEffectCloud c = at.getWorld().spawn(at, AreaEffectCloud.class, a -> {
            a.setRadius(2.0f);
            a.setDuration(Math.min(ticks, 40));
            a.setColor(color);
            a.setWaitTime(0);
            a.setRadiusPerTick(-0.04f);
            NpcBody.markOwned(a, "summon:fx:" + p.getUniqueId());
        });
        from.getWorld().spawnParticle(Particle.CLOUD, from, 20, 0.3, 0.3, 0.3, 0.05);
        at.getWorld().playSound(at, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 1.4f);
    }

    /** A blast that hurts but never breaks or burns anything. */
    private static void boom(Location at, float power) {
        at.getWorld().createExplosion(at, power, false, false);
    }

    private <T extends Mob> void summon(Friend f, Player p, Location from, Class<T> type, String name, int seconds) {
        Location at = from.clone().add(ThreadLocalRandom.current().nextDouble(-1.5, 1.5), 0,
                ThreadLocalRandom.current().nextDouble(-1.5, 1.5));
        T m = at.getWorld().spawn(at, type, e -> {
            NpcBody.markOwned(e, "summon:" + f.id + ":" + p.getUniqueId());
            e.customName(Component.text(name, NamedTextColor.RED));
            e.setCustomNameVisible(true);
            e.setTarget(p);
            if (e instanceof IronGolem g) g.setPlayerCreated(false);
            if (e instanceof Bee b) b.setAnger(20 * seconds);
            if (e instanceof Vex v) v.setLimitedLifetimeTicks(20 * seconds);
        });
        at.getWorld().spawnParticle(Particle.POOF, at, 15, 0.3, 0.5, 0.3, 0.02);
        later(20L * seconds, () -> {
            if (m.isValid()) {
                m.getWorld().spawnParticle(Particle.POOF, m.getLocation(), 15, 0.3, 0.5, 0.3, 0.02);
                m.remove();
            }
        });
    }

    /** Summons only ever go after the person who started it. */
    @EventHandler
    public void onTarget(EntityTargetEvent e) {
        String owner = NpcBody.ownerOf(e.getEntity());
        if (owner == null || !owner.startsWith("summon:")) return;
        String victim = owner.substring(owner.lastIndexOf(':') + 1);
        if (e.getTarget() == null || !e.getTarget().getUniqueId().toString().equals(victim)) {
            e.setCancelled(true);
            Player p = Bukkit.getPlayer(UUID.fromString(victim));
            if (p != null && e.getEntity() instanceof Mob m && p.getWorld() == m.getWorld()) m.setTarget(p);
        }
    }

    @EventHandler
    public void onProjectileHit(ProjectileHitEvent e) {
        Projectile pr = e.getEntity();
        Double dmg = pr.getPersistentDataContainer().get(damageKey, PersistentDataType.DOUBLE);
        if (dmg == null) return;
        Entity hit = e.getHitEntity();
        if (hit instanceof Player p && dmg > 0) {
            p.damage(dmg);
            p.setVelocity(p.getVelocity().add(pr.getVelocity().normalize().multiply(0.5).setY(0.3)));
        }
        if (hit != null && hit.getScoreboardTags().contains(NpcBody.ENTITY_TAG)) e.setCancelled(true);
        if (pr instanceof Snowball || pr instanceof Trident || pr instanceof Arrow) later(1L, pr::remove);
    }

    /** Summons drop nothing (no farming Cooper's dad for iron). */
    @EventHandler
    public void onSummonDeath(org.bukkit.event.entity.EntityDeathEvent e) {
        String owner = NpcBody.ownerOf(e.getEntity());
        if (owner != null && owner.startsWith("summon:")) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        String by = smitten.remove(e.getPlayer().getUniqueId());
        if (by != null) {
            e.deathMessage(Component.text(e.getPlayer().getName() + " was smitten by " + by, NamedTextColor.RED));
        }
    }

    // ================================================================ lines

    private static String pick(String... lines) {
        return lines[ThreadLocalRandom.current().nextInt(lines.length)];
    }

    private static String pick(List<String> lines) {
        return lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
    }

    private static List<String> warning(String id) {
        return switch (id) {
            case "luke" -> List.of("bro stop", "I'm in a match. stop", "do that again and see what happens");
            case "alex" -> List.of("chill", "bro you're gonna make me drop my Zyn", "yo. don't");
            case "derek" -> List.of("not the face bro", "careful. I know people", "my girlfriends will hear about this");
            case "cooper" -> List.of("ow??", "why'd you do that", "I'm gonna tell dad");
            default -> List.of("rude", "um??", "we were literally vibing");
        };
    }

    private static List<String> lastWarning(String id) {
        return switch (id) {
            case "luke" -> List.of("one more and I'm going tryhard on you", "last warning. I'm not joking");
            case "alex" -> List.of("last chance. I'm taking the snus out", "do it again. I dare you");
            case "derek" -> List.of("I'm about to call ALL of them", "one more. ONE more.");
            case "cooper" -> List.of("I'm grabbing the pitchfork", "dad's in the field. he can hear you");
            default -> List.of("okay you're blocked. one more and you're ratioed", "babe, get ready");
        };
    }

    private static List<String> smiteLine(String id) {
        return switch (id) {
            case "luke" -> List.of("gg ez. uninstall.", "you've been reported. and banned.");
            case "alex" -> List.of("the house ALWAYS wins.", "jackpot.");
            case "derek" -> List.of("NOBODY touches me OR the Mustang.", "you messed with the wrong guy.");
            case "cooper" -> List.of("dad taught me this one.", "this is for the chickens.");
            default -> List.of("you just got ratioed. permanently.", "babe. finish it.");
        };
    }
}
