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

    /**
     * Adds (or subtracts) friendship, clamped to 0..100. Returns the new value. Gains are slowed down:
     * scaled by friendship.gain-multiplier, and each friend only warms up to you so much per day
     * (friendship.daily-cap). Nothing ever wears off on its own.
     */
    public int addFriendship(UUID player, String friendId, int delta) {
        if (delta > 0) delta = slowedGain(player, friendId, delta);
        int v = Math.max(0, Math.min(100, friendship(player, friendId) + delta));
        yaml.set("friendship." + player + "." + friendId, v);
        dirty = true;
        return v;
    }

    /** Sets friendship directly (0..100), bypassing gain multiplier and daily cap (used for migrations). */
    public void setFriendship(UUID player, String friendId, int value) {
        int v = Math.max(0, Math.min(100, value));
        yaml.set("friendship." + player + "." + friendId, v);
        dirty = true;
    }

    private int slowedGain(UUID player, String friendId, int delta) {
        var cfg = plugin.getConfig();
        double raw = delta * Math.max(0, cfg.getDouble("friendship.gain-multiplier", 0.5));
        int g = (int) raw;
        if (java.util.concurrent.ThreadLocalRandom.current().nextDouble() < raw - g) g++; // +1 x 0.5 still counts half the time
        int cap = cfg.getInt("friendship.daily-cap", 12);
        if (cap <= 0) return g;
        String key = "friendship-today." + player + "." + friendId;
        String today = java.time.LocalDate.now().toString();
        String[] was = yaml.getString(key, "").split("\\|");
        int used = was.length == 2 && was[0].equals(today) ? parse(was[1]) : 0;
        g = Math.max(0, Math.min(g, cap - used));
        yaml.set(key, today + "|" + (used + g));
        return g;
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Whether this friend has warmed up to the player all they will today. */
    public boolean friendshipCappedToday(UUID player, String friendId) {
        int cap = plugin.getConfig().getInt("friendship.daily-cap", 12);
        if (cap <= 0) return false;
        String[] was = yaml.getString("friendship-today." + player + "." + friendId, "").split("\\|");
        return was.length == 2 && was[0].equals(java.time.LocalDate.now().toString()) && parse(was[1]) >= cap;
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

    /** What's directly under a path. */
    public java.util.Set<String> keys(String path) {
        ConfigurationSection s = yaml.getConfigurationSection(path);
        return s == null ? java.util.Set.of() : s.getKeys(false);
    }

    public boolean has(String path) {
        return yaml.contains("state." + path);
    }

    public void set(String path, Object value) {
        yaml.set("state." + path, value);
        dirty = true;
    }
}
