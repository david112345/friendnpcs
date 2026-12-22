package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Remembers what everyone was carrying each time they die, from any cause, so an op can give it back:
 * /friends restore. One small file per death in plugins/FriendNPCs/deaths/&lt;player&gt;/, newest kept.
 * Works even while the rest of the plugin is voted off.
 */
final class DeathVault implements Listener {

    private final FriendNPCsPlugin plugin;
    private final File dir;
    /** Written before other plugins touch the drops; finished once it's known whether they kept their items. */
    private final Map<UUID, YamlConfiguration> pending = new HashMap<>();

    DeathVault(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "deaths");
    }

    // ================================================================ saving

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        ItemStack[] all = p.getInventory().getContents(); // storage, armor and offhand, by slot
        boolean any = false;
        for (int i = 0; i < all.length; i++) {
            if (TableScene.isCard(all[i])) all[i] = null;
            if (all[i] != null && !all[i].isEmpty()) any = true;
        }
        if (!any && p.getLevel() == 0) return;
        Location l = p.getLocation();
        YamlConfiguration y = new YamlConfiguration();
        y.set("name", p.getName());
        y.set("time", System.currentTimeMillis());
        y.set("where", l.getWorld().getName() + " " + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ());
        y.set("level", p.getLevel());
        y.set("progress", (double) p.getExp());
        y.set("items", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(all)));
        pending.put(p.getUniqueId(), y);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void afterDeath(PlayerDeathEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        YamlConfiguration y = pending.remove(id);
        if (y == null || e.isCancelled()) return;
        y.set("kept", e.getKeepInventory());
        Component how = e.deathMessage();
        y.set("how", how == null ? "died" : PlainTextComponentSerializer.plainText().serialize(how));
        File folder = new File(dir, id.toString());
        long at = y.getLong("time");
        File f = new File(folder, at + ".yml");
        while (f.exists()) f = new File(folder, ++at + ".yml");
        write(f, y);
        List<File> files = files(id);
        for (int i = Math.max(1, plugin.getConfig().getInt("death-backups", 20)); i < files.size(); i++) files.get(i).delete();
    }

    private void write(File f, YamlConfiguration y) {
        try {
            y.save(f);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Couldn't save a death backup: " + f, ex);
        }
    }

    /** A player's saved deaths, newest first. */
    private List<File> files(UUID id) {
        File[] fs = new File(dir, id.toString()).listFiles((d, n) -> n.matches("\\d+\\.yml"));
        List<File> l = new ArrayList<>(fs == null ? List.of() : Arrays.asList(fs));
        l.sort(Comparator.comparingLong((File f) -> Long.parseLong(f.getName().replace(".yml", ""))).reversed());
        return l;
    }

    private static ItemStack[] items(YamlConfiguration y) {
        return ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(y.getString("items", "")));
    }

    // ================================================================ /friends restore <player> [number] [view]

    void command(CommandSender to, String[] args) {
        if (args.length < 2) {
            say(to, "/friends restore <player> - their recent deaths. Add a number to give one back.", NamedTextColor.RED);
            return;
        }
        UUID id = find(args[1]);
        List<File> files = id == null ? List.of() : files(id);
        if (files.isEmpty()) {
            say(to, "No saved deaths for " + args[1] + ". (Only deaths since this was installed are saved.)", NamedTextColor.RED);
            return;
        }
        if (args.length < 3) {
            list(to, args[1], files);
            return;
        }
        int n;
        try {
            n = Integer.parseInt(args[2]);
        } catch (NumberFormatException ex) {
            n = 0;
        }
        if (n < 1 || n > files.size()) {
            say(to, "Pick a number from 1 to " + files.size() + ". 1 is the latest.", NamedTextColor.RED);
            return;
        }
        File f = files.get(n - 1);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        if (args.length >= 4 && args[3].equalsIgnoreCase("view")) {
            view(to, y);
            return;
        }
        boolean force = args.length >= 4 && args[3].equalsIgnoreCase("again");
        if (!force && y.getBoolean("restored")) {
            say(to, "That one was already given back. To do it anyway: /friends restore " + args[1] + " " + n + " again", NamedTextColor.YELLOW);
            return;
        }
        if (!force && y.getBoolean("kept")) {
            say(to, y.getString("name") + " kept their items that time, so this would double them. To do it anyway: /friends restore "
                    + args[1] + " " + n + " again", NamedTextColor.YELLOW);
            return;
        }
        y.set("restored", true);
        Player p = Bukkit.getPlayer(id);
        if (p == null || p.isDead()) {
            y.set("waiting", true);
            write(f, y);
            say(to, y.getString("name") + " will get it back when they " + (p == null ? "next join." : "respawn."), NamedTextColor.GREEN);
            return;
        }
        write(f, y);
        int dropped = give(p, y);
        say(to, "Gave " + p.getName() + " back their inventory and levels."
                + (dropped > 0 ? " " + dropped + " stacks didn't fit and are at their feet." : ""), NamedTextColor.GREEN);
    }

    private UUID find(String name) {
        Player on = Bukkit.getPlayerExact(name);
        if (on != null) return on.getUniqueId();
        OfflinePlayer off = Bukkit.getOfflinePlayerIfCached(name);
        if (off != null) return off.getUniqueId();
        for (Map.Entry<UUID, String> e : known().entrySet()) if (e.getValue().equalsIgnoreCase(name)) return e.getKey();
        return null;
    }

    private Map<UUID, String> known() {
        Map<UUID, String> m = new HashMap<>();
        File[] ds = dir.listFiles(File::isDirectory);
        if (ds != null) for (File d : ds) {
            try {
                UUID id = UUID.fromString(d.getName());
                List<File> l = files(id);
                if (!l.isEmpty()) m.put(id, YamlConfiguration.loadConfiguration(l.get(0)).getString("name", ""));
            } catch (IllegalArgumentException ignored) {
                // not one of ours
            }
        }
        return m;
    }

    /** Names to offer when completing the command. */
    List<String> names() {
        return new ArrayList<>(known().values());
    }

    private static void say(CommandSender to, String s, NamedTextColor c) {
        to.sendMessage(Component.text(s, c));
    }

    private void list(CommandSender to, String name, List<File> files) {
        say(to, "--- " + name + "'s last deaths (1 is the latest) ---", NamedTextColor.GOLD);
        for (int i = 0; i < Math.min(10, files.size()); i++) {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(files.get(i));
            int stacks = 0;
            for (ItemStack it : items(y)) if (it != null && !it.isEmpty()) stacks++;
            String cmd = "/friends restore " + name + " " + (i + 1);
            Component line = Component.text((i + 1) + ". ", NamedTextColor.YELLOW)
                    .append(Component.text(ago(y.getLong("time")) + ": " + y.getString("how") + " (" + y.getString("where") + "), "
                            + stacks + " stacks, level " + y.getInt("level"), NamedTextColor.GRAY));
            if (y.getBoolean("restored")) line = line.append(Component.text(" given back", NamedTextColor.DARK_GREEN));
            else if (y.getBoolean("kept")) line = line.append(Component.text(" kept their items", NamedTextColor.DARK_GREEN));
            if (to instanceof Player) {
                line = line.append(button(" [look]", cmd + " view", "See what they had", NamedTextColor.AQUA, true))
                        .append(button(" [give back]", cmd, "Puts it in their inventory", NamedTextColor.GREEN, false));
            }
            to.sendMessage(line);
        }
        if (!(to instanceof Player)) say(to, "friends restore " + name + " <number> gives one back.", NamedTextColor.GRAY);
    }

    private static Component button(String label, String cmd, String hover, NamedTextColor c, boolean run) {
        return Component.text(label, c)
                .clickEvent(run ? ClickEvent.runCommand(cmd) : ClickEvent.suggestCommand(cmd))
                .hoverEvent(HoverEvent.showText(Component.text(hover)));
    }

    private static String ago(long at) {
        long m = Math.max(0, System.currentTimeMillis() - at) / 60_000;
        return m < 1 ? "just now" : m < 60 ? m + "m ago" : m < 2880 ? m / 60 + "h ago" : m / 1440 + "d ago";
    }

    /** Everything back in its old slot where that's empty, else wherever fits, else at their feet. Never replaces anything. */
    private static int give(Player p, YamlConfiguration y) {
        var inv = p.getInventory();
        ItemStack[] had = items(y);
        List<ItemStack> rest = new ArrayList<>();
        for (int i = 0; i < had.length; i++) {
            ItemStack it = had[i];
            if (it == null || it.isEmpty()) continue;
            ItemStack now = i < inv.getSize() ? inv.getItem(i) : it;
            if (now == null || now.isEmpty()) inv.setItem(i, it);
            else rest.add(it);
        }
        int dropped = 0;
        for (ItemStack it : rest) {
            for (ItemStack left : inv.addItem(it).values()) {
                p.getWorld().dropItem(p.getLocation(), left);
                dropped++;
            }
        }
        int level = y.getInt("level");
        if (p.getLevel() < level) {
            p.setLevel(level);
            p.setExp((float) Math.max(0, Math.min(0.999, y.getDouble("progress"))));
        }
        p.sendMessage(Component.text("Your things from when you died are back.", NamedTextColor.GREEN));
        return dropped;
    }

    // ---------------------------------------------------------------- given back while they were away

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        later(e.getPlayer());
    }

    @EventHandler
    public void onRespawn(org.bukkit.event.player.PlayerRespawnEvent e) {
        later(e.getPlayer());
    }

    private void later(Player p) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || p.isDead()) return;
            for (File f : files(p.getUniqueId())) {
                YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
                if (!y.getBoolean("waiting")) continue;
                y.set("waiting", null);
                write(f, y);
                give(p, y);
            }
        }, 30L);
    }

    // ---------------------------------------------------------------- looking inside

    private static final class Window implements InventoryHolder {
        private Inventory inv;

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static void view(CommandSender to, YamlConfiguration y) {
        ItemStack[] had = items(y);
        if (!(to instanceof Player p)) {
            for (ItemStack it : had) if (it != null && !it.isEmpty()) say(to, "  " + it.getAmount() + "x " + it.getType().getKey().getKey(), NamedTextColor.GRAY);
            return;
        }
        Window win = new Window();
        win.inv = Bukkit.createInventory(win, 45, Component.text(y.getString("name") + " had (look only)"));
        for (int i = 0; i < had.length && i < 45; i++) win.inv.setItem(i, had[i]);
        p.openInventory(win.inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getInventory().getHolder(false) instanceof Window) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder(false) instanceof Window) e.setCancelled(true);
    }
}
