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
 * The cash game: no-limit Hold'em for emeralds at a full table, you against Alex and his 9 girls.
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

    private static final Map<UUID, CashTable> TABLES = new HashMap<>();
    private static final Key UNIFORM = Key.key("minecraft", "uniform"); // fixed-width font: lets the table line up
    private static final Key FACE_FONT = Key.key("friendnpcs", "faces");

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
    private final int buyIn, startChips, sb, bb;
    private final List<Seat> seats = new ArrayList<>();
    private final Stats stats;

    private final int[] deck = new int[52];
    private int next;
    private final List<Integer> board = new ArrayList<>();
    private int street, currentBet, lastRaise, actor, dealer, hand, preflopRaiser = -1;
    private boolean handOver = true, showAll, pfCounted;
    private int version;
    private final List<Component> log = new ArrayList<>();
    private int mood; // index into Poker.FACES
    // self-test: every seat (yours too) is a bot, and the chip count is checked after every hand
    private boolean auto;
    private int autoHands, rebuyChips, showdowns, sidePots;
    private org.bukkit.command.CommandSender autoReport;
    private String moodWord = "poker face";
    private TableScene scene; // the table in the world (not in the self-test)
    private final List<Integer> slots = new ArrayList<>(); // each seat's place round the physical table
    private boolean dealtToScene;

    private CashTable() { // the listener
        plugin = null; alexFriend = null; pid = null; buyIn = startChips = sb = bb = 0; stats = null;
    }

    private CashTable(FriendNPCsPlugin plugin, Friend alexFriend, Player p, int buyIn) {
        this(plugin, alexFriend, p.getName(), p.getUniqueId(), buyIn);
    }

    private CashTable(FriendNPCsPlugin plugin, Friend alexFriend, String playerName, UUID pid, int buyIn) {
        this.plugin = plugin;
        this.alexFriend = alexFriend;
        this.pid = pid;
        this.buyIn = buyIn;
        var cfg = plugin.getConfig();
        this.startChips = cfg.getInt("poker.cash.chips", 1000);
        this.sb = cfg.getInt("poker.cash.small-blind", 5);
        this.bb = cfg.getInt("poker.cash.big-blind", 10);
        this.stats = Stats.load(plugin.data(), pid);

        double girlSkill = cfg.getDouble("poker.cash.girls-skill", 0.8);
        int girls = Math.max(0, Math.min(9, cfg.getInt("poker.cash.girls", 9)));
        List<String> names = alexFriend instanceof Alex a ? new ArrayList<>(a.crewNames()) : new ArrayList<>();
        if (names.isEmpty()) names.addAll(cfg.getStringList("friends.alex.followers.names"));
        // Seat order runs clockwise from you (bottom middle). Alex sits across from you at the top.
        String[] order = new String[11];
        order[0] = playerName;
        order[5] = "Alex";
        int gi = 0;
        for (int i = 1; i < 11; i++) {
            if (i == 5) continue;
            order[i] = gi < girls ? (gi < names.size() ? names.get(gi) : "Girl " + (gi + 1)) : null;
            gi++;
        }
        for (int i = 0; i < 11; i++) {
            if (order[i] == null) continue;
            boolean human = i == 0, alex = i == 5;
            seats.add(new Seat(order[i], human, alex, human ? 1 : alex ? 1.0 : girlSkill, startChips));
            layout.add(LAYOUT[i]);
            slots.add(i <= 5 ? i : i + 1); // place 6 is the dealer's
        }
        dealer = ThreadLocalRandom.current().nextInt(seats.size());
    }

    public static Listener listener() {
        return new CashTable();
    }

    public static boolean seated(Player p) {
        return TABLES.containsKey(p.getUniqueId());
    }

    public static void reopen(Player p) {
        CashTable t = TABLES.get(p.getUniqueId());
        if (t != null) t.show();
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
        for (CashTable t : new ArrayList<>(TABLES.values())) {
            Player p = Bukkit.getPlayer(t.pid);
            if (t.scene != null) t.scene.remove();
            if (p != null) {
                Seat me = t.seats.get(0);
                t.payOut(p, me.stack + (t.handOver ? 0 : me.committed));
                p.closeDialog();
                p.sendMessage(Component.text("The cash game got called off. Your chips were cashed out.", NamedTextColor.GRAY));
            }
            t.stats.save(t.plugin.data(), t.pid);
        }
        TABLES.clear();
    }

    // ================================================================ sitting down

    public static void sitDown(FriendNPCsPlugin plugin, Player p, Friend alex) {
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
        int buyIn = plugin.getConfig().getInt("poker.cash.buy-in-emeralds", 32);
        if (Friend.countPlain(p.getInventory(), Material.EMERALD) < buyIn) {
            p.sendMessage(Component.text("<Alex> buy-in's " + buyIn + " emeralds. the girls don't play for free.",
                    NamedTextColor.GREEN));
            return;
        }
        Friend.removePlain(p.getInventory(), Material.EMERALD, buyIn);
        CashTable t = new CashTable(plugin, alex, p, buyIn);
        TABLES.put(p.getUniqueId(), t);
        t.scene = TableScene.build(plugin, alex, p, t.looks());
        t.alexLine(p, pick("oh you're back. girls, sit down. we're eating tonight",
                "full table. hope you brought more than " + buyIn + " emeralds",
                "everyone here plays better than you. no offense"));
        t.scene.dealerSays(pick("welcome to the table. shuffle up and deal", "buy-in's in. cards in the air",
                "no phones at the table. that means you, Alex"));
        t.newHand();
    }

    private Player player() {
        return Bukkit.getPlayer(pid);
    }

    /** /friends tabletest: the table with Alex, his girls and a stand-in in your chair. */
    public static void preview(FriendNPCsPlugin plugin, Friend alex, org.bukkit.Location at) {
        CashTable t = new CashTable(plugin, alex, "You", UUID.randomUUID(), 32);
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
            if (s.human) {
                skin = null;
                c = NamedTextColor.WHITE;
            } else if (s.alex) {
                skin = alexFriend.look();
                c = NamedTextColor.GREEN;
            } else {
                skin = skins.isEmpty() ? NpcBody.Skin.of(null, "girl" + (1 + gi % 3)) : NpcBody.Skin.of(skins.get(gi % skins.size()));
                c = NamedTextColor.LIGHT_PURPLE;
                gi++;
            }
            l.add(new TableScene.SeatLook(s.name, skin, c, slots.get(i), s.human));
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
        Seat me = seats.get(0);
        int[] mine = hand > 0 && me.inHand() ? me.hole : null;
        String key = mine == null ? "-" : mine[0] + "," + mine[1];
        if (!key.equals(yourCardsKey)) {
            yourCardsKey = key;
            scene.yourCards(mine);
        }
    }

    private String yourCardsKey = "";
    private boolean shownAfterHand;

    private int emeraldsFor(int chips) {
        return (int) Math.floor(chips * (double) buyIn / startChips);
    }

    private void payOut(Player p, int chips) {
        int e = emeraldsFor(chips);
        if (e > 0) Friend.give(p, new ItemStack(Material.EMERALD, e));
    }

    private void cashOut(Player p) {
        if (TABLES.get(pid) != this) return;
        TABLES.remove(pid);
        Seat me = seats.get(0);
        int chips = me.stack; // anything already in the pot stays there
        stats.save(plugin.data(), pid);
        if (scene != null) scene.remove();
        if (p == null) return;
        p.closeDialog();
        payOut(p, chips);
        int e = emeraldsFor(chips);
        int diff = e - buyIn;
        p.sendMessage(Component.text("You cashed out " + chips + " chips for " + e + " emeralds ("
                + (diff >= 0 ? "+" : "") + diff + ").", diff >= 0 ? NamedTextColor.GOLD : NamedTextColor.RED));
        alexLine(p, diff > 0
                ? pick("hit and run. classic", "the girls will remember this", "enjoy it. it won't happen again")
                : pick("thanks for playing. and paying", "come back anytime. seriously. please", "gg"));
    }

    // ================================================================ dealing

    private void newHand() {
        shownAfterHand = false;
        Seat me = seats.get(0);
        if (me.stack <= 0) {
            handOver = true;
            show();
            return;
        }
        hand++;
        for (Seat s : seats) {
            if (!s.human && s.stack < bb * 2) { // the bots rebuy
                rebuyChips += startChips - s.stack;
                s.stack = startChips;
                if (s.alex) note(Component.text("Alex rebuys. \"that was a warmup.\"", NamedTextColor.GREEN));
            }
            s.out = s.stack <= 0;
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
        showAll = false;
        handOver = false;
        pfCounted = false;
        preflopRaiser = -1;
        int sbSeat = nextWith(dealer, s -> !s.out);
        int bbSeat = nextWith(sbSeat, s -> !s.out);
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
                if (street == 0) s.pfAction = Math.max(s.pfAction, 1);
            }
            case RAISE -> {
                int before = currentBet;
                put(i, raiseTo - s.bet);
                if (s.bet - before >= lastRaise) lastRaise = s.bet - before;
                currentBet = Math.max(currentBet, s.bet);
                for (Seat o : seats) if (o != s && o.inHand() && !o.allIn) o.acted = false;
                s.last = s.allIn ? "ALL IN" : (before == 0 ? "bet " : "raise ") + s.bet;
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

    /** Keeps notes on how the human plays. */
    private void record(Seat s, Act a, int toCall) {
        if (street == 0 && !pfCounted) {
            pfCounted = true;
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
    }

    private void endStreet() {
        for (Seat s : seats) {
            s.bet = 0;
            s.acted = false;
            if (s.inHand() && !s.last.equals("fold") && !s.last.equals("ALL IN")) s.last = "";
        }
        currentBet = 0;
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
            board.add(deck[next++]);
            board.add(deck[next++]);
            board.add(deck[next++]);
        } else {
            board.add(deck[next++]);
        }
        if (scene != null && ThreadLocalRandom.current().nextInt(3) == 0)
            scene.dealerSays(street == 1 ? pick("flop", "here's the flop", "FLOP") : street == 2 ? pick("turn", "turn card") : pick("river", "the river. here we go"));
        setMood();
        actor = dealer;
        proceed();
    }

    private void win(int i) {
        int total = 0;
        for (Seat s : seats) total += s.committed;
        seats.get(i).stack += total;
        note(Component.text(seats.get(i).name + " wins " + total + ".", NamedTextColor.GOLD));
        if (scene != null) scene.collect(i, total, total >= bb * 20);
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
            distributed += potSize;
            prev = lv;
        }
        for (int i = 0; i < n; i++) {
            if (won[i] > 0) {
                seats.get(i).stack += won[i];
                note(Component.text(seats.get(i).name + " wins " + won[i] + " with " + Poker.handName(score[i]) + ".",
                        NamedTextColor.GOLD));
                if (scene != null) scene.collect(i, won[i], won[i] >= bb * 20);
            }
        }
        // what the human showed down, for the notes
        Seat me = seats.get(0);
        if (me.inHand() && me.aggr > 0) {
            stats.sdAggr++;
            if ((score[0] >> 20) <= 1) stats.sdBluff++;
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
        for (Seat s : seats) s.bet = 0;
        if (auto) {
            autoCheck();
            return;
        }
        if (hand % 5 == 0) stats.save(plugin.data(), pid);
        show();
    }

    /** Admin self-test: an all-bot table plays {@code hands} hands; reports chip totals and the drawing. */
    public static void selfTest(FriendNPCsPlugin plugin, Friend alex, org.bukkit.command.CommandSender to, int hands) {
        UUID id = UUID.randomUUID();
        CashTable t = new CashTable(plugin, alex, "Tester", id, 32);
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
        if (!ok || hand >= autoHands || seats.get(0).stack <= 0) {
            TABLES.remove(pid);
            autoReport.sendMessage("cash test: " + hand + " hands, " + showdowns + " showdowns, " + sidePots
                    + " with side pots. chips " + total + " / expected " + expected + (ok ? " OK" : " MISMATCH"));
            StringBuilder sb = new StringBuilder();
            for (Seat s : seats) sb.append(s.name).append('=').append(s.stack).append(' ');
            autoReport.sendMessage("stacks: " + sb + "(rebuys " + rebuyChips + ")");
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
        alexLine(player(), line);
    }

    // ================================================================ the bots

    /** Everything a bot is allowed to know when it decides. No one else's cards. */
    private record View(int[] hole, int[] board, int pot, int toCall, int curBet, int minTo, int maxTo,
                        int street, double skill, boolean alex, boolean wasRaiser,
                        int[] oppPf, int[] oppAggr, boolean[] oppHuman, double[] human) {
    }

    private View view(int i) {
        Seat s = seats.get(i);
        int pot = 0;
        for (Seat o : seats) pot += o.committed;
        List<Seat> opps = new ArrayList<>();
        for (Seat o : seats) if (o != s && o.inHand()) opps.add(o);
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
        double[] human = {stats.raiseRate(), stats.vpip(), stats.aggression(), stats.bluffRate(), stats.foldRate()};
        boolean othersCanCall = false;
        for (Seat o : seats) if (o != s && o.inHand() && !o.allIn) othersCanCall = true;
        if (!othersCanCall) maxTo = Math.min(maxTo, currentBet); // nobody left to raise against
        return new View(s.hole.clone(), b, pot, toCall, currentBet, minTo, maxTo, street, s.skill, s.alex,
                preflopRaiser == i, pf, ag, hu, human);
    }

    private void scheduleBot(int i) {
        int v = version;
        View view = view(i);
        Seat s = seats.get(i);
        boolean humanWatching = seats.get(0).inHand();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        long delay = auto ? 1 : !humanWatching ? 3 : s.alex ? 14 + r.nextInt(14) : 7 + r.nextInt(9);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            int[] d = decide(view);
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (TABLES.get(pid) != this || version != v || handOver || actor != i) return;
                Player p = player();
                Runnable go = () -> act(i, Act.values()[d[0]], d[1]);
                if (p == null) go.run();
                else Friend.privately(p, go);
            }, delay);
        });
    }

    /** Returns {Act ordinal, raiseTo}. Runs off the main thread: touches nothing but the view. */
    static int[] decide(View v) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int n = v.oppPf().length;
        int sims = v.alex() ? 500 : 260;
        double eq = equity(v, sims);
        eq = Math.max(0, Math.min(1, eq + r.nextGaussian() * 0.09 * (1 - v.skill())));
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
        double foldFactor = Math.max(0.4, Math.min(2.0, foldRate / 0.4));

        // Monster: build the pot (heads-up he sometimes slow-plays).
        if ((eq > 0.64 || rel > 2.6) && canRaise) {
            if (n == 1 && v.street() < 3 && call == 0 && r.nextDouble() < 0.12) return new int[]{Act.CHECK.ordinal(), 0};
            return raise(v, 0.7 + r.nextDouble() * 0.45);
        }
        // Good: bet for value. Bigger into players who don't fold.
        if (rel > 1.55 && eq > 0.3 && canRaise && (call == 0 || call <= pot * 0.5)) {
            return raise(v, (0.5 + r.nextDouble() * 0.25) * (foldRate < 0.3 ? 1.25 : 1.0));
        }
        if (call == 0) {
            double bluff = v.street() == 0 ? 0 : n == 1 ? 0.25 : n == 2 ? 0.12 : 0.04;
            if (v.wasRaiser() && v.street() == 1) bluff += n == 1 ? 0.3 : n == 2 ? 0.15 : 0.03; // continuation bet
            if (v.street() >= 1 && v.street() <= 2 && rel > 1.0) bluff += 0.08;              // semi-bluff a draw
            if (humanIn) bluff *= foldFactor;
            bluff *= v.alex() ? 1.1 : 0.85;
            if (canRaise && r.nextDouble() < bluff) return raise(v, 0.45 + r.nextDouble() * 0.3);
            return new int[]{Act.CHECK.ordinal(), 0};
        }
        double margin = v.alex() ? 0.02 : 0.0;
        double implied = v.street() == 1 ? 0.04 : v.street() == 2 ? 0.02 : 0;
        if (call >= v.maxTo() - (v.curBet() - call)) implied = 0; // calling all in: no more to win later
        if (eq + implied > odds + margin) {
            if (canRaise && n == 1 && v.street() >= 1 && v.street() <= 2 && eq > 0.3 && r.nextDouble() < 0.1 * foldFactor)
                return raise(v, 0.8 + r.nextDouble() * 0.3);
            return new int[]{Act.CALL.ordinal(), 0};
        }
        if (canRaise && n == 1 && call < pot && r.nextDouble() < 0.04 * foldFactor) return raise(v, 1.0);
        return new int[]{Act.FOLD.ordinal(), 0};
    }

    private static int[] raise(View v, double fraction) {
        int target = v.curBet() + (int) Math.round((v.pot() + v.toCall()) * fraction / 5.0) * 5;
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
        Player p = player();
        if (p == null) return;
        sync();
        Seat me = seats.get(0);
        boolean yourTurn = !handOver && actor == 0;
        if (scene != null && !handOver && !yourTurn) {
            // watch the table: the menu only comes up when it's on you
            p.closeDialog();
            int pot = 0;
            for (Seat s : seats) pot += s.committed;
            p.sendActionBar(Component.text(seats.get(actor).name + " is thinking...", NamedTextColor.YELLOW)
                    .append(Component.text("   Pot " + pot + "   You: " + me.stack, NamedTextColor.GOLD)));
            return;
        }
        if (scene != null && handOver && !shownAfterHand) {
            // let the chips (and the sparkles) land first
            shownAfterHand = true;
            p.closeDialog();
            int v0 = version;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (version == v0 && TABLES.get(pid) == this) show();
            }, 45L);
            return;
        }
        if (!handOver) shownAfterHand = false;
        var nl = Component.newline();
        var top = Component.text();
        top.append(Component.text(String.valueOf((char) (0xE000 + mood))).font(FACE_FONT)).append(nl).append(nl).append(nl).append(nl);
        top.append(Component.text("Alex: ", NamedTextColor.GREEN))
                .append(Component.text(moodWord, NamedTextColor.GRAY).decorate(TextDecoration.ITALIC));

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
        mid.append(nl).append(Component.text(me.stack + " chips = " + emeraldsFor(me.stack) + " emeralds", NamedTextColor.GOLD));
        if (yourTurn) {
            int call = Math.max(0, currentBet - me.bet);
            if (call > 0) mid.append(Component.text("   to call: " + call, NamedTextColor.YELLOW));
        }
        for (int i = Math.max(0, log.size() - 2); i < log.size(); i++) mid.append(nl).append(log.get(i));

        List<Component> body = scene != null ? List.of(top.build(), mid.build())
                : List.of(top.build(), drawTable(), mid.build());

        List<Button> buttons = new ArrayList<>();
        int v = version;
        if (me.stack <= 0 && handOver) {
            buttons.add(new Button("Leave (busted)", pl -> cashOut(pl)));
        } else if (handOver) {
            buttons.add(new Button("Next hand", pl -> {
                if (version == v && TABLES.get(pid) == this) newHand();
            }));
            buttons.add(new Button("Cash out (" + emeraldsFor(me.stack) + " emeralds)", pl -> cashOut(pl)));
        } else if (actor == 0) {
            int call = Math.max(0, currentBet - me.bet);
            int maxTo = me.bet + me.stack;
            int minTo = Math.min(maxTo, currentBet + Math.max(lastRaise, bb));
            int pot = 0;
            for (Seat s : seats) pot += s.committed;
            if (call > 0) {
                buttons.add(new Button("Fold", pl -> mine(v, Act.FOLD, 0)));
                buttons.add(new Button(call >= me.stack ? "Call all in (" + me.stack + ")" : "Call " + call,
                        pl -> mine(v, Act.CALL, 0)));
            } else {
                buttons.add(new Button("Check", pl -> mine(v, Act.CHECK, 0)));
            }
            if (me.stack > call) {
                String word = currentBet == 0 ? "Bet " : "Raise ";
                int half = Math.min(maxTo, Math.max(minTo, currentBet + (pot + call) / 2));
                int full = Math.min(maxTo, Math.max(minTo, currentBet + pot + call));
                if (minTo < maxTo) buttons.add(new Button(word + minTo, pl -> mine(v, Act.RAISE, minTo)));
                if (half > minTo && half < maxTo) buttons.add(new Button(word + half + " (½ pot)", pl -> mine(v, Act.RAISE, half)));
                if (full > half && full < maxTo) buttons.add(new Button(word + full + " (pot)", pl -> mine(v, Act.RAISE, full)));
                buttons.add(new Button("All in (" + maxTo + ")", pl -> mine(v, Act.RAISE, maxTo)));
            }
        } else {
            buttons.add(new Button(seats.get(actor).name + " is thinking...", null));
        }
        render(p, Component.text("Cash Game: Alex + his 9", NamedTextColor.GREEN), body, buttons);
    }

    private void mine(int v, Act a, int raiseTo) {
        if (version != v || handOver || actor != 0 || TABLES.get(pid) != this) return;
        act(0, a, raiseTo);
    }

    private record Button(String label, Consumer<Player> onClick) {
    }

    private static void render(Player p, Component title, List<Component> body, List<Button> buttons) {
        UUID id = p.getUniqueId();
        List<ActionButton> actions = new ArrayList<>();
        for (Button b : buttons) {
            DialogAction action = b.onClick() == null ? null : DialogAction.customClick(
                    (view, audience) -> Bukkit.getScheduler().runTask(FriendNPCsPlugin.get(), () -> {
                        Player pl = Bukkit.getPlayer(id);
                        if (pl != null && FriendNPCsPlugin.get().running()) Friend.privately(pl, () -> b.onClick().accept(pl));
                    }),
                    ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(30)).build());
            actions.add(ActionButton.create(Component.text(b.label()), null, 128, action));
        }
        List<DialogBody> bodies = new ArrayList<>();
        for (Component c : body) bodies.add(DialogBody.plainMessage(c, 400));
        Dialog dialog = Dialog.create(d -> d.empty()
                .base(DialogBase.builder(title).canCloseWithEscape(false).body(bodies).build())
                .type(DialogType.multiAction(actions).columns(3).build()));
        p.showDialog(dialog);
    }

    private static String pick(String... lines) {
        return lines[ThreadLocalRandom.current().nextInt(lines.length)];
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        CashTable t = TABLES.get(e.getPlayer().getUniqueId());
        if (t != null) t.cashOut(e.getPlayer());
    }
}
