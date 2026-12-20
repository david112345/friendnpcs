package dev.friendnpcs.webconsole;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.management.ManagementFactory;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class WebConsolePlugin extends JavaPlugin {

    private LogTail tail;
    private Web web;
    private volatile String status = "{}";

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (getConfig().getString("password", "").isBlank()) {
            String pw = randomPassword();
            getConfig().set("password", pw);
            saveConfig();
            getLogger().info("Made a password for the web console: " + pw + "  (change it with /webconsole password <new>)");
        }
        tail = new LogTail(Path.of("logs", "latest.log").toAbsolutePath(), getConfig().getInt("history-lines", 2000));
        tail.start();
        Bukkit.getScheduler().runTaskTimer(this, this::snapshot, 1L, 40L);
        try {
            web = new Web(this, tail);
            web.start();
            for (String url : urls()) getLogger().info("Web console: " + url);
        } catch (Exception e) {
            getLogger().severe("Couldn't start the web console on port " + getConfig().getInt("port", 8123) + ": " + e.getMessage());
        }
    }

    @Override
    public void onDisable() {
        if (web != null) web.stop();
        if (tail != null) tail.stop();
    }

    String password() {
        return getConfig().getString("password", "");
    }

    String status() {
        return status;
    }

    private static String randomPassword() {
        String alphabet = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            if (i > 0 && i % 4 == 0) sb.append('-');
            sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    /** Addresses the page can be opened at (Tailscale ones first). */
    List<String> urls() {
        int port = getConfig().getInt("port", 8123);
        List<String> tailscale = new ArrayList<>(), lan = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address)) continue;
                    String ip = a.getHostAddress();
                    String url = "http://" + ip + ":" + port + "/";
                    if (Web.inCidr(a, "100.64.0.0/10")) tailscale.add(url + "  (Tailscale)");
                    else if (a.isSiteLocalAddress()) lan.add(url + "  (home network)");
                }
            }
        } catch (Exception ignored) {
        }
        List<String> all = new ArrayList<>(tailscale);
        all.addAll(lan);
        if (all.isEmpty()) all.add("http://<this machine's IP>:" + port + "/");
        return all;
    }

    /** Who's online, TPS, memory: built on the main thread every 2 seconds for the page. */
    private void snapshot() {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"online\":").append(Bukkit.getOnlinePlayers().size());
        sb.append(",\"max\":").append(Bukkit.getMaxPlayers());
        double[] tps = Bukkit.getTPS();
        sb.append(",\"tps\":[");
        for (int i = 0; i < tps.length; i++) sb.append(i > 0 ? "," : "").append(String.format(java.util.Locale.ROOT, "%.2f", Math.min(20, tps[i])));
        sb.append("]");
        sb.append(",\"mspt\":").append(String.format(java.util.Locale.ROOT, "%.1f", Bukkit.getAverageTickTime()));
        Runtime rt = Runtime.getRuntime();
        sb.append(",\"memUsed\":").append((rt.totalMemory() - rt.freeMemory()) / (1024 * 1024));
        sb.append(",\"memMax\":").append(rt.maxMemory() / (1024 * 1024));
        sb.append(",\"uptime\":").append(ManagementFactory.getRuntimeMXBean().getUptime() / 1000);
        sb.append(",\"version\":").append(Web.json(Bukkit.getVersion()));
        sb.append(",\"motd\":").append(Web.json(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(Bukkit.motd())));
        sb.append(",\"players\":[");
        boolean first = true;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"name\":").append(Web.json(p.getName()))
                    .append(",\"uuid\":").append(Web.json(p.getUniqueId().toString()))
                    .append(",\"world\":").append(Web.json(p.getWorld().getName()))
                    .append(",\"x\":").append(p.getLocation().getBlockX())
                    .append(",\"y\":").append(p.getLocation().getBlockY())
                    .append(",\"z\":").append(p.getLocation().getBlockZ())
                    .append(",\"ping\":").append(p.getPing())
                    .append(",\"health\":").append(Math.round(p.getHealth()))
                    .append(",\"food\":").append(p.getFoodLevel())
                    .append(",\"level\":").append(p.getLevel())
                    .append(",\"mode\":").append(Web.json(p.getGameMode().name().toLowerCase()))
                    .append(",\"op\":").append(p.isOp())
                    .append(",\"afk\":").append(p.getIdleDuration().toSeconds() > 300)
                    .append("}");
        }
        sb.append("]}");
        status = sb.toString();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 2 && args[0].equalsIgnoreCase("password")) {
            String pw = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
            if (pw.length() < 8) {
                sender.sendMessage(Component.text("Use at least 8 characters.", NamedTextColor.RED));
                return true;
            }
            getConfig().set("password", pw);
            saveConfig();
            if (web != null) web.logoutAll();
            sender.sendMessage(Component.text("Web console password changed. Everyone has to log in again.", NamedTextColor.GREEN));
            return true;
        }
        sender.sendMessage(Component.text("Web console:", NamedTextColor.GOLD));
        for (String url : urls()) sender.sendMessage(Component.text("  " + url, NamedTextColor.AQUA));
        sender.sendMessage(Component.text("Password is in plugins/WebConsole/config.yml. /webconsole password <new> changes it.",
                NamedTextColor.GRAY));
        return true;
    }
}
