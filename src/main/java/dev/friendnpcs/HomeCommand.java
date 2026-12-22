package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** /home and /sethome: one home each, your bed until you've set one. Stand still for 3 seconds; not a way out of a fight. */
final class HomeCommand implements TabExecutor, Listener {

    private final FriendNPCsPlugin plugin;
    private final Map<UUID, BukkitTask> leaving = new HashMap<>();

    HomeCommand(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text("Only players have homes.", NamedTextColor.GRAY));
            return true;
        }
        if (!plugin.getConfig().getBoolean("home.enabled", true)) {
            say(p, "Homes are switched off.", NamedTextColor.GRAY);
        } else if (p.isDead()) {
            return true;
        } else if (busy(p)) {
            say(p, "Not in the middle of this.", NamedTextColor.RED);
        } else if (c.getName().equals("sethome")) {
            set(p);
        } else {
            go(p);
        }
        return true;
    }

    private void set(Player p) {
        Location l = p.getLocation();
        String at = path(p);
        plugin.data().set(at + "world", l.getWorld().getName());
        plugin.data().set(at + "x", l.getX());
        plugin.data().set(at + "y", l.getY());
        plugin.data().set(at + "z", l.getZ());
        plugin.data().set(at + "yaw", (double) l.getYaw());
        plugin.data().save();
        say(p, "This is home now. /home brings you back.", NamedTextColor.GREEN);
    }

    private void go(Player p) {
        if (leaving.containsKey(p.getUniqueId())) return;
        Location to = home(p);
        if (to == null) {
            say(p, "You don't have a home yet. /sethome where you want it, or sleep in a bed.", NamedTextColor.RED);
            return;
        }
        int wait = Math.max(0, plugin.getConfig().getInt("home.wait-seconds", 3));
        if (wait == 0) {
            leave(p, to);
            return;
        }
        Location from = p.getLocation();
        say(p, "Going home. Stand still for " + wait + (wait == 1 ? " second." : " seconds."), NamedTextColor.GRAY);
        int[] t = {0};
        leaving.put(p.getUniqueId(), Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            Location now = p.getLocation();
            if (now.getWorld() != from.getWorld() || now.distanceSquared(from) > 0.5) {
                stop(p, "You moved. Staying here.");
            } else if (busy(p)) {
                stop(p, null);
            } else if (++t[0] >= wait * 5) {
                stop(p, null);
                leave(p, to);
            } else {
                p.getWorld().spawnParticle(Particle.PORTAL, now.add(0, 1, 0), 6, 0.3, 0.5, 0.3, 0.4);
            }
        }, 4L, 4L));
    }

    private void leave(Player p, Location to) {
        // load it first, so looking for a clear spot doesn't stall the server
        to.getWorld().getChunkAtAsync(to).thenAccept(chunk -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || p.isDead() || busy(p)) return;
            Location spot = clear(to);
            if (spot == null) {
                say(p, "Your home's blocked or there's nothing to stand on. Staying here.", NamedTextColor.RED);
                return;
            }
            p.leaveVehicle();
            p.setFallDistance(0);
            p.teleportAsync(spot, PlayerTeleportEvent.TeleportCause.COMMAND).thenAccept(ok -> {
                if (ok) p.playSound(spot, Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f, 1.2f);
            });
        }));
    }

    /** The set home, else where they'd respawn. */
    private Location home(Player p) {
        String at = path(p);
        World w = Bukkit.getWorld(plugin.data().getString(at + "world", ""));
        if (w == null) return p.getRespawnLocation();
        return new Location(w, plugin.data().getDouble(at + "x"), plugin.data().getDouble(at + "y"), plugin.data().getDouble(at + "z"),
                (float) plugin.data().getDouble(at + "yaw"), 0);
    }

    private static String path(Player p) {
        return "player-home." + p.getUniqueId() + ".";
    }

    /** Home, or just above it if somebody's built there. Null if there's no room, or no floor. */
    private static Location clear(Location at) {
        for (int up = 0; up <= 4; up++) {
            Location l = at.clone().add(0, up, 0);
            if (up > 0) l.setY(Math.floor(l.getY()));
            Block feet = l.getBlock();
            // half a slab or a carpet underfoot is fine at the exact spot they saved
            boolean room = open(feet) || up == 0 && l.getY() > feet.getY() && !feet.isLiquid() && !burns(feet);
            if (!room || !open(feet.getRelative(0, 1, 0))) continue;
            for (int down = 0; down <= 3; down++) {
                Block b = feet.getRelative(0, -down, 0);
                if (burns(b)) return null;
                if (!b.isPassable() || b.getType() == Material.WATER) return l;
            }
            return null;
        }
        return null;
    }

    private static boolean open(Block b) {
        return b.isPassable() && !burns(b);
    }

    private static boolean burns(Block b) {
        return switch (b.getType()) {
            case LAVA, FIRE, SOUL_FIRE, MAGMA_BLOCK, CAMPFIRE, SOUL_CAMPFIRE -> true;
            default -> false;
        };
    }

    /** Fights, finishers, tables, hell, the example house, intros. */
    private boolean busy(Player p) {
        UUID id = p.getUniqueId();
        return TableSafety.playing(id) || HousePreview.active(id)
                || plugin.bosses() != null && plugin.bosses().inFight(p)
                || plugin.retaliation() != null && plugin.retaliation().finishers().busy(id);
    }

    private void stop(Player p, String why) {
        BukkitTask t = leaving.remove(p.getUniqueId());
        if (t == null) return;
        t.cancel();
        if (why != null) say(p, why, NamedTextColor.RED);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && e.getFinalDamage() > 0) stop(p, "You got hurt. Staying here.");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        stop(e.getPlayer(), null);
    }

    private static void say(Player p, String s, NamedTextColor c) {
        p.sendMessage(Component.text(s, c));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        return List.of();
    }
}
