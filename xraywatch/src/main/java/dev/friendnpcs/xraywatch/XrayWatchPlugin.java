package dev.friendnpcs.xraywatch;

import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import io.papermc.paper.event.packet.PlayerChunkUnloadEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/** Sends the bait, watches who digs to it, and acts once luck can't explain it. See {@link Odds} for how sure that is. */
public final class XrayWatchPlugin extends JavaPlugin implements Listener {

    private static final Set<Material> DEEP = Set.of(Material.DEEPSLATE, Material.TUFF);
    private static final Set<Material> ROCK = Set.of(Material.STONE, Material.ANDESITE, Material.DIORITE, Material.GRANITE, Material.TUFF, Material.DEEPSLATE);
    private static final Set<Material> NETHER = Set.of(Material.NETHERRACK, Material.BLACKSTONE, Material.BASALT);
    /** Everything within two steps: by the time the next block goes, what's behind it could be seen. */
    static final int[][] NEAR = near();

    private long secret;
    private File file;
    private YamlConfiguration store;
    private final Map<UUID, Odds.Record> records = new HashMap<>();
    /** The bait each player has been sent and not reached, by chunk. */
    private final Map<UUID, Map<Long, List<Block>>> out = new HashMap<>();
    private final Map<UUID, Survey> ores = new HashMap<>();
    private int surveyed;
    private final Set<UUID> warned = new HashSet<>();
    private final Set<UUID> done = new HashSet<>();

    private static int[][] near() {
        List<int[]> l = new ArrayList<>();
        for (int x = -2; x <= 2; x++) for (int y = -2; y <= 2; y++) for (int z = -2; z <= 2; z++) {
            if (Math.abs(x) + Math.abs(y) + Math.abs(z) <= 2) l.add(new int[]{x, y, z});
        }
        return l.toArray(new int[0][]);
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        moveOldDefaults();
        file = new File(getDataFolder(), "data.yml");
        store = YamlConfiguration.loadConfiguration(file);
        secret = store.getLong("secret", 0);
        if (secret == 0) {
            secret = new SecureRandom().nextLong() | 1;
            store.set("secret", secret);
            write();
        }
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::write, 6000L, 6000L);
        getLogger().info("Bait's out. Sure means: " + getConfig().getString("action", "ban") + ".");
    }

    /** Earlier versions came with limits that took too long. Files that still have exactly those get the new ones; changed ones stay. */
    private void moveOldDefaults() {
        var c = getConfig();
        double sure = c.getDouble("certainty"), alert = c.getDouble("alert-certainty");
        int least = c.getInt("least-finds");
        if (!(sure == 10 && alert == 4 && least == 8) && !(sure == 5 && alert == 3 && least == 5)) return;
        c.set("certainty", 3.5);
        c.set("alert-certainty", 2);
        c.set("least-finds", 4);
        saveConfig();
        getLogger().info("Moved the old default limits to the new ones: certainty 3.5, alert at 2, at least 4 finds.");
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) hideAll(p);
        write();
    }

    // ================================================================ the bait

    /** Any world: a nether, or anything with rock going below 0, or anything without (old heights). The End has nothing to x-ray for. */
    private Odds.Zone zone(World w) {
        if (w.getEnvironment() == World.Environment.THE_END || getConfig().getStringList("ignore-worlds").contains(w.getName())) return null;
        if (w.getEnvironment() == World.Environment.NETHER) return Odds.NETHER;
        return w.getMinHeight() <= Odds.OVERWORLD.minY() - 4 ? Odds.OVERWORLD : Odds.OLD;
    }

    /** The same spot in two worlds is two different spots. */
    private static long key(World w, int x, int y, int z) {
        return Odds.mix(Odds.key(x, y, z) ^ w.getUID().getLeastSignificantBits());
    }

    /** People who can fly through rock would see it for a good reason. */
    private static boolean mines(Player p) {
        return p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
    }

    private long secretFor(Player p, World w) {
        return Odds.mix(w.getUID().getMostSignificantBits() ^ secret) ^ Odds.mix(secret ^ p.getUniqueId().getMostSignificantBits()) ^ Odds.mix(p.getUniqueId().getLeastSignificantBits() + secret);
    }

    @EventHandler
    public void onChunk(PlayerChunkLoadEvent e) {
        Player p = e.getPlayer();
        Chunk c = e.getChunk();
        World w = c.getWorld();
        Odds.Zone z = zone(w);
        if (z == null || !mines(p) || done.contains(p.getUniqueId())) return;
        survey(c, z);
        Set<Material> host = z == Odds.NETHER ? NETHER : ROCK;
        Odds.Record rec = record(p);
        List<Block> sent = new ArrayList<>();
        for (int[] at : Odds.bait(secretFor(p, w), c.getX(), c.getZ(), z)) {
            Block b = w.getBlockAt(at[0], at[1], at[2]);
            if (rec.found.contains(key(w, at[0], at[1], at[2])) || !buried(b, host)) continue;
            p.sendBlockChange(b.getLocation(), (z == Odds.NETHER ? Material.ANCIENT_DEBRIS
                    : DEEP.contains(b.getType()) ? Material.DEEPSLATE_DIAMOND_ORE : Material.DIAMOND_ORE).createBlockData());
            sent.add(b);
        }
        Map<Long, List<Block>> mine = out.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        if (sent.isEmpty()) mine.remove(c.getChunkKey());
        else mine.put(c.getChunkKey(), sent);
    }

    /** What's known about one world's real ore. */
    private record Survey(Ores best, Ores any, Set<Long> asked) {
    }

    private Survey ores(World w, Odds.Zone z) {
        return ores.computeIfAbsent(w.getUID(), k -> {
            Ores best = new Ores(z, z == Odds.NETHER ? Ores.DEBRIS : Ores.DIAMOND);
            return new Survey(best, z == Odds.NETHER ? best : new Ores(z, Ores.VALUABLE), new HashSet<>());
        });
    }

    /** Counts a chunk's real ore, at most one chunk a tick. */
    private void survey(Chunk c, Odds.Zone z) {
        Survey o = ores(c.getWorld(), z);
        if (surveyed == Bukkit.getCurrentTick() || o.asked.size() >= Ores.PLENTY || !o.asked.add(c.getChunkKey())) return;
        surveyed = Bukkit.getCurrentTick();
        var shot = c.getChunkSnapshot(false, false, false);
        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            double[] n = o.best.count(shot), m = o.any == o.best ? null : o.any.count(shot);
            if (isEnabled()) getServer().getScheduler().runTask(this, () -> {
                o.best.add(n);
                if (m != null) o.any.add(m);
            });
        });
    }

    /** How many veins nobody could see are within reach of a block that's about to go. */
    private static int hiddenVeins(Block at, Ores ores, Odds.Zone z) {
        if (!ores.ready()) return 0;
        Set<Block> seen = new HashSet<>();
        int n = 0;
        for (int[] d : NEAR) {
            if (!at.getWorld().isChunkLoaded(at.getX() + d[0] >> 4, at.getZ() + d[2] >> 4)) continue;
            Block b = at.getRelative(d[0], d[1], d[2]);
            if (!ores.what.contains(b.getType()) || seen.contains(b)) continue;
            List<Block> vein = ores.vein(b);
            seen.addAll(vein);
            int low = vein.stream().mapToInt(Block::getY).min().orElse(b.getY());
            if (low >= z.minY() && low <= z.maxY() && Ores.hidden(vein)) n++;
        }
        return n;
    }

    /** In solid rock with solid rock two deep all round, so nobody can see it from a cave or an old tunnel. */
    private static boolean buried(Block b, Set<Material> host) {
        return host.contains(b.getType()) && enclosed(b);
    }

    static boolean enclosed(Block b) {
        for (int[] d : NEAR) {
            int x = b.getX() + d[0], z = b.getZ() + d[2];
            // never load a neighbour to look; if it isn't there, don't risk it
            if (!b.getWorld().isChunkLoaded(x >> 4, z >> 4)) return false;
            if (!b.getWorld().getBlockAt(x, b.getY() + d[1], z).getType().isOccluding()) return false;
        }
        return true;
    }

    @EventHandler
    public void onUnload(PlayerChunkUnloadEvent e) {
        Map<Long, List<Block>> mine = out.get(e.getPlayer().getUniqueId());
        if (mine != null) mine.remove(e.getChunk().getChunkKey());
    }

    /** Takes back a player's bait within two of a block, before there's a way to see it. What it took back. */
    private List<Block> hideNear(Player p, Block at) {
        Map<Long, List<Block>> mine = out.get(p.getUniqueId());
        if (mine == null || mine.isEmpty()) return List.of();
        List<Block> n = new ArrayList<>();
        for (int cx = at.getX() - 2 >> 4; cx <= at.getX() + 2 >> 4; cx++) {
            for (int cz = at.getZ() - 2 >> 4; cz <= at.getZ() + 2 >> 4; cz++) {
                List<Block> l = mine.get(Chunk.getChunkKey(cx, cz));
                if (l == null) continue;
                for (Iterator<Block> it = l.iterator(); it.hasNext(); ) {
                    Block b = it.next();
                    if (b.getWorld() != at.getWorld() || Math.abs(b.getX() - at.getX()) + Math.abs(b.getY() - at.getY())
                            + Math.abs(b.getZ() - at.getZ()) > 2) continue;
                    p.sendBlockChange(b.getLocation(), b.getBlockData());
                    it.remove();
                    n.add(b);
                }
            }
        }
        return n;
    }

    private void hideAll(Player p) {
        Map<Long, List<Block>> mine = out.remove(p.getUniqueId());
        if (mine == null) return;
        for (List<Block> l : mine.values()) for (Block b : l) if (b.getWorld() == p.getWorld()) p.sendBlockChange(b.getLocation(), b.getBlockData());
    }

    private void hideFromEveryone(Block at) {
        for (Player p : at.getWorld().getPlayers()) hideNear(p, at);
    }

    // ================================================================ watching

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Block at = e.getBlock();
        Odds.Zone z = zone(at.getWorld());
        if (z == null || at.getY() < z.minY() - 2 || at.getY() > z.maxY() + 2) return;
        for (Player o : at.getWorld().getPlayers()) if (o != p) hideNear(o, at); // what somebody else opens up is nobody's evidence
        List<Block> found = hideNear(p, at);
        if (!mines(p) || done.contains(p.getUniqueId())) return;
        Odds.Record r = record(p);
        Survey real = ores(at.getWorld(), z);
        for (int[] d : NEAR) {
            int y = at.getY() + d[1];
            if (y < z.minY() || y > z.maxY() || !r.fresh(key(at.getWorld(), at.getX() + d[0], y, at.getZ() + d[2]))) continue;
            r.passed++;
            r.bait.pass(z.density(y));
            r.best.pass(z.density(y) + real.best.chance(y));
            r.any.pass(z.density(y) + real.any.chance(y));
        }
        int best = hiddenVeins(at, real.best, z), any = real.any == real.best ? best : hiddenVeins(at, real.any, z);
        r.reals += any;
        // each one counts once, ever: filling a tunnel in and digging it out again isn't evidence
        for (Block b : found) {
            if (!r.found.add(key(b.getWorld(), b.getX(), b.getY(), b.getZ()))) continue;
            r.finds++;
            r.bait.find();
            best++;
            any++;
        }
        for (int i = 0; i < best; i++) r.best.find();
        for (int i = 0; i < any; i++) r.any.find();
        if (any > 0) judge(p, r, at.getLocation());
    }

    private void judge(Player p, Odds.Record r, Location at) {
        String where = at.getWorld().getName() + " " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ();
        Odds.Track t = r.worst();
        if (t.score() >= Odds.score(getConfig().getDouble("certainty", 3.5)) && t.run >= getConfig().getInt("least-finds", 4)) {
            sure(p, r, where);
        } else if (t.score() >= Odds.score(getConfig().getDouble("alert-certainty", 2)) && warned.add(p.getUniqueId())) {
            tell(p.getName() + " might be x-raying: " + describe(r) + ". Last one at " + where + ". Not sure yet, so nothing's been done.");
        }
    }

    private void sure(Player p, Odds.Record r, String where) {
        String act = getConfig().getString("action", "ban").toLowerCase(Locale.ROOT);
        String why = describe(r);
        done.add(p.getUniqueId());
        store.set("caught." + p.getUniqueId(), p.getName() + " " + new Date() + ": " + why + ", last at " + where);
        r.reset(); // unbanned means a clean slate
        write();
        String text = getConfig().getString("ban-message", "X-ray.");
        // not from inside the block breaking
        Bukkit.getScheduler().runTask(this, () -> {
            switch (act) {
                case "ban" -> {
                    p.ban(text, (Date) null, "XrayWatch", true);
                    tell("Banned " + p.getName() + " for x-ray: " + why + ". Last one at " + where + ". Undo: /pardon " + p.getName());
                }
                case "kick" -> {
                    p.kick(Component.text(text));
                    tell("Kicked " + p.getName() + " for x-ray: " + why + ". Last one at " + where + ".");
                }
                default -> tell(p.getName() + " IS x-raying: " + why + ". Last one at " + where + ".");
            }
        });
    }

    private static String describe(Odds.Record r) {
        Odds.Track t = r.worst();
        return t.run + " buried ores in a row that can't be seen without x-ray, odds of luck about 1 in 10^" + (int) (t.score() / Math.log(10));
    }

    private void tell(String s) {
        getLogger().warning(s);
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.hasPermission("xraywatch.admin")) o.sendMessage(Component.text("[XrayWatch] ", NamedTextColor.RED).append(Component.text(s, NamedTextColor.GRAY)));
        }
    }

    // things that open up rock without anyone digging
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlast(EntityExplodeEvent e) {
        e.blockList().forEach(this::hideFromEveryone);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlast(BlockExplodeEvent e) {
        e.blockList().forEach(this::hideFromEveryone);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent e) {
        e.getBlocks().forEach(this::hideFromEveryone);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPull(BlockPistonRetractEvent e) {
        e.getBlocks().forEach(this::hideFromEveryone);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMode(PlayerGameModeChangeEvent e) {
        if (e.getNewGameMode() == GameMode.SPECTATOR || e.getNewGameMode() == GameMode.CREATIVE) hideAll(e.getPlayer());
    }

    // ================================================================ keeping records

    private Odds.Record record(OfflinePlayer p) {
        return records.computeIfAbsent(p.getUniqueId(), id -> {
            Odds.Record r = new Odds.Record();
            read(r.bait, "players." + id + ".bait");
            read(r.best, "players." + id + ".best");
            read(r.any, "players." + id + ".any");
            r.passed = store.getLong("players." + id + ".passed", 0);
            r.finds = store.getInt("players." + id + ".finds", 0);
            r.reals = store.getInt("players." + id + ".reals", 0);
            r.found.addAll(store.getLongList("players." + id + ".found"));
            return r;
        });
    }

    private void read(Odds.Track t, String at) {
        List<Double> was = store.getDoubleList(at + ".scores");
        if (was.size() != t.scores.length) return;
        for (int i = 0; i < t.scores.length; i++) t.scores[i] = was.get(i);
        t.run = store.getInt(at + ".run", 0);
    }

    private void write(Odds.Track t, String at) {
        store.set(at + ".scores", Arrays.stream(t.scores).boxed().toList());
        store.set(at + ".run", t.run);
    }

    private void write() {
        records.forEach((id, r) -> {
            store.set("players." + id + ".score", null); // the first version had one score and one run
            store.set("players." + id + ".run", null);
            write(r.bait, "players." + id + ".bait");
            write(r.best, "players." + id + ".best");
            write(r.any, "players." + id + ".any");
            store.set("players." + id + ".passed", r.passed);
            store.set("players." + id + ".finds", r.finds);
            store.set("players." + id + ".reals", r.reals);
            store.set("players." + id + ".found", List.copyOf(r.found));
        });
        try {
            store.save(file);
        } catch (IOException x) {
            getLogger().log(Level.WARNING, "Couldn't save data.yml", x);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        done.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        out.remove(e.getPlayer().getUniqueId()); // the old world's chunks are gone from their game
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        out.remove(id);
        warned.remove(id);
        if (records.containsKey(id)) write();
        records.remove(id);
    }

    // ================================================================ /xray

    @Override
    public boolean onCommand(CommandSender to, Command c, String label, String[] a) {
        if (a.length == 2 && a[0].equalsIgnoreCase("clear")) {
            OfflinePlayer p = Bukkit.getOfflinePlayer(a[1]);
            record(p).reset();
            warned.remove(p.getUniqueId());
            done.remove(p.getUniqueId());
            write();
            to.sendMessage(Component.text(a[1] + " starts over. (If they're banned: /pardon " + a[1] + ")", NamedTextColor.GREEN));
            return true;
        }
        if (a.length > 0 && a[0].equalsIgnoreCase("sure")) return sure(to, a);
        if (a.length == 1) {
            OfflinePlayer p = Bukkit.getOfflinePlayer(a[0]);
            show(to, a[0], record(p));
            String caught = store.getString("caught." + p.getUniqueId());
            if (caught != null) to.sendMessage(Component.text("  Caught: " + caught, NamedTextColor.RED));
            return true;
        }
        if (a.length > 1) return false;
        to.sendMessage(Component.text("X-ray watch (sure at 10^" + getConfig().getDouble("certainty", 3.5) + ", then: " + getConfig().getString("action", "ban") + ")", NamedTextColor.GOLD));
        for (Player p : Bukkit.getOnlinePlayers()) show(to, p.getName(), record(p));
        return true;
    }

    /** Moves the ban line while the server runs, and keeps it. */
    private boolean sure(CommandSender to, String[] a) {
        if (a.length != 2) return false;
        double n;
        try {
            n = Double.parseDouble(a[1]);
        } catch (NumberFormatException e) {
            return false;
        }
        if (!(n >= 1 && n <= 20)) {
            to.sendMessage(Component.text("Between 1 and 20. Lower bans quicker and is wrong more often.", NamedTextColor.RED));
            return true;
        }
        reloadConfig(); // or saving would undo edits made to the file since the start
        getConfig().set("certainty", n);
        saveConfig();
        to.sendMessage(Component.text("Sure at 10^" + n + " from now on (about 1 in " + String.format(Locale.ROOT, "%,.0f", Math.pow(10, n)) + "), no restart needed.", NamedTextColor.GREEN));
        return true;
    }

    private void show(CommandSender to, String name, Odds.Record r) {
        double c = r.worst().score() / Math.log(10);
        to.sendMessage(Component.text("  " + name + ": ", NamedTextColor.WHITE).append(Component.text(
                c < 1 ? "nothing odd" : c < getConfig().getDouble("alert-certainty", 2) ? "probably luck" : "suspicious",
                c < 1 ? NamedTextColor.GREEN : c < getConfig().getDouble("alert-certainty", 2) ? NamedTextColor.YELLOW : NamedTextColor.RED))
                .append(Component.text(String.format(Locale.ROOT, "  (1 in 10^%.1f, dug to %d fake and %d real buried ores ever, %,d blocks dug past)", c, r.finds, r.reals, r.passed), NamedTextColor.GRAY)));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        List<String> all = new ArrayList<>();
        if (a.length == 1) all.addAll(List.of("clear", "sure"));
        if (a.length == 2 && a[0].equalsIgnoreCase("sure")) all.addAll(List.of("3", "3.5", "4", "5"));
        else if (a.length <= 2) for (Player p : Bukkit.getOnlinePlayers()) all.add(p.getName());
        all.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(a[a.length - 1].toLowerCase(Locale.ROOT)));
        return all;
    }
}
