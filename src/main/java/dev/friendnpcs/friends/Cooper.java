package dev.friendnpcs.friends;

import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.Items;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Chunk;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Lidded;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cooper: lovable idiot, lives on a farm, always doing chores for his dad.
 *  - Works the farmland around his home: harvests ripe crops, replants, plants empty farmland,
 *    and fertilizes growing crops. Put his home on YOUR farm. The harvest goes into storage near
 *    his home that has a piece of Dirt renamed "Cooper <crop>" in it ("Cooper Wheat", "Cooper
 *    Carrots", "Cooper Seeds"...), carried over in loads. Dirt renamed just "Cooper" marks a box for
 *    everything else. Anything with no box is dropped on the ground.
 *  - Sometimes eats the harvest or gets yelled at by his dad. Never tramples anything.
 *  - Help with his dad's chore (give the item he asks for): Pitchfork + farm goods + friendship.
 *  - Big reward: Dad's Old Hoe (Efficiency V, Fortune III, Unbreaking III, Mending).
 */
public final class Cooper extends WalkingFriend {

    private static final Set<Material> CROPS = EnumSet.of(Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS);
    private static final Material[] PLANTABLE = {Material.WHEAT, Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS};

    private enum Job { HARVEST, PLANT, FERTILIZE, STORE }

    private Block target;
    private Job job;
    private long jobDeadlineMs;
    private int secondsSinceChore;
    private long ignoreChoresUntilMs;

    /** What he's carrying back to the storage. */
    private final List<ItemStack> pockets = new ArrayList<>();
    /** A storage block with Cooper dirt in it, and which crops it's for ("" = anything). */
    private record Box(Block block, List<String> filters, double distSq) {
    }

    private List<Box> boxes = new ArrayList<>();
    private long storageLookedMs;
    private long siteSinceMs;          // when he started on the farm he's working now
    private int lastRipe, lastEmpty;   // what the last look round that farm found
    private int siteIndex;
    private Location lastPos;
    private int stuckSeconds;

    public Cooper(FriendNPCsPlugin plugin) {
        super(plugin, "cooper", NamedTextColor.GOLD);
    }

    @Override
    protected double radius() {
        return cfg().getDouble("work-radius", 12);
    }

    // ---------------------------------------------------------------- farm AI

    @Override
    protected void secondTick() {
        if (paused()) {
            super.secondTick();
            return;
        }
        long now = System.currentTimeMillis();

        if (target != null) {
            Location here = body.location();
            Location t = target.getLocation().add(0.5, 0, 0.5);
            if (here.getWorld() == t.getWorld() && here.distanceSquared(t) <= 2.6 * 2.6) {
                body.stop();
                body.face(t);
                body.swingArm();
                doJob();
                target = null;
            } else if (now > jobDeadlineMs) {
                if (job == Job.STORE && here.getWorld() == t.getWorld() && here.distanceSquared(t) <= 10 * 10) {
                    store(target); // close enough: he lobs it in
                }
                target = null; // couldn't get there, whatever
            } else {
                if (lastPos != null && lastPos.getWorld() == here.getWorld() && lastPos.distanceSquared(here) < 0.15 * 0.15) {
                    if (++stuckSeconds >= 3) {
                        unstick(here, t);
                        stuckSeconds = 0;
                    }
                } else {
                    stuckSeconds = 0;
                }
                if (!body.isMoving()) body.moveTo(t, 1.0);
            }
            lastPos = here;
            return;
        }

        if (now >= ignoreChoresUntilMs && ++secondsSinceChore >= cfg().getInt("chore-every-seconds", 8)) {
            secondsSinceChore = 0;
            if (rng().nextDouble() < cfg().getDouble("dad-call-chance", 0.04) && !nearbyPlayers(24).isEmpty()) {
                dadCalls();
                return;
            }
            if (maybeMoveFarm()) return;
            if (pickJob()) return;
        }
        super.secondTick(); // nothing to do: wander
    }

    private void dadCalls() {
        Component dad = Component.text(cfg().getString("dad-name", "Cooper's Dad"), NamedTextColor.DARK_GREEN);
        Location l = body.location();
        boolean heard = sayAmbientAs(dad, l, pick(lines("dad-lines")));
        if (heard) l.getWorld().playSound(l, Sound.ENTITY_VILLAGER_NO, 1f, 0.6f);
        sayAmbient(pick(lines("dad-reply-lines")));
        body.moveTo(home, 1.6);
        ignoreChoresUntilMs = System.currentTimeMillis() + 15_000;
    }

    private boolean pickJob() {
        List<Block> ripe = new ArrayList<>(), growing = new ArrayList<>(), empty = new ArrayList<>();
        int r = (int) radius();
        Block center = home.getBlock();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = -3; dy <= 3; dy++) {
                    Block b = center.getRelative(dx, dy, dz);
                    Material m = b.getType();
                    if (CROPS.contains(m) && b.getBlockData() instanceof Ageable a) {
                        if (a.getAge() >= a.getMaximumAge()) ripe.add(b);
                        else growing.add(b);
                    } else if (m == Material.FARMLAND && b.getRelative(0, 1, 0).getType().isAir()) {
                        empty.add(b.getRelative(0, 1, 0));
                    }
                }
            }
        }

        lastRipe = ripe.size();
        lastEmpty = empty.size();
        int carrying = carried();
        if (carrying > 0 && (carrying >= cfg().getInt("store-at", 24) || ripe.isEmpty())) {
            // take the first thing he's holding to its box; anything whose box is gone goes on the ground
            for (java.util.Iterator<ItemStack> it = pockets.iterator(); it.hasNext(); ) {
                ItemStack i = it.next();
                Block st = destination(i);
                if (st != null) return assign(st, Job.STORE);
                body.location().getWorld().dropItemNaturally(body.location(), i);
                it.remove();
            }
        }
        if (!ripe.isEmpty() && rng().nextDouble() < 0.7) return assign(near(ripe), Job.HARVEST);
        if (!empty.isEmpty() && rng().nextDouble() < 0.7) return assign(empty.get(rng().nextInt(empty.size())), Job.PLANT);
        if (!growing.isEmpty()) return assign(growing.get(rng().nextInt(growing.size())), Job.FERTILIZE);
        if (!ripe.isEmpty()) return assign(near(ripe), Job.HARVEST);
        return false;
    }

    /** The closest of a few random picks, so he works his way across the field instead of zigzagging. */
    private Block near(List<Block> from) {
        Location here = body.location();
        Block best = null;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < 6; i++) {
            Block b = from.get(rng().nextInt(from.size()));
            double d = b.getLocation().add(0.5, 0, 0.5).distanceSquared(here);
            if (d < bestD) {
                bestD = d;
                best = b;
            }
        }
        return best;
    }

    /** Wedged on something for 3 seconds: hop a block toward where he's going and path again. */
    private void unstick(Location here, Location to) {
        org.bukkit.util.Vector dir = to.toVector().subtract(here.toVector()).setY(0);
        if (dir.lengthSquared() < 0.01) return;
        dir.normalize();
        for (double step : new double[]{1.0, 0.6}) {
            Location l = here.clone().add(dir.clone().multiply(step));
            Block feet = l.getBlock();
            for (int dy : new int[]{0, 1}) {
                Block f = feet.getRelative(0, dy, 0);
                if (f.isPassable() && f.getRelative(0, 1, 0).isPassable() && !f.getRelative(0, -1, 0).isPassable()) {
                    Location dest = l.clone();
                    dest.setY(f.getY() + (f.getRelative(0, -1, 0).getType() == Material.FARMLAND ? -0.0625 : 0));
                    dest.setYaw((float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())));
                    body.stop();
                    body.teleport(dest);
                    body.moveTo(to, 1.0);
                    return;
                }
            }
        }
    }

    // ---------------------------------------------------------------- the Cooper chest

    private void pocket(ItemStack item) {
        for (ItemStack have : pockets) {
            if (have.isSimilar(item) && have.getAmount() < have.getMaxStackSize()) {
                int add = Math.min(item.getAmount(), have.getMaxStackSize() - have.getAmount());
                have.setAmount(have.getAmount() + add);
                item.setAmount(item.getAmount() - add);
                if (item.getAmount() <= 0) return;
            }
        }
        pockets.add(item.clone());
    }

    private int carried() {
        int n = 0;
        for (ItemStack i : pockets) n += i.getAmount();
        return n;
    }

    // ---------------------------------------------------------------- every farm with a Cooper box

    private static final String BOXES = "cooper.boxes";

    /** Someone just closed a storage block: if it has Cooper dirt in it, that farm is on his rounds. */
    public static void noteBox(Block b) {
        if (b == null || filters(b).isEmpty()) return;
        var data = FriendNPCsPlugin.get().data();
        List<String> list = new ArrayList<>(data.getStringList(BOXES));
        String key = key(b);
        if (list.contains(key)) return;
        list.add(key);
        while (list.size() > 64) list.remove(0);
        data.set(BOXES, list);
    }

    private static String key(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
    }

    private static boolean ticking(Location l) {
        var w = l.getWorld();
        if (w == null || !w.isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) return false;
        return w.getChunkAt(l.getBlockX() >> 4, l.getBlockZ() >> 4).getLoadLevel() == Chunk.LoadLevel.ENTITY_TICKING;
    }

    /**
     * The farms he works: his own home, and every Cooper box someone's near enough to keep loaded
     * (crops don't grow anywhere else). Boxes whose dirt was taken out drop off the list.
     */
    private List<Location> farms() {
        List<Location> out = new ArrayList<>();
        Location real = plugin.data().home(id);
        if (real != null && ticking(real)) out.add(real);
        var data = plugin.data();
        List<String> list = new ArrayList<>(data.getStringList(BOXES));
        boolean changed = false;
        double r = radius();
        for (java.util.Iterator<String> it = list.iterator(); it.hasNext(); ) {
            String[] k = it.next().split(":");
            var w = k.length == 4 ? plugin.getServer().getWorld(k[0]) : null;
            if (w == null) continue;
            Location l;
            try {
                l = new Location(w, Integer.parseInt(k[1]) + 0.5, Integer.parseInt(k[2]), Integer.parseInt(k[3]) + 0.5);
            } catch (NumberFormatException e) {
                it.remove();
                changed = true;
                continue;
            }
            if (!ticking(l)) continue;
            if (filters(l.getBlock()).isEmpty()) {
                it.remove();
                changed = true;
                continue;
            }
            boolean covered = false; // already part of a farm on the list
            for (Location o : out) if (o.getWorld() == w && o.distanceSquared(l) < r * r) covered = true;
            if (!covered) out.add(l);
        }
        if (changed) data.set(BOXES, list);
        return out;
    }

    /**
     * Every couple of minutes, or as soon as this farm has nothing to pick or plant, he heads to the
     * next one. Close ones he walks to; far ones his dad drives him over on the tractor.
     */
    private boolean maybeMoveFarm() {
        long now = System.currentTimeMillis();
        if (siteSinceMs == 0) siteSinceMs = now;
        if (carried() > 0) return false; // drop off what he's holding first
        boolean done = lastRipe == 0 && lastEmpty == 0 && now - siteSinceMs > 20_000;
        if (!done && now - siteSinceMs < cfg().getInt("farm-minutes", 2) * 60_000L) return false;
        List<Location> farms = farms();
        if (farms.size() < 2) {
            siteSinceMs = now;
            return false;
        }
        siteIndex = (siteIndex + 1) % farms.size();
        Location next = farms.get(siteIndex);
        if (next.getWorld() == home.getWorld() && next.distanceSquared(home) < 4) siteIndex = (siteIndex + 1) % farms.size();
        next = farms.get(siteIndex);
        siteSinceMs = now;
        lastRipe = lastEmpty = -1;
        storageLookedMs = 0;
        home = next.clone();
        Location here = body.location();
        if (here.getWorld() != next.getWorld() || here.distanceSquared(next) > 40 * 40) {
            Location to = randomSpotNearHome(4);
            if (to == null) to = next.clone().add(0, 1, 0);
            here.getWorld().spawnParticle(Particle.CLOUD, here.clone().add(0, 1, 0), 20, 0.4, 0.6, 0.4, 0.02);
            sayAmbient(pick(lines("tractor-lines")));
            body.stop();
            body.teleport(to);
            to.getWorld().playSound(to, Sound.ENTITY_HORSE_GALLOP, 1f, 0.7f);
        } else {
            body.moveTo(next, 1.0);
        }
        return true;
    }

    /**
     * What a Cooper marker says: null if it isn't one, "" for "Cooper" (anything), or the crop
     * after it ("Cooper Wheat" -> "wheat"). A marker is Dirt renamed on an anvil; the old Name Tag
     * named "Cooper" still works too.
     */
    private static String marker(ItemStack i) {
        if (i == null || (i.getType() != Material.DIRT && i.getType() != Material.NAME_TAG) || !i.hasItemMeta()) return null;
        var meta = i.getItemMeta();
        Component name = meta.hasCustomName() ? meta.customName() : meta.hasItemName() ? meta.itemName() : null;
        if (name == null) return null;
        String t = PlainTextComponentSerializer.plainText().serialize(name).trim().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
        if (t.equals("cooper")) return "";
        if (!t.startsWith("cooper ")) return null;
        return t.substring(7).replaceAll("[^a-z ]", "").trim();
    }

    /** Every marker in a storage block. Empty if it isn't one of Cooper's. */
    private static List<String> filters(Block b) {
        List<String> out = new ArrayList<>();
        if (!(b.getState(false) instanceof Container c)) return out;
        for (ItemStack i : c.getInventory().getContents()) {
            String f = marker(i);
            if (f != null && !out.contains(f)) out.add(f);
        }
        return out;
    }

    /** Whether "wheat", "carrots", "potatoes", "seeds", "beetroot seeds"... means this item. */
    static boolean matches(String filter, Material m) {
        if (filter.isEmpty()) return true;
        String item = m.name().toLowerCase(java.util.Locale.ROOT);
        String f = filter.replace(' ', '_');
        if (f.equals(item)) return true;
        if (f.equals("seeds") || f.equals("seed")) return item.endsWith("_seeds");
        StringBuilder one = new StringBuilder(); // carrots -> carrot, potatoes -> potato
        for (String w : filter.split(" ")) {
            if (one.length() > 0) one.append('_');
            if (w.equals("seed")) w = "seeds";
            else if (!w.equals("seeds") && w.endsWith("oes")) w = w.substring(0, w.length() - 2);
            else if (!w.equals("seeds") && w.endsWith("s") && !w.endsWith("ss")) w = w.substring(0, w.length() - 1);
            one.append(w);
        }
        return one.toString().equals(item);
    }

    /** Every marked storage around his home, nearest first (searched at most every 10 seconds). */
    private List<Box> findBoxes() {
        if (home == null) return List.of();
        long now = System.currentTimeMillis();
        if (now - storageLookedMs < 10_000) {
            boxes.removeIf(x -> filters(x.block()).isEmpty());
            return boxes;
        }
        storageLookedMs = now;
        List<Box> found = new ArrayList<>();
        int r = (int) Math.max(radius(), cfg().getDouble("storage-radius", 16)) + 4;
        Location h = home;
        int cx = h.getBlockX() >> 4, cz = h.getBlockZ() >> 4, cr = (r >> 4) + 1;
        for (int x = cx - cr; x <= cx + cr; x++) {
            for (int z = cz - cr; z <= cz + cr; z++) {
                if (!h.getWorld().isChunkLoaded(x, z)) continue;
                Chunk ch = h.getWorld().getChunkAt(x, z);
                for (BlockState st : ch.getTileEntities(false)) {
                    if (!(st instanceof Container)) continue;
                    Block b = st.getBlock();
                    double d = b.getLocation().add(0.5, 0.5, 0.5).distanceSquared(h);
                    if (d > (double) r * r || Math.abs(b.getY() - h.getBlockY()) > 8) continue;
                    List<String> fs = filters(b);
                    if (!fs.isEmpty()) found.add(new Box(b, fs, d));
                }
            }
        }
        found.sort(java.util.Comparator.comparingDouble(Box::distSq));
        boxes = found;
        return boxes;
    }

    /** Where an item goes: the nearest box for that crop, else the nearest "Cooper" box, else nowhere. */
    private Block destination(ItemStack item) {
        Block any = null;
        for (Box x : findBoxes()) {
            for (String f : x.filters()) {
                if (f.isEmpty()) {
                    if (any == null) any = x.block();
                } else if (matches(f, item.getType())) return x.block();
            }
        }
        return any;
    }

    private void store(Block b) {
        if (filters(b).isEmpty()) {
            storageLookedMs = 0;
            boxes.clear();
            return; // someone took the marker out; keep carrying
        }
        Container c = (Container) b.getState(false);
        Inventory inv = c.getInventory();
        List<ItemStack> load = new ArrayList<>();
        for (java.util.Iterator<ItemStack> it = pockets.iterator(); it.hasNext(); ) {
            ItemStack i = it.next();
            if (b.equals(destination(i))) {
                load.add(i);
                it.remove();
            }
        }
        boolean full = false;
        for (ItemStack i : load) {
            for (ItemStack left : inv.addItem(i).values()) {
                full = true;
                b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 1.1, 0.5), left);
            }
        }
        Location at = b.getLocation().add(0.5, 0.5, 0.5);
        if (c instanceof Lidded lid) {
            lid.open();
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (b.getState(false) instanceof Lidded l2) l2.close();
            }, 20L);
        }
        b.getWorld().playSound(at, b.getType() == Material.BARREL ? Sound.BLOCK_BARREL_OPEN : Sound.BLOCK_CHEST_OPEN, 0.8f, 1f);
        if (full) sayAmbient(pick(lines("storage-full-lines")));
        else if (rng().nextInt(3) == 0) sayAmbient(pick(lines("store-lines")));
    }

    /** Whatever he's still carrying goes in the storage (or on the ground) when he leaves. */
    private void emptyPockets() {
        if (pockets.isEmpty()) return;
        Location drop = body != null ? body.location() : home;
        for (ItemStack i : pockets) {
            Block st = destination(i);
            if (st != null && st.getState(false) instanceof Container c) {
                for (ItemStack left : c.getInventory().addItem(i).values()) st.getWorld().dropItemNaturally(st.getLocation().add(0.5, 1.1, 0.5), left);
            } else if (drop != null) {
                drop.getWorld().dropItemNaturally(drop, i);
            }
        }
        pockets.clear();
    }

    @Override
    protected void onSpawned() {
        super.onSpawned();
        siteSinceMs = 0;
        siteIndex = 0;
    }

    @Override
    protected void onDespawning() {
        emptyPockets();
        super.onDespawning();
    }

    private boolean assign(Block b, Job j) {
        lastPos = null;
        stuckSeconds = 0;
        target = b;
        job = j;
        jobDeadlineMs = System.currentTimeMillis() + 15_000;
        body.moveTo(b.getLocation().add(0.5, 0, 0.5), 1.0);
        return true;
    }

    private void doJob() {
        Block b = target;
        Location center = b.getLocation().add(0.5, 0.5, 0.5);
        switch (job) {
            case HARVEST -> {
                if (!CROPS.contains(b.getType()) || !(b.getBlockData() instanceof Ageable a) || a.getAge() < a.getMaximumAge()) return;
                boolean ate = rng().nextDouble() < cfg().getDouble("eat-crop-chance", 0.10);
                if (!ate) {
                    for (ItemStack drop : b.getDrops()) {
                        if (destination(drop) != null) pocket(drop);       // it has a box: carry it over
                        else b.getWorld().dropItemNaturally(center, drop); // no box for it: on the ground
                    }
                    if (rng().nextInt(4) == 0) sayAmbient(pick(lines("harvest-lines")));
                } else {
                    b.getWorld().playSound(center, Sound.ENTITY_GENERIC_EAT, 1f, 1f);
                    sayAmbient(pick(lines("eat-lines")));
                }
                a.setAge(0); // replant
                b.setBlockData(a);
                b.getWorld().playSound(center, Sound.BLOCK_CROP_BREAK, 1f, 1f);
            }
            case PLANT -> {
                if (!b.getType().isAir() || b.getRelative(0, -1, 0).getType() != Material.FARMLAND) return;
                b.setType(PLANTABLE[rng().nextInt(PLANTABLE.length)]);
                b.getWorld().playSound(center, Sound.ITEM_CROP_PLANT, 1f, 1f);
                if (rng().nextInt(5) == 0) sayAmbient(pick(lines("plant-lines")));
            }
            case STORE -> store(b);
            case FERTILIZE -> {
                if (!(b.getBlockData() instanceof Ageable a) || a.getAge() >= a.getMaximumAge()) return;
                a.setAge(Math.min(a.getMaximumAge(), a.getAge() + rng().nextInt(1, 3)));
                b.setBlockData(a);
                b.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, center, 8, 0.3, 0.3, 0.3);
                b.getWorld().playSound(center, Sound.ITEM_BONE_MEAL_USE, 1f, 1f);
            }
        }
    }

    // ---------------------------------------------------------------- chores for the player

    public Request chore() {
        Request r = Request.parse(data().getString("cooper.chore", null));
        return r != null ? r : newChore();
    }

    private Request newChore() {
        Request r = Request.parse(pick(lines("chores")));
        if (r == null) r = new Request(Material.WHEAT, 32, "dad says get the wheat in");
        data().set("cooper.chore", r.serialize());
        return r;
    }

    @Override
    protected void onInteract(Player p, ItemStack hand, boolean sneaking) {
        pause(6000);
        target = null;
        Request c = chore();
        if (hand.getType() == c.material() && Items.kindOf(hand) == null) {
            if (countPlain(p.getInventory(), c.material()) < c.amount()) {
                sayTo(p, "dad said " + c.itemName() + ". I can count that high. mostly.");
                return;
            }
            removePlain(p.getInventory(), c.material(), c.amount());
            say(pick(lines("chore-done-lines")));
            give(p, Items.create(Items.Kind.PITCHFORK));
            give(p, farmBundle().toArray(new ItemStack[0]));
            data().addFriendship(p.getUniqueId(), id, 10);
            showFriendship(p);
            hearts();
            newChore();
            return;
        }
        if (!sneaking && openDialogue(p)) return;
        sayTo(p, c.text() + ". can you bring me " + c.itemName() + "?");
        showFriendship(p);
    }

    @Override
    public Map<String, String> placeholders(Player p) {
        Map<String, String> m = super.placeholders(p);
        Request c = chore();
        m.put("chore", c.text());
        m.put("chore_item", c.itemName());
        m.put("dad", cfg().getString("dad-name", "Cooper's Dad"));
        return m;
    }

    private int bookCost() {
        return Math.max(0, cfg().getInt("replant-book-emeralds", 24));
    }

    @Override
    public Map<String, java.util.function.Consumer<Player>> shopButtons(Player p) {
        return Map.of("[Shop] Replanting Book, for hoes (" + bookCost() + " emeralds)", this::sellBook);
    }

    private void sellBook(Player p) {
        int cost = bookCost(), have = countPlain(p.getInventory(), Material.EMERALD);
        if (have < cost) {
            sayTo(p, "it's " + cost + " emeralds. you've got " + have + ". dad says no discounts. I asked.");
            return;
        }
        removePlain(p.getInventory(), Material.EMERALD, cost);
        give(p, Items.create(Items.Kind.REPLANT_BOOK));
        sayTo(p, pick(List.of("it's got drawings. stick it on a hoe in an anvil and it'll do the whole field.",
                "put that on a hoe with an anvil. then you never have to bend over again.",
                "please don't tell dad there's a faster way.")));
    }

    @Override
    public void dialogueAction(Player p, String action) {
        switch (action) {
            case "chore" -> {
                Request c = chore();
                sayTo(p, c.text() + ". can you bring me " + c.itemName() + "? (just hand it to me)");
            }
            case "dad" -> dadCalls();
            default -> super.dialogueAction(p, action);
        }
    }

    private List<ItemStack> farmBundle() {
        List<ItemStack> l = new ArrayList<>();
        l.add(some(Material.BREAD, 4, 8));
        l.add(some(Material.GOLDEN_CARROT, 2, 5));
        l.add(some(Material.HAY_BLOCK, 1, 3));
        l.add(chance(0.15, new ItemStack(Material.NAME_TAG)));
        l.add(chance(0.08, new ItemStack(Material.SADDLE)));
        l.removeIf(s -> s == null);
        return l;
    }

    @Override
    protected Items.Kind token() {
        return Items.Kind.PITCHFORK;
    }

    @Override
    protected String carKeyLine() {
        return "okay here's the truck keys. dad doesn't know. if he asks, you found them.";
    }

    @Override
    protected void giveBigReward(Player p) {
        give(p, Items.create(Items.Kind.DADS_HOE));
        say("this was dad's. he's gonna kill me. take it before he notices.");
    }

    @Override
    protected List<ItemStack> knockoutLoot() {
        List<ItemStack> l = new ArrayList<>();
        l.add(chance(0.25, Items.create(Items.Kind.PITCHFORK)));
        l.add(some(Material.WHEAT, 3, 8));
        l.add(some(Material.CARROT, 2, 5));
        l.add(some(Material.EGG, 1, 4));
        l.add(some(Material.BONE_MEAL, 2, 6));
        return l;
    }
}
