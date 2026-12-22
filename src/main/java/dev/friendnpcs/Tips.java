package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * Little tips over the hotbar every so often, picked for where each player is at: Cooper box tips
 * once Cooper's around, house tips once a friend wants one, and so on. Only counts time you're
 * actually playing, never pops up mid-poker, mid-fight, in a cutscene, in a menu or right after
 * you've been hit, and spaces out once you've seen them all. /friends tips off hides them.
 */
final class Tips implements Listener {

    private static final TextColor STAR = TextColor.color(0xC9A227);
    private static final TextColor TEXT = TextColor.color(0xB4B4B4);
    private static final int STEP_SECONDS = 20;

    private record Tip(String id, int priority, Predicate<Player> when, java.util.function.Function<Player, String> text) {}

    private static final class State {
        Location last;
        int active;        // seconds of actual play this session
        int due;           // show the next tip once active reaches this
        long hurtAt;
    }

    private final FriendNPCsPlugin plugin;
    private final List<Tip> tips = new ArrayList<>();
    private final Map<UUID, State> states = new HashMap<>();

    Tips(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        build();
        for (Player p : Bukkit.getOnlinePlayers()) state(p);
    }

    // ================================================================ the tips

    private void tip(String id, int priority, Predicate<Player> when, String text) {
        tips.add(new Tip(id, priority, when, p -> text));
    }

    private void tip(String id, int priority, Predicate<Player> when, java.util.function.Function<Player, String> text) {
        tips.add(new Tip(id, priority, when, text));
    }

    private int cfg(String path, int def) {
        return plugin.getConfig().getInt(path, def);
    }

    private boolean found(String id) {
        return plugin.intros() != null && plugin.intros().movedIn(id);
    }

    private boolean anyFound() {
        for (Friend f : plugin.friends().all()) if (found(f.id)) return true;
        return false;
    }

    private boolean allFound() {
        for (Friend f : plugin.friends().all()) if (!found(f.id)) return false;
        return true;
    }

    private int fr(Player p, String id) {
        return plugin.data().friendship(p.getUniqueId(), id);
    }

    /** Some friend you've found has at least this much friendship with you. */
    private boolean anyFr(Player p, int atLeast) {
        for (Friend f : plugin.friends().all()) if (found(f.id) && fr(p, f.id) >= atLeast) return true;
        return false;
    }

    private boolean livesInHouse(String id) {
        return plugin.houses() != null && plugin.houses().livesWith(id) != null;
    }

    private boolean holdsToken(Player p) {
        for (Friend f : plugin.friends().all()) if (Friend.countItems(p.getInventory(), f.tokenItem()) > 0) return true;
        return false;
    }

    private boolean holdsCarKey(Player p) {
        if (plugin.cars() == null) return false;
        for (Friend f : plugin.friends().all()) {
            Items.Kind key = plugin.cars().keyOf(f.id);
            if (key != null && Friend.countItems(p.getInventory(), key) > 0) return true;
        }
        return false;
    }

    /** Someone at 50+ whose car you don't have the keys to yet (Alex's are poker only). */
    private boolean carWithinReach(Player p) {
        if (plugin.cars() == null) return false;
        for (Friend f : plugin.friends().all()) {
            if (f.id.equals("alex") || !found(f.id) || !plugin.cars().has(f.id) || fr(p, f.id) < 50) continue;
            Items.Kind key = plugin.cars().keyOf(f.id);
            if (key == null || Friend.countItems(p.getInventory(), key) == 0) return true;
        }
        return false;
    }

    /** A friend at 20+ who's still homeless. */
    private boolean wantsHouse(Player p) {
        for (Friend f : plugin.friends().all()) if (found(f.id) && fr(p, f.id) >= 20 && !livesInHouse(f.id)) return true;
        return false;
    }

    private boolean honeyKeeper() {
        return plugin.honey() != null && plugin.honey().home() != null;
    }

    private void build() {
        Predicate<Player> always = p -> true;
        tip("book", 4, p -> plugin.getConfig().getBoolean("guide-book", true),
                "Sneak + F or /guide opens the Book of Friends, wherever you are.");
        tip("off", 3, always, "Tips show up now and then. /friends tips off hides them.");
        tip("status", 2, always, "/friends shows where you stand with each friend.");
        tip("missing", 2, p -> !allFound(), "Not everyone's shown up yet. /friends hint shows who's missing.");
        tip("riddles", 1, p -> !allFound() && plugin.getConfig().getBoolean("guide-book", true),
                "The book's first pages are riddles: how each friend turns up.");

        tip("talk", 2, p -> anyFound(), "Right-click a friend to talk. What you say matters.");
        tip("daily", 2, p -> anyFound(), p -> "Friendship comes slowly, up to " + cfg("friendship.daily-cap", 12)
                + " a day with each friend, and it never wears off.");
        tip("hit", 1, p -> anyFound(), "Hitting friends costs no friendship. Keep at it and they end you.");
        tip("netherite", 1, p -> anyFound(), "Only full netherite + a netherite blade really hurts them.");
        tip("bigreward", 2, p -> anyFr(p, 40), p -> "At " + cfg("big-reward.friendship-needed", 60) + " friendship, hand a friend "
                + cfg("big-reward.tokens-needed", 3) + " of his tokens for something big.");
        tip("groupchat", 2, this::holdsToken, "All five tokens + a gold block craft The Group Chat. It cheats death.");

        tip("lease", 2, this::wantsHouse, "A Lease on a door (paper, bed, emerald block) shows what a house needs.");
        tip("movein", 1, this::wantsHouse, "Finish a house near its door and they move in on their own.");
        tip("chair", 2, p -> livesInHouse("luke"), "Luke's chair: any stair touching a redstone lamp. Move it, he follows.");
        tip("couch", 2, p -> livesInHouse("landon"), "Landon's couch: two stairs side by side. Move it, he follows.");

        tip("cooperbox", 2, p -> found("cooper"), "Dirt named \"Cooper Wheat\" in a chest: Cooper fills it with wheat.");
        tip("replant", 2, p -> found("cooper"), "Cooper sells a Replanting Book: put it on a hoe and it does a whole plot.");
        tip("cooperall", 1, p -> found("cooper"), "Dirt named just \"Cooper\" takes every crop without its own box.");
        tip("cooperfarms", 1, p -> found("cooper"), "Cooper tends any farm with a Cooper box, if someone's nearby.");

        tip("alexface", 2, p -> found("alex") && fr(p, "alex") >= 40,
                "At High Stakes, watch Alex's face. A grin almost always means he has it.");
        tip("betlife", 1, p -> found("alex"), "Broke at the casino? Alex will play you for your life instead.");
        tip("tablesafe", 1, p -> found("alex"), "At Alex's poker table, mobs leave you alone and you don't get hungry.");
        tip("sitin", 1, p -> found("alex"), "Friends can sit in at your cash game: right-click one of the girls.");

        tip("carkeys", 2, this::carWithinReach, p -> "Car keys: " + cfg("cars.friendship-needed", 90) + " friendship, then hand him "
                + cfg("cars.tokens-needed", 6) + " of his tokens at once.");
        tip("drive", 2, this::holdsCarKey, "In a car, space honks and sneak gets out. It runs over mobs too.");

        tip("boss", 2, p -> anyFr(p, cfg("bosses.friendship-needed", 75)),
                "You're close enough to fight someone as a boss. The book says how.");
        tip("dodge", 1, p -> anyFr(p, cfg("bosses.friendship-needed", 75)),
                "Boss hits mostly ignore enchantments. Dash through them: a perfect dodge makes your hits land harder.");
        tip("fightmoves", 2, p -> anyFr(p, 20), "In a boss fight: sneak dashes, jump in mid-air flies, F grapples you to the boss.");
        tip("brawl", 1, p -> anyFr(p, 20), "Keep hitting a friend and they drag you to their arena in the sky. /friends flee gets you out.");

        // your first netherite opens these up, whatever your friendship
        tip("bosscontract", 3, this::hadNetherite, "Fight Contract: paper + netherite ingot + nether star. Use it on a Lodestone.");
        tip("bossarena", 3, this::hadNetherite, p -> "Boss arena: round floor " + arenaWidth()
                + " wide, Lodestone in the middle, wall 4 high, 10 open above, lit.");
        tip("bosscheck", 3, this::hadNetherite, "A Fight Contract on the Lodestone lists what the arena's missing. Checking is free.");
        tip("bosscost", 3, this::hadNetherite, p -> "A friend signs at " + cfg("bosses.friendship-needed", 75)
                + " friendship. Each fight costs " + cfg("bosses.tokens-to-fight", 5) + " of their tokens.");
        tip("bossloot", 2, this::hadNetherite, "Your first win over each boss always drops something you can't get anywhere else.");
        tip("ladder", 3, this::hadNetherite, "Netherite isn't the end of it. /friends progress shows who to beat next and what wakes up.");
        tip("oreanvil", 2, p -> plugin.progress().beaten("cooper"), "New ore goes onto your old gear in an anvil. Enchantments and names stay.");
        tip("bosskeep", 2, p -> hadNetherite(p) && plugin.getConfig().getBoolean("bosses.keep-inventory", true),
                "Dying in a boss fight keeps your items and XP. You only lose the entry cost.");

        tip("honey", 1, p -> honeyKeeper(), "Sell the Honey Keeper honey and his private stock opens up.");
        tip("honeyhouse", 2, p -> honeyKeeper() && fr(p, HoneyKeeper.ID) >= 20 && !livesInHouse(HoneyKeeper.ID),
                "The Honey Keeper wants a house too. Try /friends example honeykeeper.");
        tip("honeyboss", 2, p -> honeyKeeper() && fr(p, HoneyKeeper.ID) >= cfg("bosses.friendship-needed", 75),
                "The Honey Keeper accepts challenges in an apiary arena for 16 honey blocks.");
        tip("home", 1, p -> !plugin.data().has("player-home." + p.getUniqueId()), "/sethome where you live, and /home brings you back.");
        tip("example", 2, this::wantsHouse, "Unsure what a friend's house needs? /friends example <name> shows one in the sky.");
        tip("sugar", 1, p -> honeyKeeper(), "Holding sugar? The Honey Keeper won't trade with you.");
        tip("pigspawn", 1, p -> plugin.jackedPig() != null && plugin.jackedPig().enabled() && !plugin.jackedPig().unlocked(),
                "Breed enough pigs and one in a hundred wakes up built different.");
        tip("pighouse", 2, p -> plugin.jackedPig() != null && plugin.jackedPig().unlocked()
                && fr(p, JackedPig.ID) >= 20 && !livesInHouse(JackedPig.ID),
                "Jacked Pig wants a gym to live in. Try /friends example jackedpig.");
    }

    // ================================================================ first netherite

    private int arenaWidth() {
        return (int) Math.max(10, Math.min(24, plugin.getConfig().getDouble("bosses.arena-radius", 14))) * 2 + 1;
    }

    private boolean hadNetherite(Player p) {
        return plugin.data().getInt("hinted.netherite." + p.getUniqueId(), 0) == 1;
    }

    private static boolean hasNetherite(Player p) {
        for (ItemStack it : p.getInventory().getContents()) { // armor and offhand included
            if (it == null) continue;
            Material m = it.getType();
            if (m.name().startsWith("NETHERITE_") && m != Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE) return true;
        }
        return false;
    }

    /** Your first piece of netherite (scrap counts): one message on boss fights, and their tips start showing. */
    void checkNetherite() {
        if (!plugin.running()) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (hadNetherite(p) || !Friend.hintsOn(p) || !hasNetherite(p) || !free(p, state(p))) continue;
            plugin.data().set("hinted.netherite." + p.getUniqueId(), 1);
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_AMBIENT, 0.4f, 1.4f);
            p.sendMessage(Component.text("\u2726 ", STAR).append(Component.text(
                    "Netherite. Your friends can be fought for real now, as bosses.", NamedTextColor.GOLD)));
            p.sendMessage(Component.text("An ingot, a nether star and paper make a Fight Contract. Use it on a Lodestone in the middle of"
                    + " a big round arena, and it tells you what's missing. They won't sign until they respect you ("
                    + cfg("bosses.friendship-needed", 75) + " friendship).", TEXT));
        }
    }

    // ================================================================ when

    private int firstSeconds() {
        return Math.max(30, (int) (plugin.getConfig().getDouble("tips.first-after-minutes", 3) * 60));
    }

    private int everySeconds() {
        return Math.max(60, (int) (plugin.getConfig().getDouble("tips.minutes", 10) * 60));
    }

    private int repeatSeconds() {
        return Math.max(60, (int) (plugin.getConfig().getDouble("tips.repeat-minutes", 30) * 60));
    }

    private State state(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), k -> {
            State s = new State();
            s.due = firstSeconds();
            s.last = p.getLocation();
            return s;
        });
    }

    boolean enabled(Player p) {
        return plugin.getConfig().getBoolean("tips.enabled", true)
                && Friend.hintsOn(p)
                && plugin.data().getInt("tips.off." + p.getUniqueId(), 0) == 0;
    }

    void setEnabled(Player p, boolean on) {
        plugin.data().set("tips.off." + p.getUniqueId(), on ? null : 1);
        plugin.data().save();
    }

    /** Runs every STEP_SECONDS. */
    void tick() {
        if (!plugin.running() || !plugin.getConfig().getBoolean("tips.enabled", true)) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            State s = state(p);
            Location now = p.getLocation();
            boolean moved = s.last == null || !now.getWorld().equals(s.last.getWorld())
                    || now.distanceSquared(s.last) > 0.25 || Math.abs(now.getYaw() - s.last.getYaw()) > 1
                    || Math.abs(now.getPitch() - s.last.getPitch()) > 1;
            s.last = now;
            if (!moved) continue; // AFK time doesn't count
            s.active += STEP_SECONDS;
            if (s.active < s.due || !enabled(p) || !free(p, s)) continue;
            boolean fresh = show(p);
            s.due = s.active + (fresh ? everySeconds() : repeatSeconds());
        }
    }

    /** Not in the middle of something. */
    private boolean free(Player p, State s) {
        if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || p.isInsideVehicle()) return false;
        if (TableSafety.playing(p.getUniqueId())) return false;
        if (HousePreview.active(p.getUniqueId()) || LifeGame.active(p.getUniqueId())) return false;
        if (plugin.bosses() != null && plugin.bosses().inFight(p)) return false;
        if (dev.friendnpcs.intro.Scene.anyRunning()) return false;
        if (System.currentTimeMillis() - s.hurtAt < 15_000) return false;
        InventoryType open = p.getOpenInventory().getType();
        return open == InventoryType.CRAFTING || open == InventoryType.CREATIVE;
    }

    // ================================================================ which, and showing it

    /**
     * Shows a tip. Prefers ones this player hasn't seen, most relevant first; once they've seen
     * every tip that applies to them, the one they saw longest ago. Returns true if it was new.
     */
    boolean show(Player p) {
        String path = "tips.seen." + p.getUniqueId();
        List<String> seen = new ArrayList<>(plugin.data().getStringList(path));
        List<Tip> ok = new ArrayList<>();
        for (Tip t : tips) {
            try {
                if (t.when().test(p)) ok.add(t);
            } catch (RuntimeException ignored) {
                // a feature that's not loaded: skip its tips
            }
        }
        if (ok.isEmpty()) return false;
        Tip pick = null;
        int best = Integer.MIN_VALUE;
        List<Tip> top = new ArrayList<>();
        for (Tip t : ok) {
            if (seen.contains(t.id())) continue;
            if (t.priority() > best) {
                best = t.priority();
                top.clear();
            }
            if (t.priority() == best) top.add(t);
        }
        boolean fresh = !top.isEmpty();
        if (fresh) pick = top.get(ThreadLocalRandom.current().nextInt(top.size()));
        else {
            for (String id : seen) { // oldest first
                for (Tip t : ok) if (t.id().equals(id)) { pick = t; break; }
                if (pick != null) break;
            }
            if (pick == null) pick = ok.get(0);
        }
        seen.remove(pick.id());
        seen.add(pick.id());
        plugin.data().set(path, seen);
        display(p, pick.text().apply(p));
        return fresh;
    }

    /** Over the hotbar, held for about 8 seconds unless something else comes up. */
    private void display(Player p, String text) {
        Component line = Component.text("✦ ", STAR).append(Component.text(text, TEXT));
        Screen.bar(p, line);
        UUID id = p.getUniqueId();
        for (long delay : new long[]{50, 100}) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Player again = Bukkit.getPlayer(id);
                State s = states.get(id);
                if (again == null || s == null || !free(again, s)) return;
                Screen.bar(again, line);
            }, delay);
        }
    }

    // ================================================================ events

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p) state(p).hurtAt = System.currentTimeMillis();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        states.remove(e.getPlayer().getUniqueId());
        state(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        states.remove(e.getPlayer().getUniqueId());
    }
}
