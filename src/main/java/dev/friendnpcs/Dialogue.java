package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Conversation trees from dialogue.yml, shown with Minecraft's built-in dialog screen.
 *
 * <pre>
 * luke:
 *   start: root
 *   nodes:
 *     root:
 *       text: ["line", "or another line (picked at random)"]
 *       options:
 *         - label: "What the button says"
 *           if: ["friendship >= 20", "flag some_flag", "!flag other", "has DIAMOND 2", "has item:CIVIC_KEY 1"]
 *           do: ["friendship +5", "flag some_flag", "unflag x", "take DIAMOND 2", "give EMERALD 3",
 *                "give item:MUSTANG_KEY 1", "effect SPEED 30 1", "say public line", "sound ENTITY_PLAYER_LEVELUP",
 *                "action casino", "close"]
 *           goto: other_node
 *           once: true        # button disappears for that player after it's picked
 * </pre>
 */
public final class Dialogue {

    private final FriendNPCsPlugin plugin;
    private YamlConfiguration yaml;

    Dialogue(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    void reload() {
        File f = new File(plugin.getDataFolder(), "dialogue.yml");
        if (!f.exists()) plugin.saveResource("dialogue.yml", false);
        yaml = YamlConfiguration.loadConfiguration(f);
        try (InputStream in = plugin.getResource("dialogue.yml")) {
            if (in != null) {
                YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String key : bundled.getKeys(false)) {
                    if (!yaml.contains(key)) yaml.set(key, bundled.get(key));
                }
            }
        } catch (java.io.IOException ignored) {
        }
    }

    public boolean has(Friend friend) {
        return yaml.isConfigurationSection(friend.id + ".nodes");
    }

    public void open(Player p, Friend friend) {
        open(p, friend, yaml.getString(friend.id + ".start", "root"));
    }

    public void open(Player p, Friend friend, String nodeId) {
        ConfigurationSection node = yaml.getConfigurationSection(friend.id + ".nodes." + nodeId);
        if (node == null) {
            plugin.getLogger().warning("dialogue.yml: " + friend.id + " has no node '" + nodeId + "'");
            return;
        }
        String text = pickText(node);
        Map<String, String> vars = friend.placeholders(p);
        Component body = Component.text("<", NamedTextColor.GRAY).append(friend.nameComponent())
                .append(Component.text("> ", NamedTextColor.GRAY))
                .append(Component.text(fill(text, vars, p), NamedTextColor.WHITE));

        List<ActionButton> buttons = new ArrayList<>();
        List<Map<?, ?>> options = node.getMapList("options");
        for (int i = 0; i < options.size(); i++) {
            Map<?, ?> opt = options.get(i);
            String onceKey = "once." + friend.id + "." + nodeId + "." + i;
            if (truthy(opt.get("once")) && hasFlag(p, onceKey)) continue;
            if (!conditionsMet(p, friend, strings(opt.get("if")))) continue;
            String label = fill(String.valueOf(opt.get("label")), vars, p);
            final int idx = i;
            UUID pid = p.getUniqueId();
            DialogAction action = DialogAction.customClick(
                    (view, audience) -> Bukkit.getScheduler().runTask(plugin, () -> {
                        Player pl = Bukkit.getPlayer(pid);
                        if (pl != null && plugin.running() && plugin.dialogue() == this) Friend.privately(pl, () -> choose(pl, friend, nodeId, idx));
                    }),
                    ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build());
            buttons.add(ActionButton.create(Component.text(label), null, 260, action));
        }
        // built-in buttons (shops), so they show up even with a dialogue.yml from before they existed
        if (nodeId.equals(yaml.getString(friend.id + ".start", "root"))) {
            friend.shopButtons(p).forEach((label, buy) -> {
                UUID pid = p.getUniqueId();
                buttons.add(Math.max(0, buttons.size() - 1), ActionButton.create(Component.text(label), null, 260, DialogAction.customClick(
                        (view, audience) -> Bukkit.getScheduler().runTask(plugin, () -> {
                            Player pl = Bukkit.getPlayer(pid);
                            if (pl != null && plugin.running() && friend.isSpawned()) Friend.privately(pl, () -> buy.accept(pl));
                        }),
                        ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build())));
            });
        }
        if (buttons.isEmpty()) {
            buttons.add(ActionButton.create(Component.text("..."), null, 260, null));
        }

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(friend.nameComponent())
                        .canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(body, 300)))
                        .build())
                .type(DialogType.multiAction(buttons).columns(1).build()));
        p.showDialog(dialog);
    }

    private void choose(Player p, Friend friend, String nodeId, int idx) {
        ConfigurationSection node = yaml.getConfigurationSection(friend.id + ".nodes." + nodeId);
        if (node == null) return;
        List<Map<?, ?>> options = node.getMapList("options");
        if (idx >= options.size()) return;
        Map<?, ?> opt = options.get(idx);
        // Re-check: things may have changed since the dialog was shown.
        if (!conditionsMet(p, friend, strings(opt.get("if")))) {
            p.sendMessage(Component.text("That option isn't available anymore.", NamedTextColor.GRAY));
            return;
        }
        // Friends who were knocked out can't keep talking.
        if (!friend.isSpawned()) return;
        if (truthy(opt.get("once"))) setFlag(p, "once." + friend.id + "." + nodeId + "." + idx, true);

        boolean close = false;
        for (String effect : strings(opt.get("do"))) {
            if (!runEffect(p, friend, effect)) close = true;
        }
        Object next = opt.get("goto");
        if (next != null && !close) open(p, friend, String.valueOf(next));
        else p.closeDialog();
    }

    // ---------------------------------------------------------------- conditions

    private boolean conditionsMet(Player p, Friend friend, List<String> conds) {
        for (String c : conds) if (!condition(p, friend, c.trim())) return false;
        return true;
    }

    private boolean condition(Player p, Friend friend, String c) {
        String[] a = c.split("\\s+");
        try {
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "friendship" -> {
                    int f = friend.id.equals(HoneyKeeper.ID) && plugin.honey() != null
                            ? plugin.honey().friendship(p)
                            : plugin.data().friendship(p.getUniqueId(), friend.id);
                    int n = Integer.parseInt(a[2]);
                    return switch (a[1]) {
                        case ">=" -> f >= n;
                        case ">" -> f > n;
                        case "<=" -> f <= n;
                        case "<" -> f < n;
                        default -> f == n;
                    };
                }
                case "flag" -> {
                    return hasFlag(p, a[1]);
                }
                case "!flag" -> {
                    return !hasFlag(p, a[1]);
                }
                case "has" -> {
                    int n = a.length > 2 ? Integer.parseInt(a[2]) : 1;
                    return count(p, a[1]) >= n;
                }
                case "!has" -> {
                    int n = a.length > 2 ? Integer.parseInt(a[2]) : 1;
                    return count(p, a[1]) < n;
                }
                default -> {
                    return friend.dialogueCondition(p, c);
                }
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("dialogue.yml: bad condition '" + c + "'");
            return false;
        }
    }

    private int count(Player p, String what) {
        if (what.toLowerCase(Locale.ROOT).startsWith("item:")) {
            Items.Kind k = Items.parse(what.substring(5));
            return k == null ? 0 : Friend.countItems(p.getInventory(), k);
        }
        Material m = Material.matchMaterial(what);
        return m == null ? 0 : Friend.countPlain(p.getInventory(), m);
    }

    // ---------------------------------------------------------------- effects

    /** Runs one effect. Returns false if the dialog should close instead of continuing. */
    private boolean runEffect(Player p, Friend friend, String e) {
        String[] a = e.trim().split("\\s+", 2);
        String cmd = a[0].toLowerCase(Locale.ROOT);
        String arg = a.length > 1 ? a[1] : "";
        try {
            switch (cmd) {
                case "friendship" -> friend.changeFriendship(p, Integer.parseInt(arg.replace("+", "").trim()));
                case "flag" -> setFlag(p, arg.trim(), true);
                case "unflag" -> setFlag(p, arg.trim(), false);
                case "take" -> {
                    String[] t = arg.split("\\s+");
                    int n = t.length > 1 ? Integer.parseInt(t[1]) : 1;
                    if (t[0].toLowerCase(Locale.ROOT).startsWith("item:")) {
                        Friend.removeItems(p.getInventory(), Items.parse(t[0].substring(5)), n);
                    } else {
                        Friend.removePlain(p.getInventory(), Material.matchMaterial(t[0]), n);
                    }
                }
                case "give" -> {
                    String[] t = arg.split("\\s+");
                    int n = t.length > 1 ? Integer.parseInt(t[1]) : 1;
                    if (t[0].toLowerCase(Locale.ROOT).startsWith("item:")) {
                        Friend.give(p, Items.create(Items.parse(t[0].substring(5)), n));
                    } else {
                        Friend.give(p, new ItemStack(Material.matchMaterial(t[0]), n));
                    }
                }
                case "effect" -> {
                    String[] t = arg.split("\\s+");
                    PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(t[0].toLowerCase(Locale.ROOT)));
                    int secs = t.length > 1 ? Integer.parseInt(t[1]) : 30;
                    int amp = t.length > 2 ? Integer.parseInt(t[2]) : 0;
                    if (type != null) p.addPotionEffect(new PotionEffect(type, secs * 20, amp));
                }
                case "say" -> friend.say(fill(arg, friend.placeholders(p), p));
                case "tell" -> p.sendMessage(Component.text("<", NamedTextColor.GRAY).append(friend.nameComponent())
                        .append(Component.text("> ", NamedTextColor.GRAY))
                        .append(Component.text(fill(arg, friend.placeholders(p), p), NamedTextColor.WHITE)));
                case "sound" -> {
                    // Accepts "entity.player.levelup" or "ENTITY_PLAYER_LEVELUP".
                    String key = arg.trim().toLowerCase(Locale.ROOT);
                    Sound s = Registry.SOUNDS.get(NamespacedKey.minecraft(key));
                    if (s == null) s = Registry.SOUNDS.get(NamespacedKey.minecraft(key.replace('_', '.')));
                    if (s != null) p.playSound(p.getLocation(), s, 1f, 1f);
                }
                case "action" -> {
                    p.closeDialog();
                    friend.dialogueAction(p, arg.trim());
                    return false;
                }
                case "close" -> {
                    return false;
                }
                default -> plugin.getLogger().warning("dialogue.yml: unknown effect '" + e + "'");
            }
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("dialogue.yml: bad effect '" + e + "' (" + ex.getMessage() + ")");
        }
        return true;
    }

    // ---------------------------------------------------------------- flags (per player)

    public boolean hasFlag(Player p, String flag) {
        return plugin.data().getString("flags." + p.getUniqueId() + "." + flag.replace('.', '_'), null) != null;
    }

    public void setFlag(Player p, String flag, boolean on) {
        plugin.data().set("flags." + p.getUniqueId() + "." + flag.replace('.', '_'), on ? "1" : null);
    }

    // ---------------------------------------------------------------- helpers

    private static String pickText(ConfigurationSection node) {
        List<String> list = node.getStringList("text");
        if (list.isEmpty()) return node.getString("text", "...");
        return list.get(ThreadLocalRandom.current().nextInt(list.size()));
    }

    private static String fill(String s, Map<String, String> vars, Player p) {
        String out = s.replace("{player}", p.getName());
        for (Map.Entry<String, String> v : vars.entrySet()) out = out.replace("{" + v.getKey() + "}", v.getValue());
        return out;
    }

    private static List<String> strings(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) for (Object x : l) out.add(String.valueOf(x));
        else if (o != null) out.add(String.valueOf(o));
        return out;
    }

    private static boolean truthy(Object o) {
        return o instanceof Boolean b ? b : o != null && Boolean.parseBoolean(String.valueOf(o));
    }
}
