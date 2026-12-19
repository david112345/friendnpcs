package dev.friendnpcs;

import dev.friendnpcs.friends.Alex;
import dev.friendnpcs.friends.Cooper;
import dev.friendnpcs.friends.Derek;
import dev.friendnpcs.friends.Friend;
import dev.friendnpcs.friends.Landon;
import dev.friendnpcs.friends.Luke;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;

/** Owns the four friends: spawns them when their home is loaded, ticks them, routes entity events. */
public final class FriendManager {

    private final FriendNPCsPlugin plugin;
    private final Map<String, Friend> friends = new LinkedHashMap<>();
    private long tick;

    FriendManager(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        add(new Luke(plugin));
        add(new Alex(plugin));
        add(new Derek(plugin));
        add(new Cooper(plugin));
        add(new Landon(plugin));
    }

    private void add(Friend f) {
        friends.put(f.id, f);
    }

    public Collection<Friend> all() {
        return friends.values();
    }

    public Friend get(String id) {
        return id == null ? null : friends.get(id.toLowerCase());
    }

    /** Finds which friend an entity belongs to (any of their mannequins, brains, seats, girlfriends). */
    public Friend owner(Entity e) {
        if (!e.getScoreboardTags().contains(NpcBody.ENTITY_TAG)) return null;
        Friend f = get(NpcBody.ownerOf(e));
        if (f != null && f.owns(e)) return f;
        return null;
    }

    /** Removes stray entities left behind by a crash or /reload. */
    void cleanupStrays() {
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (e.getScoreboardTags().contains(NpcBody.ENTITY_TAG) && owner(e) == null) e.remove();
            }
        }
    }

    void tick() {
        tick++;
        for (Friend f : friends.values()) {
            try {
                tickOne(f);
            } catch (Throwable t) {
                plugin.getLogger().log(Level.WARNING, "Error ticking " + f.id + ", despawning it", t);
                try {
                    f.despawn();
                } catch (Throwable ignored) {
                }
            }
        }
        if (tick % 40 == 0) plugin.data().save();
    }

    private void tickOne(Friend f) {
        if (plugin.bosses() != null && plugin.bosses().busy(f.id)) {
            if (f.isSpawned()) f.despawn(); // they're the boss right now
            return;
        }
        if (f.isSpawned()) {
            if (!f.body().isValid()) {
                f.lost(); // chunk unloaded or something killed it; respawns when loaded again
                return;
            }
            f.tick(tick);
            return;
        }
        if (tick % 20 != 0 || !f.canRespawnNow()) return;
        Location home = plugin.data().home(f.id);
        if (home == null || !isEntityTicking(home)) return;
        f.spawn(home);
    }

    private static boolean isEntityTicking(Location l) {
        World w = l.getWorld();
        int cx = l.getBlockX() >> 4, cz = l.getBlockZ() >> 4;
        if (!w.isChunkLoaded(cx, cz)) return false;
        Chunk c = w.getChunkAt(cx, cz);
        return c.getLoadLevel() == Chunk.LoadLevel.ENTITY_TICKING;
    }

    void despawnAll() {
        for (Friend f : friends.values()) f.despawn();
    }
}
