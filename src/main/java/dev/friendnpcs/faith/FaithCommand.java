package dev.friendnpcs.faith;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /faith                         your faith menu
 * /faith calendar                what's on today, for every faith
 * /faith rules [faith]           the rules page
 * /faith build &lt;faith&gt;           (admin) build a place of worship with its entrance here
 * /faith setplace &lt;faith&gt;        (admin) put that faith's clergy where you stand, no building
 * /faith removeplace &lt;faith&gt;     (admin)
 * /faith set &lt;player&gt; &lt;faith&gt;    (admin) skip the journey
 * /faith piety &lt;player&gt; &lt;n&gt;      (admin)
 * /faith reset &lt;player&gt;          (admin) forget their choice and ask again
 */
public final class FaithCommand implements TabExecutor {

    private final FaithManager m;

    public FaithCommand(FaithManager m) {
        this.m = m;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        boolean admin = s.hasPermission("friendnpcs.admin");
        switch (sub) {
            case "" -> {
                if (s instanceof Player p) FaithMenus.main(m, p);
                else s.sendMessage("Players only. Try /faith calendar.");
            }
            case "calendar" -> {
                if (s instanceof Player p) FaithMenus.calendar(m, p);
                else s.sendMessage("Day " + (FaithManager.cycle() + 1) + "/28, weekday " + (FaithManager.weekday() + 1) + "/7");
            }
            case "rules" -> {
                if (!(s instanceof Player p)) return true;
                Faith f = a.length > 1 ? Faith.parse(a[1]) : m.faith(p);
                if (f == null) f = Faith.NONE;
                FaithMenus.rules(m, p, f, p::closeDialog);
            }
            case "build", "setplace", "removeplace" -> {
                if (!admin) return deny(s);
                Faith f = a.length > 1 ? Faith.parse(a[1]) : null;
                if (f == null || !f.religious()) {
                    s.sendMessage("Which faith? islam, christianity, judaism, hinduism, buddhism");
                    return true;
                }
                if (sub.equals("removeplace")) {
                    m.clergy.clearPlace(f);
                    s.sendMessage(Component.text("Removed the " + f.clergy + ". (Blocks were left alone.)", NamedTextColor.YELLOW));
                    return true;
                }
                if (!(s instanceof Player p)) {
                    // Console/RCON: /faith build <faith> <world> <x> <y> <z>
                    if (sub.equals("build") && a.length >= 6) {
                        try {
                            Location at = new Location(Bukkit.getWorld(a[2]), Integer.parseInt(a[3]),
                                    Integer.parseInt(a[4]), Integer.parseInt(a[5]));
                            m.clergy.setPlace(f, Temples.build(f, at), 0);
                            s.sendMessage("Built the " + f.place + " at " + a[3] + " " + a[4] + " " + a[5] + ".");
                        } catch (RuntimeException e) {
                            s.sendMessage("Build failed: " + e);
                            org.bukkit.Bukkit.getLogger().log(java.util.logging.Level.WARNING, "faith build", e);
                        }
                    } else {
                        s.sendMessage("From the console: /faith build <faith> <world> <x> <y> <z>");
                    }
                    return true;
                }
                if (sub.equals("build")) {
                    Location spot = Temples.build(f, p.getLocation());
                    m.clergy.setPlace(f, spot, 0);
                    p.teleport(p.getLocation().add(0, 0, 3));
                    s.sendMessage(Component.text("Built the " + f.place + ". The " + f.clergy + " is inside.", f.color));
                } else {
                    m.clergy.setPlace(f, p.getLocation(), p.getLocation().getYaw());
                    s.sendMessage(Component.text("The " + f.clergy + " will stand here.", f.color));
                }
            }
            case "set", "piety", "reset" -> {
                if (!admin) return deny(s);
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
                if (t == null) {
                    s.sendMessage("Player not online.");
                    return true;
                }
                if (sub.equals("reset")) {
                    m.clear(t);
                    m.promptIfNeeded(t, 5L);
                    s.sendMessage("Reset " + t.getName() + "'s faith. They'll be asked again.");
                } else if (sub.equals("set")) {
                    Faith f = a.length > 2 ? Faith.parse(a[2]) : null;
                    if (f == null) {
                        s.sendMessage("Which faith?");
                        return true;
                    }
                    m.journeys.cancel(t);
                    m.setFaith(t, f);
                    t.closeDialog();
                    s.sendMessage(t.getName() + " is now " + (f.religious() ? f.adjective : "not religious") + ".");
                } else {
                    try {
                        m.setPiety(t, Integer.parseInt(a[2]));
                        s.sendMessage(t.getName() + "'s piety is now " + m.piety(t) + ".");
                    } catch (RuntimeException e) {
                        s.sendMessage("/faith piety <player> <0-100>");
                    }
                }
            }
            default -> {
                s.sendMessage("/faith, /faith calendar, /faith rules [faith]");
                if (admin) s.sendMessage("Admin: /faith build|setplace|removeplace <faith>, /faith set <player> <faith>, "
                        + "/faith piety <player> <n>, /faith reset <player>");
            }
        }
        return true;
    }

    private static boolean deny(CommandSender s) {
        s.sendMessage(Component.text("Admins only.", NamedTextColor.RED));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        boolean admin = s.hasPermission("friendnpcs.admin");
        if (a.length == 1) {
            out.addAll(List.of("calendar", "rules"));
            if (admin) out.addAll(List.of("build", "setplace", "removeplace", "set", "piety", "reset"));
        } else if (a.length == 2) {
            String sub = a[0].toLowerCase(Locale.ROOT);
            if (List.of("rules", "build", "setplace", "removeplace").contains(sub)) {
                for (Faith f : Faith.values()) if (f.religious()) out.add(f.id());
            } else if (admin) {
                for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            }
        } else if (a.length == 3 && a[0].equalsIgnoreCase("set")) {
            for (Faith f : Faith.values()) out.add(f.id());
        }
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
