package dev.friendnpcs.intro;

import dev.friendnpcs.NpcBody;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * A temporary, scripted mannequin for intro scenes. Unlike a friend's real body it has
 * physics: it can be thrown, fall, and "walk" by being pushed toward a target each tick.
 */
public final class Actor {

    private static final double HEAR_RADIUS = 40;

    private final Mannequin body;
    private final Component name;
    private Location walkTarget;
    private double walkSpeed;
    private Location lastPos;

    private Actor(Mannequin body, Component name) {
        this.body = body;
        this.name = name;
    }

    public static Actor spawn(Location at, Component name, NpcBody.Skin skin) {
        return new Actor(NpcBody.spawnActor(at, name, skin), name);
    }

    public Location loc() {
        return body.getLocation();
    }

    public boolean valid() {
        return body.isValid();
    }

    /** A line everyone nearby sees, in the same style as the friends' normal chat. */
    public void say(String line) {
        Component msg = Component.text("<", NamedTextColor.GRAY).append(name)
                .append(Component.text("> ", NamedTextColor.GRAY))
                .append(Component.text(line, NamedTextColor.WHITE));
        for (Player p : loc().getNearbyPlayers(HEAR_RADIUS)) p.sendMessage(msg);
    }

    /** Gray italic stage direction, e.g. "*Cooper waves at the Wither*". */
    public static void narrate(Location where, String text) {
        Component msg = Component.text(text, NamedTextColor.GRAY).decorate(TextDecoration.ITALIC);
        for (Player p : where.getNearbyPlayers(HEAR_RADIUS)) p.sendMessage(msg);
    }

    public void walkTo(Location target, double blocksPerTick) {
        this.walkTarget = target.clone();
        this.walkSpeed = blocksPerTick;
    }

    public void stop() {
        walkTarget = null;
    }

    public boolean arrived() {
        return walkTarget == null;
    }

    public void face(Location target) {
        Location here = loc();
        double dx = target.getX() - here.getX();
        double dz = target.getZ() - here.getZ();
        body.setRotation((float) Math.toDegrees(Math.atan2(-dx, dz)), 0);
    }

    public void launch(Vector velocity) {
        body.setVelocity(velocity);
    }

    public void swing() {
        body.swingMainHand();
    }

    public void hurt() {
        body.playHurtAnimation(0);
    }

    /** Called every tick by the Scene. */
    void tick() {
        if (walkTarget == null || !body.isValid()) return;
        Location here = loc();
        Vector flat = walkTarget.toVector().subtract(here.toVector()).setY(0);
        if (flat.lengthSquared() < 0.5 * 0.5) {
            walkTarget = null;
            return;
        }
        face(walkTarget);
        Vector v = flat.normalize().multiply(walkSpeed);
        double vy = body.getVelocity().getY();
        // Bumped into something while on the ground: hop.
        if (body.isOnGround() && lastPos != null && lastPos.distanceSquared(here) < walkSpeed * walkSpeed * 0.1) vy = 0.42;
        body.setVelocity(v.setY(vy));
        lastPos = here;
    }

    public void poof(Particle particle) {
        Location l = loc().add(0, 1, 0);
        l.getWorld().spawnParticle(particle, l, 30, 0.4, 0.6, 0.4, 0.02);
        remove();
    }

    public void remove() {
        body.remove();
    }
}
