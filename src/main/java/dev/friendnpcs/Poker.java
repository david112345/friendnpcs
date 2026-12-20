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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * High Stakes Poker: heads-up no-limit Texas Hold'em against Alex, for his car keys.
 *
 * You buy in with Civic Keys and emeralds (lost if you lose). Both sides start with the same chips
 * and the blinds go up every few hands, so a match doesn't last forever. Take all of Alex's chips
 * and he has to hand over his keys.
 *
 * Alex is good. He works out his odds by simulating the rest of the hand, bets his strong hands
 * hard and bluffs. He can't see your cards, but his face gives a little away.
 */
public final class Poker implements Listener {

    private static final Map<UUID, Poker> TABLES = new HashMap<>();
    private static final int[][] BLINDS = {{10, 20}, {20, 40}, {30, 60}, {50, 100}, {75, 150}, {100, 200},
            {150, 300}, {250, 500}, {400, 800}};

    private final FriendNPCsPlugin plugin;
    private final Friend alex;
    private final UUID pid;
    private final int stakeTokens, stakeEmeralds;

    // match
    private int you, him;              // chips behind
    private int hand;
    private boolean youDeal;

    // hand
    private final int[] deck = new int[52];
    private int next;
    private final int[] yours = new int[2], his = new int[2];
    private final List<Integer> board = new ArrayList<>();
    private int street;                // 0 preflop, 1 flop, 2 turn, 3 river
    private int pot, yourBet, hisBet, lastRaise, sb, bb;
    private boolean youNeedAct, heNeedsAct, yourTurn, handOver, matchOver, showCards;
    private final List<Component> log = new ArrayList<>();
    private int version;

    // Alex's face. It follows how good his hand really is, but not reliably: he acts, he fakes.
    // Roughly: a grin almost always means a monster; sweating usually means weak or bluffing.
    static final List<String> FACES = List.of("neutral", "smirk", "grin", "nervous", "frown", "shock", "angry", "think");
    private static final net.kyori.adventure.key.Key FACE_FONT = net.kyori.adventure.key.Key.key("friendnpcs", "faces");

    private enum Mood {
        NEUTRAL("poker face"), SMIRK("smug"), GRIN("grinning"), NERVOUS("sweating"), FROWN("frowning"),
        SHOCK("shocked"), ANGRY("fuming"), THINK("thinking hard");
        final String word;

        Mood(String word) {
            this.word = word;
        }
    }

    private Mood mood = Mood.NEUTRAL;
    private double lastEq = 0.5;

    /** Not a table: the listener that cleans tables up. */
    private Poker() {
        plugin = null;
        alex = null;
        pid = null;
        stakeTokens = stakeEmeralds = 0;
    }

    private Poker(FriendNPCsPlugin plugin, Friend alex, Player p, int tokens, int emeralds) {
        this.plugin = plugin;
        this.alex = alex;
        this.pid = p.getUniqueId();
        this.stakeTokens = tokens;
        this.stakeEmeralds = emeralds;
        int chips = plugin.getConfig().getInt("poker.starting-chips", 1000);
        you = chips;
        him = chips;
        youDeal = ThreadLocalRandom.current().nextBoolean();
    }

    public static Listener listener() {
        return new Poker();
    }

    public static boolean seated(Player p) {
        return TABLES.containsKey(p.getUniqueId());
    }

    public static void reopen(Player p) {
        Poker t = TABLES.get(p.getUniqueId());
        if (t != null) t.show();
    }

    /** Hands back every stake (the plugin is shutting down or being voted off). */
    public static void stopAll() {
        for (Poker t : new ArrayList<>(TABLES.values())) {
            Player p = Bukkit.getPlayer(t.pid);
            if (p != null) {
                t.refund(p);
                p.closeDialog();
                p.sendMessage(Component.text("The poker game got called off. Your buy-in was returned.", NamedTextColor.GRAY));
            }
        }
        TABLES.clear();
    }

    // ================================================================ sitting down

    /** The casino's "High Stakes" button. Checks the requirements, takes the buy-in and deals. */
    public static void sitDown(FriendNPCsPlugin plugin, Player p, Friend alex) {
        if (seated(p)) {
            reopen(p);
            return;
        }
        if (CashTable.seated(p)) {
            CashTable.reopen(p);
            return;
        }
        var cfg = plugin.getConfig();
        int needF = cfg.getInt("poker.friendship-needed", 60);
        int tokens = cfg.getInt("poker.buy-in-civic-keys", 3);
        int emeralds = cfg.getInt("poker.buy-in-emeralds", 32);
        int f = plugin.data().friendship(p.getUniqueId(), "alex");
        Items.Kind carKey = plugin.cars() == null ? null : plugin.cars().keyOf("alex");
        if (carKey != null && Friend.countItems(p.getInventory(), carKey) > 0) {
            // you already won his car: no rematch for it, but the cash game is always open
            plugin.data().set("poker.played." + p.getUniqueId(), 1);
            p.sendMessage(Component.text("<Alex> you already took my car. let me heal. ...fine. cash game. me and the 9. emeralds only.",
                    NamedTextColor.GREEN));
            CashTable.sitDown(plugin, p, alex);
            return;
        }
        List<String> missing = new ArrayList<>();
        if (f < needF) missing.add(needF + " friendship (you have " + f + ")");
        if (Friend.countItems(p.getInventory(), Items.Kind.CIVIC_KEY) < tokens) missing.add(tokens + " Civic Keys");
        if (Friend.countPlain(p.getInventory(), Material.EMERALD) < emeralds) missing.add(emeralds + " emeralds");
        if (!missing.isEmpty()) {
            p.sendMessage(Component.text("<Alex> high stakes table is for real ones. come back with: "
                    + String.join(", ", missing), NamedTextColor.GREEN));
            p.sendMessage(Component.text("(Buy-in is lost if you lose. Win and you get it back, plus his car keys.)",
                    NamedTextColor.GRAY));
            return;
        }
        Friend.removeItems(p.getInventory(), Items.Kind.CIVIC_KEY, tokens);
        Friend.removePlain(p.getInventory(), Material.EMERALD, emeralds);
        plugin.data().set("poker.played." + p.getUniqueId(), 1); // unlocks the cash game
        Poker t = new Poker(plugin, alex, p, tokens, emeralds);
        TABLES.put(p.getUniqueId(), t);
        alex.say(pick("oh you actually want to do this", "sit down. this'll be quick",
                "I've been playing since I was like nine. online. with my mom's card"));
        t.newHand();
    }

    private void refund(Player p) {
        Friend.give(p, Items.create(Items.Kind.CIVIC_KEY, stakeTokens), new ItemStack(Material.EMERALD, stakeEmeralds));
    }

    private Player player() {
        return Bukkit.getPlayer(pid);
    }

    // ================================================================ dealing

    private void newHand() {
        hand++;
        int level = Math.min(BLINDS.length - 1, (hand - 1) / Math.max(1, plugin.getConfig().getInt("poker.hands-per-level", 5)));
        sb = BLINDS[level][0];
        bb = BLINDS[level][1];
        for (int i = 0; i < 52; i++) deck[i] = i;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 51; i > 0; i--) {
            int j = r.nextInt(i + 1), tmp = deck[i];
            deck[i] = deck[j];
            deck[j] = tmp;
        }
        next = 0;
        board.clear();
        youDeal = !youDeal;
        yours[0] = deck[next++];
        his[0] = deck[next++];
        yours[1] = deck[next++];
        his[1] = deck[next++];
        street = 0;
        pot = 0;
        yourBet = hisBet = 0;
        handOver = false;
        showCards = false;
        log.clear();
        // Heads up: the dealer posts the small blind and acts first before the flop.
        if (youDeal) {
            yourBet = post(true, sb);
            hisBet = post(false, bb);
        } else {
            hisBet = post(false, sb);
            yourBet = post(true, bb);
        }
        lastRaise = bb;
        youNeedAct = you > 0;
        heNeedsAct = him > 0;
        note(Component.text("Hand " + hand + ". Blinds " + sb + "/" + bb + ". " + (youDeal ? "You" : "Alex") + " deal.",
                NamedTextColor.GRAY));
        yourTurn = youDeal;
        lastEq = equity(his, null, 300);
        mood = tell(lastEq, false);
        proceed();
    }

    private int post(boolean player, int amount) {
        int a = Math.min(amount, player ? you : him);
        if (player) you -= a;
        else him -= a;
        return a;
    }

    // ================================================================ betting

    private int toCall(boolean player) {
        return Math.max(0, player ? hisBet - yourBet : yourBet - hisBet);
    }

    /** Moves money from a stack into that side's bet, as far as the stack allows. Returns what went in. */
    private int put(boolean player, int amount) {
        int a = Math.min(amount, player ? you : him);
        if (player) {
            you -= a;
            yourBet += a;
        } else {
            him -= a;
            hisBet += a;
        }
        return a;
    }

    private enum Act { FOLD, CHECK, CALL, RAISE }

    /** raiseTo is the total bet for this street after raising. */
    private void act(boolean player, Act a, int raiseTo) {
        react(player, a, raiseTo);
        String who = player ? "You" : "Alex";
        TextColor c = player ? NamedTextColor.WHITE : NamedTextColor.GREEN;
        switch (a) {
            case FOLD -> {
                note(Component.text(who + " fold" + (player ? "." : "s."), c));
                endHand(!player, false);
                return;
            }
            case CHECK -> note(Component.text(who + " check" + (player ? "." : "s."), c));
            case CALL -> {
                int put = put(player, toCall(player));
                boolean allIn = (player ? you : him) == 0;
                note(Component.text(who + " call" + (player ? " " : "s ") + put + (allIn ? " (all in)." : "."), c));
            }
            case RAISE -> {
                int current = player ? yourBet : hisBet;
                int before = Math.max(yourBet, hisBet);
                put(player, raiseTo - current);
                int now = player ? yourBet : hisBet;
                if (now - before > 0) lastRaise = Math.max(lastRaise, now - before);
                boolean allIn = (player ? you : him) == 0;
                String verb = before == 0 ? (player ? " bet " : " bets ") : (player ? " raise to " : " raises to ");
                note(Component.text(who + verb + now + (allIn ? " (all in)." : "."), c));
                if (player) heNeedsAct = him > 0;
                else youNeedAct = you > 0;
            }
        }
        if (player) youNeedAct = false;
        else heNeedsAct = false;
        yourTurn = !player;
        proceed();
    }

    /** Works out what happens next: someone's turn, the next street, or the showdown. */
    private void proceed() {
        if (handOver) return;
        boolean youCanAct = you > 0 && (youNeedAct || toCall(true) > 0);
        boolean heCanAct = him > 0 && (heNeedsAct || toCall(false) > 0);
        if (!youCanAct && !heCanAct) {
            nextStreet();
            return;
        }
        if (yourTurn && !youCanAct) yourTurn = false;
        else if (!yourTurn && !heCanAct) yourTurn = true;
        version++;
        show();
        if (!yourTurn) {
            int v = version;
            long delay = 15 + ThreadLocalRandom.current().nextInt(25);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Runnable move = () -> {
                    if (TABLES.get(pid) == this && version == v && !yourTurn && !handOver) alexMoves();
                };
                Player pl = pid == null ? null : Bukkit.getPlayer(pid);
                if (pl == null) move.run();
                else Friend.privately(pl, move);
            }, delay);
        }
    }

    private void collect() {
        // An all-in for less than the bet: the extra goes back.
        if (yourBet > hisBet && him == 0) {
            you += yourBet - hisBet;
            yourBet = hisBet;
        } else if (hisBet > yourBet && you == 0) {
            him += hisBet - yourBet;
            hisBet = yourBet;
        }
        pot += yourBet + hisBet;
        yourBet = hisBet = 0;
    }

    private void nextStreet() {
        collect();
        if (street == 3) {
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
        lastRaise = bb;
        youNeedAct = you > 0;
        heNeedsAct = him > 0;
        if (you == 0 || him == 0) { // someone's all in: just deal it out
            youNeedAct = heNeedsAct = false;
            showCards = true;
        }
        yourTurn = !youDeal; // after the flop the non-dealer goes first
        double eq = equity(his, null, 300);
        if (lastEq - eq > 0.2 && ThreadLocalRandom.current().nextDouble() < 0.5) mood = Mood.FROWN;   // the board hurt him
        else if (eq - lastEq > 0.2 && ThreadLocalRandom.current().nextDouble() < 0.3) mood = Mood.GRIN; // the board loved him
        else mood = tell(eq, false);
        lastEq = eq;
        proceed();
    }

    private void showdown() {
        while (board.size() < 5) board.add(deck[next++]);
        int a = best(yours, board), b = best(his, board);
        showCards = true;
        note(Component.text("You: " + handName(a) + ". Alex: " + handName(b) + ".", NamedTextColor.YELLOW));
        if (a == b) {
            you += pot / 2;
            him += pot - pot / 2;
            note(Component.text("Split pot.", NamedTextColor.GRAY));
            mood = Mood.NEUTRAL;
            pot = 0;
            finishHand(null);
        } else {
            endHand(a > b, true);
        }
    }

    private void endHand(boolean youWin, boolean showdown) {
        collect();
        if (youWin) you += pot;
        else him += pot;
        note(Component.text((youWin ? "You win " : "Alex wins ") + pot + ".", youWin ? NamedTextColor.GOLD : NamedTextColor.GREEN));
        int won = pot;
        pot = 0;
        mood = youWin ? (won >= bb * 6 ? Mood.ANGRY : Mood.FROWN) : (won >= bb * 6 ? Mood.GRIN : Mood.SMIRK);
        if (!youWin && won >= bb * 4) alex.say(pick("too easy", "read you like a book", "that's what I do",
                "you should've folded like three streets ago"));
        if (youWin && showdown && won >= bb * 4) alex.say(pick("that's rigged", "river rat behavior honestly",
                "okay that's lucky and you know it", "I'm literally tilted rn"));
        finishHand(youWin);
    }

    private void finishHand(Boolean youWin) {
        handOver = true;
        version++;
        if (you == 0 || him == 0) {
            matchOver = true;
            endMatch(him == 0);
        }
        show();
    }

    private void endMatch(boolean youWon) {
        TABLES.remove(pid);
        Player p = player();
        if (p == null) return;
        if (youWon) {
            refund(p);
            Items.Kind key = plugin.cars() == null ? null : plugin.cars().keyOf("alex");
            if (key != null) Friend.give(p, Items.create(key));
            alex.changeFriendship(p, 10);
            alex.say(pick("no. NO. that's... fine. take the keys. she stalls. that's on you now",
                    "best of three? no? ...here. the keys. I need a Zyn"));
            p.sendMessage(Component.text("You beat Alex. You got your buy-in back and Alex's Car Keys.", NamedTextColor.GOLD));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        } else {
            alex.changeFriendship(p, 2);
            alex.say(pick("gg go next", "thanks for the donation", "come back when you've practiced. on someone else",
                    "the Civic stays with me. as it should"));
            p.sendMessage(Component.text("Alex took everything. Your buy-in is gone.", NamedTextColor.RED));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 0.8f);
        }
    }

    private void forfeit(Player p) {
        if (TABLES.get(pid) != this) return;
        TABLES.remove(pid);
        if (p != null) {
            p.closeDialog();
            alex.say(pick("leaving? the buy-in stays with me", "rage quit. classic"));
            p.sendMessage(Component.text("You left the table. Alex keeps your buy-in.", NamedTextColor.RED));
        }
    }

    // ================================================================ Alex

    private void alexMoves() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double eq = equity(his, null, 400);
        int call = toCall(false);
        int potNow = pot + yourBet + hisBet;
        double odds = call == 0 ? 0 : call / (double) (potNow + call);
        int maxBet = Math.max(yourBet, hisBet);
        int minTo = Math.min(hisBet + him, maxBet + Math.max(lastRaise, bb));
        boolean canRaise = him > call && you > 0;
        lastEq = eq;

        // Monsters: raise big, now and then slow-play.
        if (eq > 0.8 && canRaise) {
            if (r.nextDouble() < 0.18 && street < 3) {
                act(false, call == 0 ? Act.CHECK : Act.CALL, 0);
            } else {
                act(false, Act.RAISE, sizeTo(potNow, 0.8 + r.nextDouble() * 0.6, minTo));
            }
            return;
        }
        // Strong: bet for value.
        if (eq > 0.62 && canRaise && (call == 0 || call < potNow * 0.6)) {
            act(false, Act.RAISE, sizeTo(potNow, 0.5 + r.nextDouble() * 0.3, minTo));
            return;
        }
        // Worth continuing: call (or check).
        if (eq > odds + 0.04 || call == 0) {
            // Bluff when it's checked to him, more on later streets.
            if (call == 0 && canRaise && r.nextDouble() < (street == 0 ? 0.08 : 0.12 + 0.05 * street)) {
                act(false, Act.RAISE, sizeTo(potNow, 0.55 + r.nextDouble() * 0.35, minTo));
                return;
            }
            act(false, call == 0 ? Act.CHECK : Act.CALL, 0);
            return;
        }
        // Behind: fold, but sometimes re-raise as a bluff.
        if (canRaise && r.nextDouble() < 0.06 && call < potNow) {
            act(false, Act.RAISE, sizeTo(potNow, 1.0, minTo));
            return;
        }
        act(false, Act.FOLD, 0);
    }

    private int sizeTo(int potNow, double fraction, int minTo) {
        int maxBet = Math.max(yourBet, hisBet);
        int target = maxBet + (int) Math.round(potNow * fraction / 5.0) * 5;
        target = Math.max(minTo, target);
        return Math.min(target, hisBet + him);
    }

    /** Alex's chance of winning, from simulating the rest of the hand. */
    private double equity(int[] mine, int[] theirsKnown, int sims) {
        boolean[] used = new boolean[52];
        used[mine[0]] = used[mine[1]] = true;
        for (int c : board) used[c] = true;
        if (theirsKnown != null) used[theirsKnown[0]] = used[theirsKnown[1]] = true;
        int[] rest = new int[52];
        int n = 0;
        for (int i = 0; i < 52; i++) if (!used[i]) rest[n++] = i;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double score = 0;
        int need = 5 - board.size() + (theirsKnown == null ? 2 : 0);
        List<Integer> sim = new ArrayList<>(5);
        int[] opp = new int[2];
        for (int s = 0; s < sims; s++) {
            for (int i = 0; i < need; i++) {
                int j = i + r.nextInt(n - i), tmp = rest[i];
                rest[i] = rest[j];
                rest[j] = tmp;
            }
            int k = 0;
            if (theirsKnown == null) {
                opp[0] = rest[k++];
                opp[1] = rest[k++];
            } else {
                opp[0] = theirsKnown[0];
                opp[1] = theirsKnown[1];
            }
            sim.clear();
            sim.addAll(board);
            while (sim.size() < 5) sim.add(rest[k++]);
            int a = best(mine, sim), b = best(opp, sim);
            score += a > b ? 1 : a == b ? 0.5 : 0;
        }
        return score / sims;
    }

    // ================================================================ hand ranking

    private static final String[] CATEGORY = {"high card", "a pair", "two pair", "three of a kind", "a straight",
            "a flush", "a full house", "four of a kind", "a straight flush"};

    static String handName(int score) {
        return CATEGORY[score >>> 20];
    }

    /** Best five of the two hole cards plus the board. Higher is better. */
    static int best(int[] hole, List<Integer> board) {
        int[] all = new int[2 + board.size()];
        all[0] = hole[0];
        all[1] = hole[1];
        for (int i = 0; i < board.size(); i++) all[2 + i] = board.get(i);
        int bestScore = -1;
        int n = all.length;
        int[] five = new int[5];
        for (int a = 0; a < n; a++) for (int b = a + 1; b < n; b++) for (int c = b + 1; c < n; c++)
            for (int d = c + 1; d < n; d++) for (int e = d + 1; e < n; e++) {
                five[0] = all[a];
                five[1] = all[b];
                five[2] = all[c];
                five[3] = all[d];
                five[4] = all[e];
                bestScore = Math.max(bestScore, rank5(five));
            }
        return bestScore;
    }

    /** category << 20 | tie-breaking ranks, 4 bits each. Card = rank * 4 + suit, rank 0 = two ... 12 = ace. */
    static int rank5(int[] c) {
        int[] count = new int[13];
        boolean flush = true;
        for (int i = 0; i < 5; i++) {
            count[c[i] / 4]++;
            if (c[i] % 4 != c[0] % 4) flush = false;
        }
        int straightHigh = -1;
        for (int hi = 12; hi >= 4; hi--) {
            boolean ok = true;
            for (int k = 0; k < 5; k++) if (count[hi - k] != 1) ok = false;
            if (ok) {
                straightHigh = hi;
                break;
            }
        }
        if (straightHigh < 0 && count[12] == 1 && count[0] == 1 && count[1] == 1 && count[2] == 1 && count[3] == 1) {
            straightHigh = 3; // the wheel, A-2-3-4-5
        }
        // ranks ordered by (count, rank), highest first
        int kick = 0;
        int[] order = new int[5];
        int o = 0;
        for (int cnt = 4; cnt >= 1; cnt--) for (int rk = 12; rk >= 0; rk--) if (count[rk] == cnt) order[o++] = rk;
        for (int i = 0; i < o; i++) kick |= order[i] << (4 * (4 - i));
        int pairs = 0, trips = 0, quads = 0;
        for (int x : count) {
            if (x == 2) pairs++;
            else if (x == 3) trips++;
            else if (x == 4) quads++;
        }
        int cat;
        if (straightHigh >= 0 && flush) {
            cat = 8;
            kick = straightHigh;
        } else if (quads == 1) cat = 7;
        else if (trips == 1 && pairs == 1) cat = 6;
        else if (flush) cat = 5;
        else if (straightHigh >= 0) {
            cat = 4;
            kick = straightHigh;
        } else if (trips == 1) cat = 3;
        else if (pairs == 2) cat = 2;
        else if (pairs == 1) cat = 1;
        else cat = 0;
        return cat << 20 | kick;
    }

    // ================================================================ his face

    /** The face he shows for a hand this good. Honest most of the time, not all of it. */
    private Mood tell(double eq, boolean bluffing) {
        double r = ThreadLocalRandom.current().nextDouble();
        if (bluffing) return r < 0.4 ? Mood.NERVOUS : r < 0.75 ? Mood.SMIRK : Mood.NEUTRAL;
        if (eq > 0.78) return r < 0.45 ? Mood.NEUTRAL : r < 0.75 ? Mood.SMIRK : r < 0.9 ? Mood.GRIN : Mood.NERVOUS;
        if (eq > 0.55) return r < 0.45 ? Mood.NEUTRAL : r < 0.7 ? Mood.SMIRK : r < 0.85 ? Mood.THINK : Mood.FROWN;
        if (eq > 0.4) return r < 0.4 ? Mood.THINK : r < 0.7 ? Mood.NEUTRAL : r < 0.85 ? Mood.FROWN : Mood.NERVOUS;
        return r < 0.4 ? Mood.FROWN : r < 0.65 ? Mood.NERVOUS : r < 0.85 ? Mood.NEUTRAL : Mood.SMIRK;
    }

    /** How his face changes when someone acts. */
    private void react(boolean player, Act a, int raiseTo) {
        double r = ThreadLocalRandom.current().nextDouble();
        if (!player) {
            if (a == Act.FOLD) mood = r < 0.6 ? Mood.FROWN : Mood.ANGRY;
            else mood = tell(lastEq, a == Act.RAISE && lastEq < 0.5);
            return;
        }
        if (a != Act.RAISE) return;
        int potNow = pot + yourBet + hisBet;
        boolean big = raiseTo - yourBet >= you || raiseTo - Math.max(yourBet, hisBet) >= potNow;
        if (!big) return;
        // you shoved or bet the pot: does it scare him?
        if (lastEq < 0.5) mood = r < 0.5 ? Mood.SHOCK : r < 0.8 ? Mood.NERVOUS : Mood.NEUTRAL;
        else mood = r < 0.4 ? Mood.SMIRK : r < 0.7 ? Mood.NEUTRAL : Mood.SHOCK;
    }

    // ================================================================ the screen

    private static final String RANKS = "23456789TJQKA";
    private static final String[] SUITS = {"♠", "♥", "♦", "♣"};
    // A four-colour deck: spades white, hearts red, diamonds blue, clubs green.
    private static final TextColor[] SUIT_COLORS = {NamedTextColor.WHITE, NamedTextColor.RED,
            NamedTextColor.AQUA, NamedTextColor.GREEN};

    private static Component card(int c) {
        String rank = RANKS.charAt(c / 4) == 'T' ? "10" : String.valueOf(RANKS.charAt(c / 4));
        return Component.text("[" + rank + SUITS[c % 4] + "]", SUIT_COLORS[c % 4]).decorate(TextDecoration.BOLD);
    }

    private static Component hidden() {
        return Component.text("[??]", NamedTextColor.DARK_GRAY).decorate(TextDecoration.BOLD);
    }

    private Component cards(int[] h, boolean show) {
        return Component.text().append(show ? card(h[0]) : hidden()).append(Component.text(" "))
                .append(show ? card(h[1]) : hidden()).build();
    }

    private void note(Component c) {
        log.add(c);
        while (log.size() > 5) log.remove(0);
    }

    private void show() {
        Player p = player();
        if (p == null) return;
        // One compact block: Alex, the board, you, and the last couple of things that happened.
        var nl = Component.newline();
        var t = Component.text();
        // the face glyph is 32px tall; the three empty lines after it make room for it
        t.append(Component.text(String.valueOf((char) (0xE000 + mood.ordinal()))).font(FACE_FONT))
                .append(nl).append(nl).append(nl).append(nl);
        t.append(Component.text("Alex" + (youDeal ? "" : " (D)") + "  " + him, NamedTextColor.GREEN))
                .append(Component.text(hisBet > 0 ? "  bet " + hisBet : "", NamedTextColor.YELLOW))
                .append(Component.text("   ")).append(cards(his, showCards))
                .append(Component.text("   " + mood.word, NamedTextColor.GRAY).decorate(TextDecoration.ITALIC)).append(nl);
        for (int i = 0; i < 5; i++) {
            t.append(i < board.size() ? card(board.get(i)) : Component.text("[  ]", NamedTextColor.DARK_GRAY));
            t.append(Component.text(" "));
        }
        t.append(Component.text("  Pot " + (pot + yourBet + hisBet), NamedTextColor.GOLD)).append(nl);
        t.append(Component.text("You" + (youDeal ? " (D)" : "") + "  " + you, NamedTextColor.WHITE))
                .append(Component.text(yourBet > 0 ? "  bet " + yourBet : "", NamedTextColor.YELLOW))
                .append(Component.text("   ")).append(cards(yours, true))
                .append(board.size() >= 3 ? Component.text("  " + handName(best(yours, board)), NamedTextColor.GRAY)
                        : Component.empty());
        for (int i = Math.max(0, log.size() - 2); i < log.size(); i++) t.append(nl).append(log.get(i));
        List<Component> body = List.of(t.build());

        List<Button> buttons = new ArrayList<>();
        int v = version;
        if (matchOver) {
            buttons.add(new Button(you > 0 ? "Take the keys" : "Walk away", pl -> pl.closeDialog()));
        } else if (handOver) {
            buttons.add(new Button("Next hand", pl -> {
                if (version == v) newHand();
            }));
            buttons.add(new Button("Forfeit", pl -> forfeit(pl)));
        } else if (yourTurn) {
            int call = toCall(true);
            int maxBet = Math.max(yourBet, hisBet);
            int allInTo = yourBet + you;
            int minTo = Math.min(allInTo, maxBet + Math.max(lastRaise, bb));
            int potNow = pot + yourBet + hisBet;
            if (call > 0) {
                buttons.add(new Button("Fold", pl -> mine(v, Act.FOLD, 0)));
                buttons.add(new Button(call >= you ? "Call all in (" + you + ")" : "Call " + call, pl -> mine(v, Act.CALL, 0)));
            } else {
                buttons.add(new Button("Check", pl -> mine(v, Act.CHECK, 0)));
            }
            if (you > call && him > 0) {
                String word = maxBet == 0 ? "Bet " : "Raise ";
                int halfTo = Math.min(allInTo, Math.max(minTo, maxBet + call + potNow / 2));
                int potTo = Math.min(allInTo, Math.max(minTo, maxBet + call + potNow));
                if (minTo < allInTo) buttons.add(new Button(word + minTo, pl -> mine(v, Act.RAISE, minTo)));
                if (halfTo > minTo && halfTo < allInTo) buttons.add(new Button(word + halfTo + " (½ pot)", pl -> mine(v, Act.RAISE, halfTo)));
                if (potTo > halfTo && potTo < allInTo) buttons.add(new Button(word + potTo + " (pot)", pl -> mine(v, Act.RAISE, potTo)));
                buttons.add(new Button("All in (" + allInTo + ")", pl -> mine(v, Act.RAISE, allInTo)));
            }
            buttons.add(new Button("Forfeit", pl -> forfeit(pl)));
        } else {
            buttons.add(new Button("Alex is thinking...", null));
        }
        render(p, Component.text("High Stakes Poker vs Alex", NamedTextColor.GREEN), body, buttons);
    }

    private void mine(int v, Act a, int raiseTo) {
        if (version != v || !yourTurn || handOver || TABLES.get(pid) != this) return;
        act(true, a, raiseTo);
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
            Component tip = b.label().equals("Forfeit") ? Component.text("Leave the table. Alex keeps your buy-in.") : null;
            actions.add(ActionButton.create(Component.text(b.label()), tip, 128, action));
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

    // ================================================================ cleanup

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Poker t = TABLES.get(e.getPlayer().getUniqueId());
        if (t != null) t.forfeit(null);
    }
}
