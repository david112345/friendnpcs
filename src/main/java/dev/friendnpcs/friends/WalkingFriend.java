package dev.friendnpcs.friends;

import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.NpcBody;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** A friend who wanders around their home instead of sitting. */
public abstract class WalkingFriend extends Friend {

    protected Location home;
    private int idleSeconds;
    private long pausedUntilMs;

    protected WalkingFriend(FriendNPCsPlugin plugin, String id, TextColor color) {
        super(plugin, id, color);
    }

    @Override
    protected NpcBody createBody(Location home) {
        this.home = home.clone();
        return NpcBody.walker(home, id, nameComponent(), skin());
    }

    protected double radius() {
        return cfg().getDouble("wander-radius", 10);
    }

    /** Stop wandering for a bit (e.g. while talking to someone). */
    protected void pause(long ms) {
        pausedUntilMs = System.currentTimeMillis() + ms;
        body.stop();
    }

    protected boolean paused() {
        return System.currentTimeMillis() < pausedUntilMs;
    }

    @Override
    protected void secondTick() {
        if (paused()) {
            Player p = nearestPlayer(5);
            if (p != null) body.face(p.getLocation());
            return;
        }
        Location here = body.location();
        if (here.getWorld() != home.getWorld() || here.distanceSquared(home) > Math.pow(radius() + 6, 2)) {
            body.moveTo(home, 1.2);
            return;
        }
        if (body.isMoving()) return;
        if (++idleSeconds < rng().nextInt(3, 9)) return;
        idleSeconds = 0;
        Location target = randomSpotNearHome(radius());
        if (target != null) body.moveTo(target, 0.9);
    }

    /** A random standable spot within r of home, or null. */
    protected Location randomSpotNearHome(double r) {
        for (int attempt = 0; attempt < 8; attempt++) {
            double dx = rng().nextDouble(-r, r);
            double dz = rng().nextDouble(-r, r);
            Block start = home.clone().add(dx, 3, dz).getBlock();
            // Scan down for ground with two free blocks above (works indoors, unlike highest-block).
            for (int dy = 0; dy <= 7; dy++) {
                Block feet = start.getRelative(0, -dy, 0);
                Block ground = feet.getRelative(0, -1, 0);
                if (ground.getType().isSolid() && feet.isPassable() && !feet.isLiquid()
                        && feet.getRelative(0, 1, 0).isPassable()) {
                    return feet.getLocation().add(0.5, 0, 0.5);
                }
            }
        }
        return null;
    }

    @Override
    protected void onGhostNearby(Player ghost) {
        Location here = body.location();
        Location g = ghost.getLocation();
        double dx = here.getX() - g.getX(), dz = here.getZ() - g.getZ();
        double len = Math.hypot(dx, dz);
        if (len < 0.01) { dx = 1; dz = 0; len = 1; }
        double tx = here.getX() + (dx / len) * 7.0;
        double tz = here.getZ() + (dz / len) * 7.0;
        double maxR = radius() + 6.0;
        double hdx = tx - home.getX(), hdz = tz - home.getZ();
        double hd = Math.hypot(hdx, hdz);
        if (hd > maxR) {
            tx = home.getX() + (hdx / hd) * maxR;
            tz = home.getZ() + (hdz / hd) * maxR;
        }
        Location away = new Location(here.getWorld(), tx, here.getY(), tz);
        body.moveTo(away, 1.35);
        here.getWorld().spawnParticle(org.bukkit.Particle.SPLASH, here.clone().add(0, 1.8, 0), 6, 0.25, 0.15, 0.25, 0.04);
    }

    @Override
    protected void onHitReaction(Player p) {
        pause(3000);
    }
}
