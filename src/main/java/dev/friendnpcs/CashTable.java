package dev.friendnpcs;

import dev.friendnpcs.friends.Alex;
import dev.friendnpcs.friends.Friend;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * The cash game: no-limit Hold'em for emeralds at a full table, you against Alex and six of his girls.
 * Unlocks once you've played Alex for his keys.
 *
 * Nobody here cheats. Every bot only knows its own two cards, the board and what people did. They
 * work out their odds by simulating the rest of the hand against the hands everyone's betting says
 * they're likely to have, and Alex keeps notes on how you play (how often you raise, bluff, fold to
 * a bet) from game to game and plays against that. The girls are a bit sloppier than him.
 *
 * Chips are worth emeralds at the buy-in rate. Cash out between hands. The bots rebuy when they bust.
 */
public final class CashTable implements Listener {

    private static final Map<UUID, CashTable> TABLES = new HashMap<>();   // every seated player -> their table
    private static final Map<UUID, CashTable> PENDING = new HashMap<>();  // paid in, sitting down next hand
    private static final Key UNIFORM = Key.key("minecraft", "uniform"); // fixed-width font: lets the table line up

    // ---------------------------------------------------------------- seats

    static final class Seat {
        final String name;
        final boolean human, alex;
        final double skill;
        int stack, bet, committed;
        boolean folded, allIn, acted, out;
        final int[] hole = new int[2];
        String last = "";
        int pfAction;          // 0 nothing yet / checked, 1 called, 2 raised (before the flop)
        int aggr;              // streets they bet or raised on after the flop
        int aggrStreet = -1;
        UUID pid;              // the player in this seat (null for a bot)
        Stats stats;           // what Alex has noticed about them
        String cardsKey = "";  // the cards last put in their hands
        boolean pfCounted, ready;
        int buyIn;             // emeralds they put in (for the +/- when they cash out)
        Style style = Style.TAG; // how a bot plays
        double tilt;           // 0 calm .. 1 steaming, after losing big pots
        int handStart;         // stack when the hand began


        Seat(String name, boolean human, boolean alex, double skill, int stack) {
            this.name = name;
            this.human = human;
            this.alex = alex;
            this.skill = skill;
            this.stack = stack;
        }

        boolean inHand() {
            return !out && !folded;
        }
    }

    /**
     * How a bot plays. Real tables are full of people who play too many hands and call too much;
     * only some of them are any good.
     */
    enum Style {
        //       vpip  pfr  sticky bluff passive noise
        TAG     (0.22, 0.17, 0.00, 1.0, 0.10, 0.00, "plays it straight"),
        LAG     (0.29, 0.22, 0.01, 1.35, 0.05, 0.01, "aggressive"),
        STATION (0.34, 0.09, 0.07, 0.4, 0.60, 0.02, "calls too much"),
        FISH    (0.40, 0.13, 0.05, 0.7, 0.45, 0.04, "plays too many hands"),
        NIT     (0.15, 0.12, -0.03, 0.35, 0.25, 0.00, "only plays aces"),
        MANIAC  (0.42, 0.31, 0.02, 1.8, 0.00, 0.03, "raises too much"),
        SOLVER  (0.28, 0.24, 0.00, 1.0, 0.00, 0.00, "plays GTO");

        final double vpip, pfr, sticky, bluff, passive, noise;
        final String blurb;

        Style(double vpip, double pfr, double sticky, double bluff, double passive, double noise, String blurb) {
            this.vpip = vpip;
            this.pfr = pfr;
            this.sticky = sticky;
            this.bluff = bluff;
            this.passive = passive;
            this.noise = noise;
            this.blurb = blurb;
        }
    }

    private static final int[][] LIFE_BLINDS = {{1, 2}, {2, 4}, {3, 6}, {5, 10}, {8, 16}, {12, 24}, {20, 40}, {30, 60}};

    /** How the human plays, remembered between games. */
    static final class Stats {
        int pfHands, pfRaise, pfCall, faced, foldToBet, chances, bets, sdAggr, sdBluff;

        double raiseRate() { return (pfRaise + 1.0) / (pfHands + 5.0); }
        double vpip() { return (pfRaise + pfCall + 2.0) / (pfHands + 5.0); }
        double aggression() { return (bets + 2.0) / (chances + 5.0); }
        double bluffRate() { return (sdBluff + 1.0) / (sdAggr + 5.0); }
        double foldRate() { return (foldToBet + 2.0) / (faced + 5.0); }

        private static final String[] KEYS = {"pfHands", "pfRaise", "pfCall", "faced", "foldToBet", "chances", "bets", "sdAggr", "sdBluff"};

        int[] arr() { return new int[]{pfHands, pfRaise, pfCall, faced, foldToBet, chances, bets, sdAggr, sdBluff}; }

        static Stats load(DataStore d, UUID id) {
            Stats s = new Stats();
            int[] v = new int[KEYS.length];
            for (int i = 0; i < KEYS.length; i++) v[i] = d.getInt("poker.stats." + id + "." + KEYS[i], 0);
            s.pfHands = v[0]; s.pfRaise = v[1]; s.pfCall = v[2]; s.faced = v[3]; s.foldToBet = v[4];
            s.chances = v[5]; s.bets = v[6]; s.sdAggr = v[7]; s.sdBluff = v[8];
            return s;
        }

        void save(DataStore d, UUID id) {
            int[] v = arr();
            for (int i = 0; i < KEYS.length; i++) d.set("poker.stats." + id + "." + KEYS[i], v[i]);
        }
    }

    private final FriendNPCsPlugin plugin;
    private final Friend alexFriend;
    private final UUID pid;
    private final int buyIn, startChips;
    private int sb, bb;
    private final List<Seat> seats = new ArrayList<>();
    private final Stats stats;
    private boolean lifeMode;
    private int lifeHandsPerLevel = 6;
    private Consumer<Boolean> lifeOnEnd;
    private Runnable toggleMusic;
    private java.util.function.Supplier<Boolean> musicOn;

    private final int[] deck = new int[52];
    private int next;
    private final List<Integer> board = new ArrayList<>();
    private int street, currentBet, lastRaise, actor, dealer, hand, preflopRaiser = -1, streetRaises;
    private boolean handOver = true, showAll, pfCounted;
    private int version;
    private final List<Component> log = new ArrayList<>();
    private int mood; // index into Poker.FACES
    // self-test: every seat (yours too) is a bot, and the chip count is checked after every hand
    private boolean auto;
    private int autoHands, rebuyChips, showdowns, sidePots, flops, multiwayFlops, allIns, botVpip, botHands;
    private org.bukkit.command.CommandSender autoReport;
    private String moodWord = "poker face";
    private TableScene scene; // the table in the world (not in the self-test)
    private final List<Integer> slots = new ArrayList<>(); // each seat's place round the physical table
    private boolean dealtToScene;
    private boolean closed;
    private final List<UUID> pending = new ArrayList<>();
    private List<TableScene.SeatLook> girlLooks = List.of(); // who sat where before any player sat in
    private final List<Component> lastShowdown = new ArrayList<>();
    private final List<Component> lastSummary = new ArrayList<>(); // what just happened, in words

    private CashTable() { // the listener
        plugin = null; alexFriend = null; pid = null; buyIn = startChips = sb = bb = 0; stats = null;
    }

    private CashTable(FriendNPCsPlugin plugin, Friend alexFriend, Player p, int buyIn) {
        this(plugin, alexFriend, p.getName(), p.getUniqueId(), buyIn, false);
    }

    private CashTable(FriendNPCsPlugin plugin, Friend alexFriend, String playerName, UUID pid, int buyIn) {
        this(plugin, alexFriend, playerName, pid, buyIn, false);
    }

    private CashTable(FriendNPCsPlugin plugin, Friend alexFriend, String playerName, UUID pid, int buyIn, boolean life) {
        this.plugin = plugin;
        this.alexFriend = alexFriend;
        this.pid = pid;
        this.lifeMode = life;
        var cfg = plugin.getConfig();
        if (life) {
            this.buyIn = 0;
            this.startChips = Math.max(20, cfg.getInt("poker.life.chips", 100));
            this.lifeHandsPerLevel = Math.max(1, cfg.getInt("poker.life.hands-per-level", 6));
            this.sb = LIFE_BLINDS[0][0];
            this.bb = LIFE_BLINDS[0][1];
        } else {
            this.buyIn = buyIn;
            // One chip is one emerald: you sit down with your buy-in and every bet is in emeralds.
            this.startChips = Math.max(1, buyIn);
            this.sb = Math.max(1, cfg.getInt("poker.cash.small-blind-emeralds", 1));
            this.bb = Math.max(sb, cfg.getInt("poker.cash.big-blind-emeralds", 2));
        }
        this.stats = Stats.load(plugin.data(), pid);

        double girlSkill = life ? 1.0 : cfg.getDouble("poker.cash.girls-skill", 0.8);
        int girls = life ? 3 : Math.max(0, Math.min(9, cfg.getInt("poker.cash.table-girls", 6)));
        List<String> names = alexFriend instanceof Alex a ? new ArrayList<>(a.crewNames()) : new ArrayList<>();
        if (names.isEmpty()) names.addAll(cfg.getStringList("friends.alex.followers.names"));
        // Seats go round the table from you (bottom middle). The dealer stands opposite you and
        // Alex sits at the dealer's right hand.
        int n = girls + 2, places = n + 1, dealerPlace = places / 2;
        String[] order = new String[n];
        order[0] = playerName;
        order[dealerPlace - 1] = "Alex";
        int gi = 0;
        for (int i = 1; i < n; i++) {
            if (order[i] != null) continue;
            order[i] = gi < names.size() ? names.get(gi) : "Guest " + (gi + 1);
            gi++;
        }
        for (int i = 0; i < n; i++) {
            boolean human = i == 0, alex = i == dealerPlace - 1;
            seats.add(new Seat(order[i], human, alex, human ? 1 : alex ? 1.0 : girlSkill, startChips));
            layout.add(LAYOUT[Math.min(LAYOUT.length - 1, i * (LAYOUT.length - 1) / Math.max(1, n - 1))]);
            slots.add(i < dealerPlace ? i : i + 1);
        }
        if (life) {
            for (Seat s : seats) if (!s.human) s.style = Style.SOLVER;
        } else {
            assignStyles();
        }
        dealer = ThreadLocalRandom.current().nextInt(seats.size());
        seats.get(0).pid = pid;
        seats.get(0).stats = stats;
        seats.get(0).buyIn = this.buyIn;
    }

    /** Whether this player is sitting at (or waiting to sit at) a cash table. */
    static boolean isSeated(UUID id) {
        return TABLES.containsKey(id) || PENDING.containsKey(id);
    }

    /** The middle of every cash table that's out in the world. */
    static List<Location> tableSpots() {
        List<Location> out = new ArrayList<>();
        for (CashTable t : new java.util.HashSet<>(TABLES.values()))
            if (t.alive() && t.scene != null && t.scene.center() != null) out.add(t.scene.center());
        return out;
    }

    /** Every bot gets a way of playing: mostly decent players, plus one each of the leaky kinds. */
    private void assignStyles() {
        List<Style> pool = new ArrayList<>(List.of(Style.TAG, Style.TAG, Style.TAG, Style.LAG, Style.LAG,
                Style.STATION, Style.FISH, Style.NIT, Style.MANIAC));
        java.util.Collections.shuffle(pool);
        int k = 0;
        for (Seat s : seats) {
            if (s.human) continue;
            // Alex gambles. He's good, but he gambles.
            s.style = s.alex ? (ThreadLocalRandom.current().nextDouble() < 0.75 ? Style.LAG : Style.TAG) : pool.get(k++ % pool.size());
        }
    }

    public static Listener listener() {
        return new CashTable();
    }

    public static boolean seated(Player p) {
        return TABLES.containsKey(p.getUniqueId()) || PENDING.containsKey(p.getUniqueId());
    }

    public static void reopen(Player p) {
        CashTable t = TABLES.get(p.getUniqueId());
        if (t != null) {
            int i = t.seatIndex(p.getUniqueId());
            if (i >= 0) t.showTo(i, p);
        } else if (PENDING.containsKey(p.getUniqueId())) {
            p.sendActionBar(Component.text("You sit in when the next hand starts.", NamedTextColor.YELLOW));
        }
    }

    private boolean alive() {
        return !closed;
    }

    private int seatIndex(UUID id) {
        for (int i = 0; i < seats.size(); i++) if (id.equals(seats.get(i).pid)) return i;
        return -1;
    }

    /** Seat indexes with a player in them. */
    private List<Integer> humans() {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < seats.size(); i++) if (seats.get(i).pid != null) l.add(i);
        return l;
    }

    private List<Player> players() {
        List<Player> l = new ArrayList<>();
        if (auto) return l;
        for (int i : humans()) {
            Player p = Bukkit.getPlayer(seats.get(i).pid);
            if (p != null) l.add(p);
        }
        return l;
    }

    private boolean multi() {
        return humans().size() + pending.size() > 1;
    }

    public static boolean unlocked(FriendNPCsPlugin plugin, Player p) {
        if (plugin.data().getInt("poker.played." + p.getUniqueId(), 0) == 1) return true;
        Items.Kind key = plugin.cars() == null ? null : plugin.cars().keyOf("alex");
        if (key != null && Friend.countItems(p.getInventory(), key) > 0) {
            plugin.data().set("poker.played." + p.getUniqueId(), 1); // stays open even if the key goes in a chest
            return true;
        }
        return false;
    }

    /** Pays everyone out (shutdown / voted off). Chips in the middle of a hand go back too. */
    public static void stopAll() {
        for (CashTable t : new java.util.LinkedHashSet<>(TABLES.values())) {
            t.closed = true;
            if (t.scene != null) t.scene.remove();
            if (t.lifeMode) {
                // LifeGame.stopAll() returns players safely alive on shutdown (no ghost curse)
                for (int i : t.humans()) {
                    Player p = Bukkit.getPlayer(t.seats.get(i).pid);
                    if (p != null && !t.auto) p.closeDialog();
                }
                continue;
            }
            for (int i : t.humans()) {
                Seat me = t.seats.get(i);
                if (me.stats != null) me.stats.save(t.plugin.data(), me.pid);
                Player p = Bukkit.getPlayer(me.pid);
                if (p == null || t.auto) continue;
                t.payOut(p, me.stack + (t.handOver ? 0 : me.committed));
                p.closeDialog();
                p.sendMessage(Component.text("The cash game got called off. Your chips were cashed out.", NamedTextColor.GRAY));
            }
            t.refundPending();
        }
        TABLES.clear();
        PENDING.clear();
    }

    // ================================================================ sitting down

    public static void sitDown(FriendNPCsPlugin plugin, Player p, Friend alex) {
        if (plugin.ghost() != null && plugin.ghost().isGhost(p)) {
            p.sendMessage(Component.text("<Alex> no ghosts at my tables. come back when you're alive again.", NamedTextColor.GREEN));
            return;
        }
        if (seated(p)) {
            reopen(p);
            return;
        }
        if (Poker.seated(p)) {
            Poker.reopen(p);
            return;
        }
        if (!unlocked(plugin, p)) {
            p.sendMessage(Component.text("<Alex> cash game's for people who've sat at my high stakes table first.",
                    NamedTextColor.GREEN));
            return;
        }
        int buyIn = plugin.getConfig().getInt("poker.cash.buy-in", 50);
        if (Friend.countPlain(p.getInventory(), Material.EMERALD) < buyIn) {
            p.sendMessage(Component.text("<Alex> buy-in's " + buyIn + " emeralds. the girls don't play for free.",
                    NamedTextColor.GREEN));
            Poker.lifeHint(plugin, p, alex);
            return;
        }
        Friend.removePlain(p.getInventory(), Material.EMERALD, buyIn);
        CashTable t = new CashTable(plugin, alex, p, buyIn);
        TABLES.put(p.getUniqueId(), t);
        t.girlLooks = new ArrayList<>(t.looks());
        t.scene = TableScene.build(plugin, alex, p, new ArrayList<>(t.girlLooks));
        t.invite(p);
        t.alexLine(p, pick("oh you're back. girls, sit down. we're eating tonight",
                "full table. hope you brought more than " + buyIn + " emeralds",
                "everyone here plays better than you. no offense"));
        t.scene.dealerSays(pick("welcome to the table. shuffle up and deal", "buy-in's in. cards in the air",
                "no phones at the table. that means you, Alex"));
        t.newHand();
    }

    /** Launches the 5-seat Bet Your Life table in Hell (you + Alex + 3 vex girls playing SOLVER). */
    static CashTable startLife(FriendNPCsPlugin plugin, Friend alex, Player p, Location at,
                               Consumer<Boolean> onEnd, Runnable toggleMusic,
                               java.util.function.Supplier<Boolean> musicOn) {
        CashTable t = new CashTable(plugin, alex, p.getName(), p.getUniqueId(), 0, true);
        t.lifeOnEnd = onEnd;
        t.toggleMusic = toggleMusic;
        t.musicOn = musicOn;
        TABLES.put(p.getUniqueId(), t);
        t.girlLooks = new ArrayList<>(t.looks());
        t.scene = TableScene.buildHell(plugin, alex, p, at, new ArrayList<>(t.girlLooks));
        t.alexLine(p, pick("welcome to my table. no rebuys. no mercy.",
                "the girls are in their true form tonight. good luck.",
                "hope you brushed up on your ranges."));
        t.scene.dealerSays("HELL'S TABLE IS LIVE. NOBODY GETS UP UNTIL SOMEBODY BUSTS.");
        t.newHand();
        return t;
    }

    /** Tells players nearby they can sit in. */
    private void invite(Player host) {
        if (lifeMode || !plugin.getConfig().getBoolean("poker.cash.multiplayer", true) || scene == null) return;
        UUID id = pid;
        for (Player o : host.getWorld().getPlayers()) {
            if (o.equals(host) || o.getLocation().distanceSquared(host.getLocation()) > 40 * 40) continue;
            UUID oid = o.getUniqueId();
            o.sendMessage(Component.text(host.getName() + " sat down at Alex's cash game. ", NamedTextColor.GREEN)
                    .append(Component.text("[Sit in for one of the girls]", NamedTextColor.YELLOW).decorate(TextDecoration.BOLD)
                            .clickEvent(net.kyori.adventure.text.event.ClickEvent.callback(a -> {
                                Player q = Bukkit.getPlayer(oid);
                                if (q != null) requestJoin(q, id);
                            }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(30)).build())))
                    .append(Component.text(" (" + buyIn + " emeralds, or right-click a girl at the table)", NamedTextColor.GRAY)));
        }
    }

    /** /friends tabletest: the table with Alex, his girls and a stand-in in your chair. */
    public static void preview(FriendNPCsPlugin plugin, Friend alex, org.bukkit.Location at) {
        CashTable t = new CashTable(plugin, alex, "You", UUID.randomUUID(), 50);
        List<TableScene.SeatLook> l = new ArrayList<>();
        for (TableScene.SeatLook s : t.looks()) {
            l.add(s.human() ? new TableScene.SeatLook("(you)", NpcBody.Skin.of(null, "luke"), NamedTextColor.WHITE, s.slot(), false) : s);
        }
        TableScene.preview(plugin, alex, at, l);
    }

    /** Who sits where at the physical table. */
    private List<TableScene.SeatLook> looks() {
        List<String> skins = plugin.getConfig().getStringList("friends.alex.followers.skins");
        List<TableScene.SeatLook> l = new ArrayList<>();
        int gi = 0;
        for (int i = 0; i < seats.size(); i++) {
            Seat s = seats.get(i);
            NpcBody.Skin skin;
            TextColor c;
            boolean vex = false;
            if (s.human) {
                skin = null;
                c = NamedTextColor.WHITE;
            } else if (s.alex) {
                skin = alexFriend.look();
                c = NamedTextColor.GREEN;
            } else {
                skin = skins.isEmpty() ? NpcBody.Skin.of(null, "girl" + (1 + gi % 3)) : NpcBody.Skin.of(skins.get(gi % skins.size()));
                c = NamedTextColor.LIGHT_PURPLE;
                vex = lifeMode;
                gi++;
            }
            l.add(new TableScene.SeatLook(s.name, skin, c, slots.get(i), s.human, vex));
        }
        return l;
    }

    /** Alex talking at the table (he's sitting at it, so the real one isn't walking around). */
    private void alexLine(Player p, String line) {
        if (p == null || line == null) return;
        p.sendMessage(Component.text("<", NamedTextColor.GRAY).append(alexFriend.nameComponent())
                .append(Component.text("> ", NamedTextColor.GRAY)).append(Component.text(line, NamedTextColor.WHITE)));
    }

    /** Makes the physical table match the game. */
    private void sync() {
        if (scene == null) return;
        int pot = 0;
        for (Seat s : seats) pot += s.committed;
        scene.pot(handOver ? 0 : pot);
        scene.board(board);
        for (int i = 0; i < seats.size(); i++) {
            Seat s = seats.get(i);
            scene.tag(i, s.name, s.human ? NamedTextColor.WHITE : s.alex ? NamedTextColor.GREEN : NamedTextColor.LIGHT_PURPLE,
                    s.stack, s.out ? "" : s.folded ? "fold" : s.last, !handOver && i == actor, s.out);
            if (s.human) continue;
            scene.theirCards(i, s.hole, hand > 0 && s.inHand(), showAll);
        }
        for (int i : humans()) {
            Seat me = seats.get(i);
            int[] mine = hand > 0 && me.inHand() ? me.hole : null;
            String key = mine == null ? "-" : mine[0] + "," + mine[1];
            if (!key.equals(me.cardsKey)) {
                me.cardsKey = key;
                scene.yourCards(me.pid, mine);
            }
        }
        scene.chips(seats.stream().mapToInt(x -> x.out && x.stack <= 0 ? 0 : x.stack).toArray(),
                seats.stream().mapToInt(x -> handOver ? 0 : x.bet).toArray());
    }

    private boolean shownAfterHand;

    private int emeraldsFor(int chips) {
        return Math.max(0, chips); // a chip is an emerald
    }

    private void payOut(Player p, int chips) {
        int e = emeraldsFor(chips);
        if (e > 0) Friend.give(p, new ItemStack(Material.EMERALD, e));
    }

    private void forfeitLife(Player p) {
        if (!alive() || !lifeMode) return;
        closed = true;
        TABLES.remove(pid);
        if (scene != null) scene.remove();
        if (p != null) p.closeDialog();
        if (lifeOnEnd != null) {
            Consumer<Boolean> cb = lifeOnEnd;
            lifeOnEnd = null;
            cb.accept(false);
        }
    }

    private void cashOut(Player p) {
        if (!alive() || p == null) return;
        if (lifeMode) {
            forfeitLife(p);
            return;
        }
        if (PENDING.remove(p.getUniqueId(), this)) {
            pending.remove(p.getUniqueId());
            Friend.give(p, new ItemStack(Material.EMERALD, buyIn));
            p.sendMessage(Component.text("You changed your mind. Buy-in returned.", NamedTextColor.GRAY));
            return;
        }
        int i = seatIndex(p.getUniqueId());
        if (i < 0) return;
        if (humans().size() > 1) {
            leaveSeat(i, p);
            return;
        }
        closed = true;
        TABLES.remove(p.getUniqueId());
        refundPending();
        Seat me = seats.get(i);
        int chips = me.stack; // anything already in the pot stays there
        if (me.stats != null) me.stats.save(plugin.data(), me.pid);
        if (scene != null) scene.remove();
        p.closeDialog();
        payOut(p, chips);
        int e = emeraldsFor(chips);
        int diff = e - me.buyIn;
        p.sendMessage(Component.text("You cashed out " + e + " emeralds ("
                + (diff > 0 ? "up " + diff : diff < 0 ? "down " + (-diff) : "even") + ").",
                diff > 0 ? NamedTextColor.GOLD : diff == 0 ? NamedTextColor.GRAY : NamedTextColor.RED));
        alexLine(p, diff > 0
                ? pick("hit and run. classic", "the girls will remember this", "enjoy it. it won't happen again")
                : pick("thanks for playing. and paying", "come back anytime. seriously. please", "gg"));
    }

    private void refundPending() {
        for (UUID id : pending) {
            PENDING.remove(id, this);
            Player q = Bukkit.getPlayer(id);
            if (q != null) {
                Friend.give(q, new ItemStack(Material.EMERALD, buyIn));
                q.sendMessage(Component.text("The table closed before you sat in. Buy-in returned.", NamedTextColor.GRAY));
            }
        }
        pending.clear();
    }

    // ================================================================ other players sitting in

    /** Right-clicking someone at a table, or the [Sit in] invite. */
    static void requestJoin(Player p, UUID tableId) {
        FriendNPCsPlugin plugin = FriendNPCsPlugin.get();
        if (plugin == null || !plugin.running()) return;
        if (plugin.ghost() != null && plugin.ghost().isGhost(p)) {
            p.sendMessage(Component.text("<Alex> no ghosts at my tables. come back when you're alive again.", NamedTextColor.GREEN));
            return;
        }
        CashTable t = null;
        for (CashTable c : new java.util.LinkedHashSet<>(TABLES.values())) if (c.alive() && c.pid.equals(tableId)) t = c;
        if (t == null || t.scene == null) {
            p.sendMessage(Component.text("That game's over.", NamedTextColor.GRAY));
            return;
        }
        if (t.lifeMode) {
            p.sendMessage(Component.text("<Alex> private hell game. nobody sits in.", NamedTextColor.RED));
            return;
        }
        if (!plugin.getConfig().getBoolean("poker.cash.multiplayer", true)) {
            p.sendMessage(Component.text("<Alex> private table. nobody sits in.", NamedTextColor.GREEN));
            return;
        }
        if (seated(p) || Poker.seated(p)) {
            p.sendMessage(Component.text("You're already at a table.", NamedTextColor.GRAY));
            return;
        }
        org.bukkit.Location c = t.scene.center();
        if (p.getWorld() != c.getWorld() || p.getLocation().distanceSquared(c) > 48 * 48) {
            p.sendMessage(Component.text("Walk over to the table first.", NamedTextColor.GRAY));
            return;
        }
        if (t.freeGirlSeats().size() <= t.pending.size()) {
            p.sendMessage(Component.text("<Alex> table's full. wait for someone to bust", NamedTextColor.GREEN));
            return;
        }
        if (Friend.countPlain(p.getInventory(), Material.EMERALD) < t.buyIn) {
            p.sendMessage(Component.text("<Alex> sitting in costs " + t.buyIn + " emeralds. same as everyone",
                    NamedTextColor.GREEN));
            return;
        }
        Friend.removePlain(p.getInventory(), Material.EMERALD, t.buyIn);
        if (t.handOver) {
            t.seatJoiner(p);
            t.show();
        } else {
            t.pending.add(p.getUniqueId());
            PENDING.put(p.getUniqueId(), t);
            p.sendMessage(Component.text("Bought in for " + t.buyIn + " emeralds. You take a seat when the next hand starts.",
                    NamedTextColor.YELLOW));
            t.tell(Component.text(p.getName() + " is sitting in from the next hand.", NamedTextColor.YELLOW));
        }
    }

    private List<Integer> freeGirlSeats() {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < seats.size(); i++) {
            Seat s = seats.get(i);
            if (!s.human && !s.alex) l.add(i);
        }
        return l;
    }

    /** Swaps a girl out for a player. Only between hands. */
    private boolean seatJoiner(Player p) {
        List<Integer> free = freeGirlSeats();
        if (free.isEmpty() || scene == null) return false;
        int i = free.get(ThreadLocalRandom.current().nextInt(free.size()));
        Seat girl = seats.get(i);
        Seat ns = new Seat(p.getName(), true, false, 1, startChips);
        ns.pid = p.getUniqueId();
        ns.stats = Stats.load(plugin.data(), ns.pid);
        ns.buyIn = buyIn;
        seats.set(i, ns);
        TABLES.put(p.getUniqueId(), this);
        scene.seatPlayer(i, p, new TableScene.SeatLook(p.getName(), null, NamedTextColor.WHITE, slots.get(i), true));
        tell(Component.text(p.getName() + " sits in for " + girl.name + ".", NamedTextColor.YELLOW));
        say(pick("oh we got a new one. " + girl.name + ", go sit with the others", "fresh money. love to see it",
                "welcome. the girls are nicer than me. barely"));
        return true;
    }

    /** A player leaves but the game goes on: the girl they replaced sits back down. */
    private void leaveSeat(int i, Player p) {
        Seat s = seats.get(i);
        if (!handOver && s.inHand()) {
            s.folded = true;
            s.last = "fold";
            s.acted = true;
            note(Component.text(s.name + " leaves the table.", NamedTextColor.GRAY));
            if (inHandCount() == 1) {
                for (int k = 0; k < seats.size(); k++) if (seats.get(k).inHand()) win(k);
            } else if (actor == i) {
                proceed();
            }
        }
        TABLES.remove(p.getUniqueId());
        if (s.stats != null) s.stats.save(plugin.data(), s.pid);
        p.closeDialog();
        payOut(p, s.stack);
        int e = emeraldsFor(s.stack), diff = e - s.buyIn;
        p.sendMessage(Component.text("You cashed out " + e + " emeralds ("
                + (diff > 0 ? "up " + diff : diff < 0 ? "down " + (-diff) : "even") + ").",
                diff > 0 ? NamedTextColor.GOLD : diff == 0 ? NamedTextColor.GRAY : NamedTextColor.RED));
        TableScene.SeatLook look = i < girlLooks.size() ? girlLooks.get(i) : null;
        String name = look != null && !look.human() ? look.name() : "Girl " + (i + 1);
        Seat g = new Seat(name, false, false, plugin.getConfig().getDouble("poker.cash.girls-skill", 0.8), startChips);
        g.style = Style.values()[ThreadLocalRandom.current().nextInt(Style.SOLVER.ordinal())]; // anyone but the solver
        g.committed = s.committed;
        g.bet = s.bet;
        g.folded = true;
        g.out = !handOver;
        g.last = handOver ? "" : "fold";
        seats.set(i, g);
        if (scene != null) {
            TableScene.SeatLook bot = look != null && !look.human() ? look
                    : new TableScene.SeatLook(name, NpcBody.Skin.of(null, "girl1"), NamedTextColor.LIGHT_PURPLE, slots.get(i), false);
            scene.unseatPlayer(p.getUniqueId(), bot);
        }
        tell(Component.text(p.getName() + " cashed out. " + name + " sits back down.", NamedTextColor.GRAY));
        if (handOver) maybeStartNext();
        else show();
    }

    // ================================================================ dealing

    private void newHand() {
        if (!alive()) return;
        shownAfterHand = false;
        lastShowdown.clear();
        lastSummary.clear();
        for (UUID id : new ArrayList<>(pending)) {
            pending.remove(id);
            PENDING.remove(id, this);
            Player q = Bukkit.getPlayer(id);
            if (q == null) continue;
            if (!seatJoiner(q)) {
                Friend.give(q, new ItemStack(Material.EMERALD, buyIn));
                q.sendMessage(Component.text("No seat opened up. Buy-in returned.", NamedTextColor.GRAY));
            }
        }
        boolean anyone = false;
        for (int i : humans()) {
            seats.get(i).ready = false;
            seats.get(i).pfCounted = false;
            if (seats.get(i).stack > 0) anyone = true;
        }
        if (!anyone && !auto) {
            handOver = true;
            show();
            return;
        }
        hand++;
        if (lifeMode) {
            int lv = Math.min(LIFE_BLINDS.length - 1, (hand - 1) / lifeHandsPerLevel);
            sb = LIFE_BLINDS[lv][0];
            bb = LIFE_BLINDS[lv][1];
        }
        for (Seat s : seats) {
            if (!lifeMode && !s.human && s.stack < bb * 2) { // the bots rebuy in cash game only
                rebuyChips += startChips - s.stack;
                s.stack = startChips;
                if (s.alex) note(Component.text("Alex rebuys. \"that was a warmup.\"", NamedTextColor.GREEN));
            }
            s.out = s.stack <= 0;
            s.handStart = s.stack;
            s.folded = s.out;
            s.allIn = false;
            s.bet = s.committed = 0;
            s.acted = false;
            s.last = "";
            s.pfAction = 0;
            s.aggr = 0;
            s.aggrStreet = -1;
        }
        dealer = nextWith(dealer, s -> !s.out);
        for (int i = 0; i < 52; i++) deck[i] = i;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 51; i > 0; i--) {
            int j = r.nextInt(i + 1), tmp = deck[i];
            deck[i] = deck[j];
            deck[j] = tmp;
        }
        next = 0;
        board.clear();
        for (int k = 0; k < 2; k++) for (Seat s : seats) if (!s.out) s.hole[k] = deck[next++];
        street = 0;
        streetRaises = 0;
        showAll = false;
        handOver = false;
        pfCounted = false;
        preflopRaiser = -1;
        int sbSeat = nextWith(dealer, s -> !s.out);
        int bbSeat = nextWith(sbSeat, s -> !s.out);
        if (scene != null) scene.buttons(dealer, sbSeat, bbSeat);
        put(sbSeat, sb);
        seats.get(sbSeat).last = "SB " + seats.get(sbSeat).bet;
        put(bbSeat, bb);
        seats.get(bbSeat).last = "BB " + seats.get(bbSeat).bet;
        currentBet = bb;
        lastRaise = bb;
        note(Component.text("Hand " + hand + ". Blinds " + sb + "/" + bb + ". " + seats.get(dealer).name + " deals.",
                NamedTextColor.GRAY));
        setMood();
        if (scene != null) {
            List<Integer> in = new ArrayList<>();
            for (int i = 0; i < seats.size(); i++) if (!seats.get(i).out) in.add(i);
            scene.deal(in);
            if (ThreadLocalRandom.current().nextInt(4) == 0) scene.dealerSays(pick("cards in the air", "good luck everyone. except Alex",
                    "blinds are in", "let's gooo. new hand"));
        }
        actor = bbSeat;
        proceed();
    }

    private interface SeatTest {
        boolean ok(Seat s);
    }

    private int nextWith(int from, SeatTest t) {
        int n = seats.size();
        for (int k = 1; k <= n; k++) {
            int i = (from + k) % n;
            if (t.ok(seats.get(i))) return i;
        }
        return from;
    }

    private void put(int i, int amount) {
        Seat s = seats.get(i);
        int a = Math.min(amount, s.stack);
        s.stack -= a;
        s.bet += a;
        s.committed += a;
        if (s.stack == 0) s.allIn = true;
    }

    private boolean canAct(Seat s) {
        return s.inHand() && !s.allIn && (!s.acted || s.bet < currentBet);
    }

    private int inHandCount() {
        int c = 0;
        for (Seat s : seats) if (s.inHand()) c++;
        return c;
    }

    // ================================================================ betting

    private enum Act { FOLD, CHECK, CALL, RAISE }

    /** Self-test only: [vs a preflop raise, vs a postflop bet, vs a river bet] x [fold, call, raise], and calls with nothing. */
    private final int[][] faced = new int[3][3];
    private int emptyCalls;

    private void tally(Seat s, Act a, int toCall) {
        int col = a == Act.FOLD ? 0 : a == Act.RAISE ? 2 : 1;
        if (street == 0) {
            if (currentBet > bb) faced[0][col]++;
            return;
        }
        faced[1][col]++;
        if (street == 3) faced[2][col]++;
        List<Integer> bl = new ArrayList<>(board);
        int mine = Poker.best(s.hole, bl), alone = bl.size() >= 5 ? Poker.boardOnly(bl) : boardScore(bl);
        boolean piece = mine >> 20 > alone >> 20 || usesHole(s.hole, bl);
        if (col == 1 && !piece && !(street < 3 && drawing(s.hole, bl))) emptyCalls++;
    }

    private static String split(int[] f) {
        int t = Math.max(1, f[0] + f[1] + f[2]);
        return "fold " + 100 * f[0] / t + "% call " + 100 * f[1] / t + "% raise " + 100 * f[2] / t + "% (" + t + ")";
    }

    private void act(int i, Act a, int raiseTo) {
        if (handOver || i != actor) return;
        Seat s = seats.get(i);
        int toCall = Math.max(0, currentBet - s.bet);
        if (a == Act.FOLD && toCall == 0) a = Act.CHECK;
        if (a == Act.CALL && toCall == 0) a = Act.CHECK;
        if (a == Act.CHECK && toCall > 0) a = Act.CALL;
        if (a == Act.RAISE) {
            raiseTo = Math.min(raiseTo, s.bet + s.stack);
            if (raiseTo <= currentBet) a = toCall == 0 ? Act.CHECK : Act.CALL;
        }
        if (s.human) record(s, a, toCall);
        else if (auto && toCall > 0) tally(s, a, toCall);
        TextColor c = s.human ? NamedTextColor.WHITE : s.alex ? NamedTextColor.GREEN : NamedTextColor.LIGHT_PURPLE;
        switch (a) {
            case FOLD -> {
                s.folded = true;
                s.last = "fold";
            }
            case CHECK -> s.last = "check";
            case CALL -> {
                put(i, toCall);
                s.last = s.allIn ? "ALL IN" : "call " + s.bet;
                if (s.allIn) allInCall(s);
                if (street == 0) s.pfAction = Math.max(s.pfAction, 1);
            }
            case RAISE -> {
                int before = currentBet;
                put(i, raiseTo - s.bet);
                if (s.bet - before >= lastRaise) lastRaise = s.bet - before;
                if (s.bet > before) streetRaises++;
                currentBet = Math.max(currentBet, s.bet);
                for (Seat o : seats) if (o != s && o.inHand() && !o.allIn) o.acted = false;
                s.last = s.allIn ? "ALL IN" : (before == 0 ? "bet " : "raise ") + s.bet;
                if (s.allIn) allInCall(s);
                if (street == 0) {
                    s.pfAction = 2;
                    preflopRaiser = i;
                } else if (s.aggrStreet != street) {
                    s.aggr++;
                    s.aggrStreet = street;
                }
            }
        }
        s.acted = true;
        if (a != Act.CHECK || s.human) note(Component.text(s.name + ": " + s.last, c));
        if (s.alex) alexReacts(a);
        proceed();
    }

    private int lastAllInHand = -1;

    /** Somebody's all in: the dealer loses it (once a hand). */
    private void allInCall(Seat s) {
        allIns++;
        if (auto || scene == null || lastAllInHand == hand) return;
        lastAllInHand = hand;
        scene.dealerSays(pick(s.name.toUpperCase() + " IS ALL IN. CHAT. CHAT. CHAT.", "NO WAY. " + s.name + " just shoved",
                "BRO SHE'S ALL IN".replace("SHE'S", s.alex ? "HE'S" : s.human ? "THEY'RE" : "SHE'S"),
                "all in?? ALL IN?? I'm actually shaking", "WAIT WAIT WAIT. all in. chat stop typing",
                "OH MY GOD it's all in. somebody's going home", "he's cooked. or she's cooked. SOMEBODY is cooked"));
    }

    /** Keeps notes on how the human plays. */
    private void record(Seat s, Act a, int toCall) {
        Stats stats = s.stats;
        if (stats == null) return;
        if (street == 0 && !s.pfCounted) {
            s.pfCounted = true;
            stats.pfHands++;
            if (a == Act.RAISE) stats.pfRaise++;
            else if (a == Act.CALL) stats.pfCall++;
        }
        if (street >= 1) {
            if (toCall > 0) {
                stats.faced++;
                if (a == Act.FOLD) stats.foldToBet++;
                if (a == Act.RAISE) {
                    stats.chances++;
                    stats.bets++;
                }
            } else {
                stats.chances++;
                if (a == Act.RAISE) stats.bets++;
            }
        }
    }

    private void proceed() {
        if (handOver) return;
        if (inHandCount() == 1) {
            for (int i = 0; i < seats.size(); i++) if (seats.get(i).inHand()) win(i);
            return;
        }
        int n = nextWith(actor, this::canAct);
        if (!canAct(seats.get(n))) {
            endStreet();
            return;
        }
        actor = n;
        version++;
        show();
        if (!seats.get(n).human || auto) scheduleBot(n);
        else if (multi()) {
            int v = version, who = n;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!alive() || version != v || handOver || actor != who) return;
                Seat slow = seats.get(who);
                Player sp = slow.pid == null ? null : Bukkit.getPlayer(slow.pid);
                if (sp != null) {
                    sp.closeDialog();
                    sp.sendMessage(Component.text("You took too long.", NamedTextColor.GRAY));
                }
                act(who, Act.FOLD, 0); // checks instead when there's nothing to call
            }, 20L * Math.max(10, plugin.getConfig().getInt("poker.cash.turn-seconds", 45)));
        }
    }

    private void endStreet() {
        for (Seat s : seats) {
            s.bet = 0;
            s.acted = false;
            if (s.inHand() && !s.last.equals("fold") && !s.last.equals("ALL IN")) s.last = "";
        }
        currentBet = 0;
        streetRaises = 0;
        lastRaise = bb;
        int canStillBet = 0;
        for (Seat s : seats) if (s.inHand() && !s.allIn) canStillBet++;
        if (street == 3 || canStillBet <= 1) {
            if (street < 3) showAll = true;
            showdown();
            return;
        }
        street++;
        if (street == 1) {
            flops++;
            if (seats.stream().filter(Seat::inHand).count() >= 3) multiwayFlops++;
            board.add(deck[next++]);
            board.add(deck[next++]);
            board.add(deck[next++]);
        } else {
            board.add(deck[next++]);
        }
        if (scene != null && ThreadLocalRandom.current().nextInt(3) == 0)
            scene.dealerSays(ThreadLocalRandom.current().nextInt(4) == 0 ? classic(ThreadLocalRandom.current())
                    : street == 1 ? pick("flop", "here's the flop", "FLOP. chat look at this flop", "flop's out")
                    : street == 2 ? pick("turn", "turn card", "the turn. somebody's sweating")
                    : pick("river", "the river. here we go", "RIVER. chat lock in"));
        setMood();
        actor = dealer;
        proceed();
    }

    private static String streetName(int street) {
        return switch (street) {
            case 0 -> "before the flop";
            case 1 -> "on the flop";
            case 2 -> "on the turn";
            default -> "on the river";
        };
    }

    /** What a seat actually made (or lost) on the hand: what they got back minus what they put in. */
    private static String net(int got, int put) {
        int d = got - put;
        return d > 0 ? "+" + d : d < 0 ? "\u2212" + (-d) : "broke even";
    }

    private void win(int i) {
        int total = 0;
        for (Seat s : seats) total += s.committed;
        Seat w = seats.get(i);
        int put = w.committed;
        w.stack += total;
        note(Component.text(w.name + " takes the pot of " + total + " (" + net(total, put) + ").", NamedTextColor.GOLD));
        lastSummary.clear();
        String what = w.last.isEmpty() || w.last.equals("check") ? "" : w.last.startsWith("BB") ? "big blind"
                : w.last.startsWith("SB") ? "small blind" : w.last;
        lastSummary.add(Component.text(w.name + " takes the pot (" + net(total, put) + "). ", NamedTextColor.GOLD)
                .append(Component.text(what.isEmpty() ? "Everyone else folded " + streetName(street) + "."
                        : "Everyone folded to their " + what + " " + streetName(street) + ".", NamedTextColor.GRAY)));
        lastSummary.add(Component.text("Nobody had to show their cards.", NamedTextColor.DARK_GRAY));
        afterHand(false, total, w);
        if (scene != null) scene.collect(i, total - put, total >= bb * 20);
        finish();
    }

    private void showdown() {
        while (board.size() < 5) board.add(deck[next++]);
        showAll = true;
        int n = seats.size();
        int[] score = new int[n];
        for (int i = 0; i < n; i++) if (seats.get(i).inHand()) score[i] = Poker.best(seats.get(i).hole, board);
        // side pots, from the smallest all-in up
        int[] levels = seats.stream().filter(Seat::inHand).mapToInt(s -> s.committed).distinct().sorted().toArray();
        List<Component> potLines = new ArrayList<>();
        showdowns++;
        if (levels.length > 1) sidePots++;
        int prev = 0;
        int[] won = new int[n];
        int distributed = 0;
        for (int li = 0; li < levels.length; li++) {
            int lv = levels[li];
            int potSize = 0;
            for (Seat s : seats) potSize += Math.min(s.committed, lv) - Math.min(s.committed, prev);
            if (li == levels.length - 1) { // whatever's left (folded money above the top level)
                int total = 0;
                for (Seat s : seats) total += s.committed;
                potSize = total - distributed;
            }
            int best = -1;
            List<Integer> winners = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Seat s = seats.get(i);
                if (!s.inHand() || s.committed < lv) continue;
                if (score[i] > best) {
                    best = score[i];
                    winners.clear();
                }
                if (score[i] == best) winners.add(i);
            }
            for (int k = 0; k < winners.size(); k++) {
                int share = potSize / winners.size() + (k < potSize % winners.size() ? 1 : 0);
                won[winners.get(k)] += share;
            }
            if (li == 0) lastSummary.clear();
            if (potSize > 0) potLines.add(potLine(li, levels.length, potSize, winners, score, lv, best));
            distributed += potSize;
            prev = lv;
        }
        for (int i = 0; i < n; i++) {
            if (won[i] > 0) {
                seats.get(i).stack += won[i];
                note(Component.text(seats.get(i).name + " collects " + won[i] + " with " + Poker.handName(score[i])
                        + " (" + net(won[i], seats.get(i).committed) + ").", NamedTextColor.GOLD));
                if (scene != null) scene.collect(i, won[i] - seats.get(i).committed, won[i] >= bb * 20);
            }
        }
        lastSummary.clear();
        lastSummary.addAll(potLines);
        // who's actually up and down on the hand (getting your own chips back isn't winning)
        var netLine = Component.text().append(Component.text("On the hand: ", NamedTextColor.GRAY));
        boolean firstNet = true;
        for (int i = 0; i < n; i++) {
            Seat s = seats.get(i);
            if (s.committed == 0 && won[i] == 0) continue;
            if (!firstNet) netLine.append(Component.text(", ", NamedTextColor.DARK_GRAY));
            firstNet = false;
            int d = won[i] - s.committed;
            netLine.append(Component.text(s.name + " " + net(won[i], s.committed),
                    d > 0 ? NamedTextColor.GOLD : d == 0 ? NamedTextColor.GRAY : NamedTextColor.RED));
        }
        lastSummary.add(netLine.build());
        // everyone still in turns their cards over
        lastShowdown.clear();
        for (int i = 0; i < n; i++) {
            Seat s = seats.get(i);
            if (!s.inHand()) continue;
            TextColor c = s.human ? NamedTextColor.WHITE : s.alex ? NamedTextColor.GREEN : NamedTextColor.LIGHT_PURPLE;
            Component line = Component.text(s.name + ": ", c).append(bigCard(s.hole[0])).append(Component.text(" "))
                    .append(bigCard(s.hole[1])).append(Component.text("  " + Poker.handName(score[i]), NamedTextColor.GRAY));
            String nt = net(won[i], s.committed);
            line = line.append(Component.text("  " + nt, won[i] > s.committed ? NamedTextColor.GOLD
                    : won[i] == s.committed ? NamedTextColor.GRAY : NamedTextColor.RED));
            line = line.append(Component.text("  (" + Poker.describe(score[i]) + ")", NamedTextColor.DARK_GRAY));
            lastShowdown.add(line);
            if (scene != null) scene.showHand(i, s.hole);
        }
        int top = 0;
        Seat topSeat = null;
        for (int i = 0; i < n; i++) if (won[i] > top) { top = won[i]; topSeat = seats.get(i); }
        afterHand(true, top, topSeat);
        // what the humans showed down, for the notes
        for (int i : humans()) {
            Seat me = seats.get(i);
            if (me.stats != null && me.inHand() && me.aggr > 0) {
                me.stats.sdAggr++;
                if ((score[i] >> 20) <= 1) me.stats.sdBluff++;
            }
        }
        Seat alex = seats.get(alexIndex());
        if (won[alexIndex()] >= bb * 10) say(pick("too easy", "the house always wins", "girls, I'm buying Zyn tonight"));
        else if (alex.inHand() && won[alexIndex()] == 0 && alex.committed >= bb * 10)
            say(pick("that's rigged", "I'm literally tilted", "river. every time."));
        finish();
    }

    private void finish() {
        handOver = true;
        version++;
        for (Seat s : seats) {
            if (s.human || (s.out && s.handStart == 0)) continue;
            botHands++;
            if (s.pfAction > 0) botVpip++;
            if (s.style == Style.SOLVER) continue; // GTO solver never tilts
            int lost = s.handStart - s.stack;
            if (lost >= Math.max(bb * 8, startChips * 0.5)) {
                double before = s.tilt;
                s.tilt = Math.min(1, s.tilt + 0.15 + 0.3 * lost / (double) startChips);
                if (before < 0.5 && s.tilt >= 0.5 && scene != null && !auto && ThreadLocalRandom.current().nextBoolean())
                    scene.dealerSays(pick(s.name + " is TILTED chat. look at her", s.name + " is steaming. she's about to punt",
                            "uh oh. " + s.name + " is on tilt. it's over", "chat " + s.name + " is not okay after that one")
                            .replace("her", s.alex ? "him" : "her").replace("she's", s.alex ? "he's" : "she's"));
            } else {
                s.tilt *= s.stack > s.handStart ? 0.5 : 0.75; // winning calms them down
            }
        }
        for (Seat s : seats) s.bet = 0;
        if (auto) {
            autoCheck();
            return;
        }
        if (lifeMode) {
            boolean playerBust = seats.get(0).stack <= 0;
            boolean alexBust = seats.get(alexIndex()).stack <= 0;
            if (playerBust || alexBust) {
                closed = true;
                TABLES.remove(pid);
                sync();
                for (Player p : players()) p.closeDialog();
                Consumer<Boolean> cb = lifeOnEnd;
                lifeOnEnd = null;
                boolean won = !playerBust && alexBust;
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (scene != null) scene.remove();
                    if (cb != null) cb.accept(won);
                }, 40L);
                return;
            }
        }
        if (hand % 5 == 0) for (int i : humans()) if (seats.get(i).stats != null) seats.get(i).stats.save(plugin.data(), seats.get(i).pid);
        show();
        if (multi()) {
            int v = version;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (alive() && version == v && handOver) newHand();
            }, 20L * Math.max(5, plugin.getConfig().getInt("poker.cash.next-hand-seconds", 20)));
        }
    }


    /** Says what happened: the summary in chat, the hands if there was a showdown, and a word from the dealer. */
    private void afterHand(boolean showdown, int amount, Seat winner) {
        if (auto) return;
        tell(Component.text("— Hand " + hand + " —", NamedTextColor.DARK_GRAY));
        for (Component l : lastSummary) tell(Component.text("  ").append(l));
        if (showdown) {
            tell(Component.text("  Board: ", NamedTextColor.GRAY).append(boardText()));
            for (Component l : lastShowdown) tell(Component.text("    ").append(l));
        }
        if (scene == null) return;
        boolean chop = showdown && lastSummary.stream().anyMatch(c -> net.kyori.adventure.text.serializer.plain
                .PlainTextComponentSerializer.plainText().serialize(c).startsWith("Split"));
        String who = winner == null ? "" : winner.name;
        List<String> lines = new ArrayList<>();
        if (chop) lines.addAll(List.of("chop it up. everybody eats", "split pot. that's the most boring outcome possible chat",
                "same hand. nobody wins, nobody loses, I still get tipped", "CHOP. split it, I'm not doing math"));
        else if (!showdown) lines.addAll(List.of("nobody wanted to see " + who + "'s cards. respect",
                "folded around. " + who + " takes it down", "uncontested. " + who + " could have had anything bro",
                "that's a steal. I'm calling it a steal"));
        else if (amount >= Math.max(bb * 15, startChips * 3 / 2)) lines.addAll(List.of("OH MY GOD. that pot was huge. chat is going crazy",
                "BRO. " + who + " just took " + amount + (lifeMode ? " chips" : " emeralds"), "that's the biggest pot of the night. I need to sit down",
                "I'm shaking. " + amount + (lifeMode ? " chips" : " emeralds") + ". that's insane"));
        else lines.addAll(List.of(who + " takes it. good hand", "ship it to " + who, "W for " + who,
                "pay the " + who.toLowerCase() + " tax", "you love to see it. or hate to see it. depends where you sit"));
        lines.addAll(List.of("next hand. let's go", "this table is unreal", "I've dealt worse games. not many",
                "Alex, put the phone down", "I'm not even supposed to talk. I talk anyway"));
        ThreadLocalRandom r = ThreadLocalRandom.current();
        // about the hand, one of his classics, or just whatever
        double x = r.nextDouble();
        String line = x < 0.45 ? lines.get(r.nextInt(Math.max(1, lines.size() - 5)))
                : x < 0.85 ? classic(r) : lines.get(lines.size() - 1 - r.nextInt(5));
        scene.dealerSays(line);
    }

    /** The dealer's catchphrases: the stuff he yells on stream. */
    private static final String[] CLASSICS = {
            "CHAT. CHAT. CHAT.", "BRO WHAT", "NAHHH", "chat is this real", "chat, clip that",
            "I'm the best dealer in the world and it's not close", "are you KIDDING me", "bro is NOT human",
            "bro thought he was him", "bro is cooked", "that is so tuff", "W", "massive L", "ON GOD",
            "he's cheating. I'm calling it. he's cheating", "chat he's literally hacking", "I'm actually crying",
            "let's GOOOO", "THAT'S WHAT I'M TALKING ABOUT", "what is he DOING", "wait wait wait wait",
            "I need a Celsius after that", "I'm so locked in right now", "I'm gonna throw up", "this game is so broken",
            "it's rigged. not by me. but it's rigged", "bro is tweaking", "respectfully, what was that",
            "chat stop spamming L", "no way. no way. NO WAY", "hello?? HELLO??", "I'm done. I'm actually done",
            "that's crazy", "sit DOWN", "he's sweating chat. look at him", "brother.", "nah that's actually insane",
            "bro just got violated", "chat I'm not even mad. I'm impressed", "that was disgusting. do it again",
    };

    private static String classic(ThreadLocalRandom r) {
        return CLASSICS[r.nextInt(CLASSICS.length)];
    }

    /** One pot's result in words. */
    private Component potLine(int li, int pots, int potSize, List<Integer> winners, int[] score, int level, int best) {
        String label = pots == 1 ? "" : li == 0 ? "Main pot: " : "Side pot " + li + ": ";
        List<Integer> eligible = new ArrayList<>();
        for (int i = 0; i < seats.size(); i++) if (seats.get(i).inHand() && seats.get(i).committed >= level) eligible.add(i);
        if (eligible.size() == 1) {
            return Component.text(label + seats.get(eligible.get(0)).name + " gets " + potSize
                    + " back (nobody could match it).", NamedTextColor.GRAY);
        }
        String hand = Poker.describe(best);
        if (winners.size() > 1) {
            List<String> names = new ArrayList<>();
            for (int i : winners) names.add(seats.get(i).name);
            boolean boardPlays = Poker.boardOnly(board) == best;
            return Component.text(label + "Split pot (" + potSize + "): ", NamedTextColor.GOLD)
                    .append(Component.text(String.join(" and ", names) + " both have " + hand
                            + (boardPlays ? ". It's all on the board, so their own cards don't matter." : ", same kickers."),
                            NamedTextColor.GRAY));
        }
        int w = winners.get(0), second = -1;
        for (int i : eligible) if (i != w && (second < 0 || score[i] > score[second])) second = i;
        Component c = Component.text(label + seats.get(w).name + " wins " + potSize + " with " + hand, NamedTextColor.GOLD);
        if (second >= 0) {
            boolean kicker = (score[second] >>> 20) == (best >>> 20);
            c = c.append(Component.text(", beating " + seats.get(second).name + "'s " + Poker.describe(score[second])
                    + (kicker ? " on the kicker" : "") + ".", NamedTextColor.GRAY));
        } else c = c.append(Component.text(".", NamedTextColor.GOLD));
        return c;
    }

    private Component boardText() {
        var b = Component.text();
        for (int c : board) b.append(bigCard(c)).append(Component.text(" "));
        return b.build();
    }

    /** Next hand once every player still in has clicked it. */
    private void ready(Player p) {
        int i = seatIndex(p.getUniqueId());
        if (i < 0 || !handOver || !alive()) return;
        seats.get(i).ready = true;
        if (!maybeStartNext()) p.sendActionBar(Component.text("Waiting for the others...", NamedTextColor.YELLOW));
    }

    private boolean maybeStartNext() {
        for (int i : humans()) {
            Seat s = seats.get(i);
            if (s.stack > 0 && !s.ready && Bukkit.getPlayer(s.pid) != null) return false;
        }
        newHand();
        return true;
    }

    /** Admin self-test: an all-bot table plays {@code hands} hands; reports chip totals and the drawing. */
    public static void selfTest(FriendNPCsPlugin plugin, Friend alex, org.bukkit.command.CommandSender to, int hands) {
        UUID id = UUID.randomUUID();
        CashTable t = new CashTable(plugin, alex, "Tester", id, 50);
        t.auto = true;
        t.autoHands = hands;
        t.autoReport = to;
        TABLES.put(id, t);
        t.newHand();
    }

    /** Admin self-test for Bet Your Life: 5-seat all-SOLVER table with escalating blinds and no rebuys. */
    public static void lifeSelfTest(FriendNPCsPlugin plugin, Friend alex, org.bukkit.command.CommandSender to, int hands) {
        UUID id = UUID.randomUUID();
        CashTable t = new CashTable(plugin, alex, "Tester", id, 0, true);
        t.seats.get(0).style = Style.SOLVER;
        t.auto = true;
        t.autoHands = hands;
        t.autoReport = to;
        TABLES.put(id, t);
        t.newHand();
    }

    private void autoCheck() {
        int total = 0;
        for (Seat s : seats) total += s.stack;
        int expected = seats.size() * startChips + rebuyChips;
        boolean ok = total == expected;
        for (Seat s : seats) if (s.stack < 0) ok = false;
        boolean done = !ok || hand >= autoHands || seats.get(0).stack <= 0
                || (lifeMode && seats.get(alexIndex()).stack <= 0);
        if (done) {
            TABLES.remove(pid);
            closed = true;
            autoReport.sendMessage((lifeMode ? "life" : "cash") + " test: " + hand + " hands, blinds " + sb + "/" + bb
                    + ", " + showdowns + " showdowns, " + sidePots
                    + " with side pots. chips " + total + " / expected " + expected + (ok ? " OK" : " MISMATCH"));
            StringBuilder sb2 = new StringBuilder();
            for (Seat s : seats) sb2.append(s.name).append('=').append(s.stack).append(' ');
            autoReport.sendMessage("stacks: " + sb2 + "(rebuys " + rebuyChips + ")");
            autoReport.sendMessage("flops " + flops + " (" + multiwayFlops + " three-way or more), all-ins " + allIns
                    + ", bots in " + Math.round(100.0 * botVpip / Math.max(1, botHands)) + "% of hands");
            autoReport.sendMessage("facing a preflop raise: " + split(faced[0]) + "; a bet after the flop: " + split(faced[1])
                    + "; a river bet: " + split(faced[2]) + "; calls with nothing " + emptyCalls);
            StringBuilder st = new StringBuilder();
            for (Seat s : seats) if (!s.human) st.append(s.name).append(':').append(s.style).append(' ');
            autoReport.sendMessage("styles: " + st);
            String drawing = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                    .serialize(drawTable());
            for (String line : drawing.split("\n")) autoReport.sendMessage("|" + line + "|");
            return;
        }
        Bukkit.getScheduler().runTask(plugin, this::newHand);
    }

    private int alexIndex() {
        for (int i = 0; i < seats.size(); i++) if (seats.get(i).alex) return i;
        return 0;
    }

    private void say(String line) {
        for (Player p : players()) alexLine(p, line);
    }

    private void tell(Component c) {
        for (Player p : players()) p.sendMessage(c);
    }

    // ================================================================ the bots

    /** Everything a bot is allowed to know when it decides. No one else's cards. */
    private record View(int[] hole, int[] board, int pot, int toCall, int curBet, int minTo, int maxTo,
                        int street, double skill, boolean alex, boolean wasRaiser,
                        int[] oppPf, int[] oppAggr, boolean[] oppHuman, double[] human,
                        Style style, double tilt, int bb, int callers, int raises,
                        int stack, int effStack, int playersBehind, boolean inPosition, int streetRaises) {
    }

    private View view(int i) {
        Seat s = seats.get(i);
        int pot = 0;
        for (Seat o : seats) pot += o.committed;
        List<Seat> opps = new ArrayList<>();
        int maxOppStack = 0;
        for (Seat o : seats) {
            if (o != s && o.inHand()) {
                opps.add(o);
                maxOppStack = Math.max(maxOppStack, o.stack + o.bet);
            }
        }
        int[] pf = new int[opps.size()], ag = new int[opps.size()];
        boolean[] hu = new boolean[opps.size()];
        for (int k = 0; k < opps.size(); k++) {
            pf[k] = opps.get(k).pfAction;
            ag[k] = opps.get(k).aggr;
            hu[k] = opps.get(k).human;
        }
        int toCall = Math.max(0, currentBet - s.bet);
        int maxTo = s.bet + s.stack;
        int minTo = Math.min(maxTo, currentBet + Math.max(lastRaise, bb));
        int[] b = board.stream().mapToInt(Integer::intValue).toArray();
        double[] human = new double[5];
        int counted = 0;
        for (Seat o : seats) {
            if (o == s || o.stats == null || !o.inHand()) continue;
            Stats st = o.stats;
            double[] h = {st.raiseRate(), st.vpip(), st.aggression(), st.bluffRate(), st.foldRate()};
            for (int k = 0; k < 5; k++) human[k] += h[k];
            counted++;
        }
        if (counted == 0) {
            Stats st = stats;
            human = new double[]{st.raiseRate(), st.vpip(), st.aggression(), st.bluffRate(), st.foldRate()};
        } else {
            for (int k = 0; k < 5; k++) human[k] /= counted;
        }
        boolean othersCanCall = false;
        for (Seat o : seats) if (o != s && o.inHand() && !o.allIn) othersCanCall = true;
        if (!othersCanCall) maxTo = Math.min(maxTo, currentBet); // nobody left to raise against
        int callers = 0, raises = 0;
        for (Seat o : seats) {
            if (o == s || o.out) continue;
            if (street == 0) {
                if (o.pfAction == 1) callers++;
                if (o.pfAction == 2) raises++;
            }
        }
        if (street == 0) raises = Math.max(0, (int) Math.round(Math.log(Math.max(1, currentBet / (double) bb)) / Math.log(3)));

        // Count active players still seated behind this seat (toward dealer button)
        int behind = 0;
        int nSeats = seats.size();
        for (int step = 1; step < nSeats; step++) {
            int idx = (i + step) % nSeats;
            Seat o = seats.get(idx);
            if (!o.out && !o.folded && !o.allIn) behind++;
            if (idx == dealer) break;
        }
        boolean ip = behind == 0;
        int eff = maxOppStack > 0 ? Math.min(s.stack + s.bet, maxOppStack) : (s.stack + s.bet);
        return new View(s.hole.clone(), b, pot, toCall, currentBet, minTo, maxTo, street, s.skill, s.alex,
                preflopRaiser == i, pf, ag, hu, human, s.human ? Style.TAG : s.style, s.tilt, bb, callers, raises,
                s.stack, eff, behind, ip, streetRaises);
    }

    private void scheduleBot(int i) {
        int v = version;
        View view = view(i);
        Seat s = seats.get(i);
        boolean humanWatching = false;
        for (int h : humans()) humanWatching |= seats.get(h).inHand();
        boolean watched = humanWatching;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            int[] d = decide(view);
            long delay = auto ? 1 : !watched ? 3 : d[2];
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!alive() || version != v || handOver || actor != i) return;
                List<Player> ps = players();
                Player p = ps.isEmpty() ? null : ps.get(0);
                Runnable go = () -> act(i, Act.values()[d[0]], d[1]);
                if (p == null) go.run();
                else Friend.privately(p, go);
            }, delay);
        });
    }

    /**
     * Returns {Act ordinal, raiseTo, think ticks}. Runs off the main thread: touches nothing but the view.
     * Close calls take longer to make (up to 4 seconds); easy ones are quick. Now and then a bot snaps
     * one off or tanks for no reason, so the clock doesn't give their hand away.
     */
    static int[] decide(View v) {
        double[] close = new double[2];
        int[] d = decide(v, close);
        boolean trash = v.street() == 0 && d[0] == Act.FOLD.ordinal() && close[0] < 0.3;
        return new int[]{d[0], d[1], thinkTicks(close[0], close[1], v.alex(), trash)};
    }

    /** How long a decision takes: 0 to 4 seconds, close ones longest, with the odd snap or random tank. */
    static int thinkTicks(double closeness, double stackAtStake, boolean alex, boolean trash) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double c = Math.max(0, Math.min(1, closeness));
        double size = Math.max(0, Math.min(1, stackAtStake));
        // 0 s for an obvious one, 4 s for a coin flip; a bit more when a lot of their stack is at stake
        double ticks = c * 68 + size * 12 * c + r.nextGaussian() * 4;
        if (trash) ticks = r.nextInt(10);                        // trash preflop: gone
        double x = r.nextDouble();
        if (x < 0.07) ticks = r.nextInt(8);                      // snap
        else if (x < 0.12) ticks = 55 + r.nextInt(26);           // a tank about nothing
        return (int) Math.max(0, Math.min(80, ticks));
    }

    private static int[] decide(View v, double[] close) {
        if (v.style() == Style.SOLVER) {
            return v.street() == 0 ? solverPreflop(v, close) : solverPostflop(v, close);
        }
        return v.street() == 0 ? preflop(v, close) : postflop(v, close);
    }

    // ---------------------------------------------------------------- GTO solver style (no cheating)

    // 169-hand approximate preflop percentile table (lower = stronger, 0.004 = AA, 1.00 = 72o).
    // Diagonal/upper (r1 >= r2, suited) and lower (r2 > r1, offsuit) encoded via preflopRank(c1, c2).
    private static final double[][] PREFLOP_PCT = buildPreflopTable();

    private static double[][] buildPreflopTable() {
        double[] raw = new double[169];
        double[][] score = new double[13][13];
        for (int a = 0; a < 13; a++) {
            for (int b = 0; b < 13; b++) {
                // a == b: pair; a > b: suited (high=a, low=b); a < b: offsuit (high=b, low=a)
                int hi = Math.max(a, b), lo = Math.min(a, b);
                boolean pair = a == b, suited = a > b;
                double s = hi == 12 ? 10 : hi == 11 ? 8 : hi == 10 ? 7 : hi == 9 ? 6 : (hi + 2) / 2.0;
                if (pair) {
                    s = Math.max(5.5, s * 2.15 + 0.5);
                } else {
                    if (suited) s += 2.3;
                    int gap = hi - lo - 1;
                    s -= gap == 0 ? 0 : gap == 1 ? 0.9 : gap == 2 ? 1.9 : gap == 3 ? 3.8 : 5.0;
                    if (gap <= 1 && hi < 10) s += 1.0;
                    // Wheel-ace playability bonus (A5s-A2s have nut-flush & straight blockers)
                    if (suited && hi == 12 && lo <= 3) s += 1.4;
                    // Suited connector playability bonus (T9s-54s)
                    if (suited && gap == 0 && lo >= 2 && hi <= 9) s += 0.8;
                }
                score[a][b] = s;
                raw[a * 13 + b] = s;
            }
        }
        // Compute combo-weighted percentile rank (pair=6, suited=4, offsuit=12 combos; total=1326)
        double[][] pct = new double[13][13];
        for (int a = 0; a < 13; a++) {
            for (int b = 0; b < 13; b++) {
                int better = 0;
                double me = score[a][b];
                for (int x = 0; x < 13; x++) {
                    for (int y = 0; y < 13; y++) {
                        int combos = x == y ? 6 : x > y ? 4 : 12;
                        if (score[x][y] > me) better += combos;
                    }
                }
                int myCombos = a == b ? 6 : a > b ? 4 : 12;
                pct[a][b] = (better + myCombos * 0.5) / 1326.0;
            }
        }
        return pct;
    }

    static double preflopRank(int c1, int c2) {
        int r1 = c1 / 4, r2 = c2 / 4;
        int hi = Math.max(r1, r2), lo = Math.min(r1, r2);
        if (r1 == r2) return PREFLOP_PCT[hi][hi];
        return (c1 % 4 == c2 % 4) ? PREFLOP_PCT[hi][lo] : PREFLOP_PCT[lo][hi];
    }

    private static boolean mixedHit(double rank, double cutoff, double width, ThreadLocalRandom r) {
        if (rank <= cutoff - width) return true;
        if (rank >= cutoff + width) return false;
        double prob = (cutoff + width - rank) / (2.0 * width);
        return r.nextDouble() < prob;
    }

    private static boolean isSuitedBlockerBluff(int c1, int c2) {
        if (c1 % 4 != c2 % 4) return false;
        int hi = Math.max(c1 / 4, c2 / 4), lo = Math.min(c1 / 4, c2 / 4);
        // A5s-A2s, K9s-K6s, 87s-65s
        return (hi == 12 && lo <= 3) || (hi == 11 && lo >= 4 && lo <= 7) || (hi - lo == 1 && lo >= 3 && lo <= 5);
    }

    private static int[] solverPreflop(View v, double[] close) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double rank = preflopRank(v.hole()[0], v.hole()[1]);
        int bb = Math.max(1, v.bb());
        int call = v.toCall();
        int stack = Math.max(1, v.stack());
        boolean canRaise = v.maxTo() > v.curBet();
        double effBb = v.effStack() / (double) bb;
        int behind = v.playersBehind();
        close[1] = call / (double) stack;

        // Short-stack push/fold game (<= 12 BB effective)
        if (effBb <= 12.0) {
            if (v.streetRaises() == 0 && v.curBet() <= bb) {
                double shoveCutoff = behind >= 3 ? 0.18 : behind == 2 ? 0.26 : behind == 1 ? 0.38 : 0.52;
                close[0] = 1.0 - Math.min(1.0, Math.abs(rank - shoveCutoff) / 0.08);
                if (canRaise && mixedHit(rank, shoveCutoff, 0.03, r)) return raiseTo(v, v.maxTo());
                return new int[]{(call == 0 ? Act.CHECK : Act.FOLD).ordinal(), 0};
            }
            double potOdds = call / (double) Math.max(1, v.pot() + call);
            double callCutoff = Math.max(0.05, Math.min(0.45, (1.0 - potOdds) * 0.42));
            close[0] = 1.0 - Math.min(1.0, Math.abs(rank - callCutoff) / 0.08);
            if (mixedHit(rank, callCutoff, 0.025, r)) {
                return canRaise ? raiseTo(v, v.maxTo()) : new int[]{(call == 0 ? Act.CHECK : Act.CALL).ordinal(), 0};
            }
            return new int[]{(call == 0 ? Act.CHECK : Act.FOLD).ordinal(), 0};
        }

        // Standard unopened pot (or limpers only)
        if (v.curBet() <= bb) {
            double openCutoff = behind >= 3 ? 0.22 : behind == 2 ? 0.28 : behind == 1 ? 0.36 : 0.45;
            close[0] = 1.0 - Math.min(1.0, Math.abs(rank - openCutoff) / 0.08);
            if (canRaise && mixedHit(rank, openCutoff, 0.03, r)) {
                double mult = (v.inPosition() ? 2.5 : 3.0) + v.callers();
                return raiseTo(v, (int) Math.round(bb * mult));
            }
            return new int[]{(call == 0 ? Act.CHECK : Act.FOLD).ordinal(), 0};
        }

        // Facing a single open raise
        if (v.streetRaises() <= 1) {
            double val3b = behind == 0 ? 0.060 : 0.045;
            double flatCut = v.inPosition() ? 0.20 : (call <= bb * 2.5 ? 0.24 : 0.14);
            if (v.curBet() > bb * 4.5) {
                val3b *= 0.8;
                flatCut *= 0.65;
            }
            close[0] = 1.0 - Math.min(1.0, Math.abs(rank - flatCut) / 0.08);
            if (canRaise && rank <= val3b) {
                double mult = v.inPosition() ? 3.0 : 3.5;
                return raiseTo(v, (int) Math.round(v.curBet() * mult));
            }
            if (canRaise && isSuitedBlockerBluff(v.hole()[0], v.hole()[1]) && r.nextDouble() < 0.35 && v.curBet() <= bb * 4) {
                double mult = v.inPosition() ? 3.0 : 3.5;
                return raiseTo(v, (int) Math.round(v.curBet() * mult));
            }
            if (mixedHit(rank, flatCut, 0.025, r)) return new int[]{Act.CALL.ordinal(), 0};
            return new int[]{Act.FOLD.ordinal(), 0};
        }

        // Facing a 3-bet
        if (v.streetRaises() == 2) {
            close[0] = 1.0 - Math.min(1.0, Math.abs(rank - 0.11) / 0.06);
            boolean bluff4b = isSuitedBlockerBluff(v.hole()[0], v.hole()[1]) && (v.hole()[0] / 4 == 12 || v.hole()[1] / 4 == 12);
            if (canRaise && (rank <= 0.022 || (bluff4b && r.nextDouble() < 0.22))) {
                int to = (int) Math.round(v.curBet() * 2.3);
                if (to >= v.maxTo() * 0.65) to = v.maxTo();
                return raiseTo(v, to);
            }
            if (rank <= 0.115 && call <= v.effStack() * 0.35) return new int[]{Act.CALL.ordinal(), 0};
            return new int[]{Act.FOLD.ordinal(), 0};
        }

        // Facing a 4-bet or larger
        close[0] = 1.0 - Math.min(1.0, Math.abs(rank - 0.022) / 0.04);
        boolean jam = rank <= 0.015 || (effBb <= 40 && rank <= 0.028);
        if (jam) return canRaise ? raiseTo(v, v.maxTo()) : new int[]{Act.CALL.ordinal(), 0};
        if (rank <= 0.028 && call <= v.pot() * 0.5) return new int[]{Act.CALL.ordinal(), 0};
        return new int[]{Act.FOLD.ordinal(), 0};
    }

    private static boolean hasNutBlocker(int[] hole, int[] board) {
        int[] suitCount = new int[4];
        for (int c : board) suitCount[c % 4]++;
        for (int st = 0; st < 4; st++) {
            if (suitCount[st] >= 3) {
                for (int h : hole) if (h % 4 == st && h / 4 >= 11) return true;
            }
        }
        int highBoard = -1;
        for (int c : board) highBoard = Math.max(highBoard, c / 4);
        for (int h : hole) if (h / 4 == 12 || (highBoard >= 10 && h / 4 == highBoard)) return true;
        return false;
    }

    private static boolean wetBoard(List<Integer> bl) {
        int[] suits = new int[4];
        int[] ranks = new int[13];
        for (int c : bl) {
            suits[c % 4]++;
            ranks[c / 4]++;
        }
        for (int s : suits) if (s >= 2) return true;
        for (int lo = 0; lo <= 9; lo++) {
            int conn = 0;
            for (int k = 0; k < 4; k++) if (ranks[lo + k] > 0) conn++;
            if (conn >= 3) return true;
        }
        return false;
    }

    private static int[] solverPostflop(View v, double[] close) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int n = v.oppPf().length;
        double eq = equity(v, 650); // deeper sims, zero random noise, zero tilt
        double fair = 1.0 / (n + 1);
        int pot = Math.max(1, v.pot());
        int call = v.toCall();
        boolean canRaise = v.maxTo() > v.curBet();
        int stack = Math.max(1, v.stack());
        boolean allInCall = call >= stack;
        close[1] = call / (double) stack;

        List<Integer> bl = new ArrayList<>();
        for (int c : v.board()) bl.add(c);
        int mine = Poker.best(v.hole(), bl);
        int boardAlone = bl.size() >= 5 ? Poker.boardOnly(bl) : boardScore(bl);
        int myCat = mine >> 20, boardCat = boardAlone >> 20;
        boolean piece = myCat > boardCat || (myCat == boardCat && myCat >= 1 && mine > boardAlone && usesHole(v.hole(), bl));
        boolean strongMade = myCat >= 2 && myCat > boardCat;
        boolean draw = v.street() < 3 && drawing(v.hole(), bl);
        boolean blocker = hasNutBlocker(v.hole(), v.board());
        boolean wet = wetBoard(bl);

        if (call == 0) {
            double size = v.street() == 1 ? (wet ? 0.66 : 0.33) : v.street() == 2 ? 0.70 : 0.75;
            if (v.street() == 3 && eq >= 0.85) size = 1.15; // polarized river overbet
            double valueThresh = n == 1 ? 0.65 : Math.min(0.75, 1.55 * fair);
            close[0] = 1.0 - Math.min(1.0, Math.abs(eq - valueThresh) / 0.16);
            if (canRaise && eq >= valueThresh) {
                // Slow-play ~18% of monsters on flop/turn to protect checking range
                if (eq >= 0.86 && v.street() < 3 && r.nextDouble() < 0.18) return new int[]{Act.CHECK.ordinal(), 0};
                return raise(v, size);
            }
            // Optimal bluff-to-value ratio s / (1 + 2s)
            double bluffFreq = size / (1.0 + 2.0 * size);
            if (n >= 2) bluffFreq *= 0.65;
            if (canRaise && v.wasRaiser() && v.street() == 1 && !wet && n == 1) {
                // Range c-bet on dry HU boards
                if (r.nextDouble() < 0.65) return raise(v, 0.33);
            }
            if (canRaise && eq < 0.34) {
                boolean goodBluff = draw || (v.street() == 3 && blocker);
                if (goodBluff && r.nextDouble() < Math.min(0.55, bluffFreq * 1.45)) return raise(v, size);
                if (!goodBluff && r.nextDouble() < bluffFreq * 0.25) return raise(v, size);
            }
            return new int[]{Act.CHECK.ordinal(), 0};
        }

        // Facing a bet
        double potOdds = call / (double) (pot + call);
        double potBefore = Math.max(1, pot - call);
        double mdf = potBefore / (double) (potBefore + call);
        double raiseThresh = n == 1 ? 0.78 : Math.min(0.84, 1.85 * fair);
        double implied = draw && !allInCall ? (v.street() == 1 ? 0.06 : 0.03) : 0.0;
        double need = potOdds - implied;
        close[0] = 1.0 - Math.min(1.0, Math.abs(eq - need) / 0.14);

        // Value raise (or jam at low SPR)
        if (canRaise && eq >= raiseThresh) {
            if (v.street() < 3 && r.nextDouble() < 0.20) return new int[]{Act.CALL.ordinal(), 0};
            int raiseTarget = (int) Math.round(v.curBet() * 2.8);
            if (raiseTarget >= v.maxTo() * 0.65) raiseTarget = v.maxTo();
            return raiseTo(v, raiseTarget);
        }
        // Semi-bluff raise with strong draws, or rare nut-blocker river bluff-raise
        if (canRaise && n <= 2 && !allInCall && call < potBefore * 0.85) {
            if (draw && v.street() < 3 && r.nextDouble() < 0.22) return raise(v, 0.85);
            if (v.street() == 3 && eq < 0.25 && blocker && r.nextDouble() < 0.07) return raise(v, 1.0);
        }
        // Pure pot-odds + implied-odds call
        if (eq >= need) return new int[]{Act.CALL.ordinal(), 0};
        // MDF river bluff-catch with non-air hands (prefer blockers)
        if (v.street() == 3 && n == 1 && piece && eq >= potOdds - (blocker ? 0.06 : 0.04) && r.nextDouble() < Math.min(0.75, mdf)) {
            return new int[]{Act.CALL.ordinal(), 0};
        }
        return new int[]{Act.FOLD.ordinal(), 0};
    }

    /**
     * Before the flop: each bot plays its own share of hands (a station limps half the deck, a nit
     * waits for aces), raises its own share, and calls raises with what it likes. Tilt loosens all of it.
     */
    private static int[] preflop(View v, double[] close) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Style st = v.style();
        double tilt = v.tilt();
        double c = chen(v.hole()[0], v.hole()[1]) + r.nextGaussian() * (0.6 + st.noise * 10) * (1.2 - v.skill());
        double vp = Math.min(0.92, st.vpip * (1 + 0.7 * tilt)), pr = Math.min(0.7, st.pfr * (1 + 0.6 * tilt));
        int call = v.toCall(), bb = v.bb();
        boolean canRaise = v.maxTo() > v.curBet();
        int stack = Math.max(1, v.maxTo() - (v.curBet() - call));
        close[1] = call / (double) stack;
        boolean raised = v.curBet() > bb;
        if (!raised) {
            // nobody's raised: open, limp in behind the limpers, or let it go
            double open = chenFloor(pr), play = chenFloor(vp);
            close[0] = 1 - Math.min(Math.abs(c - open), Math.abs(c - play)) / 2.5;
            if (c >= open && canRaise && r.nextDouble() > st.passive * 0.4) {
                int to = bb * 2 + (r.nextInt(3) == 0 ? bb : 0) + v.callers() * bb; // 2-3 BB, plus one per limper
                if (st == Style.MANIAC && r.nextDouble() < 0.15) to *= 2;           // the overbet open
                return raiseTo(v, to);
            }
            if (c >= play || (call <= bb / 2 && c >= play - 2)) return new int[]{(call == 0 ? Act.CHECK : Act.CALL).ordinal(), 0};
            if (call == 0) return new int[]{Act.CHECK.ordinal(), 0};
            if (r.nextDouble() < st.noise) return new int[]{Act.CALL.ordinal(), 0}; // "it was suited"
            return new int[]{Act.FOLD.ordinal(), 0};
        }
        // facing a raise: how big is it, in big blinds and as a share of the stack?
        double size = v.curBet() / (double) bb;
        double share = call / (double) stack;
        double keep = share > 0.6 ? 0.12 : share > 0.3 ? 0.2 : size <= 4 ? 0.72 : size <= 9 ? 0.48 : 0.3;
        keep = Math.min(1, keep * (1 + st.sticky * 2.5 + tilt * 0.4));
        if (v.raises() >= 2) keep *= 0.7;
        double callFloor = chenFloor(vp * keep);
        double threeBet = chenFloor(Math.max(0.025, pr * (v.raises() >= 2 ? 0.18 : 0.33) * (1 + tilt)));
        close[0] = 1 - Math.abs(c - callFloor) / 2.0;
        if (c >= threeBet && canRaise) {
            if (r.nextDouble() < 0.25 + st.passive * 0.4) return new int[]{Act.CALL.ordinal(), 0}; // trap
            if (share > 0.5 || v.raises() >= 2 && share > 0.3) return raiseTo(v, v.maxTo());   // get it in
            return raiseTo(v, (int) (v.curBet() * (2.8 + r.nextDouble() * 0.8)));
        }
        // the light 3-bet from the aggressive ones
        if (canRaise && share < 0.2 && v.raises() < 2 && r.nextDouble() < 0.03 * st.bluff * (1 + tilt))
            return raiseTo(v, (int) (v.curBet() * 3));
        if (c >= callFloor) return new int[]{Act.CALL.ordinal(), 0};
        // already put chips in, it's cheap: some people just can't let go
        if (call <= bb * 2 && r.nextDouble() < 0.05 + st.sticky) return new int[]{Act.CALL.ordinal(), 0};
        return new int[]{Act.FOLD.ordinal(), 0};
    }

    /**
     * After the flop: still the simulated odds, but read through the bot's style. Stations call
     * with any pair or draw, maniacs fire again, nits fold anything that isn't the nuts, and
     * everyone bluffs everyone, not only the humans.
     */
    private static int[] postflop(View v, double[] close) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Style st = v.style();
        double tilt = v.tilt();
        int n = v.oppPf().length;
        int sims = v.alex() ? 400 : 220;
        double eq = equity(v, sims);
        eq = Math.max(0, Math.min(1, eq + r.nextGaussian() * (0.09 * (1 - v.skill()) + st.noise)));
        double fair = 1.0 / (n + 1);
        double rel = eq / fair;
        int pot = v.pot();
        int call = v.toCall();
        double odds = call == 0 ? 0 : call / (double) (pot + call);
        boolean canRaise = v.maxTo() > v.curBet();
        boolean humanIn = false;
        for (boolean h : v.oppHuman()) humanIn |= h;
        // How much the human folds to bets, as far as this bot has noticed (the girls notice less).
        double foldRate = humanIn ? 0.4 + (v.human()[4] - 0.4) * (v.alex() ? 1.0 : 0.5) : 0.4;
        double foldFactor = Math.max(0.5, Math.min(1.8, foldRate / 0.4));
        int stack = Math.max(1, v.maxTo() - (v.curBet() - call));
        close[0] = call > 0 ? 1 - Math.abs(eq - odds) / 0.18 : 1 - Math.abs(rel - 1.4) / 0.8;
        close[1] = call > 0 ? call / (double) stack : 0;

        // what they're holding, in plain terms: did their cards make something the board doesn't have?
        List<Integer> bl = new ArrayList<>();
        for (int c : v.board()) bl.add(c);
        int mine = Poker.best(v.hole(), bl), boardAlone = bl.size() >= 5 ? Poker.boardOnly(bl) : boardScore(bl);
        int myCat = mine >> 20, boardCat = boardAlone >> 20;
        boolean piece = myCat > boardCat || (myCat == boardCat && myCat >= 1 && mine > boardAlone && usesHole(v.hole(), bl));
        boolean strongMade = myCat >= 2 && myCat > boardCat;
        boolean draw = v.street() < 3 && drawing(v.hole(), bl);

        // Monster: build the pot. The passive ones just call and hope you bet.
        // Every raise already made on this street means a better hand is needed to put in another.
        double again = 0.07 * Math.max(0, v.streetRaises() - 1);
        if ((eq > 0.64 + again || rel > 2.6 && eq > 0.45 + again) && canRaise) {
            if (r.nextDouble() < st.passive * 0.6 || (n == 1 && v.street() < 3 && call == 0 && r.nextDouble() < 0.15))
                return new int[]{(call == 0 ? Act.CHECK : Act.CALL).ordinal(), 0};
            if (st == Style.MANIAC && r.nextDouble() < 0.15 || tilt > 0.7 && r.nextDouble() < 0.15) return raiseTo(v, v.maxTo());
            return raise(v, (n >= 2 ? 0.5 : 0.6) + r.nextDouble() * 0.4);
        }
        // Good: bet for value. Bigger into players who don't fold.
        if (rel > 1.5 && eq > 0.3 && canRaise && (call == 0 || call <= pot * 0.5) && r.nextDouble() > st.passive * 0.7) {
            return raise(v, (0.35 + r.nextDouble() * 0.3) * (foldRate < 0.3 ? 1.25 : 1.0));
        }
        if (call == 0) {
            double bluff = n == 1 ? 0.22 : n == 2 ? 0.13 : 0.06;
            if (v.wasRaiser() && v.street() == 1) bluff += n == 1 ? 0.35 : n == 2 ? 0.2 : 0.08; // continuation bet
            if (draw) bluff += 0.15;                                                        // semi-bluff
            if (piece && !strongMade) bluff += 0.1;                                         // "bet my pair"
            if (humanIn) bluff *= foldFactor;
            bluff *= st.bluff * (1 + tilt) * (v.alex() ? 1.1 : 1.0);
            if (canRaise && r.nextDouble() < Math.min(0.6, bluff)) return raise(v, 0.3 + r.nextDouble() * 0.35);
            return new int[]{Act.CHECK.ordinal(), 0};
        }
        // Facing a bet.
        double margin = 0.02;
        if (!piece && !draw) margin += v.street() == 3 ? 0.08 : 0.05;     // no pair, no draw: mostly let it go
        if (call > stack * 0.5) margin += 0.03;                          // for the whole stack, be sure
        double implied = draw ? (v.street() == 1 ? 0.07 : 0.04) : 0;
        boolean allInCall = call >= stack;
        if (allInCall) implied = 0;
        double sticky = st.sticky * 0.7 + tilt * 0.04;
        if (piece) sticky += Math.max(0, st.sticky) * 0.5 + 0.01; // "I had a pair"
        if (strongMade) sticky += 0.04;
        if (call > pot * 0.7) sticky *= 0.5;            // a big bet scares off the "just a pair" crowd
        if (allInCall) sticky *= 0.3;                   // even stations think twice for everything
        double need = odds + margin - implied - sticky;
        close[0] = 1 - Math.abs(eq - need) / 0.18;
        if (eq > need) {
            // raise it up: for value with a strong hand, or a draw that wants to win now
            double raiseChance = (strongMade ? 0.18 : draw ? 0.08 : 0.03) * st.bluff * (1 - st.passive) * (1 + tilt);
            if (canRaise && n <= 2 && r.nextDouble() < raiseChance * foldFactor)
                return raise(v, 0.8 + r.nextDouble() * 0.4);
            return new int[]{Act.CALL.ordinal(), 0};
        }
        // hero call / curiosity: the river, they can't fold "just to see"
        if (v.street() == 3 && piece && call <= pot * 0.6 && !allInCall && r.nextDouble() < st.sticky + tilt * 0.05)
            return new int[]{Act.CALL.ordinal(), 0};
        // the bluff raise
        if (canRaise && n <= 2 && call < pot && r.nextDouble() < 0.035 * st.bluff * (1 + tilt) * foldFactor) return raise(v, 1.0);
        return new int[]{Act.FOLD.ordinal(), 0};
    }

    /** The board's own score before the river (fewer than five cards: pairs/trips on it). */
    private static int boardScore(List<Integer> board) {
        int[] counts = new int[13];
        for (int c : board) counts[c / 4]++;
        int best = 0, second = 0;
        for (int k : counts) {
            if (k > best) { second = best; best = k; } else if (k > second) second = k;
        }
        int cat = best >= 4 ? 7 : best == 3 ? 3 : best == 2 && second == 2 ? 2 : best == 2 ? 1 : 0;
        return cat << 20;
    }

    /** Whether one of their own cards pairs (or better) with the board. */
    private static boolean usesHole(int[] hole, List<Integer> board) {
        for (int h : hole) for (int c : board) if (h / 4 == c / 4) return true;
        return hole[0] / 4 == hole[1] / 4;
    }

    /** Four to a flush or an open-ended straight, using at least one of their cards. */
    private static boolean drawing(int[] hole, List<Integer> board) {
        int[] suits = new int[4];
        for (int c : board) suits[c % 4]++;
        for (int st = 0; st < 4; st++) {
            int own = (hole[0] % 4 == st ? 1 : 0) + (hole[1] % 4 == st ? 1 : 0);
            if (own > 0 && suits[st] + own == 4) return true;
        }
        boolean[] has = new boolean[14];
        for (int c : board) { has[c / 4 + 1] = true; if (c / 4 == 12) has[0] = true; }
        boolean[] mine = has.clone();
        for (int h : hole) { mine[h / 4 + 1] = true; if (h / 4 == 12) mine[0] = true; }
        for (int lo = 0; lo + 3 < 14; lo++) {
            boolean four = true, uses = false;
            for (int k = lo; k < lo + 4; k++) {
                if (!mine[k]) { four = false; break; }
                if (!has[k]) uses = true;
            }
            if (four && uses) return true;
        }
        return false;
    }

    /** Bet sizes people actually use: whole big blinds (whole emeralds once it's small). */
    private static int roundBet(int to, int bb) {
        int unit = to >= bb * 4 ? bb : 1;
        return Math.max(unit, Math.round(to / (float) unit) * unit);
    }

    private static int[] raiseTo(View v, int to) {
        to = roundBet(to, v.bb());
        to = Math.max(v.minTo(), Math.min(v.maxTo(), to));
        if (to <= v.curBet()) return new int[]{(v.toCall() == 0 ? Act.CHECK : Act.CALL).ordinal(), 0};
        return new int[]{Act.RAISE.ordinal(), to};
    }

    private static int[] raise(View v, double fraction) {
        int target = roundBet(v.curBet() + (int) Math.round((v.pot() + v.toCall()) * fraction), v.bb());
        target = Math.max(v.minTo(), target);
        target = Math.min(v.maxTo(), target);
        if (target <= v.curBet()) return new int[]{(v.toCall() == 0 ? Act.CHECK : Act.CALL).ordinal(), 0};
        return new int[]{Act.RAISE.ordinal(), target};
    }

    // ---------------------------------------------------------------- odds against likely hands

    private static final double[] CHEN_SORTED;

    static {
        double[] all = new double[1326];
        int k = 0;
        for (int a = 0; a < 52; a++) for (int b = a + 1; b < 52; b++) all[k++] = chen(a, b);
        Arrays.sort(all);
        CHEN_SORTED = all; // ascending
    }

    /** Bill Chen's quick score for a starting hand. Higher is better. */
    static double chen(int a, int b) {
        int ra = a / 4, rb = b / 4, hi = Math.max(ra, rb), lo = Math.min(ra, rb);
        double s = hi == 12 ? 10 : hi == 11 ? 8 : hi == 10 ? 7 : hi == 9 ? 6 : (hi + 2) / 2.0;
        if (ra == rb) return Math.max(5, s * 2);
        if (a % 4 == b % 4) s += 2;
        int gap = hi - lo - 1;
        s -= gap == 0 ? 0 : gap == 1 ? 1 : gap == 2 ? 2 : gap == 3 ? 4 : 5;
        if (gap <= 1 && hi < 10) s += 1;
        return s;
    }

    /** The Chen score a hand needs to be in the top {@code frac} of all hands. */
    private static double chenFloor(double frac) {
        frac = Math.max(0.03, Math.min(1, frac));
        int idx = (int) Math.round((1 - frac) * (CHEN_SORTED.length - 1));
        return CHEN_SORTED[idx];
    }

    private static int bestOf(int a, int b, int[] board, int boardLen) {
        int[] hole = {a, b};
        List<Integer> bl = new ArrayList<>(boardLen);
        for (int i = 0; i < boardLen; i++) bl.add(board[i]);
        return Poker.best(hole, bl);
    }

    /**
     * This bot's chance of winning, simulated: the other players get hands that fit what they did
     * (raised before the flop = a strong starting hand; betting after = usually something made,
     * sometimes a bluff), then the rest of the board is dealt out.
     */
    static double equity(View v, int sims) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int n = v.oppPf().length;
        if (n == 0) return 1;
        boolean[] used = new boolean[52];
        used[v.hole()[0]] = used[v.hole()[1]] = true;
        for (int c : v.board()) used[c] = true;
        int[] pool = new int[52];
        int pn = 0;
        for (int c = 0; c < 52; c++) if (!used[c]) pool[pn++] = c;
        int bl = v.board().length;

        double[] chenMin = new double[n];
        int[] madeMin = new int[n];
        double[] bluff = new double[n];
        double sk = v.alex() ? 1.0 : 0.5; // how much of what it knows about the human a bot uses
        for (int k = 0; k < n; k++) {
            double raiseRate = 0.2, vpip = 0.4, aggro = 0.45, bl0 = 0.2;
            if (v.oppHuman()[k]) {
                raiseRate += (v.human()[0] - raiseRate) * sk;
                vpip += (v.human()[1] - vpip) * sk;
                aggro += (v.human()[2] - aggro) * sk;
                bl0 += (v.human()[3] - bl0) * sk;
            }
            double frac = v.oppPf()[k] == 2 ? raiseRate : v.oppPf()[k] == 1 ? vpip : 1.0;
            chenMin[k] = frac >= 1 ? -99 : chenFloor(frac);
            bluff[k] = bl0;
            madeMin[k] = Integer.MIN_VALUE;
            if (v.oppAggr()[k] > 0 && bl >= 3) {
                // what a betting hand usually beats: the (1 - aggression) quantile of random hands here
                int samples = 120;
                int[] sc = new int[samples];
                for (int s = 0; s < samples; s++) {
                    int i1 = r.nextInt(pn), i2 = r.nextInt(pn - 1);
                    if (i2 >= i1) i2++;
                    sc[s] = bestOf(pool[i1], pool[i2], v.board(), bl);
                }
                Arrays.sort(sc);
                madeMin[k] = sc[(int) Math.min(samples - 1, Math.max(0, (1 - aggro) * samples))];
            }
        }

        double total = 0;
        int[] sim = new int[5];
        int[] oppA = new int[n], oppB = new int[n];
        boolean[] taken = new boolean[52];
        List<Integer> boardList = new ArrayList<>(5);
        for (int s = 0; s < sims; s++) {
            Arrays.fill(taken, false);
            for (int k = 0; k < n; k++) {
                int a = -1, b = -1;
                for (int tries = 0; tries < 10; tries++) {
                    int c1 = pool[r.nextInt(pn)], c2 = pool[r.nextInt(pn)];
                    if (c1 == c2 || taken[c1] || taken[c2]) continue;
                    a = c1;
                    b = c2;
                    boolean fits = chen(c1, c2) >= chenMin[k] || r.nextDouble() < 0.06;
                    if (fits && madeMin[k] != Integer.MIN_VALUE && bestOf(c1, c2, v.board(), bl) < madeMin[k])
                        fits = r.nextDouble() < bluff[k];
                    if (fits) break;
                }
                if (a < 0) { // couldn't find one: any two free cards
                    do {
                        a = pool[r.nextInt(pn)];
                        b = pool[r.nextInt(pn)];
                    } while (a == b || taken[a] || taken[b]);
                }
                taken[a] = taken[b] = true;
                oppA[k] = a;
                oppB[k] = b;
            }
            for (int i = 0; i < bl; i++) sim[i] = v.board()[i];
            for (int i = bl; i < 5; i++) {
                int c;
                do {
                    c = pool[r.nextInt(pn)];
                } while (taken[c]);
                taken[c] = true;
                sim[i] = c;
            }
            boardList.clear();
            for (int c : sim) boardList.add(c);
            int mine = Poker.best(v.hole(), boardList);
            int better = 0, ties = 0;
            for (int k = 0; k < n; k++) {
                int o = Poker.best(new int[]{oppA[k], oppB[k]}, boardList);
                if (o > mine) {
                    better++;
                    break;
                }
                if (o == mine) ties++;
            }
            if (better == 0) total += 1.0 / (ties + 1);
        }
        return total / sims;
    }

    // ================================================================ Alex's face

    private void setMood() {
        Seat a = seats.get(alexIndex());
        if (!a.inHand()) {
            setFace(4, "out of the hand");
            return;
        }
        // At this table he's hard to read: mostly a poker face, and the tells are weaker than heads-up.
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double strength = board.size() < 3 ? chen(a.hole[0], a.hole[1]) / 20.0
                : ((Poker.best(a.hole, board) >> 20) + 1) / 9.0;
        double x = r.nextDouble();
        if (x < 0.55) setFace(r.nextBoolean() ? 0 : 7, null);
        else if (strength > 0.5) setFace(x < 0.8 ? 1 : 2, null);
        else setFace(x < 0.8 ? 3 : 4, null);
    }

    private void alexReacts(Act a) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (a == Act.FOLD) setFace(r.nextBoolean() ? 4 : 6, null);
        else if (r.nextDouble() < 0.3) setMood();
    }

    private static final String[] MOOD_WORDS = {"poker face", "smug", "grinning", "sweating", "frowning", "shocked",
            "fuming", "thinking hard"};

    private void setFace(int i, String word) {
        mood = i;
        moodWord = word != null ? word : MOOD_WORDS[i];
    }

    // ================================================================ the table

    // Where each seat sits on the drawing: centre column and top row. Clockwise from you.
    private static final int[][] LAYOUT = {
            {33, 12}, {21, 12}, {5, 8}, {5, 3}, {15, 0}, {27, 0}, {39, 0}, {51, 0}, {61, 3}, {61, 8}, {45, 12}};
    private final List<int[]> layout = new ArrayList<>();
    private static final int W = 67, H = 15;

    private static final String RANKS = "23456789TJQKA";
    private static final String SUIT_LETTERS = "shdc";
    private static final TextColor[] SUIT_COLORS = {NamedTextColor.WHITE, NamedTextColor.RED,
            NamedTextColor.AQUA, NamedTextColor.GREEN};
    private static final String[] SUITS = {"♠", "♥", "♦", "♣"};

    private final char[][] grid = new char[H][W];
    private final TextColor[][] gcol = new TextColor[H][W];

    private void text(int x, int y, String s, TextColor c) {
        for (int i = 0; i < s.length(); i++) {
            int xx = x + i;
            if (xx < 0 || xx >= W || y < 0 || y >= H) continue;
            grid[y][xx] = s.charAt(i);
            gcol[y][xx] = c;
        }
    }

    private void centered(int cx, int y, String s, TextColor c) {
        if (s.length() > 11) s = s.substring(0, 11);
        text(cx - s.length() / 2, y, s, c);
    }

    private void cardAt(int x, int y, int card) {
        text(x, y, String.valueOf(RANKS.charAt(card / 4)), SUIT_COLORS[card % 4]);
        text(x + 1, y, String.valueOf(SUIT_LETTERS.charAt(card % 4)), SUIT_COLORS[card % 4]);
    }

    private Component drawTable() {
        for (char[] row : grid) Arrays.fill(row, ' ');
        for (TextColor[] row : gcol) Arrays.fill(row, NamedTextColor.GRAY);
        // the felt
        TextColor rail = NamedTextColor.DARK_GREEN;
        int x0 = 12, x1 = 54, y0 = 3, y1 = 11;
        for (int x = x0 + 1; x < x1; x++) {
            text(x, y0, "─", rail);
            text(x, y1, "─", rail);
        }
        for (int y = y0 + 1; y < y1; y++) {
            text(x0, y, "│", rail);
            text(x1, y, "│", rail);
        }
        text(x0, y0, "╭", rail);
        text(x1, y0, "╮", rail);
        text(x0, y1, "╰", rail);
        text(x1, y1, "╯", rail);
        // board and pot
        int bx = 33 - 7;
        for (int i = 0; i < 5; i++) {
            if (i < board.size()) cardAt(bx + i * 3, 6, board.get(i));
            else text(bx + i * 3, 6, "--", NamedTextColor.DARK_GRAY);
        }
        int pot = 0;
        for (Seat s : seats) pot += s.committed;
        String potText = handOver ? "" : "Pot " + pot;
        text(33 - potText.length() / 2, 8, potText, NamedTextColor.GOLD);
        // seats
        for (int i = 0; i < seats.size(); i++) {
            Seat s = seats.get(i);
            int cx = layout.get(i)[0], y = layout.get(i)[1];
            boolean turn = !handOver && i == actor;
            String name = (turn ? ">" : "") + s.name + (i == dealer ? " D" : "");
            TextColor nc = turn ? NamedTextColor.YELLOW : s.human ? NamedTextColor.WHITE
                    : s.alex ? NamedTextColor.GREEN : NamedTextColor.LIGHT_PURPLE;
            if (s.folded && !s.out) nc = NamedTextColor.DARK_GRAY;
            centered(cx, y, name, nc);
            centered(cx, y + 1, s.out ? "out" : String.valueOf(s.stack), NamedTextColor.GOLD);
            boolean showCards = s.human || (showAll && s.inHand());
            if (s.out) continue;
            if (s.folded) centered(cx, y + 2, "fold", NamedTextColor.DARK_GRAY);
            else if (showCards) {
                cardAt(cx - 2, y + 2, s.hole[0]);
                cardAt(cx + 1, y + 2, s.hole[1]);
            } else if (!s.last.isEmpty()) centered(cx, y + 2, s.last, NamedTextColor.YELLOW);
            else centered(cx, y + 2, "?? ??", NamedTextColor.DARK_GRAY);
        }
        // grid -> text, one run per colour
        TextComponent.Builder out = Component.text();
        for (int y = 0; y < H; y++) {
            if (y > 0) out.append(Component.newline());
            int x = 0;
            while (x < W) {
                TextColor c = gcol[y][x];
                int e = x;
                StringBuilder sb2 = new StringBuilder();
                while (e < W && (gcol[y][e].equals(c) || grid[y][e] == ' ')) {
                    sb2.append(grid[y][e]);
                    e++;
                }
                out.append(Component.text(sb2.toString(), c));
                x = e;
            }
        }
        return out.build().font(UNIFORM);
    }

    private static Component bigCard(int c) {
        String rank = RANKS.charAt(c / 4) == 'T' ? "10" : String.valueOf(RANKS.charAt(c / 4));
        return Component.text("[" + rank + SUITS[c % 4] + "]", SUIT_COLORS[c % 4]).decorate(TextDecoration.BOLD);
    }

    private void note(Component c) {
        log.add(c);
        while (log.size() > 6) log.remove(0);
    }

    private void show() {
        if (auto || !alive()) return;
        sync();
        if (scene != null && handOver && !shownAfterHand) {
            // let the chips (and the sparkles) land first
            shownAfterHand = true;
            for (Player p : players()) p.closeDialog();
            int v0 = version;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (version == v0 && alive()) show();
            }, 45L);
            return;
        }
        if (!handOver) shownAfterHand = false;
        for (int i : humans()) {
            Player p = Bukkit.getPlayer(seats.get(i).pid);
            if (p != null) showTo(i, p);
        }
    }

    private void showTo(int seatIndex, Player p) {
        Seat me = seats.get(seatIndex);
        boolean yourTurn = !handOver && actor == seatIndex;
        if (scene != null && !handOver && !yourTurn) {
            // watch the table: the menu only comes up when it's on you
            p.closeDialog();
            int pot = 0;
            for (Seat s : seats) pot += s.committed;
            // the cards stay on screen while you wait: the board, then yours
            var bar = Component.text();
            for (int c : board) bar.append(TableScene.cardText(c)).append(Component.text(" "));
            if (!board.isEmpty()) bar.append(Component.text("  "));
            if (hand > 0 && me.inHand()) bar.append(Component.text("You ", NamedTextColor.WHITE))
                    .append(TableScene.cardText(me.hole[0])).append(Component.text(" ")).append(TableScene.cardText(me.hole[1]))
                    .append(Component.text("  "));
            bar.append(Component.text(seats.get(actor).name + " thinking", NamedTextColor.YELLOW))
                    .append(Component.text("  Pot " + pot + "  Stack " + me.stack, NamedTextColor.GOLD));
            p.sendActionBar(bar.build());
            return;
        }
        var nl = Component.newline();

        int potNow = 0;
        for (Seat s : seats) potNow += s.committed;
        var mid = Component.text();
        mid.append(Component.text("Board ", NamedTextColor.GRAY));
        for (int i = 0; i < 5; i++) {
            if (i < board.size()) mid.append(bigCard(board.get(i)));
            else mid.append(Component.text("[  ]", NamedTextColor.DARK_GRAY));
            mid.append(Component.text(" "));
        }
        if (!handOver) mid.append(Component.text("  Pot " + potNow, NamedTextColor.GOLD));
        mid.append(nl).append(Component.text("You  ", NamedTextColor.WHITE));
        if (!me.out && hand > 0 && me.inHand()) {
            mid.append(bigCard(me.hole[0])).append(Component.text(" ")).append(bigCard(me.hole[1]));
            if (board.size() >= 3) mid.append(Component.text("  " + Poker.handName(Poker.best(me.hole, board)), NamedTextColor.GRAY));
        } else if (me.folded && !me.out) {
            mid.append(Component.text("folded", NamedTextColor.DARK_GRAY));
        }
        String unit = lifeMode ? "chips" : "emeralds";
        mid.append(nl).append(Component.text("Your stack: " + me.stack + " " + unit, NamedTextColor.GOLD));
        if (lifeMode) {
            mid.append(Component.text("   Blinds " + sb + "/" + bb, NamedTextColor.GRAY));
        }
        if (yourTurn) {
            int call = Math.max(0, currentBet - me.bet);
            if (call > 0) mid.append(Component.text("   to call: " + call, NamedTextColor.YELLOW));
        }
        if (handOver && (!lastSummary.isEmpty() || !lastShowdown.isEmpty())) {
            for (Component l : lastSummary) mid.append(nl).append(l);
            if (!lastShowdown.isEmpty()) {
                mid.append(nl).append(Component.text("Showdown:", NamedTextColor.YELLOW));
                for (Component l : lastShowdown) mid.append(nl).append(l);
            }
        } else {
            for (int i = Math.max(0, log.size() - 2); i < log.size(); i++) mid.append(nl).append(log.get(i));
        }

        List<Component> body = scene != null ? List.of(mid.build()) : List.of(drawTable(), mid.build());
        Slider slider = null;

        List<Button> buttons = new ArrayList<>();
        int v = version;
        if (me.stack <= 0 && handOver) {
            buttons.add(new Button("Leave (busted)", pl -> cashOut(pl)));
        } else if (handOver) {
            int waiting = 0;
            for (int h : humans()) if (seats.get(h).stack > 0 && !seats.get(h).ready) waiting++;
            buttons.add(new Button(humans().size() > 1 ? "Ready (" + waiting + " to go)" : "Next hand", pl -> {
                if (version == v && alive()) ready(pl);
            }));
            if (lifeMode) {
                if (toggleMusic != null) {
                    boolean on = musicOn == null || Boolean.TRUE.equals(musicOn.get());
                    buttons.add(new Button("Music: " + (on ? "ON" : "OFF"), pl -> {
                        toggleMusic.run();
                        if (version == v && alive()) showTo(seatIndex, pl);
                    }));
                }
                buttons.add(new Button("Give up (forfeit)", this::forfeitLife));
            } else {
                buttons.add(new Button("Cash out (" + emeraldsFor(me.stack) + " emeralds)", pl -> cashOut(pl)));
            }
        } else if (actor == seatIndex) {
            int call = Math.max(0, currentBet - me.bet);
            int maxTo = me.bet + me.stack;
            int minTo = Math.min(maxTo, currentBet + Math.max(lastRaise, bb));
            int pot = 0;
            for (Seat s : seats) pot += s.committed;
            if (call > 0) {
                buttons.add(new Button("Fold", pl -> mine(pl, v, Act.FOLD, 0)));
                buttons.add(new Button(call >= me.stack ? "Call all in (" + me.stack + ")" : "Call " + call,
                        pl -> mine(pl, v, Act.CALL, 0)));
            } else {
                buttons.add(new Button("Check", pl -> mine(pl, v, Act.CHECK, 0)));
            }
            if (me.stack > call) {
                String word = currentBet == 0 ? "Bet" : "Raise to";
                int full = Math.min(maxTo, Math.max(minTo, currentBet + pot + call));
                if (minTo < maxTo) {
                    slider = new Slider(minTo, maxTo, Math.min(maxTo, Math.max(minTo, roundBet(currentBet + (pot + call) / 2, bb))), 1,
                            (currentBet == 0 ? "Bet (" : "Raise to (") + unit + ")");
                    buttons.add(new Button(word + " (slider)", null, (pl, amt) -> mine(pl, v, Act.RAISE, amt)));
                    if (full > minTo && full < maxTo) buttons.add(new Button("Pot (" + full + ")", pl -> mine(pl, v, Act.RAISE, full)));
                }
                buttons.add(new Button("All in (" + maxTo + ")", pl -> mine(pl, v, Act.RAISE, maxTo)));
            }
        } else {
            buttons.add(new Button(seats.get(actor).name + " is thinking...", null));
        }
        Component title = lifeMode
                ? Component.text("BET YOUR LIFE — HELL'S TABLE", TextColor.color(0xFF2E93))
                : Component.text("Cash Game: Alex + the girls", NamedTextColor.GREEN);
        render(p, title, body, buttons, slider);
    }

    private void mine(Player pl, int v, Act a, int raiseTo) {
        int i = seatIndex(pl.getUniqueId());
        if (i < 0 || version != v || handOver || actor != i || !alive()) return;
        act(i, a, raiseTo);
    }

    record Button(String label, Consumer<Player> onClick, java.util.function.BiConsumer<Player, Integer> withAmount) {
        Button(String label, Consumer<Player> onClick) {
            this(label, onClick, null);
        }
    }

    /** A bet slider: from, to, where it starts, step. */
    record Slider(int min, int max, int initial, int step, String label) {
        Slider(int min, int max, int initial, int step) {
            this(min, max, initial, step, "Bet");
        }
    }

    static void render(Player p, Component title, List<Component> body, List<Button> buttons, Slider slider) {
        UUID id = p.getUniqueId();
        List<ActionButton> actions = new ArrayList<>();
        for (Button b : buttons) {
            DialogAction action = b.onClick() == null && b.withAmount() == null ? null : DialogAction.customClick(
                    (view, audience) -> {
                        Float f = b.withAmount() == null || slider == null ? null : view.getFloat("bet");
                        int step = slider == null ? 1 : Math.max(1, slider.step());
                        int amt = f == null || slider == null ? 0
                                : Math.max(slider.min(), Math.min(slider.max(), Math.round(f / step) * step));
                        Bukkit.getScheduler().runTask(FriendNPCsPlugin.get(), () -> {
                            Player pl = Bukkit.getPlayer(id);
                            if (pl == null || !FriendNPCsPlugin.get().running()) return;
                            Friend.privately(pl, () -> {
                                if (b.withAmount() != null) b.withAmount().accept(pl, amt);
                                else b.onClick().accept(pl);
                            });
                        });
                    },
                    ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(30)).build());
            Component tip = b.label().equals("Forfeit") ? Component.text("Leave the table. Alex keeps your buy-in.")
                    : b.label().startsWith("Give up") ? Component.text("Keep your pack, walk pale for a full day.")
                    : b.withAmount() != null ? Component.text("Bets what the slider says.") : null;
            actions.add(ActionButton.create(Component.text(b.label()), tip, 128, action));
        }
        List<DialogBody> bodies = new ArrayList<>();
        for (Component c : body) bodies.add(DialogBody.plainMessage(c, 400));
        List<io.papermc.paper.registry.data.dialog.input.DialogInput> inputs = new ArrayList<>();
        if (slider != null) {
            inputs.add(io.papermc.paper.registry.data.dialog.input.DialogInput
                    .numberRange("bet", Component.text(slider.label()), slider.min(), slider.max())
                    .width(300).initial((float) slider.initial()).step((float) Math.max(1, slider.step())).build());
        }
        Dialog dialog = Dialog.create(d -> d.empty()
                .base(DialogBase.builder(title).canCloseWithEscape(false).body(bodies).inputs(inputs).build())
                .type(DialogType.multiAction(actions).columns(3).build()));
        p.showDialog(dialog);
    }

    private static String pick(String... lines) {
        return lines[ThreadLocalRandom.current().nextInt(lines.length)];
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        CashTable t = TABLES.get(e.getPlayer().getUniqueId());
        if (t == null) t = PENDING.get(e.getPlayer().getUniqueId());
        if (t != null) t.cashOut(e.getPlayer());
    }
}
