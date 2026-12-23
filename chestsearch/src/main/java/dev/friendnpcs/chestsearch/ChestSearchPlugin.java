package dev.friendnpcs.chestsearch;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.DecoratedPot;
import org.bukkit.block.Jukebox;
import org.bukkit.block.Lectern;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Vehicle;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.Lootable;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Looks for an item in every container of every world, also where nobody is: saved chunks that can't have it are ruled out from their files,
 * the rest are loaded a few at a time. Clearing asks first, and what it takes is written down so it can be put back.
 */
public final class ChestSearchPlugin extends JavaPlugin {

    private static final int PAGE = 10, AT_ONCE = 12, MINUTES = 3;

    /** One container. A minecart or boat has an id. */
    private record Spot(UUID world, int x, int y, int z, UUID entity, String what) {
        long chunk() {
            return Chunk.getChunkKey(x >> 4, z >> 4);
        }
    }

    private record Place(UUID world, long chunk) {
    }

    private record Box(Spot spot, Inventory inv) {
    }

    private static final class Hit {
        int amount, inside, named;
    }

    private record Found(Query query, Map<Spot, Hit> hits, long at) {
        long total() {
            return hits.values().stream().mapToLong(h -> h.amount).sum();
        }
    }

    /** One slot that something was taken from. */
    private record Line(Spot spot, int slot, ItemStack after, List<ItemStack> taken) {
    }

    private final Map<UUID, Found> last = new HashMap<>();
    private final Map<UUID, Found> asked = new HashMap<>();
    private static final UUID CONSOLE = new UUID(0, 0);
    private String busy;
    private volatile int job;

    @Override
    public void onDisable() {
        job++;
    }

    // ================================================================ going through the world

    /** Runs {@code each} for all the given places, loading them a few at a time. */
    private void visit(Map<Place, Boolean> places, int run, Consumer<Chunk> each, Runnable done) {
        var todo = new ArrayDeque<>(places.entrySet());
        int[] open = {0};
        Bukkit.getScheduler().runTaskTimer(this, t -> {
            if (run != job) {
                t.cancel();
                return;
            }
            while (open[0] < AT_ONCE && !todo.isEmpty()) {
                var e = todo.poll();
                World w = Bukkit.getWorld(e.getKey().world);
                if (w == null) continue;
                int cx = (int) e.getKey().chunk, cz = (int) (e.getKey().chunk >> 32);
                open[0]++;
                w.getChunkAtAsync(cx, cz, false).whenComplete((c, err) -> {
                    if (!isEnabled() || c == null || run != job) {
                        open[0]--;
                        return;
                    }
                    c.addPluginChunkTicket(this);
                    ready(c, e.getValue() ? 100 : 0, () -> {
                        try {
                            if (run == job) each.accept(c);
                        } catch (RuntimeException x) {
                            getLogger().log(java.util.logging.Level.WARNING, "Skipped chunk " + cx + " " + cz, x);
                        } finally {
                            c.removePluginChunkTicket(this);
                            open[0]--;
                        }
                    });
                });
            }
            if (open[0] == 0 && todo.isEmpty()) {
                t.cancel();
                done.run();
            }
        }, 1, 1);
    }

    /** Minecarts and boats come in a little after their chunk. */
    private void ready(Chunk c, int ticks, Runnable then) {
        if (ticks <= 0 || c.isEntitiesLoaded()) then.run();
        else Bukkit.getScheduler().runTaskLater(this, () -> ready(c, ticks - 1, then), 1);
    }

    private static List<Box> boxes(Chunk c) {
        List<Box> out = new ArrayList<>();
        UUID w = c.getWorld().getUID();
        for (BlockState s : c.getTileEntities(false)) {
            if (!(s instanceof InventoryHolder h) || s instanceof Jukebox || s instanceof Lectern || s instanceof DecoratedPot) continue;
            if (s instanceof Lootable l && l.hasLootTable()) continue; // nobody's opened it: looking would roll its loot
            Inventory inv = s instanceof Chest chest ? chest.getBlockInventory() : h.getInventory();
            out.add(new Box(new Spot(w, s.getX(), s.getY(), s.getZ(), null, s.getType().getKey().getKey()), inv));
        }
        if (c.isEntitiesLoaded()) for (Entity e : c.getEntities()) {
            if (!(e instanceof Vehicle) || !(e instanceof InventoryHolder h) || !(e instanceof Lootable l) || l.hasLootTable()) continue;
            var at = e.getLocation();
            out.add(new Box(new Spot(w, at.getBlockX(), at.getBlockY(), at.getBlockZ(), e.getUniqueId(), e.getType().getKey().getKey()), h.getInventory()));
        }
        return out;
    }

    // ================================================================ find

    private void find(CommandSender to, Query q, Consumer<Found> then) {
        int run = ++job;
        busy = "Looking for " + q;
        to.sendMessage(Component.text("Looking for " + q + " in every world...", NamedTextColor.GRAY));
        Map<Place, Boolean> places = new LinkedHashMap<>();
        Map<UUID, List<File>> files = new LinkedHashMap<>();
        for (World w : Bukkit.getWorlds()) {
            for (Chunk c : w.getLoadedChunks()) places.put(new Place(w.getUID(), c.getChunkKey()), false);
            files.put(w.getUID(), regions(w));
        }
        byte[][][] marks = q.marks();
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            int all = files.values().stream().mapToInt(List::size).sum(), n = 0;
            long told = System.currentTimeMillis();
            Map<Place, Boolean> might = new LinkedHashMap<>();
            for (var e : files.entrySet()) for (File f : e.getValue()) {
                if (run != job) return;
                boolean entities = f.getParentFile().getName().equals("entities");
                try {
                    RegionFiles.search(f, marks, (x, z) -> might.merge(new Place(e.getKey(), Chunk.getChunkKey(x, z)), entities, Boolean::logicalOr));
                } catch (IOException x) {
                    getLogger().warning("Couldn't read " + f + ": " + x.getMessage());
                    tell(to, "Couldn't read " + f.getName() + ", so that part of the world isn't searched.", NamedTextColor.RED);
                }
                n++;
                if (System.currentTimeMillis() - told > 5000) {
                    told = System.currentTimeMillis();
                    tell(to, "  " + n * 100 / all + "% of the world files...", NamedTextColor.GRAY);
                }
            }
            if (!isEnabled()) return;
            Bukkit.getScheduler().runTask(this, () -> {
                if (run != job) return;
                might.forEach((p, ent) -> places.merge(p, ent, Boolean::logicalOr));
                Map<Spot, Hit> hits = new LinkedHashMap<>();
                visit(places, run, c -> {
                    for (Box b : boxes(c)) for (ItemStack i : b.inv.getContents()) {
                        Query.Cut cut = q.cut(i);
                        if (cut == null) continue;
                        Hit h = hits.computeIfAbsent(b.spot, k -> new Hit());
                        h.amount += cut.amount();
                        h.named += cut.named();
                        if (cut.inside) h.inside += cut.amount();
                    }
                }, () -> {
                    busy = null;
                    Map<Spot, Hit> sorted = new LinkedHashMap<>();
                    hits.entrySet().stream().sorted(Comparator.comparingInt(e -> -e.getValue().amount)).forEach(e -> sorted.put(e.getKey(), e.getValue()));
                    Found f = new Found(q, sorted, System.currentTimeMillis());
                    last.put(id(to), f);
                    then.accept(f);
                });
            });
        });
    }

    private void tell(CommandSender to, String text, NamedTextColor color) {
        if (isEnabled()) Bukkit.getScheduler().runTask(this, () -> to.sendMessage(Component.text(text, color)));
    }

    /** The world's saved chunks, blocks and entities, wherever this version keeps them. */
    private static List<File> regions(World w) {
        File root = w.getWorldFolder();
        Set<File> out = new LinkedHashSet<>();
        var key = w.getKey();
        List<File> dirs = new ArrayList<>(List.of(new File(root, "dimensions/" + key.getNamespace() + "/" + key.getKey())));
        if (w.getEnvironment() == World.Environment.NETHER) dirs.add(new File(root, "DIM-1"));
        if (w.getEnvironment() == World.Environment.THE_END) dirs.add(new File(root, "DIM1"));
        dirs.add(root);
        for (File d : dirs) {
            for (String kind : List.of("region", "entities")) {
                File[] f = new File(d, kind).listFiles((x, n) -> n.endsWith(".mca"));
                if (f != null) out.addAll(Arrays.asList(f));
            }
            if (!out.isEmpty()) break;
        }
        return new ArrayList<>(out);
    }

    private void show(CommandSender to, Found f, int page) {
        if (f.hits.isEmpty()) {
            to.sendMessage(Component.text("No " + f.query + " in any chest.", NamedTextColor.YELLOW));
            return;
        }
        int pages = (f.hits.size() + PAGE - 1) / PAGE, p = Math.clamp(page, 1, pages);
        to.sendMessage(Component.text(String.format(Locale.ROOT, "%,d %s in %,d container%s", f.total(), f.query, f.hits.size(), f.hits.size() == 1 ? "" : "s"), NamedTextColor.GOLD));
        f.hits.entrySet().stream().skip((p - 1L) * PAGE).limit(PAGE).forEach(e -> {
            Spot s = e.getKey();
            Hit h = e.getValue();
            World w = Bukkit.getWorld(s.world);
            String at = s.x + " " + s.y + " " + s.z;
            Component line = Component.text(String.format(Locale.ROOT, "  %,d", h.amount), NamedTextColor.WHITE)
                    .append(Component.text("  " + s.what.replace('_', ' ') + " at ", NamedTextColor.GRAY)).append(Component.text(at, NamedTextColor.AQUA))
                    .append(Component.text((w == null ? "" : " in " + w.getKey().getKey()) + (h.inside > 0 ? "  (" + h.inside + " in a shulker box or bundle)" : ""), NamedTextColor.GRAY));
            if (w != null) line = line.hoverEvent(HoverEvent.showText(Component.text("Click to teleport there")))
                    .clickEvent(ClickEvent.runCommand("/minecraft:execute in " + w.getKey() + " run tp @s " + (s.x + 0.5) + " " + (s.y + 1) + " " + (s.z + 0.5)));
            to.sendMessage(line);
        });
        if (pages > 1) to.sendMessage(Component.text("  Page " + p + " of " + pages + (p < pages ? ". Next: /chests page " + (p + 1) : ""), NamedTextColor.GRAY)
                .clickEvent(ClickEvent.runCommand("/chests page " + (p < pages ? p + 1 : 1))));
    }

    // ================================================================ clear and undo

    private void ask(CommandSender to, Found f) {
        show(to, f, 1);
        if (f.hits.isEmpty()) return;
        asked.put(id(to), f);
        int named = f.hits.values().stream().mapToInt(h -> h.named).sum();
        if (f.query.type() != null && named > 0) {
            to.sendMessage(Component.text(named + " of them have a name of their own, so they could be special items. They'd go too.", NamedTextColor.RED));
        }
        to.sendMessage(Component.text("Delete all of it? ", NamedTextColor.YELLOW).append(Component.text("[/chests confirm]", NamedTextColor.RED)
                .clickEvent(ClickEvent.suggestCommand("/chests confirm"))).append(Component.text("  /chests undo puts it back.", NamedTextColor.GRAY)));
    }

    private Path folder() {
        return getDataFolder().toPath().resolve("removed");
    }

    private void clear(CommandSender to, Found f) {
        int run = ++job;
        busy = "Clearing " + f.query;
        Path file;
        try {
            Files.createDirectories(folder());
            file = folder().resolve(System.currentTimeMillis() + ".txt");
            Files.writeString(file, "# " + f.query + " cleared by " + to.getName() + "\n");
        } catch (IOException e) {
            busy = null;
            to.sendMessage(Component.text("Nothing cleared: can't write down what would be taken (" + e.getMessage() + ").", NamedTextColor.RED));
            return;
        }
        long[] got = {0, 0};
        boolean[] failed = {false};
        visit(places(f.hits.keySet()), run, c -> {
            List<Line> lines = new ArrayList<>();
            List<Runnable> cuts = new ArrayList<>();
            for (Box b : boxes(c)) {
                if (!f.hits.containsKey(b.spot) && (b.spot.entity == null || f.hits.keySet().stream().noneMatch(s -> b.spot.entity.equals(s.entity)))) continue;
                boolean any = false;
                for (int i = 0; i < b.inv.getSize(); i++) {
                    Query.Cut cut = f.query.cut(b.inv.getItem(i));
                    if (cut == null) continue;
                    any = true;
                    int slot = i;
                    lines.add(new Line(b.spot, slot, cut.after, cut.taken));
                    cuts.add(() -> {
                        b.inv.setItem(slot, cut.after);
                        got[0] += cut.amount();
                    });
                }
                if (any) got[1]++;
            }
            // written down first: a crash in between must not lose anything
            if (failed[0] || !write(file, lines)) {
                failed[0] = true;
                return;
            }
            cuts.forEach(Runnable::run);
        }, () -> {
            busy = null;
            last.remove(id(to));
            if (failed[0]) to.sendMessage(Component.text("Stopped early: couldn't write down what was taken. See the console.", NamedTextColor.RED));
            String said = String.format(Locale.ROOT, "Cleared %,d %s from %,d container%s.", got[0], f.query, got[1], got[1] == 1 ? "" : "s");
            to.sendMessage(Component.text(said, NamedTextColor.GREEN).append(Component.text(" Changed your mind? /chests undo", NamedTextColor.GRAY)));
            getLogger().info(to.getName() + ": " + said + " Written down in " + file);
        });
    }

    private static Map<Place, Boolean> places(Collection<Spot> spots) {
        Map<Place, Boolean> out = new LinkedHashMap<>();
        for (Spot s : spots) out.merge(new Place(s.world, s.chunk()), s.entity != null, Boolean::logicalOr);
        return out;
    }

    private boolean write(Path file, List<Line> lines) {
        StringBuilder b = new StringBuilder();
        var enc = Base64.getEncoder();
        for (Line l : lines) {
            Spot s = l.spot;
            b.append(String.join("\t", s.world.toString(), s.x + "", s.y + "", s.z + "", s.entity == null ? "-" : s.entity.toString(), s.what, l.slot + "",
                    l.after == null ? "-" : enc.encodeToString(l.after.serializeAsBytes()),
                    enc.encodeToString(ItemStack.serializeItemsAsBytes(l.taken)))).append('\n');
        }
        try {
            Files.writeString(file, b, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            return true;
        } catch (IOException e) {
            getLogger().severe("Couldn't write " + file + ": " + e);
            return false;
        }
    }

    private void undo(CommandSender to) {
        Path file;
        List<String> text;
        List<Line> lines = new ArrayList<>();
        try (Stream<Path> all = Files.isDirectory(folder()) ? Files.list(folder()) : Stream.empty()) {
            file = all.filter(p -> p.toString().endsWith(".txt")).max(Comparator.comparing(p -> p.getFileName().toString())).orElse(null);
            if (file == null) {
                to.sendMessage(Component.text("Nothing to put back.", NamedTextColor.YELLOW));
                return;
            }
            text = Files.readAllLines(file);
            var dec = Base64.getDecoder();
            for (String l : text) {
                if (l.startsWith("#")) continue;
                String[] a = l.split("\t");
                lines.add(new Line(new Spot(UUID.fromString(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]),
                        a[4].equals("-") ? null : UUID.fromString(a[4]), a[5]), Integer.parseInt(a[6]),
                        a[7].equals("-") ? null : ItemStack.deserializeBytes(dec.decode(a[7])), List.of(ItemStack.deserializeItemsFromBytes(dec.decode(a[8])))));
            }
        } catch (IOException | RuntimeException e) {
            getLogger().log(java.util.logging.Level.SEVERE, "Undo failed", e);
            to.sendMessage(Component.text("Couldn't read what was taken. See the console.", NamedTextColor.RED));
            return;
        }
        int run = ++job;
        busy = "Putting things back";
        // off the list before the first item is back, so stopping halfway can't put anything back twice
        Path used = file.resolveSibling(file.getFileName().toString().replace(".txt", "-" + System.currentTimeMillis() + ".undone"));
        try {
            Files.move(file, used);
        } catch (IOException e) {
            busy = null;
            to.sendMessage(Component.text("Nothing put back: can't change " + file + ".", NamedTextColor.RED));
            return;
        }
        List<Line> left = new ArrayList<>(lines);
        int[] back = {0};
        visit(places(lines.stream().map(Line::spot).toList()), run, c -> {
            Map<Object, Inventory> inv = new HashMap<>();
            for (Box b : boxes(c)) inv.put(b.spot.entity != null ? b.spot.entity : List.of(b.spot.x, b.spot.y, b.spot.z), b.inv);
            for (Line l : lines) {
                if (l.spot.chunk() != c.getChunkKey() || !l.spot.world.equals(c.getWorld().getUID())) continue;
                Inventory in = inv.get(l.spot.entity != null ? l.spot.entity : List.of(l.spot.x, l.spot.y, l.spot.z));
                if (in == null) continue;
                left.remove(l);
                List<ItemStack> rest = putBack(in, l);
                back[0] += l.taken.stream().mapToInt(ItemStack::getAmount).sum() - rest.stream().mapToInt(ItemStack::getAmount).sum();
                if (!rest.isEmpty()) left.add(new Line(l.spot, l.slot, null, rest));
            }
        }, () -> {
            busy = null;
            to.sendMessage(Component.text(String.format(Locale.ROOT, "Put %,d back.", back[0]), NamedTextColor.GREEN));
            if (left.isEmpty()) return;
            write(file, left);
            int n = left.stream().flatMap(l -> l.taken.stream()).mapToInt(ItemStack::getAmount).sum();
            to.sendMessage(Component.text(String.format(Locale.ROOT, "%,d didn't fit, or their chest is gone or moved. They're kept: make room (or put a chest there) and /chests undo again.", n), NamedTextColor.YELLOW));
            left.stream().map(Line::spot).distinct().limit(5).forEach(s -> to.sendMessage(Component.text("  " + s.what.replace('_', ' ') + " at " + s.x + " " + s.y + " " + s.z, NamedTextColor.GRAY)));
        });
    }

    /** Into the slot it came from if that's free, else anywhere in the container. What's left over comes back. */
    private static List<ItemStack> putBack(Inventory in, Line l) {
        List<ItemStack> rest = new ArrayList<>(l.taken);
        ItemStack now = l.slot < in.getSize() ? in.getItem(l.slot) : null;
        if (l.after == null && l.slot < in.getSize() && (now == null || now.isEmpty()) && !rest.isEmpty()) in.setItem(l.slot, rest.removeFirst());
        return rest.isEmpty() ? rest : new ArrayList<>(in.addItem(rest.toArray(new ItemStack[0])).values());
    }

    // ================================================================ command

    private static UUID id(CommandSender s) {
        return s instanceof Entity e ? e.getUniqueId() : CONSOLE;
    }

    @Override
    public boolean onCommand(CommandSender to, Command c, String label, String[] a) {
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT), rest = a.length < 2 ? "" : String.join(" ", Arrays.copyOfRange(a, 1, a.length));
        if (sub.equals("stop")) {
            job++;
            to.sendMessage(Component.text(busy == null ? "Nothing's running." : busy + ": stopped.", NamedTextColor.YELLOW));
            busy = null;
            return true;
        }
        if (sub.equals("page")) {
            Found f = last.get(id(to));
            if (f == null) to.sendMessage(Component.text("Search first: /chests find <item>", NamedTextColor.YELLOW));
            else show(to, f, rest.matches("\\d{1,6}") ? Integer.parseInt(rest) : 1);
            return true;
        }
        if (!List.of("find", "clear", "confirm", "undo").contains(sub)) return false;
        if (busy != null) {
            to.sendMessage(Component.text(busy + " right now. Wait for it, or /chests stop.", NamedTextColor.YELLOW));
            return true;
        }
        if (sub.equals("undo")) {
            undo(to);
            return true;
        }
        Found ready = asked.remove(id(to)); // anything else takes the question back
        if (sub.equals("confirm")) {
            if (ready == null || System.currentTimeMillis() - ready.at > MINUTES * 60_000L) {
                to.sendMessage(Component.text("Nothing to confirm. First: /chests clear <item>", NamedTextColor.YELLOW));
            } else clear(to, ready);
            return true;
        }
        Query q = Query.of(rest);
        if (q == null) return false;
        find(to, q, f -> {
            if (sub.equals("clear")) ask(to, f);
            else show(to, f, 1);
        });
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        if (a.length == 1) return Stream.of("find", "clear", "page", "undo", "stop").filter(x -> x.startsWith(a[0].toLowerCase(Locale.ROOT))).toList();
        if (a.length != 2 || !(a[0].equalsIgnoreCase("find") || a[0].equalsIgnoreCase("clear"))) return List.of();
        String t = a[1].toLowerCase(Locale.ROOT);
        return Arrays.stream(Material.values()).filter(m -> !m.isLegacy() && m.isItem() && !m.isAir()).map(m -> m.getKey().getKey())
                .filter(k -> k.contains(t)).sorted(Comparator.comparing((String k) -> !k.startsWith(t)).thenComparing(k -> k)).limit(60).toList();
    }
}
