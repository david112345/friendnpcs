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
    private static final double R = 2.3, TOP = 0.82;
    private static final Map<UUID, TableScene> BY_PLAYER = new HashMap<>();
    private static int open;

    /** What a seat looks like: who sits there and in which of the 12 places round the table. */
    record SeatLook(String name, NpcBody.Skin skin, TextColor color, int slot, boolean human) {
    }

    private final FriendNPCsPlugin plugin;
    private final Friend alex;
    private final UUID pid;
    private final World w;
    private final Location center;
    private final double theta0;
    private final List<SeatLook> looks;
    private final List<Entity> props = new ArrayList<>();
    private final List<NpcBody> bodies = new ArrayList<>(); // index = seat (null for you)
    private final List<TextDisplay> tags = new ArrayList<>();
    private final List<ItemDisplay> boardCards = new ArrayList<>();
    private Mannequin dealer;
    private TextDisplay potTag;
    private ItemDisplay seat; // what you sit on
    private boolean removed, counted;

    private TableScene(FriendNPCsPlugin plugin, Friend alex, UUID pid, Location at, List<SeatLook> looks) {
        this.plugin = plugin;
        this.alex = alex;
        this.pid = pid;
        this.w = at.getWorld();
        this.looks = looks;
        Vector fwd = at.getDirection().setY(0);
        if (fwd.lengthSquared() < 1e-4) fwd = new Vector(0, 0, 1);
        fwd.normalize();
        this.center = at.clone().add(fwd.clone().multiply(R));
        this.center.setY(at.getBlockY());
        this.theta0 = Math.atan2(-fwd.getZ(), -fwd.getX()); // where you are, seen from the middle
    }

    static TableScene build(FriendNPCsPlugin plugin, Friend alex, Player p, List<SeatLook> looks) {
        TableScene t = new TableScene(plugin, alex, p.getUniqueId(), p.getLocation(), looks);
        BY_PLAYER.put(p.getUniqueId(), t);
        t.counted = true;
        if (open++ == 0 && alex != null) alex.setAway(true); // he's at the table now
        t.stashHands(p);
        t.buildTable();
        t.seatEveryone(p);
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
        }, 30L);
        sch.runTaskLater(plugin, () -> t.board(board.subList(0, 3)), 60L);
        sch.runTaskLater(plugin, () -> t.board(board.subList(0, 4)), 80L);
        sch.runTaskLater(plugin, () -> {
            t.board(board);
            for (int i = 0; i < looks.size(); i++) t.theirCards(i, holes[i], i % 2 == 0, true);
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

    private double angle(int slot) {
        return theta0 + slot * Math.PI * 2 / 12;
    }

    private Location place(int slot, double r, double up) {
        double a = angle(slot);
        Location l = center.clone().add(Math.cos(a) * r, up, Math.sin(a) * r);
        Vector toMid = center.toVector().subtract(l.toVector()).setY(0);
        if (toMid.lengthSquared() > 1e-4) l.setDirection(toMid);
        l.setPitch(0);
        return l;
    }

    /** The direction "to your right" while you look at the middle of the table. */
    private Vector right() {
        double dx = -Math.cos(theta0), dz = -Math.sin(theta0);
        return new Vector(-dz, 0, dx);
    }

    // ================================================================ building it

    private void buildTable() {
        float yaw0 = (float) Math.toDegrees(theta0);
        // legs and a pedestal
        block(center.clone(), Material.DARK_OAK_LOG.createBlockData(), 0.45f, (float) (TOP - 0.06), 0.45f, 0);
        block(center.clone(), Material.DARK_OAK_PLANKS.createBlockData(), 1.1f, 0.08f, 1.1f, 45);
        // an octagon top: two squares, one turned 45 degrees. Wood rim, green felt.
        for (int a : new int[]{0, 45}) {
            block(center.clone().add(0, TOP - 0.1, 0), Material.DARK_OAK_PLANKS.createBlockData(), 3.25f, 0.1f, 3.25f, a + yaw0);
            block(center.clone().add(0, TOP, 0), Material.GREEN_WOOL.createBlockData(), 2.95f, 0.02f, 2.95f, a + yaw0);
        }
        // chairs (not at the dealer's spot)
        for (int slot = 0; slot < 12; slot++) {
            if (slot == 6) continue;
            Location c = place(slot, R, 0);
            block(c, Material.DARK_OAK_PLANKS.createBlockData(), 0.55f, 0.42f, 0.55f, (float) Math.toDegrees(angle(slot)));
            Location back = place(slot, R + 0.28, 0.42);
            block(back, Material.DARK_OAK_PLANKS.createBlockData(), 0.55f, 0.55f, 0.08f, (float) Math.toDegrees(angle(slot)) + 90);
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
                seat = w.spawn(c, ItemDisplay.class, d -> d.setRotation(c.getYaw(), 0));
                own(seat);
                Location eye = c.clone();
                eye.setY(center.getY());
                p.teleport(eye);
                seat.addPassenger(p);
            } else {
                NpcBody b = NpcBody.sitter(c, 0.0, "cash:" + pid, Component.text(look.name(), look.color()), look.skin());
                b.skin().setCustomNameVisible(false);
                bodies.add(b);
            }
            tags.add(text(place(look.slot(), R, 2.15), Component.text(look.name(), look.color())));
        }
        // the dealer stands at the head of the table
        Location d = place(6, R - 0.15, 0);
        String name = plugin.getConfig().getString("poker.cash.dealer.name", "Jynxzi");
        dealer = w.spawn(d, Mannequin.class, m -> {
            m.customName(Component.text(name, NamedTextColor.GOLD).append(Component.text(" (dealer)", NamedTextColor.GRAY)));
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
        w.spawnParticle(Particle.HAPPY_VILLAGER, center.clone().add(0, TOP + 0.3, 0), 30, 1.2, 0.2, 1.2);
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
    void yourCards(int[] hole) {
        Player p = Bukkit.getPlayer(pid);
        if (p == null) return;
        PlayerInventory inv = p.getInventory();
        inv.setItem(inv.getHeldItemSlot(), hole == null ? null : card(hole[0]));
        inv.setItemInOffHand(hole == null ? null : card(hole[1]));
    }

    /** A bot's hands: face down, face up, or nothing (folded). */
    void theirCards(int seatIndex, int[] hole, boolean inHand, boolean faceUp) {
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
        if (cards.size() < boardCards.size()) {
            for (ItemDisplay d : boardCards) {
                d.remove();
                props.remove(d);
            }
            boardCards.clear();
        }
        float phi = (float) Math.atan2(Math.cos(theta0), Math.sin(theta0));
        Quaternionf flat = new Quaternionf().rotateY(phi).rotateX((float) (-Math.PI / 2));
        Vector rt = right();
        for (int k = boardCards.size(); k < cards.size(); k++) {
            Location at = center.clone().add(rt.clone().multiply((k - 2) * 0.34)).add(0, TOP + 0.03, 0);
            int c = cards.get(k);
            ItemDisplay d = w.spawn(at, ItemDisplay.class, x -> {
                x.setItemStack(card(c));
                x.setTransformation(new Transformation(new Vector3f(), flat, new Vector3f(0.42f, 0.42f, 0.42f), new Quaternionf()));
            });
            own(d);
            boardCards.add(d);
            w.spawnParticle(Particle.CRIT, at.clone().add(0, 0.1, 0), 4, 0.08, 0.02, 0.08, 0.02);
            if (k == cards.size() - 1) w.playSound(at, Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.3f);
        }
    }

    void pot(int chips) {
        if (potTag == null) return;
        potTag.text(chips <= 0 ? Component.empty() : Component.text("Pot " + chips, NamedTextColor.GOLD));
    }

    /** A seat's tag: name (▶ when it's their turn), stack, and what they just did. */
    void tag(int seatIndex, String name, TextColor color, int stack, String last, boolean turn, boolean out) {
        if (seatIndex >= tags.size()) return;
        Component line1 = Component.text((turn ? "▶ " : "") + name, turn ? NamedTextColor.YELLOW : out ? NamedTextColor.DARK_GRAY : color);
        Component line2 = Component.text(out ? "out" : stack + " chips", NamedTextColor.GOLD);
        if (!last.isEmpty()) line2 = line2.append(Component.text("  " + last, NamedTextColor.YELLOW));
        tags.get(seatIndex).text(line1.append(Component.newline()).append(line2));
        NpcBody b = bodies.get(seatIndex);
        if (b != null && b.isValid()) b.skin().setGlowing(turn);
    }

    // ================================================================ moments

    /** The dealer flicks two cards to everyone still in. */
    void deal(List<Integer> seatsIn) {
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
        int chips = Math.min(14, 4 + amount / 60);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < chips; i++) {
            Location f = from.clone().add(r.nextDouble(-0.25, 0.25), r.nextDouble(0, 0.2), r.nextDouble(-0.25, 0.25));
            ItemStack chip = new ItemStack(i % 3 == 0 ? Material.EMERALD : Material.GOLD_NUGGET);
            Bukkit.getScheduler().runTaskLater(plugin, () -> fling(f, to, chip, 8, 0.35f), i);
        }
        if (!look.human()) {
            w.playSound(to, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.2f);
            return;
        }
        Player p = Bukkit.getPlayer(pid);
        if (p == null) return;
        Location me = p.getLocation().add(0, 1.2, 0);
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, me, big ? 160 : 70, 0.6, 0.8, 0.6, 0.5);
        w.spawnParticle(Particle.HAPPY_VILLAGER, me, 30, 0.8, 0.8, 0.8);
        w.spawnParticle(Particle.WAX_ON, me, 40, 1.0, 1.0, 1.0, 0.2);
        p.playSound(me, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        if (big) p.playSound(me, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.3f);
        p.sendActionBar(Component.text("+" + amount + " chips", NamedTextColor.GOLD));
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
        Player p = Bukkit.getPlayer(pid);
        if (p == null || dealer == null) return;
        p.sendMessage(Component.text("<", NamedTextColor.GRAY).append(Component.text(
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
        String base = "poker.stash." + pid + ".";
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
        BY_PLAYER.remove(pid, this);
        Player p = Bukkit.getPlayer(pid);
        if (p != null) {
            if (seat != null) seat.removePassenger(p);
            restoreHands(plugin, p);
        }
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
    }

    private static boolean at(Entity e) {
        return e instanceof Player p && seated(p);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDismount(EntityDismountEvent e) {
        if (!at(e.getEntity())) return;
        TableScene t = BY_PLAYER.get(e.getEntity().getUniqueId());
        if (t != null && !t.removed && e.getDismounted() == t.seat) {
            e.setCancelled(true);
            ((Player) e.getEntity()).sendActionBar(Component.text("Cash out between hands to leave the table.", NamedTextColor.YELLOW));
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
        if (!seated(e.getPlayer())) return;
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
