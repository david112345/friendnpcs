package dev.friendnpcs;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.logging.Level;

/** data.yml: friend homes, per-player friendship, and each friend's saved state. */
public final class DataStore {

    private final FriendNPCsPlugin plugin;
    private final File file;
    private YamlConfiguration yaml;
    private boolean dirty;

    DataStore(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
        load();
    }

    void load() {
        yaml = YamlConfiguration.loadConfiguration(file);
        dirty = false;
    }

    public void save() {
        if (!dirty) return;
        try {
            yaml.save(file);
            dirty = false;
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not save data.yml", e);
        }
    }

    // ---------------------------------------------------------------- homes

    public Location home(String friendId) {
        ConfigurationSection s = yaml.getConfigurationSection("homes." + friendId);
        if (s == null) return null;
        World w = Bukkit.getWorld(s.getString("world", ""));
        if (w == null) return null;
        return new Location(w, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                (float) s.getDouble("yaw"), 0f);
    }

    public void setHome(String friendId, Location loc) {
        String p = "homes." + friendId + ".";
        yaml.set(p + "world", loc.getWorld().getName());
        yaml.set(p + "x", loc.getX());
        yaml.set(p + "y", loc.getY());
        yaml.set(p + "z", loc.getZ());
        yaml.set(p + "yaw", (double) loc.getYaw());
        dirty = true;
    }

    public void clearHome(String friendId) {
        yaml.set("homes." + friendId, null);
        dirty = true;
    }

    // ---------------------------------------------------------------- friendship

    public int friendship(UUID player, String friendId) {
        return yaml.getInt("friendship." + player + "." + friendId, 0);
    }

    /** Adds (or subtracts) friendship, clamped to 0..100. Returns the new value. */
    public int addFriendship(UUID player, String friendId, int delta) {
        int v = Math.max(0, Math.min(100, friendship(player, friendId) + delta));
        yaml.set("friendship." + player + "." + friendId, v);
        dirty = true;
        return v;
    }

    // ---------------------------------------------------------------- generic friend state

    public int getInt(String path, int def) {
        return yaml.getInt("state." + path, def);
    }

    public long getLong(String path, long def) {
        return yaml.getLong("state." + path, def);
    }

    public double getDouble(String path) {
        return yaml.getDouble("state." + path, 0);
    }

    public String getString(String path, String def) {
        return yaml.getString("state." + path, def);
    }

    public java.util.List<String> getStringList(String path) {
        return yaml.getStringList("state." + path);
    }

    public boolean has(String path) {
        return yaml.contains("state." + path);
    }

    public void set(String path, Object value) {
        yaml.set("state." + path, value);
        dirty = true;
    }
}
