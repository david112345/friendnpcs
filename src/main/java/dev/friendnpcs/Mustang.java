package dev.friendnpcs;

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
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.HorseJumpEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Derek's Mustang: a red convertible you can actually drive.
 *
 * Under the hood it's an invisible, saddled horse (that's what the player steers) carrying a
 * stack of block displays as passengers. The player must be the horse's first passenger to
 * steer, so mounting shuffles the body parts off and back on behind them. The body parts are
 * turned with the horse's yaw every tick.
 *
 * The car lives at a parking spot next to Derek's home. It respawns there if it's gone, and
 * drives itself home (well, teleports) a few minutes after nobody's using it.
 */
public final class Mustang implements Listener {

    public static final String OWNER = "mustang";
    private static final float SCALE = 0.55f;

    /** One box of the car, in blocks, with the car's centre on the ground at 0,0,0 and the nose pointing +Z. */
    private record Box(Material m, float x0, float y0, float z0, float x1, float y1, float z1, float tiltDeg, boolean glow) {
        static Box of(Material m, double x0, double y0, double z0, double x1, double y1, double z1) {
            return new Box(m, (float) x0, (float) y0, (float) z0, (float) x1, (float) y1, (float) z1, 0f, false);
        }

        Box glowing() {
            return new Box(m, x0, y0, z0, x1, y1, z1, tiltDeg, true);
        }

        Box tilted(float deg) {
            return new Box(m, x0, y0, z0, x1, y1, z1, deg, glow);
        }
    }

    private static final Material RED = Material.RED_CONCRETE;
    private static final Material BLACK = Material.BLACK_CONCRETE;
    private static final Material CHROME = Material.IRON_BLOCK;
    private static final Material STRIPE = Material.WHITE_CONCRETE;

    private static final List<Box> MODEL = List.of(
            // body
            Box.of(RED, -0.9, 0.25, -2.0, 0.9, 0.7, 2.0),
            Box.of(RED, -0.9, 0.7, 0.6, 0.9, 0.9, 2.0),          // hood
            Box.of(RED, -0.9, 0.7, -2.0, 0.9, 0.95, -0.9),       // rear deck
            Box.of(RED, -0.9, 0.7, -0.9, -0.75, 0.95, 0.6),      // left door
            Box.of(RED, 0.75, 0.7, -0.9, 0.9, 0.95, 0.6),        // right door
            Box.of(BLACK, -0.2, 0.9, 1.0, 0.2, 1.0, 1.5),        // hood scoop
            // racing stripes
            Box.of(STRIPE, -0.25, 0.9, 0.6, -0.1, 0.91, 2.0),
            Box.of(STRIPE, 0.1, 0.9, 0.6, 0.25, 0.91, 2.0),
            Box.of(STRIPE, -0.25, 0.95, -2.0, -0.1, 0.96, -0.9),
            Box.of(STRIPE, 0.1, 0.95, -2.0, 0.25, 0.96, -0.9),
            // cabin
            Box.of(Material.BLACK_WOOL, -0.7, 0.7, -0.75, 0.7, 0.8, -0.1),   // seat
            Box.of(Material.BLACK_WOOL, -0.7, 0.8, -0.9, 0.7, 1.25, -0.75),  // seat back
            Box.of(BLACK, -0.75, 0.7, 0.45, 0.75, 0.95, 0.6),                // dashboard
            Box.of(BLACK, -0.15, 0.95, 0.38, 0.15, 1.2, 0.42),               // steering wheel
            Box.of(Material.LIGHT_BLUE_STAINED_GLASS, -0.85, 0.95, 0.6, 0.85, 1.35, 0.64).tilted(-25f), // windshield
            // spoiler
            Box.of(BLACK, -0.65, 0.95, -1.9, -0.55, 1.1, -1.85),
            Box.of(BLACK, 0.55, 0.95, -1.9, 0.65, 1.1, -1.85),
            Box.of(BLACK, -0.9, 1.1, -2.0, 0.9, 1.15, -1.75),
            // bumpers, grille, lights, exhaust
            Box.of(CHROME, -0.9, 0.25, 2.0, 0.9, 0.4, 2.1),
            Box.of(CHROME, -0.9, 0.25, -2.1, 0.9, 0.4, -2.0),
            Box.of(BLACK, -0.5, 0.4, 2.0, 0.5, 0.65, 2.03),
            Box.of(Material.SEA_LANTERN, -0.8, 0.45, 2.0, -0.55, 0.62, 2.05).glowing(),
            Box.of(Material.SEA_LANTERN, 0.55, 0.45, 2.0, 0.8, 0.62, 2.05).glowing(),
            Box.of(Material.REDSTONE_BLOCK, -0.85, 0.5, -2.05, -0.5, 0.65, -2.0).glowing(),
            Box.of(Material.REDSTONE_BLOCK, 0.5, 0.5, -2.05, 0.85, 0.65, -2.0).glowing(),
            Box.of(CHROME, -0.6, 0.25, -2.2, -0.45, 0.35, -2.0),
            Box.of(CHROME, 0.45, 0.25, -2.2, 0.6, 0.35, -2.0),
            // wheels + hubcaps
            Box.of(BLACK, -0.95, 0.0, 1.05, -0.7, 0.55, 1.6),
            Box.of(BLACK, 0.7, 0.0, 1.05, 0.95, 0.55, 1.6),
            Box.of(BLACK, -0.95, 0.0, -1.6, -0.7, 0.55, -1.05),
            Box.of(BLACK, 0.7, 0.0, -1.6, 0.95, 0.55, -1.05),
            Box.of(CHROME, -0.97, 0.15, 1.2, -0.95, 0.4, 1.45),
            Box.of(CHROME, 0.95, 0.15, 1.2, 0.97, 0.4, 1.45),
            Box.of(CHROME, -0.97, 0.15, -1.45, -0.95, 0.4, -1.2),
            Box.of(CHROME, 0.95, 0.15, -1.45, 0.97, 0.4, -1.2));

    /** The box you can click to get in, or punch. */
    private static final double HALF_W = 1.0, HEIGHT = 1.4, HALF_L = 2.2;

    private static final List<String> NO_LINES = List.of(
            "BRO. GET OUT OF MY CAR.",
            "nobody drives the Mustang. NOBODY.",
            "you don't even know how to drive stick",
            "if she sees you in my car I'm dead. get out",
            "we're not close enough for that, man");
    private static final List<String> PUNCH_LINES = List.of(
            "DID YOU JUST HIT MY CAR",
            "that's original paint, bro",
            "I'm sending you the bill for that",
            "touch my car again. I dare you");
    private static final List<String> DRIVE_LINES = List.of(
            "fill it up when you're done",
            "she pulls a little to the left. don't worry about it",
            "if you crash it we're not friends anymore",
            "drive it like you stole it. but don't actually steal it");

    private final FriendNPCsPlugin plugin;
    private Horse horse;
    private final List<BlockDisplay> parts = new ArrayList<>();
    /** Where the body parts sit relative to the horse's feet, in the car's own frame (measured once). */
    private Vector3f attach = new Vector3f(0f, 1.44375f * SCALE, 0f);
    private int age;
    private float shownYaw = Float.NaN;
    private Location lastPos;
    private long lastUsedMs;
    private long nextSpawnTryMs;
    private final Map<UUID, Long> keyCooldown = new HashMap<>();
    private final Map<UUID, Long> punchCooldown = new HashMap<>();
    private final Map<UUID, Integer> hitCooldown = new HashMap<>();
    private int ticks;

    public Mustang(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    public static boolean isCar(Entity e) {
        return e != null && OWNER.equals(NpcBody.ownerOf(e));
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("mustang.enabled", true);
    }

    // ================================================================ spawning

    public boolean isSpawned() {
        return horse != null && horse.isValid();
    }

    public void despawn() {
        for (BlockDisplay d : parts) d.remove();
        parts.clear();
        if (horse != null) {
            horse.eject();
            horse.remove();
        }
        horse = null;
    }

    /** The saved parking spot, or a spot next to Derek's home (saved the first time it's found). */
    public Location parking() {
        DataStore data = plugin.data();
        if (data.has("mustang.world")) {
            World w = Bukkit.getWorld(data.getString("mustang.world", ""));
            if (w == null) return null;
            return new Location(w, data.getDouble("mustang.x"), data.getDouble("mustang.y"), data.getDouble("mustang.z"),
                    (float) data.getDouble("mustang.yaw"), 0f);
        }
        Location home = data.home("derek");
        if (home == null || !home.isChunkLoaded()) return null;
        Location spot = findSpot(home, home.getYaw());
        setParking(spot);
        return spot;
    }

    public void setParking(Location l) {
        DataStore data = plugin.data();
        data.set("mustang.world", l.getWorld().getName());
        data.set("mustang.x", l.getX());
        data.set("mustang.y", l.getY());
        data.set("mustang.z", l.getZ());
        data.set("mustang.yaw", (double) l.getYaw());
        data.save();
    }

    /** A clear spot about four blocks to the side of a location, on the ground. */
    private static Location findSpot(Location near, float yaw) {
        Vector side = new Vector(Math.cos(Math.toRadians(yaw)), 0, Math.sin(Math.toRadians(yaw))).multiply(4);
        Location l = near.clone().add(side);
        Block b = l.getBlock();
        for (int i = 0; i < 6 && !b.isPassable(); i++) b = b.getRelative(0, 1, 0);
        for (int i = 0; i < 8 && b.getRelative(0, -1, 0).isPassable(); i++) b = b.getRelative(0, -1, 0);
        if (!b.isPassable()) return near.clone();
        Location out = b.getLocation().add(0.5, 0, 0.5);
        out.setYaw(yaw);
        return out;
    }

    /** Puts the car back on its parking spot now (if that area is loaded). */
    public void respawnAtParking() {
        despawn();
        Location park = parking();
        if (park != null && park.isChunkLoaded() && enabled()) spawn(park);
    }

    private void spawn(Location at) {
        despawn();
        World w = at.getWorld();
        Location spot = at.clone();
        spot.setPitch(0f);
        horse = w.spawn(spot, Horse.class, h -> {
            NpcBody.markOwned(h, OWNER);
            h.setInvisible(true);
            h.setSilent(true);
            h.setTamed(true);
            h.setAdult();
            h.setAgeLock(true);
            h.setCollidable(false);
            h.setRemoveWhenFarAway(false);
            h.setColor(Horse.Color.CHESTNUT);
            h.customName(Component.text("Derek's Mustang", NamedTextColor.RED));
            h.setCustomNameVisible(true);
            h.getInventory().setSaddle(hiddenSaddle());
            set(h, Attribute.SCALE, SCALE);
            set(h, Attribute.MOVEMENT_SPEED, plugin.getConfig().getDouble("mustang.speed", 0.42));
            set(h, Attribute.STEP_HEIGHT, 1.25);
            set(h, Attribute.JUMP_STRENGTH, 0.0);
            set(h, Attribute.MAX_HEALTH, 100);
            h.setHealth(100);
        });
        Bukkit.getMobGoals().removeAllGoals(horse);
        horse.setRotation(spot.getYaw(), 0f);
        horse.setBodyYaw(spot.getYaw());
        for (Box b : MODEL) {
            BlockDisplay d = w.spawn(spot, BlockDisplay.class, e -> {
                NpcBody.markOwned(e, OWNER);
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

    public void tick() {
        ticks++;
        if (!enabled()) {
            if (horse != null) despawn();
            return;
        }
        if (!isSpawned()) {
            if (!parts.isEmpty() || horse != null) despawn();
            long now = System.currentTimeMillis();
            if (now < nextSpawnTryMs) return;
            nextSpawnTryMs = now + 5000;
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

        float yaw = carYaw();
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
            long idleMs = plugin.getConfig().getLong("mustang.return-after-minutes", 3) * 60_000L;
            Location park = parking();
            if (System.currentTimeMillis() - lastUsedMs > idleMs && park != null
                    && (park.getWorld() != now.getWorld() || park.distanceSquared(now) > 16)) {
                despawn(); // it'll show back up at the parking spot
                nextSpawnTryMs = 0;
            }
        }
        if (ticks % 200 == 0) hitCooldown.clear();
    }

    /** Works out where the game actually seats passengers on the horse, so the body lines up with the ground. */
    private void measureAttach() {
        Location h = horse.getLocation();
        Location p = parts.get(0).getLocation();
        double wx = p.getX() - h.getX(), wy = p.getY() - h.getY(), wz = p.getZ() - h.getZ();
        double yaw = Math.toRadians(carYaw());
        double cos = Math.cos(yaw), sin = Math.sin(yaw);
        Vector3f measured = new Vector3f((float) (wx * cos + wz * sin), (float) wy, (float) (-wx * sin + wz * cos));
        if (measured.distance(attach) < 0.01f || measured.length() > 4f) return;
        attach = measured;
        for (int i = 0; i < parts.size(); i++) {
            BlockDisplay d = parts.get(i);
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(age > 10 ? 3 : 0);
            d.setTransformation(transform(MODEL.get(i)));
        }
    }

    private float carYaw() {
        return horse.getLocation().getYaw();
    }

    private Player driver() {
        if (horse == null) return null;
        List<Entity> pass = horse.getPassengers();
        return !pass.isEmpty() && pass.get(0) instanceof Player p ? p : null;
    }

    private Vector forward() {
        double yaw = Math.toRadians(carYaw());
        return new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    private void drive(Player driver, double speed) {
        World w = horse.getWorld();
        Vector fwd = forward();
        Vector right = new Vector(-fwd.getZ(), 0, fwd.getX());
        Location base = horse.getLocation();
        if (ticks % 3 == 0) {
            for (int s = -1; s <= 1; s += 2) {
                Location pipe = base.clone().add(fwd.clone().multiply(-2.25)).add(right.clone().multiply(0.52 * s)).add(0, 0.3, 0);
                w.spawnParticle(speed > 0.3 ? Particle.LARGE_SMOKE : Particle.SMOKE, pipe, 1, 0.02, 0.02, 0.02, 0.01);
            }
        }
        if (ticks % 8 == 0) {
            float pitch = (float) Math.min(2.0, 0.5 + speed * 1.6);
            w.playSound(base, Sound.ENTITY_MINECART_RIDING, 0.35f, pitch);
        }
        if (speed < 0.35) return;
        Location front = base.clone().add(fwd.clone().multiply(1.8)).add(0, 0.6, 0);
        for (LivingEntity e : w.getNearbyLivingEntities(front, 1.3, 0.9, 1.3)) {
            if (e == driver || e == horse || e instanceof ArmorStand) continue;
            if (e.getScoreboardTags().contains(NpcBody.ENTITY_TAG)) continue;
            Integer until = hitCooldown.get(e.getUniqueId());
            if (until != null && until > ticks) continue;
            hitCooldown.put(e.getUniqueId(), ticks + 15);
            Vector push = fwd.clone().multiply(0.6 + speed * 1.5).setY(0.45);
            if (!(e instanceof Player)) e.damage(4 + speed * 10, driver);
            e.setVelocity(push);
            w.playSound(front, Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 0.8f, 1.2f);
        }
    }

    private void honk() {
        Location l = horse.getLocation();
        l.getWorld().playSound(l, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 1.5f, 1.4f);
        l.getWorld().playSound(l, Sound.BLOCK_NOTE_BLOCK_BIT, 1.2f, 1.1f);
    }

    // ================================================================ who can drive

    private Friend derek() {
        return plugin.friends().get("derek");
    }

    private boolean allowed(Player p) {
        if (Friend.countItems(p.getInventory(), Items.Kind.MUSTANG_FOB) > 0) return true;
        if (Friend.countItems(p.getInventory(), Items.Kind.MUSTANG_KEY) > 0) return true;
        int need = plugin.getConfig().getInt("mustang.friendship-to-drive", 40);
        return plugin.data().friendship(p.getUniqueId(), "derek") >= need;
    }

    private void derekSays(Player p, List<String> lines) {
        Friend d = derek();
        if (d == null) return;
        String line = lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
        if (d.isSpawned() && d.body().location().getWorld() == p.getWorld()
                && d.body().location().distanceSquared(p.getLocation()) < 48 * 48) {
            d.say(line);
        } else {
            p.sendMessage(Component.text("<", NamedTextColor.GRAY).append(d.nameComponent())
                    .append(Component.text(" (text)> ", NamedTextColor.GRAY))
                    .append(Component.text(line, NamedTextColor.WHITE)));
        }
    }

    private void tryMount(Player p) {
        if (!isSpawned()) return;
        if (driver() != null) {
            p.sendActionBar(Component.text("Someone's already driving it.", NamedTextColor.RED));
            return;
        }
        if (p.isInsideVehicle()) return;
        if (!allowed(p)) {
            derekSays(p, NO_LINES);
            Friend d = derek();
            if (d != null) d.changeFriendship(p, -2);
            horse.getWorld().playSound(horse.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 1f, 0.5f);
            p.sendActionBar(Component.text("Derek doesn't trust you with it yet. Get closer to him, or find his key.",
                    NamedTextColor.RED));
            return;
        }
        for (BlockDisplay d : parts) horse.removePassenger(d);
        horse.addPassenger(p);
        for (BlockDisplay d : parts) horse.addPassenger(d);
        shownYaw = Float.NaN;
        lastUsedMs = System.currentTimeMillis();
        World w = horse.getWorld();
        w.playSound(horse.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 0.6f, 1.6f);
        w.playSound(horse.getLocation(), Sound.BLOCK_PISTON_EXTEND, 0.8f, 0.6f);
        p.sendActionBar(Component.text("Vroom. Space honks, sneak gets out.", NamedTextColor.RED));
        if (ThreadLocalRandom.current().nextInt(3) == 0) derekSays(p, DRIVE_LINES);
    }

    private void punched(Player p) {
        long now = System.currentTimeMillis();
        Long last = punchCooldown.get(p.getUniqueId());
        if (last != null && now - last < 1500) return;
        punchCooldown.put(p.getUniqueId(), now);
        horse.getWorld().playSound(horse.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.5f, 1.8f);
        derekSays(p, PUNCH_LINES);
        Friend d = derek();
        if (d != null) d.changeFriendship(p, -3);
    }

    /** Is the player looking at the car's body (within reach)? */
    private boolean looksAt(Player p, double reach) {
        if (!isSpawned() || horse.getWorld() != p.getWorld()) return false;
        Location eye = p.getEyeLocation();
        Location h = horse.getLocation();
        if (eye.distanceSquared(h) > (reach + 3) * (reach + 3)) return false;
        double yaw = Math.toRadians(carYaw());
        double cos = Math.cos(yaw), sin = Math.sin(yaw);
        double ox = eye.getX() - h.getX(), oy = eye.getY() - h.getY(), oz = eye.getZ() - h.getZ();
        Vector dir = eye.getDirection();
        double[] o = {ox * cos + oz * sin, oy, -ox * sin + oz * cos};
        double[] v = {dir.getX() * cos + dir.getZ() * sin, dir.getY(), -dir.getX() * sin + dir.getZ() * cos};
        double[] lo = {-HALF_W, 0, -HALF_L};
        double[] hi = {HALF_W, HEIGHT, HALF_L};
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

    /** Calls the car to a player (Derek's Spare Key). */
    private void summon(Player p) {
        long now = System.currentTimeMillis();
        long cd = plugin.getConfig().getLong("mustang.key-cooldown-seconds", 30) * 1000L;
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
        Location spot = findSpot(p.getLocation(), p.getYaw());
        spot.setYaw(p.getYaw());
        spawn(spot);
        honk();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (isSpawned()) honk();
        }, 6L);
        p.sendActionBar(Component.text("*beep beep*", NamedTextColor.RED));
    }

    // ================================================================ events

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClickHorse(PlayerInteractEntityEvent e) {
        if (!isCar(e.getRightClicked())) return;
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.HAND) tryMount(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        Action a = e.getAction();
        boolean right = a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK;
        boolean left = a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK;
        if (p.getVehicle() == horse && horse != null) return;
        if (looksAt(p, 4.5)) {
            if (right) {
                e.setCancelled(true);
                tryMount(p);
            } else if (left) {
                punched(p);
            }
            return;
        }
        if (right && Items.is(e.getItem(), Items.Kind.MUSTANG_FOB) && enabled()) {
            e.setCancelled(true);
            summon(p);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        Entity v = e.getEntity();
        if (isCar(v)) {
            e.setCancelled(true);
            if (e instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Player p && p.getVehicle() != horse) {
                punched(p);
            }
            return;
        }
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && v.getVehicle() != null && isCar(v.getVehicle())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        if (isCar(e.getDismounted()) && e.getEntity() instanceof Player) lastUsedMs = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onMount(EntityMountEvent e) {
        // Only we put things in the car.
        if (isCar(e.getMount()) && !(e.getEntity() instanceof Player) && !isCar(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onJump(HorseJumpEvent e) {
        if (isCar(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onInput(PlayerInputEvent e) {
        if (horse == null || e.getPlayer().getVehicle() != horse) return;
        if (e.getInput().isJump()) honk();
    }

    @EventHandler
    public void onLeash(PlayerLeashEntityEvent e) {
        if (isCar(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onInventory(InventoryOpenEvent e) {
        if (e.getInventory().getHolder() instanceof Entity en && isCar(en)) e.setCancelled(true);
    }
}
