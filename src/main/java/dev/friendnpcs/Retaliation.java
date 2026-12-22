package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.AbstractArrow;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Friends fight back.
 *
 * Every hit on a friend adds to that friend's grudge against you. The first couple of hits get a
 * warning. After that they hit back, each in their own way, harder the angrier they are. Push it
 * (or come back for more after knocking them out) and they kill you, each with their own
 * finisher (see Finishers). Grudges cool off over time. Nothing here breaks blocks.
 */
public final class Retaliation implements Listener {

    private final FriendNPCsPlugin plugin;
    private final Map<String, Grudge> grudges = new HashMap<>();
    private final Map<UUID, String> smitten = new HashMap<>(); // victim -> death message
    private final Map<UUID, Long> fighting = new HashMap<>();  // player -> last time they traded hits with a friend
    private final java.util.Set<UUID> betLoss = new java.util.HashSet<>(); // lost a Bet Your Life game: keep items, become a ghost
    private final NamespacedKey damageKey;
    private final Finishers finishers;

    private static final class Grudge {
        double rage;
        long lastMs;
        long nextAttackMs;
        int warned;
    }

    public Retaliation(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        this.damageKey = new NamespacedKey(plugin, "retaliation_damage");
        this.finishers = new Finishers(plugin, (victim, message) -> {
            smitten.put(victim, message);
            later(60L, () -> smitten.remove(victim));
        });
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("retaliation.enabled", true);
    }

    /** Hit this friend in the last half minute. */
    boolean fighting(Friend f, Player p) {
        Grudge g = grudges.get(f.id + ":" + p.getUniqueId());
        return g != null && g.rage > 0 && System.currentTimeMillis() - g.lastMs < 30_000 && !finishers.busy(p.getUniqueId());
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

    /** Called on every hit a friend takes from a player. Returns true if retaliation displayed a fight line. */
    public boolean onHit(Friend f, Player p) {
        if (!enabled() || !f.isSpawned()) return false;
        fought(p);
        Grudge g = grudge(f, p);
        g.rage += 1;
        int warnings = plugin.getConfig().getInt("retaliation.warnings", 2);
        int smiteAt = plugin.getConfig().getInt("retaliation.smite-at", 10);
        if (g.warned < warnings) {
            g.warned++;
            boolean last = g.warned == warnings;
            f.sayFight(pick(last ? lastWarning(f.id) : warning(f.id)));
            Screen.bar(p, Component.text(last
                    ? "One blow more, and " + f.name() + " answers in kind."
                    : f.name() + "'s temper stirs...", NamedTextColor.RED));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.5f);
            return true;
        }
        if (plugin.bosses() != null && !finishers.busy(p.getUniqueId()) && plugin.bosses().startBrawl(f, p)) {
            g.rage = 0; // settled up there
            g.warned = 0;
            return true;
        }
        long now = System.currentTimeMillis();
        if (g.rage >= smiteAt) {
            g.rage = 0;
            g.warned = 0;
            smite(f, p);
            return true;
        }
        if (now < g.nextAttackMs) return false;
        g.nextAttackMs = now + 1200;
        boolean big = g.rage >= smiteAt * 0.6;
        attack(f, p, big);
        return true;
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
        fighting.remove(p.getUniqueId());
        finishers.cancel(p.getUniqueId());
        if (plugin.bosses() != null) plugin.bosses().flee(p);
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
        if (plugin.ghost() != null && plugin.ghost().isGhost(p)) plugin.ghost().cure(p, true);
        if (plugin.steroids() != null) plugin.steroids().clear(p);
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
        Location base = f.entityLocation();
        if (base == null) return;
        Location from = base.add(0, 1.4, 0);
        World w = from.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (f.id) {
            case "luke" -> {
                if (!big) {
                    f.sayFight(pick("RAGE QUIT", "you're actually so annoying", "uninstall"));
                    throwItem(f, from, p, new ItemStack(Material.COMPARATOR), 6, 1.4, null); // the controller
                } else {
                    f.sayFight(pick("aimbot on.", "no scope", "get headshot"));
                    for (int i = 0; i < 5; i++) {
                        int d = i;
                        later(d * 4L, () -> arrowAt(f, from, p, 5, 2.6)); // perfect aim, every time
                    }
                    p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 100, 0)); // wallhacks
                }
            }
            case "alex" -> {
                if (!big) {
                    f.sayFight(pick("pop a Zyn and calm down", "you want a snus? here. take a FAT one", "*shoves a 50mg in your lip*"));
                    throwItem(f, from, p, Items.create(Items.Kind.MANGO_POD), 4, 1.5, "zyn"); // a tin, right at your face
                } else {
                    f.sayFight(pick("jackpot. for me", "the house always wins", "*throws a handful of Zyn tins*"));
                    tinRain(f, p);
                    later(30L, () -> boom(f, p.getLocation(), 2.5f));
                }
            }
            case "derek" -> {
                if (!big) {
                    f.sayFight(pick("four sprays minimum", "smell THIS", "*sprays cologne in your eyes*"));
                    cologneSpray(f, from, p);
                } else {
                    f.sayFight(pick("BABE. HE'S BOTHERING ME", "girls. get him", "I'm calling all of them"));
                    List<String> names = plugin.getConfig().getStringList("friends.derek.girlfriend-names");
                    for (int i = 0; i < 3; i++) {
                        String name = names.isEmpty() ? "Derek's girlfriend" : names.get(r.nextInt(names.size()));
                        summon(f, p, from, Vex.class, name, 25);
                    }
                }
            }
            case "cooper" -> {
                if (!big) {
                    f.sayFight(pick("HYAH", "pitchfork time", "I'm not that dumb"));
                    tridentAt(f, from, p, 7);
                } else {
                    f.sayFight(pick("DAAAAD", "DAD THEY'RE HITTING ME", "I'm telling dad"));
                    summon(f, p, from, IronGolem.class, "Cooper's Dad", 20);
                    for (int i = 0; i < 4; i++) summon(f, p, from, Bee.class, "Farm Bee", 20);
                }
            }
            case HoneyKeeper.ID -> {
                if (!big) {
                    f.sayFight(pick("You asked for the sticky treatment!", "Catch this jar, darling!", "Oh, now you're getting glazed!"));
                    throwItem(f, from, p, new ItemStack(Material.HONEY_BOTTLE), 5, 1.4, "honey");
                } else {
                    f.sayFight("Royal guard! Stingers out!");
                    for (int i = 0; i < 4; i++) summon(f, p, from, Bee.class, "Royal Guard Bee", 20);
                    for (int i = 0; i < 3; i++) {
                        int d = i;
                        later(d * 6L, () -> throwItem(f, from, p, new ItemStack(Material.HONEY_BOTTLE), 5, 1.45, "honey"));
                    }
                }
            }
            case JackedPig.ID -> {
                if (!big) {
                    f.sayFight(pick("Re-rack THAT!", "Catch a 45!", "Spot yourself!"));
                    throwItem(f, from, p, new ItemStack(Material.ANVIL), 6, 1.45, "plate");
                } else {
                    f.sayFight("SPOTTERS! GET HIM!");
                    for (int i = 0; i < 3; i++) {
                        summon(f, p, from, org.bukkit.entity.PiglinBrute.class, "Gym Spotter", 20);
                    }
                    for (int i = 0; i < 3; i++) {
                        int d = i;
                        later(d * 6L, () -> throwItem(f, from, p, new ItemStack(Material.ANVIL), 6, 1.5, "plate"));
                    }
                }
            }
            default -> { // landon
                if (!big) {
                    f.sayFight(pick("you're so toxic", "here. relax.", "*blows smoke in your face*"));
                    hotbox(f, p);
                } else {
                    f.sayFight(pick("babe. handle this.", "he doesn't talk but he WILL fight you", "you just got ratioed"));
                    summon(f, p, from, Vex.class, "???", 25);
                    summon(f, p, from, Vex.class, "???", 25);
                    throwItem(f, from, p, new ItemStack(Material.COOKIE), 6, 1.5, "brownie"); // a "brownie"
                }
            }
        }
    }

    /** Each friend has their own way of killing you (see Finishers). */
    private void smite(Friend f, Player p) {
        execute(f, p);
    }

    /** Runs a friend's finisher on anyone (also /friends smitetest, which uses a test dummy). */
    public String execute(Friend f, org.bukkit.entity.LivingEntity victim) {
        return execute(f, victim, null);
    }

    /** Runs a specific finisher variant (or random non-repeating variant when {@code variant} is null). */
    public String execute(Friend f, org.bukkit.entity.LivingEntity victim, String variant) {
        return finishers.run(f, victim, pick(smiteLine(f.id)), variant);
    }

    /** Straight from a lost fight: no stop in the overworld on the way. */
    void executeFrom(Friend f, Player p, int lead) {
        finishers.run(f, p, pick(smiteLine(f.id)), null, lead);
    }

    Finishers finishers() {
        return finishers;
    }

    public void stopAll() {
        finishers.stopAll();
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

    private NamespacedKey friendKey() {
        return new NamespacedKey(plugin, "retaliation_friend");
    }

    private NamespacedKey fxKey() {
        return new NamespacedKey(plugin, "retaliation_fx");
    }

    /** Throws an item at the player. fx is what happens when it lands (null for nothing extra). */
    private void throwItem(Friend f, Location from, Player p, ItemStack look, double damage, double speed, String fx) {
        if (!p.isOnline() || p.getWorld() != from.getWorld()) return;
        Vector v = aim(from, p, speed);
        Snowball s = from.getWorld().spawn(from.clone().add(v.clone().normalize()), Snowball.class, b -> {
            b.setItem(look);
            b.setVelocity(v);
            b.getPersistentDataContainer().set(damageKey, PersistentDataType.DOUBLE, damage);
            b.getPersistentDataContainer().set(friendKey(), PersistentDataType.STRING, f.id);
            if (fx != null) b.getPersistentDataContainer().set(fxKey(), PersistentDataType.STRING, fx);
        });
        from.getWorld().playSound(from, Sound.ENTITY_WITCH_THROW, 1f, 0.8f);
        s.setPersistent(false);
    }

    private void arrowAt(Friend f, Location from, Player p, double damage, double speed) {
        if (!p.isOnline() || p.getWorld() != from.getWorld()) return;
        Vector v = aim(from, p, speed);
        from.getWorld().spawn(from.clone().add(v.clone().normalize()), Arrow.class, a -> {
            a.setVelocity(v);
            a.setDamage(damage / 2.6);
            a.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            a.setPersistent(false);
            a.getPersistentDataContainer().set(damageKey, PersistentDataType.DOUBLE, 0.0);
            a.getPersistentDataContainer().set(friendKey(), PersistentDataType.STRING, f.id);
        });
        from.getWorld().playSound(from, Sound.ENTITY_ARROW_SHOOT, 1f, 1.4f);
    }

    private void tridentAt(Friend f, Location from, Player p, double damage) {
        if (p.getWorld() != from.getWorld()) return;
        Vector v = aim(from, p, 2.0);
        from.getWorld().spawn(from.clone().add(v.clone().normalize()), Trident.class, t -> {
            t.setVelocity(v);
            t.setDamage(damage);
            t.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            t.setPersistent(false);
            t.getPersistentDataContainer().set(damageKey, PersistentDataType.DOUBLE, 0.0);
            t.getPersistentDataContainer().set(friendKey(), PersistentDataType.STRING, f.id);
        });
        from.getWorld().playSound(from, Sound.ITEM_TRIDENT_THROW, 1f, 1f);
    }

    /** Alex: Zyn tins rain down around you from above, one after another, ka-ching. */
    private void tinRain(Friend f, Player p) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < 10; i++) {
            later(i * 2L, () -> {
                if (!p.isOnline()) return;
                Location top = p.getLocation().add(r.nextDouble(-1.6, 1.6), 7 + r.nextDouble(2), r.nextDouble(-1.6, 1.6));
                Snowball s = top.getWorld().spawn(top, Snowball.class, b -> {
                    b.setItem(Items.create(Items.Kind.MANGO_POD));
                    b.setVelocity(new Vector(0, -1.4, 0));
                    b.getPersistentDataContainer().set(damageKey, PersistentDataType.DOUBLE, 2.5);
                    b.getPersistentDataContainer().set(friendKey(), PersistentDataType.STRING, f.id);
                    b.getPersistentDataContainer().set(fxKey(), PersistentDataType.STRING, "tin");
                });
                s.setPersistent(false);
                top.getWorld().playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.7f, 1.2f + r.nextFloat() * 0.6f);
            });
        }
    }

    /** Derek: a stream of cologne sprayed straight at you. You can see it coming. */
    private void cologneSpray(Friend f, Location from, Player p) {
        Particle.DustOptions purple = new Particle.DustOptions(Color.fromRGB(0x8A5CF0), 1.1f);
        Particle.DustOptions pink = new Particle.DustOptions(Color.fromRGB(0xF5A3D8), 0.9f);
        for (int t = 0; t < 4; t++) {
            int pass = t;
            later(pass * 3L, () -> {
                if (!p.isOnline() || p.getWorld() != from.getWorld()) return;
                Location to = p.getEyeLocation();
                Vector step = to.toVector().subtract(from.toVector());
                double len = step.length();
                step.normalize().multiply(0.35);
                Location at = from.clone();
                for (double d = 0; d < len; d += 0.35) {
                    at.add(step);
                    double spread = d * 0.06;
                    from.getWorld().spawnParticle(Particle.DUST, at, 2, spread, spread, spread, 0, pass % 2 == 0 ? purple : pink);
                }
                from.getWorld().playSound(from, Sound.BLOCK_FIRE_EXTINGUISH, 0.5f, 1.9f);
            });
        }
        later(12L, () -> {
            if (!p.isOnline()) return;
            p.getWorld().spawnParticle(Particle.DUST, p.getEyeLocation(), 40, 0.4, 0.3, 0.4, 0, purple);
            p.getWorld().spawnParticle(Particle.END_ROD, p.getEyeLocation(), 8, 0.3, 0.3, 0.3, 0.02);
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT_SWEET_BERRY_BUSH, 1f, 1.3f);
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 0));
            hurt(f, p, 4);
            Screen.bar(p, Component.text("*your eyes are watering. it's Sauvage. it's a LOT of Sauvage.*", NamedTextColor.LIGHT_PURPLE));
        });
    }

    /** Landon: smoke columns rise all round you and close in. Then you cough. A lot. */
    private void hotbox(Friend f, Player p) {
        Location c = p.getLocation();
        for (int t = 0; t < 8; t++) {
            int tick = t;
            later(tick * 3L, () -> {
                double rad = 3.2 - tick * 0.35;
                for (int i = 0; i < 10; i++) {
                    double a = i * Math.PI / 5 + tick * 0.25;
                    Location col = c.clone().add(Math.cos(a) * rad, 0.1, Math.sin(a) * rad);
                    c.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, col, 1, 0.05, 0.4, 0.05, 0.02);
                }
                if (tick % 2 == 0) c.getWorld().playSound(c, Sound.BLOCK_CAMPFIRE_CRACKLE, 1f, 0.8f);
            });
        }
        later(26L, () -> {
            if (!p.isOnline()) return;
            p.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, p.getEyeLocation(), 12, 0.3, 0.2, 0.3, 0.01);
            for (int i = 0; i < 3; i++) later(i * 6L, () -> p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PANDA_SNEEZE, 1f, 0.7f));
            p.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 160, 0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 1));
            p.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 160, 2));
            hurt(f, p, 3);
            Screen.bar(p, Component.text("*cough* *cough* *COUGH*", NamedTextColor.GREEN));
        });
    }

    /**
     * Damage from a friend's hit-back. It never kills you outright: a hit that would is where
     * that friend's finisher takes over instead.
     */
    private void hurt(Friend f, Player p, double amount) {
        if (!p.isOnline() || p.isDead()) return;
        fought(p);
        if (finishers.busy(p.getUniqueId())) return;
        if (p.getHealth() - amount <= 0.5) {
            Friend.privately(p, () -> execute(f, p));
            return;
        }
        ArmorGuard.ours(() -> p.damage(amount, f.isSpawned() ? f.damageSource() : null));
    }

    /** A blast that hurts but never breaks or burns anything. */
    private void boom(Friend f, Location at, float power) {
        ArmorGuard.ours(() -> at.getWorld().createExplosion(at, power, false, false, f.isSpawned() ? f.damageSource() : null));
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
            if (e instanceof org.bukkit.entity.PiglinBrute pb) pb.setImmuneToZombification(true);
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
        Friend f = findFriend(pr.getPersistentDataContainer().get(friendKey(), PersistentDataType.STRING));
        String fx = pr.getPersistentDataContainer().get(fxKey(), PersistentDataType.STRING);
        Location where = pr.getLocation();
        if ("tin".equals(fx) || "zyn".equals(fx)) { // tins pop open in a burst of mint
            where.getWorld().spawnParticle(Particle.DUST, where, 14, 0.3, 0.3, 0.3, 0,
                    new Particle.DustOptions(Color.fromRGB(0x8FE3D0), 1.2f));
            where.getWorld().playSound(where, Sound.BLOCK_CHAIN_HIT, 0.8f, 1.6f);
        } else if ("honey".equals(fx)) {
            where.getWorld().spawnParticle(Particle.FALLING_HONEY, where, 20, 0.35, 0.35, 0.35, 0);
            where.getWorld().playSound(where, Sound.BLOCK_HONEY_BLOCK_FALL, 1f, 0.9f);
        } else if ("plate".equals(fx)) {
            where.getWorld().spawnParticle(Particle.CRIT, where, 18, 0.35, 0.35, 0.35, 0.2);
            where.getWorld().playSound(where, Sound.BLOCK_ANVIL_LAND, 1.0f, 0.9f);
        }
        if (hit instanceof Player p && dmg > 0) {
            if (f != null) hurt(f, p, dmg);
            else ArmorGuard.ours(() -> p.damage(dmg));
            p.setVelocity(p.getVelocity().add(pr.getVelocity().normalize().multiply(0.5).setY(0.3)));
            if ("zyn".equals(fx)) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 120, 0));
                Screen.bar(p, Component.text("*a 50mg lands directly in your lip*", NamedTextColor.AQUA));
            } else if ("brownie".equals(fx)) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 1));
                p.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 160, 2));
            } else if ("honey".equals(fx)) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 1));
                Screen.bar(p, Component.text("*splat* thick and sticky.", NamedTextColor.GOLD));
            } else if ("plate".equals(fx)) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 60, 0));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 0));
                Screen.bar(p, Component.text("*CLANG* 45lb plate to the ribs.", JackedPig.PINK));
            }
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

    /**
     * Whatever a friend throws at you (arrows, tridents, explosions, his dad, Derek's girlfriends),
     * the hit that would kill you is where that friend's finisher takes over instead.
     */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethal(org.bukkit.event.entity.EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p) || !enabled() || finishers.killing()) return;
        Friend f = responsible(e.getDamager());
        if (f == null) return;
        fought(p);
        if (finishers.busy(p.getUniqueId())) {
            e.setCancelled(true); // the finisher does the killing
            return;
        }
        if (e.getFinalDamage() >= p.getHealth()) {
            e.setCancelled(true);
            Friend.privately(p, () -> execute(f, p));
        }
    }

    /** Marks fight state before vanilla armor durability fires when a friend/summon hits a player. */
    @EventHandler(priority = org.bukkit.event.EventPriority.LOWEST, ignoreCancelled = true)
    public void onFriendHitPlayer(org.bukkit.event.entity.EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Entity damager = e.getDamager();
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Entity se) damager = se;
        if (responsible(damager) != null || responsible(e.getDamager()) != null) {
            fought(p);
        }
    }

    /** Prevents armor/shield durability shredding during friend fights, summons, finishers, or Bet Your Life. */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArmorWear(org.bukkit.event.player.PlayerItemDamageEvent e) {
        if (plugin.getConfig().getBoolean("retaliation.armor-wears", false)) return;
        Player p = e.getPlayer();
        if (!Bosses.isArmorOrShield(p, e.getItem())) return;
        UUID id = p.getUniqueId();
        Long last = fighting.get(id);
        boolean protect = finishers.busy(id) || finishers.killing() || betLoss.contains(id)
                || LifeGame.active(id) || (last != null && System.currentTimeMillis() - last < 25_000L);
        if (!protect) {
            String suffix = ":" + id;
            for (Entity ent : p.getNearbyEntities(24, 16, 24)) {
                String owner = NpcBody.ownerOf(ent);
                if (owner != null && owner.startsWith("summon:") && owner.endsWith(suffix)) {
                    protect = true;
                    break;
                }
            }
        }
        if (protect) {
            e.setDamage(0);
            e.setCancelled(true);
        }
    }

    /** Nobody gets kicked for flying, ever: half of what we do throws people around in the air. */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFlyKick(org.bukkit.event.player.PlayerKickEvent e) {
        if (e.getCause() == org.bukkit.event.player.PlayerKickEvent.Cause.FLYING_PLAYER
                || e.getCause() == org.bukkit.event.player.PlayerKickEvent.Cause.FLYING_VEHICLE) e.setCancelled(true);
    }

    /** Prevents fall/lava/mob damage from killing a player mid-aerial or mid-dimension finisher. */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onFinisherProtect(org.bukkit.event.entity.EntityDamageEvent e) {
        if (finishers.killing()) return;
        if (e.getEntity() instanceof Player p && finishers.busy(p.getUniqueId())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent e) {
        finishers.restoreOnJoin(e.getPlayer());
    }

    /** Which friend is behind this entity: the friend himself, something he threw, or someone he called. */
    private Friend responsible(Entity e) {
        if (e == null) return null;
        String id = e.getPersistentDataContainer().get(friendKey(), PersistentDataType.STRING);
        if (id == null) {
            String owner = NpcBody.ownerOf(e);
            if (owner == null) return null;
            if (owner.startsWith("summon:")) {
                String[] parts = owner.split(":");
                id = parts.length >= 3 ? parts[1] : null;
            } else id = owner;
        }
        return findFriend(id);
    }

    private Friend findFriend(String id) {
        if (id == null) return null;
        Friend f = plugin.friends().get(id);
        if (f != null) return f;
        if (id.equals(HoneyKeeper.ID) && plugin.honey() != null) return plugin.honey().identity();
        if (id.equals(JackedPig.ID) && plugin.jackedPig() != null) return plugin.jackedPig().identity();
        return null;
    }

    private void fought(Player p) {
        fighting.put(p.getUniqueId(), System.currentTimeMillis());
    }

    /** Alex is collecting on a Bet Your Life game: keep your stuff, become a ghost for a Minecraft day. */
    public void betLifeLoss(Player p) {
        UUID id = p.getUniqueId();
        betLoss.add(id);
        later(20L * 30, () -> betLoss.remove(id));
        if (plugin.ghost() != null) plugin.ghost().curse(p);
    }

    /** Backwards-compatible alias kept for callers: delegates to betLifeLoss. */
    public void stake(Player p) {
        betLifeLoss(p);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        String by = smitten.remove(id);
        if (by != null) {
            e.deathMessage(Component.text(by, NamedTextColor.RED));
        }
        Long last = fighting.remove(id);
        boolean bet = betLoss.remove(id);
        boolean inFight = by != null || finishers.busy(id)
                || (last != null && System.currentTimeMillis() - last < 20_000);
        if ((inFight || bet) && plugin.getConfig().getBoolean("retaliation.keep-inventory", true)) {
            // dying to a friend (or losing Bet Your Life) doesn't cost you your stuff or your levels
            e.setKeepInventory(true);
            e.getDrops().clear();
            e.setKeepLevel(true);
            e.setDroppedExp(0);
            if (bet) {
                later(30L, () -> {
                    if (p.isOnline()) p.sendMessage(Component.text(
                            "Your pack remains, yet your soul walks pale until the sun turns full.",
                            NamedTextColor.AQUA));
                });
            } else {
                later(30L, () -> {
                    if (p.isOnline()) p.sendMessage(Component.text(
                            "Your pack stays whole \u2014 old friends never strip the fallen.",
                            NamedTextColor.GRAY));
                });
            }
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
            case HoneyKeeper.ID -> List.of("Careful, sweetheart \u2014 you'll bruise the comb.", "Hands off the merchandise unless you brought flowers.", "Easy! The bees are watching.");
            case JackedPig.ID -> List.of("Bro, check your form before poking me.", "Careful — you're interrupting my rest timer.", "Swing again and you're doing cardio.");
            default -> List.of("rude", "um??", "we were literally vibing");
        };
    }

    private static List<String> lastWarning(String id) {
        return switch (id) {
            case "luke" -> List.of("one more and I'm going tryhard on you", "last warning. I'm not joking");
            case "alex" -> List.of("last chance. I'm taking the snus out", "do it again. I dare you");
            case "derek" -> List.of("I'm about to call ALL of them", "one more. ONE more.");
            case "cooper" -> List.of("I'm grabbing the pitchfork", "dad's in the field. he can hear you");
            case HoneyKeeper.ID -> List.of("One more smack and I'm opening the sticky jar.", "Last chance before the royal guard swarms you, baby.");
            case JackedPig.ID -> List.of("One more poke and I'm loading four plates on you.", "Last set of patience. Touch me again.");
            default -> List.of("okay you're blocked. one more and you're ratioed", "babe, get ready");
        };
    }

    private static List<String> smiteLine(String id) {
        return switch (id) {
            case "luke" -> List.of("gg ez. uninstall.", "you've been reported. and banned.");
            case "alex" -> List.of("the house ALWAYS wins.", "jackpot.");
            case "derek" -> List.of("NOBODY touches me OR the Mustang.", "you messed with the wrong guy.");
            case "cooper" -> List.of("dad taught me this one.", "this is for the chickens.");
            case HoneyKeeper.ID -> List.of("Time to seal you in amber, darling.", "Slow, thick, and golden. Goodnight.");
            case JackedPig.ID -> List.of("MAX WEIGHT. NO SPOTTER.", "Time to crush your PR.");
            default -> List.of("you just got ratioed. permanently.", "babe. finish it.");
        };
    }
}
