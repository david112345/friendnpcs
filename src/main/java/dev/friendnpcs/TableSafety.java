package dev.friendnpcs;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;

import java.util.List;
import java.util.UUID;

/**
 * Nobody gets jumped by a zombie halfway through a hand. Hostile mobs leave poker players alone,
 * don't spawn near a cash table, and any that wander up are sent off. Sitting at the table doesn't
 * make you hungry either.
 */
final class TableSafety implements Listener {
    private final FriendNPCsPlugin plugin;

    TableSafety(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        // every few seconds: hostile mobs that walked up to a table go away in a puff
        Bukkit.getScheduler().runTaskTimer(plugin, this::sweep, 40L, 40L);
    }

    private boolean on() {
        return plugin.getConfig().getBoolean("poker.safe-from-mobs", true);
    }

    private int radius() {
        return Math.max(8, plugin.getConfig().getInt("poker.safe-radius", 32));
    }

    static boolean playing(UUID id) {
        return CashTable.isSeated(id) || Poker.isPlaying(id) || LifeGame.active(id);
    }

    /** A hostile mob that isn't one of ours (bosses, bees, friends' fighters). */
    private static boolean hostile(Entity e) {
        if (!(e instanceof Enemy)) return false;
        if (NpcBody.ownerOf(e) != null) return false;
        return e.getPersistentDataContainer().getKeys().isEmpty() && e.customName() == null;
    }

    private boolean nearTable(Location l, double r) {
        for (Location c : CashTable.tableSpots())
            if (c.getWorld() == l.getWorld() && c.distanceSquared(l) <= r * r) return true;
        return false;
    }

    private boolean safe(Player p) {
        return on() && (playing(p.getUniqueId()) || nearTable(p.getLocation(), 12));
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() instanceof Player p && hostile(e.getEntity()) && safe(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p) || !safe(p)) return;
        Entity from = e.getDamager();
        if (from instanceof Projectile pr && pr.getShooter() instanceof Entity shooter) from = shooter;
        if (hostile(from)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (!on() || !(e.getEntity() instanceof Enemy)) return;
        CreatureSpawnEvent.SpawnReason why = e.getSpawnReason();
        if (why != CreatureSpawnEvent.SpawnReason.NATURAL && why != CreatureSpawnEvent.SpawnReason.REINFORCEMENTS
                && why != CreatureSpawnEvent.SpawnReason.PATROL && why != CreatureSpawnEvent.SpawnReason.VILLAGE_INVASION) return;
        Location l = e.getLocation();
        if (nearTable(l, radius())) {
            e.setCancelled(true);
            return;
        }
        for (Player p : l.getWorld().getPlayers())
            if (playing(p.getUniqueId()) && p.getLocation().distanceSquared(l) <= 24 * 24) {
                e.setCancelled(true);
                return;
            }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player p) || !plugin.getConfig().getBoolean("poker.no-hunger", true)) return;
        if (playing(p.getUniqueId()) && e.getFoodLevel() < p.getFoodLevel()) {
            e.setCancelled(true);
            p.setExhaustion(0);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCreeper(EntityExplodeEvent e) {
        if (on() && hostile(e.getEntity()) && nearTable(e.getLocation(), radius())) e.setCancelled(true);
    }

    private void sweep() {
        if (!on()) return;
        List<Location> spots = CashTable.tableSpots();
        int r = Math.min(radius(), 16);
        for (Location c : spots) {
            for (Entity e : c.getWorld().getNearbyEntities(c, r, 8, r)) {
                if (!hostile(e) || !(e instanceof Mob m)) continue;
                if (m.isPersistent() || m.getRemoveWhenFarAway() == false) continue; // named, tamed into a jar, etc.
                c.getWorld().spawnParticle(org.bukkit.Particle.POOF, e.getLocation().add(0, 1, 0), 12, 0.3, 0.5, 0.3, 0.02);
                e.remove();
            }
        }
        // heads-up players: just make whatever's chasing them lose interest
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!Poker.isPlaying(p.getUniqueId())) continue;
            for (Entity e : p.getNearbyEntities(16, 8, 16))
                if (hostile(e) && e instanceof Mob m && m.getTarget() == p) m.setTarget(null);
        }
    }
}
