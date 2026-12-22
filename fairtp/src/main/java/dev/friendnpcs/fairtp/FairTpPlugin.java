package dev.friendnpcs.fairtp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Teleporting to each other that nobody can abuse: both have to agree, the one going stands still first, it's no way out of a
 * fight (or into one), it can't be spammed, and nobody gets jumped on arrival.
 */
public final class FairTpPlugin extends JavaPlugin implements Listener {

    /** One question. here = the person asked is the one who'd travel. */
    private record Request(UUID from, UUID to, boolean here, long until) {
        UUID goes() {
            return here ? to : from;
        }

        UUID stays() {
            return here ? from : to;
        }
    }

    private record Trip(UUID stays, BukkitTask task) {
    }

    private record Truce(UUID a, UUID b, long until) {
    }

    /** By who asked: one open question each. */
    private final Map<UUID, Request> asked = new HashMap<>();
    private final Map<UUID, Trip> trips = new HashMap<>();
    private final Map<UUID, Long> fought = new HashMap<>(), readyAt = new HashMap<>();
    private final List<Truce> truces = new ArrayList<>();
    private NamespacedKey off;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        off = new NamespacedKey(this, "off");
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::expire, 20L, 20L);
    }

    @Override
    public void onDisable() {
        trips.values().forEach(t -> t.task.cancel());
    }

    private long ms(String key, int def) {
        return Math.max(0, getConfig().getInt(key, def)) * 1000L;
    }

    // ================================================================ commands

    @Override
    public boolean onCommand(CommandSender sender, Command c, String label, String[] a) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text("Only players can do that.", NamedTextColor.GRAY));
            return true;
        }
        switch (c.getName()) {
            case "tpa", "tpahere" -> {
                if (a.length != 1) return false;
                ask(p, a[0], c.getName().equals("tpahere"));
            }
            case "tpaccept" -> {
                Request r = pending(p, a);
                if (r != null) accept(p, r);
            }
            case "tpdeny" -> {
                Request r = pending(p, a);
                if (r == null) return true;
                asked.remove(r.from);
                say(p, "Said no.", NamedTextColor.GRAY);
                say(Bukkit.getPlayer(r.from), p.getName() + " said no.", NamedTextColor.RED);
            }
            case "tpcancel" -> {
                Request r = asked.remove(p.getUniqueId());
                boolean trip = stop(p.getUniqueId(), "Cancelled.");
                if (r != null) {
                    say(p, "Request taken back.", NamedTextColor.GRAY);
                    say(Bukkit.getPlayer(r.to), p.getName() + " took their request back.", NamedTextColor.GRAY);
                } else if (!trip) {
                    say(p, "Nothing to cancel.", NamedTextColor.GRAY);
                }
            }
            case "tptoggle" -> {
                var data = p.getPersistentDataContainer();
                boolean now = !data.has(off, PersistentDataType.BYTE);
                if (now) data.set(off, PersistentDataType.BYTE, (byte) 1);
                else data.remove(off);
                say(p, now ? "Nobody can send you teleport requests now. /tptoggle to change that." : "People can send you teleport requests again.",
                        NamedTextColor.GREEN);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void ask(Player p, String name, boolean here) {
        Player o = Bukkit.getPlayerExact(name);
        if (o == null || !p.canSee(o)) {
            say(p, "Nobody called " + name + " is online.", NamedTextColor.RED);
            return;
        }
        if (o == p) {
            say(p, "You're already there.", NamedTextColor.GRAY);
            return;
        }
        if (o.getPersistentDataContainer().has(off, PersistentDataType.BYTE)) {
            say(p, o.getName() + " isn't taking requests.", NamedTextColor.RED);
            return;
        }
        Request old = asked.get(p.getUniqueId());
        if (old != null && System.currentTimeMillis() < old.until) {
            say(p, "You've already got a request open. /tpcancel takes it back.", NamedTextColor.RED);
            return;
        }
        Player goes = here ? o : p;
        String no = whyNot(goes, here ? p : o, p);
        if (no != null) {
            say(p, no, NamedTextColor.RED);
            return;
        }
        long lasts = ms("request-lasts", 60);
        asked.put(p.getUniqueId(), new Request(p.getUniqueId(), o.getUniqueId(), here, System.currentTimeMillis() + lasts));
        say(p, "Asked " + o.getName() + ". They've got " + lasts / 1000 + " seconds.", NamedTextColor.GRAY);
        o.sendMessage(Component.text(p.getName() + (here ? " wants you to teleport to them.  " : " wants to teleport to you.  "), NamedTextColor.GOLD)
                .append(Component.text("[Accept]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/tpaccept " + p.getName())))
                .append(Component.text("  "))
                .append(Component.text("[Deny]", NamedTextColor.RED).clickEvent(ClickEvent.runCommand("/tpdeny " + p.getName()))));
        o.playSound(o.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.6f, 1.4f);
    }

    /** The request they mean: the one from that player, or the only one. Tells them when there isn't one. */
    private Request pending(Player p, String[] a) {
        List<Request> l = new ArrayList<>();
        for (Request r : asked.values()) {
            Player from = Bukkit.getPlayer(r.from);
            if (r.to.equals(p.getUniqueId()) && from != null && System.currentTimeMillis() < r.until
                    && (a.length == 0 || from.getName().equalsIgnoreCase(a[0]))) l.add(r);
        }
        if (l.size() == 1) return l.getFirst();
        say(p, l.isEmpty() ? "No request to answer." : "More than one person asked. Add a name.", NamedTextColor.RED);
        return null;
    }

    private void accept(Player p, Request r) {
        Player goes = Bukkit.getPlayer(r.goes()), stays = Bukkit.getPlayer(r.stays());
        String no = whyNot(goes, stays, p);
        if (no != null) { // the question stays open: they can try again in a second
            say(p, no, NamedTextColor.RED);
            return;
        }
        asked.remove(r.from);
        stop(goes.getUniqueId(), null);
        int wait = (int) (ms("wait", 5) / 1000);
        say(stays, goes.getName() + " is on the way.", NamedTextColor.GREEN);
        say(goes, "Going to " + stays.getName() + ". Stand still for " + wait + " seconds.", NamedTextColor.GREEN);
        Location from = goes.getLocation();
        int[] t = {0};
        UUID id = goes.getUniqueId();
        trips.put(id, new Trip(stays.getUniqueId(), Bukkit.getScheduler().runTaskTimer(this, () -> {
            Location now = goes.getLocation();
            if (now.getWorld() != from.getWorld() || now.distanceSquared(from) > 0.5) {
                stop(id, goes.getName() + " moved.");
                return;
            }
            String bad = whyNot(goes, stays, null);
            if (bad != null) {
                stop(id, bad);
            } else if (++t[0] >= wait * 5) {
                Trip done = trips.remove(id);
                if (done != null) done.task.cancel();
                arrive(goes, stays);
            } else {
                now.getWorld().spawnParticle(Particle.PORTAL, now.add(0, 1, 0), 6, 0.3, 0.5, 0.3, 0.4);
            }
        }, 4L, 4L)));
    }

    private void arrive(Player goes, Player stays) {
        Location to = landing(stays);
        if (to == null) {
            both(goes, stays, stays.getName() + " isn't standing anywhere safe. Nobody went anywhere.");
            return;
        }
        goes.leaveVehicle();
        goes.setFallDistance(0);
        goes.teleportAsync(to, PlayerTeleportEvent.TeleportCause.COMMAND).thenAccept(ok -> {
            if (!ok) {
                both(goes, stays, "That didn't work.");
                return;
            }
            long now = System.currentTimeMillis();
            readyAt.put(goes.getUniqueId(), now + ms("cooldown", 300));
            truces.add(new Truce(goes.getUniqueId(), stays.getUniqueId(), now + ms("truce", 5)));
            to.getWorld().playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1.2f);
        });
    }

    // ================================================================ what's fair

    /** Why this trip can't happen right now, worded for whoever's reading, or null. */
    private String whyNot(Player goes, Player stays, Player reader) {
        if (goes == null || stays == null || !goes.isOnline() || !stays.isOnline()) return "They left.";
        for (Player x : List.of(goes, stays)) {
            boolean me = x == reader;
            String who = me ? "You" : x.getName();
            if (x.isDead()) return who + (me ? "'re dead." : " is dead.");
            if (x.getGameMode() == GameMode.SPECTATOR) return who + (me ? "'re spectating." : " is spectating.");
            if (busy(x)) return who + (me ? "'re" : " is") + " in the middle of something.";
            long left = fought.getOrDefault(x.getUniqueId(), 0L) + ms("after-combat", 15) - System.currentTimeMillis();
            if (left > 0) return who + (me ? " were" : " was") + " just in a fight. " + (left / 1000 + 1) + " more seconds.";
        }
        long left = readyAt.getOrDefault(goes.getUniqueId(), 0L) - System.currentTimeMillis();
        if (left > 0) {
            long s = left / 1000 + 1;
            return (goes == reader ? "You" : goes.getName()) + " teleported not long ago. " + (s >= 60 ? s / 60 + "m " + s % 60 + "s" : s + "s") + " to go.";
        }
        return null;
    }

    /** In a FriendNPCs fight, finisher or card game, when that's installed. */
    private boolean busy(Player p) {
        Plugin f = Bukkit.getPluginManager().getPlugin("FriendNPCs");
        if (f == null || !f.isEnabled()) return false;
        try {
            return (boolean) f.getClass().getMethod("isBusy", Player.class).invoke(f, p);
        } catch (ReflectiveOperationException e) {
            return false; // an older one
        }
    }

    /** Where they're standing, or the floor just under them. Null over lava, a drop, or with no room. */
    private static Location landing(Player p) {
        Location l = p.getLocation();
        Block feet = l.getBlock();
        if (!clear(feet.getRelative(0, 1, 0))) return null;
        for (int down = 0; down <= 4; down++) {
            Block b = feet.getRelative(0, -down, 0);
            if (burns(b)) return null;
            if (b.isPassable() && b.getType() != Material.WATER) continue;
            Location at = l.clone();
            // swimming, on a slab, or on top of a full block
            at.setY(down == 0 ? l.getY() : b.isLiquid() ? b.getY() : b.getBoundingBox().getMaxY());
            return at;
        }
        return null;
    }

    private static boolean clear(Block b) {
        return b.isPassable() && !burns(b);
    }

    private static boolean burns(Block b) {
        return switch (b.getType()) {
            case LAVA, FIRE, SOUL_FIRE, MAGMA_BLOCK, CAMPFIRE, SOUL_CAMPFIRE -> true;
            default -> false;
        };
    }

    private static Entity behind(Entity d) {
        return d instanceof Projectile pr && pr.getShooter() instanceof Entity s ? s : d;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTruce(EntityDamageByEntityEvent e) {
        UUID a = behind(e.getDamager()).getUniqueId(), b = e.getEntity().getUniqueId();
        long now = System.currentTimeMillis();
        for (Truce t : truces) {
            if (now < t.until && (t.a.equals(a) && t.b.equals(b) || t.a.equals(b) && t.b.equals(a))) e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (e.getFinalDamage() <= 0) return;
        if (e.getEntity() instanceof Player p) stop(p.getUniqueId(), p.getName() + " got hurt.");
        if (!(e instanceof EntityDamageByEntityEvent by)) return;
        Entity from = behind(by.getDamager());
        long now = System.currentTimeMillis();
        if (e.getEntity() instanceof Player p && from != p && (from instanceof Player || from instanceof Enemy)) fought.put(p.getUniqueId(), now);
        if (from instanceof Player p && p != e.getEntity() && (e.getEntity() instanceof Player || e.getEntity() instanceof Enemy)) fought.put(p.getUniqueId(), now);
    }

    // ================================================================ tidying up

    /** Calls off somebody's trip and says why to both. False if they weren't going anywhere. */
    private boolean stop(UUID goes, String why) {
        Trip t = trips.remove(goes);
        if (t == null) return false;
        t.task.cancel();
        if (why != null) both(Bukkit.getPlayer(goes), Bukkit.getPlayer(t.stays), why + " Teleport's off.");
        return true;
    }

    private void expire() {
        long now = System.currentTimeMillis();
        truces.removeIf(t -> now >= t.until);
        readyAt.values().removeIf(t -> now >= t);
        asked.values().removeIf(r -> {
            if (now < r.until) return false;
            Player to = Bukkit.getPlayer(r.to);
            say(Bukkit.getPlayer(r.from), (to == null ? "They" : to.getName()) + " didn't answer.", NamedTextColor.GRAY);
            return true;
        });
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        fought.remove(e.getPlayer().getUniqueId()); // it's over
        stop(e.getPlayer().getUniqueId(), e.getPlayer().getName() + " died.");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId(); // their cooldown and last fight stay: logging out doesn't clear them
        asked.values().removeIf(r -> {
            if (!r.from.equals(id) && !r.to.equals(id)) return false;
            if (r.to.equals(id)) say(Bukkit.getPlayer(r.from), e.getPlayer().getName() + " left.", NamedTextColor.GRAY);
            return true;
        });
        stop(id, e.getPlayer().getName() + " left.");
        for (var t : new ArrayList<>(trips.entrySet())) if (t.getValue().stays.equals(id)) stop(t.getKey(), e.getPlayer().getName() + " left.");
    }

    private static void both(Player a, Player b, String s) {
        say(a, s, NamedTextColor.RED);
        say(b, s, NamedTextColor.RED);
    }

    private static void say(Player p, String s, NamedTextColor c) {
        if (p != null) p.sendMessage(Component.text(s, c));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        if (a.length != 1 || !(s instanceof Player p) || c.getName().equals("tpcancel") || c.getName().equals("tptoggle")) return List.of();
        List<String> out = new ArrayList<>();
        boolean answer = c.getName().equals("tpaccept") || c.getName().equals("tpdeny");
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o == p || !p.canSee(o) || !o.getName().toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT))) continue;
            Request r = asked.get(o.getUniqueId());
            if (!answer || r != null && r.to.equals(p.getUniqueId())) out.add(o.getName());
        }
        return out;
    }
}
