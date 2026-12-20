package dev.friendnpcs;

import dev.friendnpcs.CarModels.Box;
import dev.friendnpcs.CarModels.Spec;
import dev.friendnpcs.friends.Friend;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Horse;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * One friend's car. Under the hood it's an invisible, saddled horse (that's what the player
 * steers) carrying the car's block displays as passengers. The player has to be the horse's
 * first passenger to steer, so getting in shuffles the body parts off and back on behind them.
 * The body is turned to match the horse every tick.
 *
 * The car parks next to its friend's home, respawns there when it's gone, and goes back there
 * a few minutes after nobody's using it. Only someone carrying that car's keys can drive it.
 */
final class Car {

    static final String OWNER_PREFIX = "car:";
    private static final float SCALE = 0.55f;

    final Spec spec;
    private final FriendNPCsPlugin plugin;
    private final String owner;
    private List<Box> model;
    private Horse horse;
    private final List<BlockDisplay> parts = new ArrayList<>();
    /** Where the body parts sit relative to the horse's feet, in the car's own frame. */
    private Vector3f attach = new Vector3f(0f, 1.44375f * SCALE, 0f);
    private int age;
    private float shownYaw = Float.NaN;
    private Location lastPos;
    private double lastSpeed;
    private long lastUsedMs;
    private long nextSpawnTryMs;
    private int stalledUntil;
    private final Map<UUID, Long> keyCooldown = new HashMap<>();
    private final Map<UUID, Long> punchCooldown = new HashMap<>();
    private final Map<UUID, Integer> hitCooldown = new HashMap<>();
    private int ticks;

    Car(FriendNPCsPlugin plugin, Spec spec) {
        this.plugin = plugin;
        this.spec = spec;
        this.owner = OWNER_PREFIX + spec.friend();
    }

    private String cfg(String key) {
        return "cars." + spec.friend() + "." + key;
    }

    boolean enabled() {
        return plugin.getConfig().getBoolean("cars.enabled", true) && plugin.getConfig().getBoolean(cfg("enabled"), true);
    }

    private Material color() {
        Material m = Material.matchMaterial(plugin.getConfig().getString(cfg("color"), ""));
        return m != null && m.isBlock() ? m : spec.defaultColor();
    }

    boolean owns(Entity e) {
        return e != null && owner.equals(NpcBody.ownerOf(e));
    }

    Horse horse() {
        return horse;
    }

    Friend friend() {
        return plugin.friends().get(spec.friend());
    }

    // ================================================================ spawning

    boolean isSpawned() {
        return horse != null && horse.isValid();
    }

    void despawn() {
        for (BlockDisplay d : parts) d.remove();
        parts.clear();
        if (horse != null) {
            horse.eject();
            horse.remove();
        }
        horse = null;
    }

    /** The saved parking spot, or one next to the friend's home (saved the first time it's found). */
    Location parking() {
        DataStore data = plugin.data();
        String base = "cars." + spec.friend();
        if (!data.has(base + ".world") && spec.friend().equals("derek") && data.has("mustang.world")) base = "mustang";
        if (data.has(base + ".world")) {
            World w = Bukkit.getWorld(data.getString(base + ".world", ""));
            if (w == null) return null;
            return new Location(w, data.getDouble(base + ".x"), data.getDouble(base + ".y"), data.getDouble(base + ".z"),
                    (float) data.getDouble(base + ".yaw"), 0f);
        }
        Location home = data.home(spec.friend());
        if (home == null || !home.isChunkLoaded()) return null;
        Location spot = findSpot(home, home.getYaw(), 5);
        setParking(spot);
        return spot;
    }

    void setParking(Location l) {
        DataStore data = plugin.data();
        String base = "cars." + spec.friend();
        data.set(base + ".world", l.getWorld().getName());
        data.set(base + ".x", l.getX());
        data.set(base + ".y", l.getY());
        data.set(base + ".z", l.getZ());
        data.set(base + ".yaw", (double) l.getYaw());
        data.save();
    }

    /** A clear spot a few blocks to the side of a location. Falls back to the surface (Luke lives underground). */
    static Location findSpot(Location near, float yaw, double distance) {
        Vector side = new Vector(Math.cos(Math.toRadians(yaw)), 0, Math.sin(Math.toRadians(yaw))).multiply(distance);
        Location l = near.clone().add(side);
        Block b = l.getBlock();
        for (int i = 0; i < 6 && !b.isPassable(); i++) b = b.getRelative(0, 1, 0);
        for (int i = 0; i < 8 && b.getRelative(0, -1, 0).isPassable(); i++) b = b.getRelative(0, -1, 0);
        boolean clear = b.isPassable() && b.getRelative(0, 1, 0).isPassable() && b.getRelative(0, 2, 0).isPassable();
        if (!clear) b = l.getWorld().getHighestBlockAt(l).getRelative(0, 1, 0);
        Location out = b.getLocation().add(0.5, 0, 0.5);
        out.setYaw(yaw);
        return out;
    }

    void respawnAtParking() {
        despawn();
        Location park = parking();
        if (park != null && park.isChunkLoaded() && enabled()) spawn(park);
    }

    void spawn(Location at) {
        despawn();
        model = spec.model().apply(color());
        World w = at.getWorld();
        Location spot = at.clone();
        spot.setPitch(0f);
        horse = w.spawn(spot, Horse.class, h -> {
            NpcBody.markOwned(h, owner);
            h.setInvisible(true);
            h.setSilent(true);
            h.setTamed(true);
            h.setAdult();
            h.setAgeLock(true);
            h.setCollidable(false);
            h.setRemoveWhenFarAway(false);
            h.customName(Component.text(spec.name(), spec.nameColor()));
            h.setCustomNameVisible(true);
            h.getInventory().setSaddle(hiddenSaddle());
            set(h, Attribute.SCALE, SCALE);
            set(h, Attribute.MOVEMENT_SPEED, speed());
            set(h, Attribute.STEP_HEIGHT, spec.step());
            set(h, Attribute.JUMP_STRENGTH, 0.0);
            set(h, Attribute.MAX_HEALTH, 100);
            h.setHealth(100);
        });
        Bukkit.getMobGoals().removeAllGoals(horse);
        horse.setRotation(spot.getYaw(), 0f);
        horse.setBodyYaw(spot.getYaw());
        for (Box b : model) {
            BlockDisplay d = w.spawn(spot, BlockDisplay.class, e -> {
                NpcBody.markOwned(e, owner);
                e.setBlock(b.m().createBlockData());
                e.setTeleportDuration(1);
                e.setInterpolationDuration(0);
                if (b.glow()) e.setBrightness(new Display.Brightness(15, 15));
                e.setTransformation(transform(b));
            });
            parts.add(d);
            horse.addPassenger(d);
        }
        age = 0;
        shownYaw = Float.NaN;
        lastPos = horse.getLocation();
        lastUsedMs = System.currentTimeMillis();
    }

    private double speed() {
        return plugin.getConfig().getDouble(cfg("speed"), spec.speed());
    }

    /** A saddle that counts as a saddle but draws nothing (the horse is invisible, its saddle isn't). */
    private static ItemStack hiddenSaddle() {
        ItemStack s = new ItemStack(Material.SADDLE);
        try {
            s.setData(DataComponentTypes.EQUIPPABLE, Equippable.equippable(EquipmentSlot.SADDLE).build());
        } catch (Throwable ignored) {
            // older API: a visible saddle, hidden under the seat anyway
        }
        return s;
    }

    private static void set(LivingEntity e, Attribute a, double v) {
        AttributeInstance inst = e.getAttribute(a);
        if (inst != null) inst.setBaseValue(v);
    }

    private Transformation transform(Box b) {
        Vector3f translation = new Vector3f(b.x0(), b.y0(), b.z0()).sub(attach);
        Quaternionf tilt = new Quaternionf().rotateX((float) Math.toRadians(b.tiltDeg()));
        Vector3f size = new Vector3f(b.x1() - b.x0(), b.y1() - b.y0(), b.z1() - b.z0());
        return new Transformation(translation, tilt, size, new Quaternionf());
    }

    // ================================================================ ticking

    void tick() {
        ticks++;
        if (!enabled() || plugin.data().home(spec.friend()) == null && !isSpawned()) {
            if (horse != null || !parts.isEmpty()) despawn();
            return;
        }
        if (!isSpawned()) {
            if (!parts.isEmpty() || horse != null) despawn();
            long now = System.currentTimeMillis();
            if (now < nextSpawnTryMs) return;
            nextSpawnTryMs = now + 5000 + ThreadLocalRandom.current().nextInt(1000);
            Location park = parking();
            if (park != null && park.isChunkLoaded() && !park.getNearbyPlayers(64).isEmpty()) spawn(park);
            return;
        }
        for (BlockDisplay d : parts) {
            if (!d.isValid() || d.getVehicle() != horse) {
                despawn();
                return;
            }
        }
        age++;

        float yaw = yaw();
        if (Float.isNaN(shownYaw) || Math.abs(yaw - shownYaw) > 0.3f) {
            for (BlockDisplay d : parts) d.setRotation(yaw, 0f);
            shownYaw = yaw;
        }

        Location now = horse.getLocation();
        double speed = lastPos.getWorld() == now.getWorld()
                ? Math.hypot(now.getX() - lastPos.getX(), now.getZ() - lastPos.getZ()) : 0;
        lastPos = now;
        if (speed < 0.001 && age > 40 && age % 20 == 3) measureAttach();

        Player driver = driver();
        horse.setCustomNameVisible(driver == null);
        if (driver != null) {
            lastUsedMs = System.currentTimeMillis();
            drive(driver, speed);
        } else {
            if (stalledUntil > 0) unstall();
            long idleMs = plugin.getConfig().getLong("cars.return-after-minutes", 3) * 60_000L;
            Location park = parking();
            if (System.currentTimeMillis() - lastUsedMs > idleMs && park != null
                    && (park.getWorld() != now.getWorld() || park.distanceSquared(now) > 16)) {
                despawn(); // it'll show back up at its parking spot
                nextSpawnTryMs = 0;
            }
        }
        lastSpeed = speed;
        if (ticks % 200 == 0) hitCooldown.clear();
    }

    /** Works out where the game actually seats passengers on the horse, so the body lines up with the ground. */
    private void measureAttach() {
        Location h = horse.getLocation();
        Location p = parts.get(0).getLocation();
        double wx = p.getX() - h.getX(), wy = p.getY() - h.getY(), wz = p.getZ() - h.getZ();
        double yaw = Math.toRadians(yaw());
        double cos = Math.cos(yaw), sin = Math.sin(yaw);
        Vector3f measured = new Vector3f((float) (wx * cos + wz * sin), (float) wy, (float) (-wx * sin + wz * cos));
        if (measured.distance(attach) < 0.01f || measured.length() > 4f) return;
        attach = measured;
        for (int i = 0; i < parts.size(); i++) {
            BlockDisplay d = parts.get(i);
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(age > 10 ? 3 : 0);
            d.setTransformation(transform(model.get(i)));
        }
    }

    float yaw() {
        return horse.getLocation().getYaw();
    }

    Player driver() {
        if (horse == null) return null;
        List<Entity> pass = horse.getPassengers();
        return !pass.isEmpty() && pass.get(0) instanceof Player p ? p : null;
    }

    private Vector forward() {
        double yaw = Math.toRadians(yaw());
        return new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    private void drive(Player driver, double speed) {
        World w = horse.getWorld();
        Vector fwd = forward();
        Vector right = new Vector(-fwd.getZ(), 0, fwd.getX());
        Location base = horse.getLocation();
        boolean stalled = stalledUntil > ticks;
        if (stalledUntil > 0 && !stalled) unstall();

        if (ticks % 3 == 0 && !stalled) {
            for (int s = -1; s <= 1; s += 2) {
                if (spec.quirk() == CarModels.Quirk.STALLS && s < 0) continue; // one side only
                Location pipe = base.clone().add(fwd.clone().multiply(spec.exhaustZ()))
                        .add(right.clone().multiply(spec.exhaustX() * s)).add(0, 0.35, 0);
                w.spawnParticle(speed > 0.3 ? Particle.LARGE_SMOKE : Particle.SMOKE, pipe, 1, 0.02, 0.02, 0.02, 0.01);
            }
        }
        if (ticks % 8 == 0 && !stalled) {
            float pitch = (float) Math.min(2.0, 0.5 + speed * 1.6);
            if (spec.friend().equals("cooper")) pitch *= 0.7f;
            w.playSound(base, Sound.ENTITY_MINECART_RIDING, 0.35f, pitch);
        }
        quirk(driver, speed, fwd, base);
        if (speed < 0.35) return;

        Location front = base.clone().add(fwd.clone().multiply(spec.halfL() - 0.4)).add(0, 0.6, 0);
        double hit = spec.friend().equals("cooper") ? 1.6 : 1.0;
        for (LivingEntity e : w.getNearbyLivingEntities(front, spec.halfW() + 0.3, 0.9, 1.3)) {
            if (e == driver || e == horse || e instanceof ArmorStand) continue;
            if (e.getScoreboardTags().contains(NpcBody.ENTITY_TAG)) continue;
            Integer until = hitCooldown.get(e.getUniqueId());
            if (until != null && until > ticks) continue;
            hitCooldown.put(e.getUniqueId(), ticks + 15);
            Vector push = fwd.clone().multiply((0.6 + speed * 1.5) * hit).setY(0.45);
            if (!(e instanceof Player)) e.damage((4 + speed * 10) * hit, driver);
            e.setVelocity(push);
            w.playSound(front, Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 0.8f, 1.2f);
        }
    }

    private void quirk(Player driver, double speed, Vector fwd, Location base) {
        World w = base.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (spec.quirk()) {
            case BACKFIRE -> {
                if (lastSpeed - speed > 0.12 && r.nextInt(3) == 0) {
                    Location pipe = base.clone().add(fwd.clone().multiply(spec.exhaustZ())).add(0, 0.35, 0);
                    w.spawnParticle(Particle.FLAME, pipe, 6, 0.1, 0.05, 0.1, 0.03);
                    w.playSound(pipe, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 0.6f);
                }
            }
            case STALLS -> {
                if (stalledUntil == 0 && speed > 0.1 && ticks % 100 == 0 && r.nextDouble() < 0.12) {
                    stalledUntil = ticks + 50;
                    set(horse, Attribute.MOVEMENT_SPEED, 0.0);
                    w.playSound(base, Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 1f, 0.5f);
                    w.playSound(base, Sound.ENTITY_IRON_GOLEM_DAMAGE, 0.6f, 0.6f);
                    driver.sendActionBar(Component.text("You stalled the Civic. It's a manual. Alex does it too.",
                            NamedTextColor.RED));
                }
            }
            case UNDERGLOW -> {
                if (ticks % 4 == 0) {
                    w.spawnParticle(Particle.DUST, base.clone().add(0, 0.15, 0), 3, spec.halfW() * 0.6, 0.02,
                            spec.halfL() * 0.6, new Particle.DustOptions(org.bukkit.Color.fromRGB(0xB000FF), 1.2f));
                }
            }
            case MOO -> {
                if (speed > 0.2 && ticks % 160 == 0 && r.nextInt(4) == 0) {
                    w.spawnParticle(Particle.BLOCK, base.clone().add(fwd.clone().multiply(-1.8)).add(0, 1.4, 0),
                            8, 0.3, 0.2, 0.3, Material.HAY_BLOCK.createBlockData());
                }
            }
            case HOTBOX -> {
                if (ticks % 6 == 0) {
                    w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, base.clone().add(0, 1.4, 0), 1, 0.4, 0.1, 0.6, 0.005);
                }
            }
        }
    }

    private void unstall() {
        stalledUntil = 0;
        if (horse == null) return;
        set(horse, Attribute.MOVEMENT_SPEED, speed());
        horse.getWorld().playSound(horse.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 0.4f, 1.8f);
    }

    void honk() {
        if (horse == null) return;
        Location l = horse.getLocation();
        World w = l.getWorld();
        switch (spec.friend()) {
            case "derek" -> {
                w.playSound(l, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 1.5f, 1.4f);
                w.playSound(l, Sound.BLOCK_NOTE_BLOCK_BIT, 1.2f, 1.1f);
            }
            case "alex" -> w.playSound(l, Sound.BLOCK_NOTE_BLOCK_BIT, 1.2f, 1.8f); // sad little beep
            case "luke" -> w.playSound(l, Sound.BLOCK_NOTE_BLOCK_BASS, 1.5f, 1.0f);
            case "cooper" -> w.playSound(l, Sound.ENTITY_COW_AMBIENT, 1.8f, 0.8f);
            default -> w.playSound(l, Sound.BLOCK_NOTE_BLOCK_PLING, 1.2f, 1.6f);
        }
    }

    // ================================================================ getting in

    boolean allowed(Player p) {
        return Friend.countItems(p.getInventory(), spec.key()) > 0;
    }

    void say(Player p, List<String> lines) {
        Friend f = friend();
        if (f == null || lines.isEmpty()) return;
        String line = lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
        if (f.isSpawned() && f.body().location().getWorld() == p.getWorld()
                && f.body().location().distanceSquared(p.getLocation()) < 48 * 48) {
            Friend.privately(p, () -> f.say(line));
        } else {
            p.sendMessage(Component.text("<", NamedTextColor.GRAY).append(f.nameComponent())
                    .append(Component.text(" (text)> ", NamedTextColor.GRAY))
                    .append(Component.text(line, NamedTextColor.WHITE)));
        }
    }

    /** How to get this car's keys, for the "you can't drive this" message. */
    String keyHint() {
        Friend f = friend();
        String name = f == null ? spec.friend() : f.name();
        if (spec.friend().equals("alex")) {
            return "Only way to get Alex's keys: beat him at poker. (His casino has a High Stakes table.)";
        }
        int need = plugin.getConfig().getInt("cars.friendship-needed", 90);
        int tokens = plugin.getConfig().getInt("cars.tokens-needed", 6);
        return name + " only hands the keys to real ones: " + need + " friendship, then give them " + tokens
                + " of their tokens at once.";
    }

    void tryMount(Player p) {
        if (!isSpawned()) return;
        if (driver() != null) {
            p.sendActionBar(Component.text("Someone's already driving it.", NamedTextColor.RED));
            return;
        }
        if (p.isInsideVehicle()) return;
        if (!allowed(p)) {
            say(p, CarLines.no(spec.friend()));
            Friend f = friend();
            if (f != null) f.changeFriendship(p, -2);
            horse.getWorld().playSound(horse.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 1f, 0.5f);
            p.sendActionBar(Component.text("Locked. " + keyHint(), NamedTextColor.RED));
            return;
        }
        for (BlockDisplay d : parts) horse.removePassenger(d);
        horse.addPassenger(p);
        for (BlockDisplay d : parts) horse.addPassenger(d);
        shownYaw = Float.NaN;
        lastUsedMs = System.currentTimeMillis();
        World w = horse.getWorld();
        w.playSound(horse.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 0.6f, spec.friend().equals("cooper") ? 0.9f : 1.6f);
        w.playSound(horse.getLocation(), Sound.BLOCK_PISTON_EXTEND, 0.8f, 0.6f);
        p.sendActionBar(Component.text("Space honks, sneak gets out.", NamedTextColor.GRAY));
        if (ThreadLocalRandom.current().nextInt(3) == 0) say(p, CarLines.drive(spec.friend()));
    }

    void punched(Player p) {
        long now = System.currentTimeMillis();
        Long last = punchCooldown.get(p.getUniqueId());
        if (last != null && now - last < 1500) return;
        punchCooldown.put(p.getUniqueId(), now);
        horse.getWorld().playSound(horse.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.5f, 1.8f);
        say(p, CarLines.punch(spec.friend()));
        Friend f = friend();
        if (f != null) f.changeFriendship(p, -3);
    }

    /** Is the player looking at the car's body (within reach)? */
    boolean looksAt(Player p, double reach) {
        if (!isSpawned() || horse.getWorld() != p.getWorld()) return false;
        Location eye = p.getEyeLocation();
        Location h = horse.getLocation();
        if (eye.distanceSquared(h) > (reach + 4) * (reach + 4)) return false;
        double yaw = Math.toRadians(yaw());
        double cos = Math.cos(yaw), sin = Math.sin(yaw);
        double ox = eye.getX() - h.getX(), oy = eye.getY() - h.getY(), oz = eye.getZ() - h.getZ();
        Vector dir = eye.getDirection();
        double[] o = {ox * cos + oz * sin, oy, -ox * sin + oz * cos};
        double[] v = {dir.getX() * cos + dir.getZ() * sin, dir.getY(), -dir.getX() * sin + dir.getZ() * cos};
        double[] lo = {-spec.halfW(), 0, -spec.halfL()};
        double[] hi = {spec.halfW(), spec.height(), spec.halfL()};
        double tMin = 0, tMax = reach;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(v[i]) < 1e-9) {
                if (o[i] < lo[i] || o[i] > hi[i]) return false;
                continue;
            }
            double t1 = (lo[i] - o[i]) / v[i], t2 = (hi[i] - o[i]) / v[i];
            tMin = Math.max(tMin, Math.min(t1, t2));
            tMax = Math.min(tMax, Math.max(t1, t2));
            if (tMin > tMax) return false;
        }
        return true;
    }

    /** Calls the car to a player (right-clicking its keys). */
    void summon(Player p) {
        long now = System.currentTimeMillis();
        long cd = plugin.getConfig().getLong("cars.key-cooldown-seconds", 30) * 1000L;
        Long last = keyCooldown.get(p.getUniqueId());
        if (last != null && now - last < cd) {
            p.sendActionBar(Component.text("It's on its way. (" + (cd - (now - last)) / 1000 + "s)", NamedTextColor.GRAY));
            return;
        }
        Player d = driver();
        if (d != null && d != p) {
            p.sendActionBar(Component.text(d.getName() + " is driving it right now.", NamedTextColor.RED));
            return;
        }
        keyCooldown.put(p.getUniqueId(), now);
        Location spot = findSpot(p.getLocation(), p.getYaw(), spec.halfW() + 2.5);
        spot.setYaw(p.getYaw());
        spawn(spot);
        honk();
        Bukkit.getScheduler().runTaskLater(plugin, this::honk, 6L);
        p.sendActionBar(Component.text("*" + spec.name().toLowerCase(Locale.ROOT) + " pulls up*", spec.nameColor()));
    }
}
