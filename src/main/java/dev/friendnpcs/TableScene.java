package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Vex;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The cash game, in the world: a round table built from display entities (no blocks touched), Alex
 * and his girls sitting around it, a dealer standing at the head, you in your own chair holding your
 * two cards (right hand and left hand), the board laid on the felt, chips sliding to whoever wins.
 *
 * Your real hand items are put aside while you play and handed back when you leave (also after a
 * crash: they're saved, and given back the next time you join).
 */
final class TableScene implements Listener {

    static final String RANKS = "23456789TJQKA", SUITS = "shdc";
    private static final String[] SUIT_SYMBOLS = {"♠", "♥", "♦", "♣"};
    private static final TextColor[] SUIT_COLORS = {NamedTextColor.WHITE, NamedTextColor.RED, NamedTextColor.AQUA, NamedTextColor.GREEN};
    private static final double TOP = 0.82;
    private static final Map<UUID, TableScene> BY_PLAYER = new HashMap<>();
    private static int open;

    /** What a seat looks like: who sits there and in which place round the table. */
    record SeatLook(String name, NpcBody.Skin skin, TextColor color, int slot, boolean human, boolean vex) {
        SeatLook(String name, NpcBody.Skin skin, TextColor color, int slot, boolean human) {
            this(name, skin, color, slot, human, false);
        }
    }

    private final FriendNPCsPlugin plugin;
    private final Friend alex;
    private final UUID pid;
    private final World w;
    private final Location center;
    private final double theta0;
    private final List<SeatLook> looks;
    private final int places, dealerPlace; // chairs + the dealer's spot, evenly round the table
    private final double R = 2.0;          // place(slot, R + d, up): d is how far out from the seat ring
    private final double A, B;             // felt half-length and half-width (a stadium shape, like a real table)
    private static final double SEAT_OUT = 0.45; // chairs sit this far out from the felt's edge
    private final double[] phi;            // each place's angle round the seat ring, spaced evenly along it
    private final Vector u, n0;            // the table's long axis (your right) and the way to you
    private final List<Entity> props = new ArrayList<>();
    private final List<NpcBody> bodies = new ArrayList<>(); // index = seat (null for you or vex)
    private final List<Vex> vexes = new ArrayList<>();      // index = seat (non-null for vex girls)
    private final List<TextDisplay> tags = new ArrayList<>();
    private final List<ItemDisplay> boardCards = new ArrayList<>();
    private final boolean hell;
    private Mannequin dealer;
    private TextDisplay potTag;
    private final Map<UUID, ItemDisplay> chairs = new HashMap<>(); // what each player sits on
    private final Map<UUID, Integer> seatOf = new HashMap<>();
    private final java.util.Set<UUID> standingUp = new java.util.HashSet<>();
    private final List<ItemDisplay> shownCards = new ArrayList<>(); // hands turned over at a showdown
    private boolean removed, counted;

    private TableScene(FriendNPCsPlugin plugin, Friend alex, UUID pid, Location at, List<SeatLook> looks) {
        this(plugin, alex, pid, at, looks, false);
    }

    private TableScene(FriendNPCsPlugin plugin, Friend alex, UUID pid, Location at, List<SeatLook> looks, boolean hell) {
        this.plugin = plugin;
        this.alex = alex;
        this.pid = pid;
        this.w = at.getWorld();
        this.looks = looks;
        this.hell = hell;
        this.places = looks.size() + 1;
        this.dealerPlace = places / 2;
        // A real table is about twice as long as it's wide; it gets longer with more seats.
        this.A = Math.max(1.3, 0.75 + 0.11 * places);
        this.B = 0.95;
        Vector fwd = at.getDirection().setY(0);
        if (fwd.lengthSquared() < 1e-4) fwd = new Vector(0, 0, 1);
        fwd.normalize();
        this.theta0 = Math.atan2(-fwd.getZ(), -fwd.getX()); // where you are, seen from the middle
        this.n0 = fwd.clone().multiply(-1);
        this.u = new Vector(-fwd.getZ(), 0, fwd.getX()).multiply(-1).normalize();
        this.phi = spacing(A + SEAT_OUT, B + SEAT_OUT, places, dealerPlace);
        // you're on the near long side; the table's middle is that far in front of you
        double toMid = (B + SEAT_OUT) * Math.abs(Math.cos(phi[0]));
        this.center = at.clone().add(fwd.clone().multiply(toMid));
        this.center.setY(at.getBlockY());
    }

    /** Angles round an ellipse that put the places evenly apart along it, the dealer dead opposite you. */
    private static double[] spacing(double a, double b, int places, int dealerPlace) {
        if (places <= 0) return new double[0];
        int n = 1440;
        double[] len = new double[n + 1];
        for (int i = 1; i <= n; i++) {
            double t0 = (i - 1) * Math.PI * 2 / n, t1 = i * Math.PI * 2 / n;
            double dx = a * (Math.sin(t1) - Math.sin(t0)), dy = b * (Math.cos(t1) - Math.cos(t0));
            len[i] = len[i - 1] + Math.hypot(dx, dy);
        }
        double[] out = new double[places];
        for (int k = 0; k < places; k++) {
            double frac = ((k - dealerPlace) / (double) places + 0.5 + 1) % 1.0;
            double target = frac * len[n];
            int i = 1;
            while (i < n && len[i] < target) i++;
            double f = (target - len[i - 1]) / Math.max(1e-9, len[i] - len[i - 1]);
            out[k] = ((i - 1) + f) * Math.PI * 2 / n;
        }
        return out;
    }

    static TableScene build(FriendNPCsPlugin plugin, Friend alex, Player p, List<SeatLook> looks) {
        TableScene t = new TableScene(plugin, alex, p.getUniqueId(), p.getLocation(), looks, false);
        BY_PLAYER.put(p.getUniqueId(), t);
        t.counted = true;
        if (open++ == 0 && alex != null) alex.setAway(true); // he's at the table now
        t.stashHands(p);
        t.buildTable();
        t.seatEveryone(p);
        t.startHiding();
        return t;
    }

    static TableScene buildHell(FriendNPCsPlugin plugin, Friend alex, Player p, Location at, List<SeatLook> looks) {
        TableScene t = new TableScene(plugin, alex, p.getUniqueId(), at, looks, true);
        BY_PLAYER.put(p.getUniqueId(), t);
        t.counted = true;
        if (open++ == 0 && alex != null) alex.setAway(true);
        t.stashHands(p);
        t.buildTable();
        t.seatEveryone(p);
        t.startHiding();
        return t;
    }

    /** /friends tabletest: the whole table with bots in every seat, a scripted hand, then it packs up. */
    static void preview(FriendNPCsPlugin plugin, Friend alex, Location at, List<SeatLook> looks) {
        TableScene t = new TableScene(plugin, alex, UUID.randomUUID(), at, looks);
        t.buildTable();
        t.seatEveryone(null);
        int[][] holes = new int[looks.size()][];
        List<Integer> deck = new ArrayList<>();
        for (int i = 0; i < 52; i++) deck.add(i);
        java.util.Collections.shuffle(deck);
        int k = 0;
        for (int i = 0; i < holes.length; i++) holes[i] = new int[]{deck.get(k++), deck.get(k++)};
        List<Integer> in = new ArrayList<>();
        for (int i = 0; i < looks.size(); i++) in.add(i);
        List<Integer> board = new ArrayList<>(deck.subList(k, k + 5));
        org.bukkit.scheduler.BukkitScheduler sch = Bukkit.getScheduler();
        t.deal(in);
        sch.runTaskLater(plugin, () -> {
            for (int i = 0; i < looks.size(); i++) {
                t.theirCards(i, holes[i], true, false);
                t.tag(i, looks.get(i).name(), looks.get(i).color(), 1000, i % 3 == 0 ? "call 20" : "", i == 1, false);
            }
            t.pot(220);
            int[] stacks = new int[looks.size()], bets = new int[looks.size()];
            for (int i = 0; i < stacks.length; i++) {
                stacks[i] = 400 + i * 230;
                bets[i] = i % 3 == 0 ? 20 : 0;
            }
            t.chips(stacks, bets);
            t.buttons(0, 1, 2);
        }, 30L);
        sch.runTaskLater(plugin, () -> t.board(board.subList(0, 3)), 60L);
        sch.runTaskLater(plugin, () -> t.board(board.subList(0, 4)), 80L);
        sch.runTaskLater(plugin, () -> {
            t.board(board);
            for (int i = 0; i < looks.size(); i++) t.theirCards(i, holes[i], i % 2 == 0, true);
            for (int i = 0; i < looks.size(); i += 2) t.showHand(i, holes[i]);
        }, 100L);
        sch.runTaskLater(plugin, () -> {
            t.collect(0, 900, true);
            t.pot(0);
        }, 120L);
        sch.runTaskLater(plugin, () -> {
            plugin.getLogger().info("tabletest: " + t.props.size() + " props, " + t.bodies.size() + " seats, "
                    + t.boardCards.size() + " board cards");
            t.remove();
        }, 200L);
    }

    static boolean seated(Player p) {
        return BY_PLAYER.containsKey(p.getUniqueId());
    }

    // ================================================================ geometry

    /** The outward direction at a place (square to the table's edge there). */
    private Vector normal(int slot) {
        double t = phi[Math.floorMod(slot, places)];
        double a = A + SEAT_OUT, b = B + SEAT_OUT;
        return u.clone().multiply(Math.sin(t) / a).add(n0.clone().multiply(Math.cos(t) / b)).normalize();
    }

    /** That outward direction as an angle in the world (x, z), like the old round table's. */
    private double angle(int slot) {
        Vector n = normal(slot);
        return Math.atan2(n.getZ(), n.getX());
    }

    /** A spot at a place: r = R is the seat ring, less is in towards the felt, more is out. */
    private Location place(int slot, double r, double up) {
        double t = phi[Math.floorMod(slot, places)];
        double a = A + SEAT_OUT, b = B + SEAT_OUT;
        Vector at = u.clone().multiply(a * Math.sin(t)).add(n0.clone().multiply(b * Math.cos(t)))
                .add(normal(slot).multiply(r - R));
        Location l = center.clone().add(at).add(0, up, 0);
        l.setDirection(normal(slot).multiply(-1));
        l.setPitch(0);
        return l;
    }

    /** Along the table's edge at a place, to the right of whoever sits there. */
    private Vector tangent(int slot) {
        Vector n = normal(slot);
        return new Vector(n.getZ(), 0, -n.getX());
    }

    /** The direction "to your right" while you look at the middle of the table. */
    private Vector right() {
        double dx = -Math.cos(theta0), dz = -Math.sin(theta0);
        return new Vector(-dz, 0, dx);
    }

    // ================================================================ building it

    private void buildTable() {
        float yawU = (float) Math.toDegrees(Math.atan2(u.getZ(), u.getX()));
        double half = A - B; // the straight middle part, each way from the centre
        Material legMat = hell ? Material.POLISHED_BLACKSTONE : Material.DARK_OAK_LOG;
        Material trimMat = hell ? Material.CRIMSON_PLANKS : Material.DARK_OAK_PLANKS;
        Material feltMat = hell ? Material.RED_WOOL : Material.GREEN_WOOL;
        Material railMat = hell ? Material.NETHER_BRICKS : Material.BLACK_WOOL;
        // two pedestals under the ends
        for (int side : new int[]{-1, 1}) {
            Location foot = center.clone().add(u.clone().multiply(side * half * 0.7));
            block(foot, legMat.createBlockData(), 0.35f, (float) (TOP - 0.06), 0.35f, yawU);
            block(foot, trimMat.createBlockData(), 0.8f, 0.08f, 0.5f, yawU);
        }
        // a stadium top (a long middle and round ends): a wooden/stone rail round felt
        float rim = 0.14f;
        for (int layer = 0; layer < 2; layer++) {
            boolean felt = layer == 1;
            BlockData data = (felt ? feltMat : trimMat).createBlockData();
            float grow = felt ? 0 : rim;
            Location y = center.clone().add(0, felt ? TOP : TOP - 0.1, 0);
            float sy = felt ? 0.02f : 0.1f;
            float w2 = (float) (2 * B) + 2 * grow;
            block(y.clone(), data, (float) (2 * half), sy, w2, yawU);
            for (int side : new int[]{-1, 1}) {
                Location end = y.clone().add(u.clone().multiply(side * half));
                for (int deg : new int[]{0, 30, 60}) block(end, data, w2 * 0.966f, sy, w2 * 0.966f, yawU + deg);
            }
        }
        // the rail is a little higher than the felt, like a padded edge
        for (int side : new int[]{-1, 1}) {
            Location edge = center.clone().add(n0.clone().multiply(side * (B + rim / 2))).add(0, TOP, 0);
            block(edge, railMat.createBlockData(), (float) (2 * half), 0.05f, rim, yawU);
        }
        // chairs (not at the dealer's spot)
        for (int slot = 0; slot < places; slot++) {
            if (slot == dealerPlace) continue;
            Location c = place(slot, R, 0);
            block(c, trimMat.createBlockData(), 0.55f, 0.42f, 0.55f, (float) Math.toDegrees(angle(slot)));
            Location back = place(slot, R + 0.28, 0.42);
            block(back, trimMat.createBlockData(), 0.55f, 0.55f, 0.08f, (float) Math.toDegrees(angle(slot)) + 90);
        }
        potTag = text(center.clone().add(0, TOP + 0.55, 0), Component.empty());
    }

    private BlockDisplay block(Location at, BlockData data, float sx, float sy, float sz, float yawDeg) {
        Location l = at.clone();
        l.setYaw(0);
        l.setPitch(0);
        BlockDisplay d = w.spawn(l, BlockDisplay.class, b -> {
            b.setBlock(data);
            Quaternionf q = new Quaternionf().rotateY((float) Math.toRadians(-yawDeg));
            Vector3f off = q.transform(new Vector3f(-sx / 2, 0, -sz / 2));
            b.setTransformation(new Transformation(off, q, new Vector3f(sx, sy, sz), new Quaternionf()));
        });
        own(d);
        return d;
    }

    private TextDisplay text(Location at, Component c) {
        TextDisplay t = w.spawn(at, TextDisplay.class, d -> {
            d.text(c);
            d.setBillboard(Display.Billboard.CENTER);
            d.setBackgroundColor(Color.fromARGB(110, 0, 0, 0));
            d.setShadowed(true);
            d.setAlignment(TextDisplay.TextAlignment.CENTER);
        });
        own(t);
        return t;
    }

    private void own(Entity e) {
        NpcBody.markOwned(e, "cash:" + pid);
        props.add(e);
    }

    private void seatEveryone(Player p) {
        for (SeatLook look : looks) {
            Location c = place(look.slot(), R, 0.5);
            if (look.human() && p != null) {
                bodies.add(null);
                vexes.add(null);
                sitIn(bodies.size() - 1, p);
            } else if (look.vex()) {
                bodies.add(null);
                Location vl = place(look.slot(), R, 0.95);
                Vex v = w.spawn(vl, Vex.class, x -> {
                    x.setAI(false);
                    x.setGravity(false);
                    x.setInvulnerable(true);
                    x.setSilent(true);
                    x.setRemoveWhenFarAway(false);
                    x.setCollidable(false);
                    x.setCharging(false);
                    x.customName(Component.text(look.name(), look.color()));
                    x.setCustomNameVisible(false);
                    x.getEquipment().setItemInMainHandDropChance(0);
                    x.getEquipment().setItemInOffHandDropChance(0);
                });
                own(v);
                vexes.add(v);
            } else {
                NpcBody b = NpcBody.sitter(c, 0.0, "cash:" + pid, Component.text(look.name(), look.color()), look.skin());
                b.skin().setCustomNameVisible(false);
                bodies.add(b);
                vexes.add(null);
            }
            tags.add(text(place(look.slot(), R, 2.15), Component.text(look.name(), look.color())));
        }
        // the dealer stands at the head of the table
        Location d = place(dealerPlace, R - 0.15, 0);
        String name = plugin.getConfig().getString("poker.cash.dealer.name", "Jynxzi") + (hell ? " (Hell)" : "");
        dealer = w.spawn(d, Mannequin.class, m -> {
            m.customName(Component.text(name, hell ? NamedTextColor.RED : NamedTextColor.GOLD)
                    .append(Component.text(" (dealer)", NamedTextColor.GRAY)));
            m.setCustomNameVisible(true);
            m.setDescription(null);
            m.setImmovable(true);
            m.setGravity(false);
            m.setSilent(true);
            m.setInvulnerable(true);
            m.setCollidable(false);
            var profile = NpcBody.Skin.of(plugin.getConfig().getString("poker.cash.dealer.skin", ""), "dealer").profile();
            if (profile != null) m.setProfile(profile);
            m.getEquipment().setItemInMainHand(back());
        });
        own(dealer);
        w.playSound(center, Sound.BLOCK_WOOD_PLACE, 1f, 0.8f);
        w.spawnParticle(hell ? Particle.SOUL_FIRE_FLAME : Particle.HAPPY_VILLAGER, center.clone().add(0, TOP + 0.3, 0), 30, 1.2, 0.2, 1.2, 0.02);
    }

    // ================================================================ players coming and going

    /** Puts a player in a seat's chair (the seat's bot body is already gone or never was). */
    private void sitIn(int seatIndex, Player p) {
        Location c = place(looks.get(seatIndex).slot(), R, 0.5);
        ItemDisplay chair = w.spawn(c, ItemDisplay.class, d -> d.setRotation(c.getYaw(), 0));
        own(chair);
        chairs.put(p.getUniqueId(), chair);
        seatOf.put(p.getUniqueId(), seatIndex);
        BY_PLAYER.put(p.getUniqueId(), this);
        Location eye = c.clone();
        eye.setY(center.getY());
        p.teleport(eye);
        chair.addPassenger(p);
    }

    /** Another player takes over a bot's seat: the bot gets up, they sit down with their hands emptied. */
    void seatPlayer(int seatIndex, Player p, SeatLook look) {
        if (removed) return;
        NpcBody b = bodies.get(seatIndex);
        Location at = place(looks.get(seatIndex).slot(), R, 1);
        if (b != null) b.remove();
        bodies.set(seatIndex, null);
        looks.set(seatIndex, look);
        w.spawnParticle(Particle.POOF, at, 20, 0.3, 0.5, 0.3, 0.02);
        stashHands(p);
        sitIn(seatIndex, p);
        if (seatIndex < tags.size()) tags.get(seatIndex).text(Component.text(look.name(), look.color()));
        w.playSound(at, Sound.BLOCK_WOOD_PLACE, 1f, 1.1f);
    }

    /** A player leaves the table but the game goes on: their hands back, a bot back in the chair. */
    void unseatPlayer(UUID id, SeatLook bot) {
        Integer i = seatOf.remove(id);
        BY_PLAYER.remove(id, this);
        ItemDisplay chair = chairs.remove(id);
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            standingUp.add(id);
            if (chair != null) chair.removePassenger(p);
            standingUp.remove(id);
            restoreHands(plugin, p);
        }
        if (chair != null) {
            chair.remove();
            props.remove(chair);
        }
        if (removed || i == null) return;
        looks.set(i, bot);
        Location c = place(bot.slot(), R, 0.5);
        NpcBody b = NpcBody.sitter(c, 0.0, "cash:" + pid, Component.text(bot.name(), bot.color()), bot.skin());
        b.skin().setCustomNameVisible(false);
        bodies.set(i, b);
        if (i < tags.size()) tags.get(i).text(Component.text(bot.name(), bot.color()));
        w.spawnParticle(Particle.POOF, c.clone().add(0, 0.5, 0), 20, 0.3, 0.5, 0.3, 0.02);
    }

    UUID tableId() {
        return pid;
    }

    Location center() {
        return center;
    }

    /** The table a piece of scenery belongs to ("cash:<id>" on every entity it spawned). */
    static TableScene ofEntity(Entity e) {
        String owner = NpcBody.ownerOf(e);
        if (owner == null || !owner.startsWith("cash:")) return null;
        for (TableScene t : new java.util.HashSet<>(BY_PLAYER.values())) {
            if (!t.removed && owner.equals("cash:" + t.pid)) return t;
        }
        return null;
    }

    private List<Player> seatedPlayers() {
        List<Player> l = new ArrayList<>();
        for (UUID id : seatOf.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) l.add(p);
        }
        return l;
    }

    private Player playerAt(int seatIndex) {
        for (Map.Entry<UUID, Integer> e : seatOf.entrySet()) {
            if (e.getValue() == seatIndex) return Bukkit.getPlayer(e.getKey());
        }
        return null;
    }

    // ================================================================ cards

    static List<String> cardNames() {
        List<String> l = new ArrayList<>();
        for (char s : SUITS.toCharArray()) for (char r : RANKS.toCharArray()) l.add(("" + r).toLowerCase() + s);
        l.add("back");
        return l;
    }

    private static NamespacedKey cardKey() {
        return new NamespacedKey(FriendNPCsPlugin.get(), "card");
    }

    static boolean isCard(ItemStack s) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(cardKey(), PersistentDataType.BYTE);
    }

    static ItemStack card(int c) {
        char r = RANKS.charAt(c / 4);
        String rank = r == 'T' ? "10" : String.valueOf(r);
        return cardItem(("" + r).toLowerCase() + SUITS.charAt(c % 4),
                Component.text(rank + SUIT_SYMBOLS[c % 4], SUIT_COLORS[c % 4]));
    }

    static ItemStack back() {
        return cardItem("back", Component.text("Card", NamedTextColor.GRAY));
    }

    private static ItemStack cardItem(String code, Component name) {
        ItemStack s = new ItemStack(Material.PAPER);
        ItemMeta m = s.getItemMeta();
        m.setItemModel(new NamespacedKey("friendnpcs", "card_" + code));
        m.customName(name.decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        m.getPersistentDataContainer().set(cardKey(), PersistentDataType.BYTE, (byte) 1);
        m.setMaxStackSize(1);
        s.setItemMeta(m);
        return s;
    }

    /** Your cards, in your hands: first card right hand, second card left hand (null = empty hands). */
    void yourCards(UUID who, int[] hole) {
        Player p = Bukkit.getPlayer(who);
        if (p == null || !seatOf.containsKey(who)) return;
        PlayerInventory inv = p.getInventory();
        inv.setItem(inv.getHeldItemSlot(), hole == null ? null : card(hole[0]));
        inv.setItemInOffHand(hole == null ? null : card(hole[1]));
        hideFromOthers(p);
    }

    /**
     * Everyone else sees the backs of a player's cards: the real ones are only in their own hands.
     * The server resends real equipment now and then (item changes, someone walking into view), so
     * this runs every couple of ticks while the table is up.
     */
    private void hideFromOthers(Player holder) {
        PlayerInventory inv = holder.getInventory();
        boolean main = isCard(inv.getItemInMainHand()), off = isCard(inv.getItemInOffHand());
        if (!main && !off) return;
        ItemStack back = back();
        for (Player o : w.getPlayers()) {
            if (o.equals(holder) || o.getLocation().distanceSquared(holder.getLocation()) > 96 * 96) continue;
            if (main) o.sendEquipmentChange(holder, org.bukkit.inventory.EquipmentSlot.HAND, back);
            if (off) o.sendEquipmentChange(holder, org.bukkit.inventory.EquipmentSlot.OFF_HAND, back);
        }
    }

    private org.bukkit.scheduler.BukkitTask hider;

    private void startHiding() {
        hider = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (removed) return;
            for (Player p : seatedPlayers()) hideFromOthers(p);
        }, 2L, 2L);
    }

    /** A bot's hands: face down, face up, or nothing (folded). */
    void theirCards(int seatIndex, int[] hole, boolean inHand, boolean faceUp) {
        if (seatIndex < vexes.size() && vexes.get(seatIndex) != null && vexes.get(seatIndex).isValid()) {
            var veq = vexes.get(seatIndex).getEquipment();
            if (!inHand) {
                veq.setItemInMainHand(null);
                veq.setItemInOffHand(null);
            } else if (faceUp) {
                veq.setItemInMainHand(card(hole[0]));
                veq.setItemInOffHand(card(hole[1]));
            } else {
                veq.setItemInMainHand(back());
                veq.setItemInOffHand(back());
            }
            return;
        }
        NpcBody b = bodies.get(seatIndex);
        if (b == null || !b.isValid()) return;
        var eq = b.skin().getEquipment();
        if (!inHand) {
            eq.setItemInMainHand(null);
            eq.setItemInOffHand(null);
        } else if (faceUp) {
            eq.setItemInMainHand(card(hole[0]));
            eq.setItemInOffHand(card(hole[1]));
        } else {
            eq.setItemInMainHand(back());
            eq.setItemInOffHand(back());
        }
    }

    /** The board, lying on the felt the right way up for you. */
    void board(List<Integer> cards) {
        boardNow = new ArrayList<>(cards);
        refreshPotTag();
        if (cards.size() < boardCards.size()) {
            for (ItemDisplay d : boardCards) {
                d.remove();
                props.remove(d);
            }
            boardCards.clear();
        }
        float ph = (float) Math.atan2(Math.cos(theta0), Math.sin(theta0));
        Quaternionf flat = new Quaternionf().rotateY(ph).rotateX((float) (-Math.PI / 2));
        Vector rt = right();
        for (int k = boardCards.size(); k < cards.size(); k++) {
            Location at = center.clone().add(rt.clone().multiply((k - 2) * 0.4)).add(0, TOP + 0.07, 0);
            int c = cards.get(k);
            ItemDisplay d = w.spawn(at, ItemDisplay.class, x -> {
                x.setItemStack(card(c));
                x.setTransformation(new Transformation(new Vector3f(), flat, new Vector3f(0.5f, 0.5f, 0.5f), new Quaternionf()));
            });
            own(d);
            boardCards.add(d);
            w.spawnParticle(Particle.CRIT, at.clone().add(0, 0.1, 0), 4, 0.08, 0.02, 0.08, 0.02);
            if (k == cards.size() - 1) w.playSound(at, Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.3f);
        }
    }

    /** A hand turned face up on the felt in front of its seat (a showdown). Cleared at the next deal. */
    void showHand(int seatIndex, int[] hole) {
        if (removed || seatIndex >= looks.size()) return;
        double a = angle(looks.get(seatIndex).slot());
        float ph = (float) Math.atan2(Math.cos(a), Math.sin(a));
        Quaternionf flat = new Quaternionf().rotateY(ph).rotateX((float) (-Math.PI / 2));
        Location mid = place(looks.get(seatIndex).slot(), R - 0.9, TOP + 0.07);
        Vector side = tangent(looks.get(seatIndex).slot());
        for (int k = 0; k < 2; k++) {
            Location at = mid.clone().add(side.clone().multiply(k == 0 ? -0.15 : 0.15));
            int c = hole[k];
            ItemDisplay d = w.spawn(at, ItemDisplay.class, x -> {
                x.setItemStack(card(c));
                x.setTransformation(new Transformation(new Vector3f(), flat, new Vector3f(0.36f, 0.36f, 0.36f), new Quaternionf()));
            });
            own(d);
            shownCards.add(d);
        }
        w.playSound(mid, Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.1f);
    }

    private void clearShown() {
        for (ItemDisplay d : shownCards) {
            d.remove();
            props.remove(d);
        }
        shownCards.clear();
    }

    // ---------------------------------------------------------------- chips on the felt

    // a chip is an emerald: black 50s, blue 10s, red 5s, white 1s
    private static final Material[] CHIP_COLORS = {Material.BLACK_CONCRETE, Material.BLUE_CONCRETE,
            Material.RED_CONCRETE, Material.WHITE_CONCRETE};
    private static final int[] CHIP_VALUES = {50, 10, 5, 1};
    private static final float CHIP_H = 0.016f, CHIP_W = 0.1f;
    private final Map<Integer, BlockDisplay[]> stackChips = new HashMap<>();
    private final Map<Integer, BlockDisplay[]> betChips = new HashMap<>();
    private final Map<Integer, String> chipsShown = new HashMap<>();

    /** Each seat's stack as columns of chips in front of them, and what they've bet pushed out in front of that. */
    void chips(int[] stacks, int[] bets) {
        if (removed) return;
        for (int i = 0; i < looks.size() && i < stacks.length; i++) {
            String key = stacks[i] + "/" + bets[i];
            if (key.equals(chipsShown.get(i))) continue;
            chipsShown.put(i, key);
            int slot = looks.get(i).slot();
            Vector t = tangent(slot);
            // the stack: up to four columns (black 100s, green 25s, red 5s, white 1s), right of their cards
            BlockDisplay[] cols = stackChips.computeIfAbsent(i, k -> new BlockDisplay[4]);
            int left = stacks[i];
            for (int c = 0; c < 4; c++) {
                int n = Math.min(30, left / CHIP_VALUES[c]);
                left -= n * CHIP_VALUES[c];
                if (c == 0 && left >= 100) n = 30; // a monster stack still fits
                Location at = place(slot, R - 0.6 - (c / 2) * 0.12, TOP + 0.02).add(t.clone().multiply(0.16 + (c % 2) * 0.12));
                cols[c] = column(cols[c], at, CHIP_COLORS[c], n);
            }
            // the bet: two columns, pushed in towards the middle
            BlockDisplay[] bc = betChips.computeIfAbsent(i, k -> new BlockDisplay[2]);
            int b = bets[i];
            int big = Math.min(20, b / 10), small = Math.min(20, b - big * 10);
            Location bAt = place(slot, R - 1.12, TOP + 0.02).add(t.clone().multiply(-0.06));
            bc[0] = column(bc[0], bAt, Material.BLUE_CONCRETE, big);
            bc[1] = column(bc[1], bAt.clone().add(t.clone().multiply(0.12)), Material.WHITE_CONCRETE, small);
        }
    }

    /** A column of n chips (n = 0 hides it). */
    private BlockDisplay column(BlockDisplay d, Location at, Material m, int n) {
        float h = n * CHIP_H;
        Transformation tf = new Transformation(new Vector3f(-CHIP_W / 2, 0, -CHIP_W / 2), new Quaternionf(),
                new Vector3f(n == 0 ? 0 : CHIP_W, n == 0 ? 0 : h, n == 0 ? 0 : CHIP_W), new Quaternionf());
        if (d == null || !d.isValid()) {
            Location l = at.clone();
            l.setYaw(0);
            l.setPitch(0);
            d = w.spawn(l, BlockDisplay.class, x -> {
                x.setBlock(m.createBlockData());
                x.setInterpolationDuration(4);
                x.setTransformation(tf);
            });
            own(d);
        } else {
            d.setInterpolationDelay(0);
            d.setTransformation(tf);
        }
        return d;
    }

    private int dSeat = -1, sbSeat = -1, bbSeat = -1;
    private final Map<Integer, Object[]> lastTag = new HashMap<>();

    /** Who has the dealer button and the blinds this hand: shown as badges in their name tags. */
    void buttons(int dealerSeat, int sbSeat, int bbSeat) {
        if (removed) return;
        this.dSeat = dealerSeat;
        this.sbSeat = sbSeat;
        this.bbSeat = bbSeat;
        for (Map.Entry<Integer, Object[]> e : new ArrayList<>(lastTag.entrySet())) {
            Object[] a = e.getValue();
            tag(e.getKey(), (String) a[0], (TextColor) a[1], (Integer) a[2], (String) a[3], (Boolean) a[4], (Boolean) a[5]);
        }
    }

    /** The [D] [SB] [BB] badges for a seat's name tag, or nothing. */
    private Component badges(int seat) {
        var c = Component.text();
        boolean any = false;
        if (seat == dSeat) { c.append(badge("D", NamedTextColor.WHITE)); any = true; }
        if (seat == sbSeat) { if (any) c.append(Component.text(" ")); c.append(badge("SB", NamedTextColor.AQUA)); any = true; }
        if (seat == bbSeat) { if (any) c.append(Component.text(" ")); c.append(badge("BB", NamedTextColor.YELLOW)); any = true; }
        return any ? c.build() : null;
    }

    private static Component badge(String text, TextColor color) {
        return Component.text("[", color).append(Component.text(text, color)
                .decorate(net.kyori.adventure.text.format.TextDecoration.BOLD)).append(Component.text("]", color));
    }

    private List<Integer> boardNow = new ArrayList<>();
    private int potNow;

    void pot(int chips) {
        potNow = chips;
        refreshPotTag();
    }

    /** The board as text, floating over the middle: readable from any chair, not just looking down at the felt. */
    private void refreshPotTag() {
        if (potTag == null) return;
        var c = Component.text();
        if (!boardNow.isEmpty()) {
            for (int i = 0; i < boardNow.size(); i++) {
                if (i > 0) c.append(Component.text(" "));
                c.append(cardText(boardNow.get(i)));
            }
        }
        if (potNow > 0) {
            if (!boardNow.isEmpty()) c.append(Component.newline());
            c.append(Component.text("Pot " + potNow, NamedTextColor.GOLD));
        }
        potTag.text(c.build());
    }

    /** "[K♥]" in the card's suit colour. */
    static Component cardText(int c) {
        char r = RANKS.charAt(c / 4);
        String rank = r == 'T' ? "10" : String.valueOf(r);
        return Component.text("[" + rank + SUIT_SYMBOLS[c % 4] + "]", SUIT_COLORS[c % 4])
                .decorate(net.kyori.adventure.text.format.TextDecoration.BOLD);
    }

    /** A seat's tag: name (▶ when it's their turn), stack, and what they just did. */
    void tag(int seatIndex, String name, TextColor color, int stack, String last, boolean turn, boolean out) {
        if (seatIndex >= tags.size()) return;
        lastTag.put(seatIndex, new Object[]{name, color, stack, last, turn, out});
        Component line1 = Component.text((turn ? "▶ " : "") + name, turn ? NamedTextColor.YELLOW : out ? NamedTextColor.DARK_GRAY : color);
        Component line2 = Component.text(out ? "out" : stack + " \u25c6", NamedTextColor.GREEN);
        if (!last.isEmpty()) line2 = line2.append(Component.text("  " + last, NamedTextColor.YELLOW));
        Component badge = badges(seatIndex);
        Component all = line1.append(Component.newline()).append(line2);
        tags.get(seatIndex).text(badge == null ? all : badge.append(Component.newline()).append(all));
        NpcBody b = bodies.get(seatIndex);
        if (b != null && b.isValid()) b.skin().setGlowing(turn);
        if (seatIndex < vexes.size() && vexes.get(seatIndex) != null && vexes.get(seatIndex).isValid()) {
            Vex v = vexes.get(seatIndex);
            v.setGlowing(turn);
            v.setCharging(turn);
        }
    }

    // ================================================================ moments

    /** The dealer flicks two cards to everyone still in. */
    void deal(List<Integer> seatsIn) {
        clearShown();
        if (dealer == null || !dealer.isValid()) return;
        dealer.swingMainHand();
        Location from = dealer.getLocation().add(0, 1.1, 0);
        int n = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int s : seatsIn) {
                Location to = place(looks.get(s).slot(), R - 0.4, TOP + 0.25);
                long delay = 2L * n++;
                Bukkit.getScheduler().runTaskLater(plugin, () -> fling(from, to, back(), 5, 0.3f), delay);
            }
        }
    }

    private void fling(Location from, Location to, ItemStack item, int ticks, float scale) {
        if (removed) return;
        ItemDisplay d = w.spawn(from, ItemDisplay.class, x -> {
            x.setItemStack(item);
            x.setTeleportDuration(ticks);
            x.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf()));
        });
        NpcBody.markOwned(d, "cash:" + pid);
        Bukkit.getScheduler().runTaskLater(plugin, () -> d.teleport(to), 2L);
        Bukkit.getScheduler().runTaskLater(plugin, d::remove, ticks + 4L);
        w.playSound(from, Sound.ITEM_BOOK_PAGE_TURN, 0.6f, 1.6f);
    }

    /** Chips slide from the middle to the winner. You winning gets the full light show. */
    void collect(int seatIndex, int amount, boolean big) {
        SeatLook look = looks.get(seatIndex);
        Location to = place(look.slot(), R - 0.3, TOP + 0.4);
        Location from = center.clone().add(0, TOP + 0.2, 0);
        int chips = Math.max(3, Math.min(14, 4 + amount / 4));
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < chips; i++) {
            Location f = from.clone().add(r.nextDouble(-0.25, 0.25), r.nextDouble(0, 0.2), r.nextDouble(-0.25, 0.25));
            ItemStack chip = new ItemStack(i % 3 == 0 ? Material.EMERALD : Material.GOLD_NUGGET);
            Bukkit.getScheduler().runTaskLater(plugin, () -> fling(f, to, chip, 8, 0.35f), i);
        }
        Player p = look.human() ? playerAt(seatIndex) : null;
        if (p != null && amount <= 0) { // a chop or getting the uncalled bet back: no fireworks
            p.sendActionBar(Component.text("You get your own emeralds back. No profit.", NamedTextColor.GRAY));
            p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.6f, 0.9f);
            return;
        }
        if (p == null) {
            w.playSound(to, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.2f);
            return;
        }
        Location me = p.getLocation().add(0, 1.2, 0);
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, me, big ? 160 : 70, 0.6, 0.8, 0.6, 0.5);
        w.spawnParticle(Particle.HAPPY_VILLAGER, me, 30, 0.8, 0.8, 0.8);
        w.spawnParticle(Particle.WAX_ON, me, 40, 1.0, 1.0, 1.0, 0.2);
        p.playSound(me, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        if (big) p.playSound(me, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.3f);
        p.sendActionBar(amount > 0 ? Component.text("+" + amount + " emeralds", NamedTextColor.GOLD)
                : Component.text("You get your own emeralds back. No profit.", NamedTextColor.GRAY));
        // a spiral of sparkles up around you, and chimes going up the scale
        int turns = big ? 40 : 24;
        for (int t = 0; t < turns; t++) {
            int tt = t;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (removed) return;
                Location base = p.getLocation();
                for (int k = 0; k < 3; k++) {
                    double a = tt * 0.45 + k * Math.PI * 2 / 3;
                    Location s = base.clone().add(Math.cos(a) * 0.9, 0.2 + tt * 0.07, Math.sin(a) * 0.9);
                    w.spawnParticle(Particle.END_ROD, s, 1, 0, 0, 0, 0);
                    w.spawnParticle(Particle.FIREWORK, s, 1, 0.05, 0.05, 0.05, 0.01);
                }
                if (tt % 4 == 0) p.playSound(base, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.8f + tt * 0.03f);
            }, t);
        }
        if (big) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (removed) return;
                Location top = p.getLocation().add(0, 3.2, 0);
                w.spawnParticle(Particle.FIREWORK, top, 120, 0.2, 0.2, 0.2, 0.25);
                p.playSound(top, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 1f);
                p.playSound(top, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1f);
            }, turns);
        }
    }

    /** A line from the dealer (only you see it). */
    void dealerSays(String line) {
        if (dealer == null) return;
        for (Player p : seatedPlayers()) p.sendMessage(Component.text("<", NamedTextColor.GRAY).append(Component.text(
                plugin.getConfig().getString("poker.cash.dealer.name", "Jynxzi"), NamedTextColor.GOLD))
                .append(Component.text("> ", NamedTextColor.GRAY)).append(Component.text(line, NamedTextColor.WHITE)));
        dealer.swingMainHand();
    }

    // ================================================================ your hand items

    private void stashHands(Player p) {
        PlayerInventory inv = p.getInventory();
        int slot = inv.getHeldItemSlot();
        ItemStack main = inv.getItem(slot), off = inv.getItemInOffHand();
        DataStore d = plugin.data();
        String base = "poker.stash." + p.getUniqueId() + ".";
        d.set(base + "slot", slot);
        d.set(base + "main", encode(main));
        d.set(base + "off", encode(off));
        d.save();
        inv.setItem(slot, null);
        inv.setItemInOffHand(null);
    }

    /** Takes the cards out of a player's inventory and gives back what they were holding. */
    static void restoreHands(FriendNPCsPlugin plugin, Player p) {
        DataStore d = plugin.data();
        String base = "poker.stash." + p.getUniqueId() + ".";
        PlayerInventory inv = p.getInventory();
        ItemStack[] all = inv.getContents();
        for (int i = 0; i < all.length; i++) if (isCard(all[i])) inv.setItem(i, null);
        if (d.getString(base + "main", null) == null && d.getString(base + "off", null) == null) return;
        int slot = d.getInt(base + "slot", inv.getHeldItemSlot());
        ItemStack main = decode(d.getString(base + "main", "")), off = decode(d.getString(base + "off", ""));
        d.set("poker.stash." + p.getUniqueId(), null);
        d.save();
        if (main != null) {
            if (inv.getItem(slot) == null) inv.setItem(slot, main);
            else Friend.give(p, main);
        }
        if (off != null) {
            if (inv.getItemInOffHand().getType().isAir()) inv.setItemInOffHand(off);
            else Friend.give(p, off);
        }
    }

    private static String encode(ItemStack s) {
        return s == null || s.getType().isAir() ? "" : Base64.getEncoder().encodeToString(s.serializeAsBytes());
    }

    private static ItemStack decode(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return ItemStack.deserializeBytes(Base64.getDecoder().decode(s));
        } catch (Exception e) {
            return null;
        }
    }

    // ================================================================ taking it down

    void remove() {
        if (removed) return;
        removed = true;
        if (hider != null) hider.cancel();
        for (UUID id : new ArrayList<>(seatOf.keySet())) {
            BY_PLAYER.remove(id, this);
            Player p = Bukkit.getPlayer(id);
            ItemDisplay chair = chairs.get(id);
            if (p != null) {
                standingUp.add(id);
                if (chair != null) chair.removePassenger(p);
                standingUp.remove(id);
                restoreHands(plugin, p);
            }
        }
        seatOf.clear();
        chairs.clear();
        for (NpcBody b : bodies) if (b != null) b.remove();
        for (Entity e : props) {
            if (e.isValid()) e.remove();
        }
        w.spawnParticle(Particle.POOF, center.clone().add(0, 0.8, 0), 30, 1.2, 0.4, 1.2, 0.02);
        if (counted && --open <= 0) {
            open = 0;
            if (alex != null) alex.setAway(false);
        }
    }

    // ================================================================ keeping you at the table

    static Listener listener() {
        return new TableScene();
    }

    private TableScene() { // the listener
        plugin = null;
        alex = null;
        pid = null;
        w = null;
        center = null;
        theta0 = 0;
        looks = null;
        places = dealerPlace = 0;
        A = B = 0;
        phi = new double[0];
        u = n0 = new Vector();
        hell = false;
    }

    private static boolean at(Entity e) {
        return e instanceof Player p && seated(p);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (!at(e.getEntity())) return;
        TableScene t = BY_PLAYER.get(e.getEntity().getUniqueId());
        if (t != null && !t.removed && !t.standingUp.contains(e.getEntity().getUniqueId())
                && t.chairs.get(e.getEntity().getUniqueId()) == e.getDismounted()) {
            e.setCancelled(true);
            ((Player) e.getEntity()).sendActionBar(Component.text(
                    t.hell ? "Use 'Give up' in the menu to leave (counts as losing)."
                            : "Cash out between hands to leave the table.", NamedTextColor.YELLOW));
            CashTable.reopen((Player) e.getEntity());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent e) {
        if (seated(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (seated(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (seated(e.getPlayer()) || isCard(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (at(e.getWhoClicked()) || isCard(e.getCurrentItem()) || isCard(e.getCursor())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (at(e.getWhoClicked())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        if (!seated(e.getPlayer())) return;
        e.setCancelled(true);
        CashTable.reopen(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (!seated(e.getPlayer())) {
            // right-click someone at a table you're not at: ask to sit in
            TableScene t = ofEntity(e.getRightClicked());
            if (t == null) return;
            e.setCancelled(true);
            if (t.hell) {
                e.getPlayer().sendMessage(Component.text("You can't sit in on a Bet Your Life game.", NamedTextColor.RED));
                return;
            }
            if (e.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) CashTable.requestJoin(e.getPlayer(), t.pid);
            return;
        }
        e.setCancelled(true);
        CashTable.reopen(e.getPlayer());
    }

    /** Nothing hurts you at the poker table. */
    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (at(e.getEntity()) && e.getCause() != EntityDamageEvent.DamageCause.VOID
                && e.getCause() != EntityDamageEvent.DamageCause.KILL) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(TableScene::isCard);
    }

    /** Back from a crash mid-game: cards out, your own items back. */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        FriendNPCsPlugin pl = FriendNPCsPlugin.get();
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (p.isOnline() && !seated(p)) restoreHands(pl, p);
        }, 20L);
    }
}
