package dev.friendnpcs;

import com.destroystokyo.paper.entity.Pathfinder;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Mob;
import org.bukkit.persistence.PersistentDataType;

/**
 * What a friend looks like in the world.
 *
 * A Mannequin (vanilla's player-shaped entity) wears the friend's skin.
 * Mannequins have no AI, so walkers get an invisible, silent "brain" mob that does the
 * pathfinding, and the mannequin is moved onto it every tick.
 * Sitters ride an invisible display entity instead, which gives the sitting pose.
 *
 * Both entities are non-persistent: they vanish on chunk unload / restart and the
 * FriendManager respawns them at their home.
 */
public final class NpcBody {

    public static final String ENTITY_TAG = "friendnpcs";

    private final Mannequin skin;
    private final Mob brain;      // null for sitters
    private final Entity seat;    // null for walkers

    private NpcBody(Mannequin skin, Mob brain, Entity seat) {
        this.skin = skin;
        this.brain = brain;
        this.seat = seat;
    }

    private static NamespacedKey ownerKey() {
        return new NamespacedKey(FriendNPCsPlugin.get(), "npc");
    }

    /** Returns the NPC id stored on one of our entities, or null if it isn't ours. */
    public static String ownerOf(Entity e) {
        return e.getPersistentDataContainer().get(ownerKey(), PersistentDataType.STRING);
    }

    /** Tags an entity as ours so it never gets saved and is cleaned up on restart. */
    public static void markOwned(Entity e, String ownerId) {
        mark(e, ownerId);
    }

    private static void mark(Entity e, String ownerId) {
        e.setPersistent(false);
        e.addScoreboardTag(ENTITY_TAG);
        e.getPersistentDataContainer().set(ownerKey(), PersistentDataType.STRING, ownerId);
    }

    private static Mannequin spawnSkin(Location at, String ownerId, Component name, Skin look) {
        return at.getWorld().spawn(at, Mannequin.class, m -> {
            mark(m, ownerId);
            m.customName(name);
            m.setCustomNameVisible(true);
            m.setDescription(null);
            m.setImmovable(true);
            m.setGravity(false);
            m.setCollidable(false);
            m.setSilent(true);
            m.setRemoveWhenFarAway(false);
            ResolvableProfile profile = look.profile();
            if (profile != null) m.setProfile(profile);
        });
    }

    /** A physics-enabled, invulnerable mannequin for scripted intro scenes. */
    public static Mannequin spawnActor(Location at, Component name, Skin look) {
        return at.getWorld().spawn(at, Mannequin.class, m -> {
            mark(m, "intro");
            m.customName(name);
            m.setCustomNameVisible(true);
            m.setDescription(null);
            m.setImmovable(false);
            m.setInvulnerable(true);
            m.setPortalCooldown(20 * 60 * 10);
            m.setRemoveWhenFarAway(false);
            ResolvableProfile profile = look.profile();
            if (profile != null) m.setProfile(profile);
        });
    }

    public static NpcBody walker(Location at, String ownerId, Component name, Skin look) {
        Mob brain = at.getWorld().spawn(at, Llama.class, l -> {
            mark(l, ownerId);
            l.setInvisible(true);
            l.setSilent(true);
            l.setCollidable(false);
            l.setRemoveWhenFarAway(false);
            l.setAdult();
            l.setAgeLock(true);
            l.setTamed(false);
            AttributeInstance speed = l.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) speed.setBaseValue(0.23);
            AttributeInstance step = l.getAttribute(Attribute.STEP_HEIGHT);
            if (step != null) step.setBaseValue(1.0);
        });
        Bukkit.getMobGoals().removeAllGoals(brain);
        Mannequin skin = spawnSkin(at, ownerId, name, look);
        return new NpcBody(skin, brain, null);
    }

    public static NpcBody sitter(Location at, double yOffset, String ownerId, Component name, Skin look) {
        Location seatLoc = at.clone().add(0, yOffset, 0);
        ItemDisplay seat = at.getWorld().spawn(seatLoc, ItemDisplay.class, d -> {
            mark(d, ownerId);
            d.setRotation(at.getYaw(), 0);
        });
        Mannequin skin = spawnSkin(at, ownerId, name, look);
        seat.addPassenger(skin);
        return new NpcBody(skin, null, seat);
    }

    // ---------------------------------------------------------------- per tick

    public void sync() {
        if (brain == null || !brain.isValid() || !skin.isValid()) return;
        Location to = brain.getLocation();
        Location from = skin.getLocation();
        if (from.getWorld() != to.getWorld() || from.distanceSquared(to) > 0.0004
                || Math.abs(from.getYaw() - brain.getBodyYaw()) > 1f) {
            to.setYaw(brain.getBodyYaw());
            to.setPitch(0);
            skin.teleport(to);
        }
    }

    public boolean isValid() {
        if (!skin.isValid()) return false;
        if (brain != null && !brain.isValid()) return false;
        return seat == null || seat.isValid();
    }

    /** Shrinks or grows the visible body (1.0 = normal size). */
    public void setScale(double s) {
        AttributeInstance a = skin.getAttribute(Attribute.SCALE);
        if (a != null) a.setBaseValue(s);
    }

    /** Jumps the body straight to a spot (for catching up when it falls far behind). */
    public void teleport(Location to) {
        if (brain != null) brain.teleport(to);
        skin.teleport(to);
    }

    public void remove() {
        if (seat != null) seat.eject();
        skin.remove();
        if (brain != null) brain.remove();
        if (seat != null) seat.remove();
    }

    // ---------------------------------------------------------------- control

    public Location location() {
        return brain != null ? brain.getLocation() : skin.getLocation();
    }

    public boolean isWalker() {
        return brain != null;
    }

    private long moveStartedMs;

    public void moveTo(Location target, double speed) {
        if (brain == null) return;
        Pathfinder pf = brain.getPathfinder();
        if (pf.moveTo(target, speed)) moveStartedMs = System.currentTimeMillis();
    }

    /** True while walking. Gives up on paths that take over 20s (stuck on a wall, unloaded chunk...). */
    public boolean isMoving() {
        if (brain == null || !brain.getPathfinder().hasPath()) return false;
        if (System.currentTimeMillis() - moveStartedMs > 20_000) {
            brain.getPathfinder().stopPathfinding();
            return false;
        }
        return true;
    }

    public void stop() {
        if (brain != null) brain.getPathfinder().stopPathfinding();
    }

    /** Turn to face a point (walkers turn their body; sitters turn in their seat). */
    public void face(Location target) {
        Location here = location();
        double dx = target.getX() - here.getX();
        double dz = target.getZ() - here.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        faceYaw(yaw);
    }

    public void faceYaw(float yaw) {
        if (brain != null) {
            brain.setRotation(yaw, 0);
            brain.setBodyYaw(yaw);
        } else {
            skin.setRotation(yaw, 0);
            if (seat != null) seat.setRotation(yaw, 0);
        }
    }

    public void swingArm() {
        skin.swingMainHand();
    }

    public void hurtAnimation() {
        skin.playHurtAnimation(0);
    }

    public Mannequin skin() {
        return skin;
    }

    public boolean owns(Entity e) {
        return e.equals(skin) || e.equals(brain) || e.equals(seat);
    }

    /** Which skin a body wears: a player's username, a built-in default, or none. */
    public record Skin(String username, String builtin) {
        public static Skin of(String username) {
            return of(username, null);
        }

        /** A username's real skin if one is set, otherwise one of the plugin's drawn skins (or the default). */
        public static Skin of(String username, String builtin) {
            return new Skin(username == null || username.isBlank() ? null : username.trim(), builtin);
        }

        ResolvableProfile profile() {
            if (username != null) return ResolvableProfile.resolvableProfile().name(username).build();
            if (builtin != null) {
                // Drawn skins ship in the plugin's resource pack (see SkinPack).
                return ResolvableProfile.resolvableProfile()
                        .skinPatch(p -> p.body(net.kyori.adventure.key.Key.key("friendnpcs", "entity/friends/" + builtin))
                                .model(org.bukkit.profile.PlayerTextures.SkinModel.CLASSIC))
                        .build();
            }
            return null;
        }
    }
}
