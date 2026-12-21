package dev.friendnpcs;

import dev.friendnpcs.friends.Alex;
import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Alex's Casino: a 3-reel slot machine paid in emeralds, plus the Zyn counter.
 * Return to player is about 89%. The house (Alex) always wins eventually.
 */
public final class Casino implements InventoryHolder {

    private static final int[] REELS = {12, 13, 14};
    private static final int BET_1 = 18, BET_5 = 19, BET_16 = 20, SPIN = 22, POKER = 24, CASH = 25, POD = 26, INFO = 4, LIFE = 16;

    enum Symbol {
        CHERRIES(Material.SWEET_BERRIES, null, "Cherries", 40, 3),
        GOLD(Material.GOLD_NUGGET, null, "Gold", 30, 8),
        BELL(Material.BELL, null, "Bell", 18, 20),
        DIAMOND(Material.DIAMOND, null, "Diamond", 9, 100),
        CIVIC(Material.PAPER, "minecraft:trial_key", "Civic Key", 3, 250);

        final Material mat;
        final String model;
        final String label;
        final int weight;
        final int mult;

        Symbol(Material mat, String model, String label, int weight, int mult) {
            this.mat = mat;
            this.model = model;
            this.label = label;
            this.weight = weight;
            this.mult = mult;
        }

        ItemStack icon() {
            ItemStack s = new ItemStack(mat);
            ItemMeta m = s.getItemMeta();
            m.displayName(Component.text(label, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            if (model != null) m.setItemModel(NamespacedKey.fromString(model));
            s.setItemMeta(m);
            return s;
        }

        static Symbol roll() {
            int total = 0;
            for (Symbol s : values()) total += s.weight;
            int r = ThreadLocalRandom.current().nextInt(total);
            for (Symbol s : values()) {
                r -= s.weight;
                if (r < 0) return s;
            }
            return CHERRIES;
        }
    }

    private final Alex alex;
    private final Player viewer;
    private final Inventory inv;
    private int bet = 1;
    private boolean spinning;

    private Casino(Alex alex, Player viewer) {
        this.alex = alex;
        this.viewer = viewer;
        this.inv = Bukkit.createInventory(this, 27, Component.text("Alex's Casino", NamedTextColor.DARK_GREEN));
        draw();
        for (int i = 0; i < REELS.length; i++) inv.setItem(REELS[i], Symbol.roll().icon());
    }

    public static void open(Player p, Alex alex) {
        p.openInventory(new Casino(alex, p).inv);
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }

    private void draw() {
        ItemStack filler = button(Material.GREEN_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < inv.getSize(); i++) {
            boolean reel = i == REELS[0] || i == REELS[1] || i == REELS[2];
            if (!reel) inv.setItem(i, filler);
        }
        inv.setItem(INFO, button(Material.PAPER, "Payouts (3 in a row)", List.of(
                "Cherries x3 ... 3x bet",
                "Gold x3 ....... 8x bet",
                "Bell x3 ....... 20x bet",
                "Diamond x3 .... 100x bet",
                "Civic Key x3 .. 250x + a Civic Key",
                "Any 2 Cherries  bet back")));
        inv.setItem(BET_1, betButton(1));
        inv.setItem(BET_5, betButton(5));
        inv.setItem(BET_16, betButton(16));
        inv.setItem(SPIN, button(Material.LEVER, "SPIN (" + bet + " emerald" + (bet == 1 ? "" : "s") + ")",
                List.of("Alex: \"it's due. trust.\"")));
        var cfg = FriendNPCsPlugin.get().getConfig();
        Items.Kind carKey = FriendNPCsPlugin.get().cars() == null ? null : FriendNPCsPlugin.get().cars().keyOf("alex");
        boolean wonCar = viewer != null && carKey != null && dev.friendnpcs.friends.Friend.countItems(viewer.getInventory(), carKey) > 0;
        if (wonCar) inv.setItem(POKER, button(Material.ENDER_EYE, "High Stakes Poker", List.of(
                "You already won his car.",
                "Alex: \"let me heal.\"",
                "Click to play the Cash Game instead.")));
        else inv.setItem(POKER, button(Material.ENDER_EYE, "High Stakes Poker", List.of(
                "Heads-up Texas Hold'em vs Alex.",
                "Win: his Car Keys + your buy-in back.",
                "Lose: the buy-in is gone.",
                "Buy-in: " + cfg.getInt("poker.buy-in-civic-keys", 3) + " Civic Keys + "
                        + cfg.getInt("poker.buy-in-emeralds", 32) + " emeralds",
                "Needs " + cfg.getInt("poker.friendship-needed", 60) + " friendship",
                "Alex: \"I don't lose.\"")));
        if (cfg.getBoolean("poker.life.enabled", true)) {
            boolean broke = viewer != null && Poker.broke(FriendNPCsPlugin.get(), viewer);
            inv.setItem(LIFE, button(broke ? Material.WITHER_SKELETON_SKULL : Material.SKELETON_SKULL, "Bet Your Life", broke
                    ? List.of("No emeralds? Bet your life in Hell.", "5-seat Hold'em vs Alex + 3 vex girls.",
                        "Near-GTO bots, no cheating.",
                        "Lose: keep items, become a GHOST for 1 MC day.",
                        "Win: Alex dies and drops " + cfg.getInt("poker.life.reward-emeralds", 40) + " emeralds.")
                    : List.of("Only for people who can't afford a buy-in.", "Alex: \"you've got emeralds. play for those.\"")));
        }
        boolean open = viewer != null && CashTable.unlocked(FriendNPCsPlugin.get(), viewer);
        inv.setItem(CASH, button(open ? Material.EMERALD_BLOCK : Material.GRAY_DYE, "Cash Game: Alex + the girls", open
                ? List.of("Full-table Hold'em for emeralds.", "You vs Alex and six of his girls.", "Friends can sit in for a girl.",
                        "Buy-in: " + cfg.getInt("poker.cash.buy-in", 50) + " emeralds. Cash out any time between hands.",
                        "They don't cheat. They're just good.")
                : List.of("Locked.", "Play Alex at the High Stakes table once first.")));
        inv.setItem(POD, button(Material.SNOWBALL, "Buy a Tin of Zyn",
                List.of(alex.podCost() + " emeralds", "Alex: \"don't tell your mom\"")));
    }

    private ItemStack betButton(int amount) {
        Material m = amount == bet ? Material.EMERALD_BLOCK : Material.EMERALD;
        ItemStack s = button(m, "Bet " + amount, List.of(amount == bet ? "Selected" : "Click to select"));
        s.setAmount(amount);
        return s;
    }

    private static ItemStack button(Material m, String name, List<String> lore) {
        ItemStack s = new ItemStack(m);
        ItemMeta meta = s.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false));
        List<Component> l = new ArrayList<>();
        for (String line : lore) l.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        meta.lore(l);
        s.setItemMeta(meta);
        return s;
    }

    /** Called from the inventory click listener. The click is always cancelled. */
    public void click(Player p, int slot) {
        if (spinning) return;
        switch (slot) {
            case BET_1 -> setBet(p, 1);
            case BET_5 -> setBet(p, 5);
            case BET_16 -> setBet(p, 16);
            case SPIN -> spin(p);
            case POD -> buyPod(p);
            case POKER -> {
                p.closeInventory();
                Poker.sitDown(FriendNPCsPlugin.get(), p, alex);
            }
            case LIFE -> {
                p.closeInventory();
                Poker.offerLife(FriendNPCsPlugin.get(), p, alex);
            }
            case CASH -> {
                p.closeInventory();
                CashTable.sitDown(FriendNPCsPlugin.get(), p, alex);
            }
            default -> { }
        }
    }

    private void setBet(Player p, int amount) {
        bet = amount;
        draw();
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
    }

    private void buyPod(Player p) {
        int cost = alex.podCost();
        if (Friend.countPlain(p.getInventory(), Material.EMERALD) < cost) {
            p.sendMessage(Component.text("You need " + cost + " emeralds.", NamedTextColor.RED));
            return;
        }
        Friend.removePlain(p.getInventory(), Material.EMERALD, cost);
        Friend.give(p, Items.create(Items.Kind.MANGO_POD));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_TRADE, 1f, 1.2f);
    }

    private void spin(Player p) {
        boolean free = alex.hasFreeSpin(p);
        int stake = free ? 1 : bet;
        if (!free) {
            if (Friend.countPlain(p.getInventory(), Material.EMERALD) < bet) {
                p.sendMessage(Component.text("You need " + bet + " emeralds to spin.", NamedTextColor.RED));
                p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
                return;
            }
            Friend.removePlain(p.getInventory(), Material.EMERALD, bet);
        } else {
            alex.consumeFreeSpin(p);
            p.sendMessage(Component.text("Free spin, courtesy of Alex.", NamedTextColor.GREEN));
        }

        Symbol[] result = {Symbol.roll(), Symbol.roll(), Symbol.roll()};
        spinning = true;
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t++;
                for (int i = 0; i < 3; i++) {
                    int stopAt = 10 + i * 6;
                    if (t < stopAt) inv.setItem(REELS[i], Symbol.roll().icon());
                    else if (t == stopAt) {
                        inv.setItem(REELS[i], result[i].icon());
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1f, 1f);
                    }
                }
                if (t % 2 == 0 && t < 22) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.5f, 1.5f);
                if (t >= 22) {
                    cancel();
                    spinning = false;
                    payout(p, result, stake);
                }
            }
        }.runTaskTimer(FriendNPCsPlugin.get(), 0L, 2L);
    }

    private void payout(Player p, Symbol[] r, int stake) {
        int payout = 0;
        boolean jackpot = false;
        if (r[0] == r[1] && r[1] == r[2]) {
            payout = stake * r[0].mult;
            jackpot = r[0] == Symbol.CIVIC;
        } else {
            int cherries = 0;
            for (Symbol s : r) if (s == Symbol.CHERRIES) cherries++;
            if (cherries == 2) payout = stake;
        }

        if (payout > 0) {
            int left = payout;
            while (left > 0) {
                int n = Math.min(64, left);
                Friend.give(p, new ItemStack(Material.EMERALD, n));
                left -= n;
            }
            p.sendMessage(Component.text("You won " + payout + " emerald" + (payout == 1 ? "" : "s") + "!",
                    NamedTextColor.GREEN));
            p.playSound(p.getLocation(), payout > stake ? Sound.ENTITY_PLAYER_LEVELUP : Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        } else {
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.6f);
        }
        alex.reactToSpin(p, payout, stake, jackpot);
    }
}
