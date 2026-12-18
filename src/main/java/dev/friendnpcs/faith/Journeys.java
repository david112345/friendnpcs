package dev.friendnpcs.faith;

import dev.friendnpcs.DataStore;
import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Changing faith takes a while, on purpose. Each faith has its own path in: learning with
 * its clergy, living the practice for a few days, and a faith-specific step (zakat, a Sunday
 * service, Shabbat, an offering, alms). The final commitment itself happens off-screen between
 * the player and the clergy; the game doesn't turn sacred rites into a button.
 *
 * Losing your faith is different: you go to the Nether and come back changed.
 */
public final class Journeys {

    /** Days you have to wait after a change before starting another one. */
    static final int COOLDOWN_DAYS = 5;

    enum Kind { PRACTICE, SUNDAY, ASK, SHABBAT, OFFER, RETURN, NETHER_ENTER, NETHER_STAY, NETHER_ITEMS, LAVA, LEAVE_NETHER }

    record Offer(String label, int amount, Predicate<Material> accepts) {}

    record Step(Kind kind, int n, String text, Offer offer) {
        static Step of(Kind kind, int n, String text) {
            return new Step(kind, n, text, null);
        }

        static Step offer(String text, Offer o) {
            return new Step(Kind.OFFER, o.amount(), text, o);
        }
    }

    static List<Step> steps(Faith target) {
        return switch (target) {
            case ISLAM -> List.of(
                    Step.of(Kind.PRACTICE, 2, "Pray all five prayers in one day, on 2 days. No pork or intoxicants meanwhile."),
                    Step.offer("Give zakat: 8 emeralds for people in need.",
                            new Offer("8 emeralds", 8, m -> m == Material.EMERALD)),
                    Step.of(Kind.RETURN, 0, "Go back to the Imam. The rest is between you and God."));
            case CHRISTIANITY -> List.of(
                    Step.of(Kind.PRACTICE, 3, "Pray morning and evening, on 3 days. No meat during Lent meanwhile."),
                    Step.of(Kind.SUNDAY, 0, "Join the Sunday service: pray at the church on a Sunday morning."),
                    Step.offer("Bring 16 bread for the food bank.", new Offer("16 bread", 16, m -> m == Material.BREAD)),
                    Step.of(Kind.RETURN, 0, "Go back to the Pastor."));
            case JUDAISM -> List.of(
                    Step.of(Kind.ASK, 3, "Ask the Rabbi to convert, on 3 different days. (By tradition, you'll be turned away at first.)"),
                    Step.of(Kind.PRACTICE, 3, "Pray all three daily prayers facing east, on 3 days. Keep kosher meanwhile."),
                    Step.of(Kind.SHABBAT, 0, "Keep one whole Shabbat: no mining, building, crafting or fire."),
                    Step.offer("Give tzedakah: 8 gold ingots.", new Offer("8 gold ingots", 8, m -> m == Material.GOLD_INGOT)),
                    Step.of(Kind.RETURN, 0, "Go back to the Rabbi."));
            case HINDUISM -> List.of(
                    Step.of(Kind.PRACTICE, 3, "Morning puja and evening aarti, on 3 days. No beef, and don't hurt a cow."),
                    Step.offer("Bring an offering of 16 flowers.", new Offer("16 flowers", 16, Tag.SMALL_FLOWERS::isTagged)),
                    Step.of(Kind.RETURN, 0, "Go back to the Pandit."));
            case BUDDHISM -> List.of(
                    Step.of(Kind.PRACTICE, 3, "Meditate morning and evening, on 3 days. Kill no animal meanwhile."),
                    Step.offer("Offer alms: 16 baked potatoes for the Monk's bowl.",
                            new Offer("16 baked potatoes", 16, m -> m == Material.BAKED_POTATO)),
                    Step.of(Kind.RETURN, 0, "Go back to the Monk and take refuge."));
            case NONE -> List.of(
                    Step.of(Kind.NETHER_ENTER, 0, "Go to the Nether."),
                    Step.of(Kind.NETHER_STAY, 600, "Stay in the Nether for 10 minutes straight. Leave or die and the clock resets."),
                    Step.of(Kind.NETHER_ITEMS, 0, "Hold a Ghast Tear and a Wither Skeleton Skull at the same time."),
                    Step.of(Kind.LAVA, 10, "With Fire Resistance on, stand in lava for 10 seconds."),
                    Step.of(Kind.LEAVE_NETHER, 0, "Walk back out into the Overworld. Bring the tear."));
        };
    }

    private final FriendNPCsPlugin plugin;
    private final FaithManager faiths;

    Journeys(FriendNPCsPlugin plugin, FaithManager faiths) {
        this.plugin = plugin;
        this.faiths = faiths;
    }

    private DataStore data() {
        return plugin.data();
    }

    private static String jp(Player p) {
        return FaithManager.path(p.getUniqueId()) + "journey.";
    }

    public Faith target(Player p) {
        return Faith.parse(data().getString(jp(p) + "target", null));
    }

    int stepIndex(Player p) {
        return data().getInt(jp(p) + "step", 0);
    }

    Step step(Player p) {
        Faith t = target(p);
        if (t == null) return null;
        List<Step> s = steps(t);
        int i = stepIndex(p);
        return i < s.size() ? s.get(i) : null;
    }

    int count(Player p) {
        return data().getInt(jp(p) + "count", 0);
    }

    private void setCount(Player p, int n) {
        data().set(jp(p) + "count", n);
    }

    /** Days left before this player may start another change, or 0. */
    int cooldown(Player p) {
        long since = data().getLong(FaithManager.path(p.getUniqueId()) + "since", -999);
        long left = since + COOLDOWN_DAYS - FaithManager.day();
        return (int) Math.max(0, left);
    }

    /** Null if they can start toward this faith; otherwise why not. */
    String cannotStart(Player p, Faith target) {
        Faith f = faiths.faith(p);
        if (f == null) return "Choose a faith first.";
        if (f == target) return target == Faith.NONE ? "You don't follow any faith already." : "You're already " + target.adjective + ".";
        if (target(p) != null) return "You're already on the way to " + target(p).display + ". Cancel that first.";
        int cd = cooldown(p);
        if (cd > 0) return "That's a big change. Give it " + cd + " more day" + (cd == 1 ? "" : "s") + " before another one.";
        return null;
    }

    void start(Player p, Faith target) {
        String why = cannotStart(p, target);
        if (why != null) {
            FaithManager.tell(p, why, NamedTextColor.GRAY);
            return;
        }
        data().set(jp(p) + "target", target.id());
        data().set(jp(p) + "step", 0);
        data().set(jp(p) + "count", 0);
        data().set(jp(p) + "began", FaithManager.day());
        if (target == Faith.NONE) {
            FaithManager.tell(p, "So you want to stop believing. Fine. The Nether's where you lose things.", NamedTextColor.DARK_RED);
        } else {
            FaithManager.tell(p, "You've started learning about " + target.display + ". Your current faith still applies until you finish.",
                    target.color);
            FaithManager.tell(p, "While you learn, you pray the " + target.display + " way too: " + target.practice, NamedTextColor.GRAY);
        }
        announceStep(p);
        if (target == Faith.NONE) tick(p); // maybe they're already in the Nether
    }

    void cancel(Player p) {
        Faith t = target(p);
        data().set(FaithManager.path(p.getUniqueId()) + "journey", null);
        if (t != null) FaithManager.tell(p, "You've stopped your journey toward " + t.display + ".", NamedTextColor.GRAY);
    }

    private void announceStep(Player p) {
        Step s = step(p);
        Faith t = target(p);
        if (s == null || t == null) return;
        int i = stepIndex(p) + 1;
        int total = steps(t).size();
        p.sendMessage(Component.text("Step " + i + "/" + total + ": ", t.color).append(Component.text(s.text(), NamedTextColor.WHITE)));
    }

    private void advance(Player p) {
        Faith t = target(p);
        data().set(jp(p) + "step", stepIndex(p) + 1);
        setCount(p, 0);
        data().set(jp(p) + "shabbat", null);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.8f);
        if (step(p) == null) {
            finish(p, t);
            return;
        }
        // A RETURN step with nobody to return to completes on its own.
        if (step(p).kind() == Kind.RETURN && faiths.clergy.place(t) == null) {
            FaithManager.tell(p, "There's no " + t.place + " on this server yet, so you can finish from /faith.", NamedTextColor.GRAY);
        }
        announceStep(p);
    }

    private void finish(Player p, Faith t) {
        Faith old = faiths.faith(p);
        data().set(FaithManager.path(p.getUniqueId()) + "journey", null);
        faiths.setFaith(p, t);
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 60, 0.5, 1, 0.5, 0.05);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        Component msg;
        if (t == Faith.NONE) {
            msg = Component.text(p.getName() + " went into the Nether " + (old == null ? "" : old.adjective + " ")
                    + "and came back an atheist.", NamedTextColor.GRAY);
        } else {
            msg = Component.text(p.getName() + " is now " + t.adjective + ".", t.color);
        }
        Bukkit.broadcast(msg);
        if (t.religious()) {
            FaithManager.tell(p, "Welcome. Your piety starts at " + FaithManager.START_PIETY + ". /faith shows your rules.", t.color);
        } else {
            FaithManager.tell(p, "No rules, no blessings, no one keeping score. /faith if you ever change your mind.", NamedTextColor.GRAY);
        }
    }

    // ---------------------------------------------------------------- hooks from FaithManager

    void practiced(Player p, Faith f, String key, boolean dayComplete, boolean atPlace) {
        if (target(p) != f) return;
        Step s = step(p);
        if (s == null) return;
        switch (s.kind()) {
            case PRACTICE -> {
                if (!dayComplete) return;
                int c = count(p) + 1;
                setCount(p, c);
                if (c >= s.n()) advance(p);
                else FaithManager.tell(p, "Day " + c + " of " + s.n() + " done.", f.color);
            }
            case SUNDAY -> {
                if (FaithManager.isSunday() && key.equals("morning")) {
                    if (atPlace || faiths.clergy.place(f) == null) advance(p);
                    else FaithManager.tell(p, "Come pray at the church for the Sunday service.", NamedTextColor.GRAY);
                }
            }
            default -> {}
        }
    }

    void violated(Player p, String what) {
        Step s = step(p);
        if (s == null) return;
        if (s.kind() == Kind.PRACTICE && count(p) > 0) {
            setCount(p, 0);
            FaithManager.tell(p, "You " + what + ". Your practice days start over.", NamedTextColor.RED);
        } else {
            FaithManager.tell(p, "You " + what + ". The " + target(p).display + " way asks you not to.", NamedTextColor.RED);
        }
    }

    void brokeShabbat(Player p) {
        Step s = step(p);
        if (s != null && s.kind() == Kind.SHABBAT) data().set(jp(p) + "shabbat.broken", "1");
    }

    void died(Player p) {
        Step s = step(p);
        if (target(p) != Faith.NONE || s == null) return;
        if (s.kind() == Kind.NETHER_STAY || s.kind() == Kind.NETHER_ITEMS || s.kind() == Kind.LAVA) {
            data().set(jp(p) + "step", 1);
            setCount(p, 0);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) FaithManager.tell(p, "You died. The Nether wants the full 10 minutes again.", NamedTextColor.DARK_RED);
            }, 40L);
        }
    }

    /** Once a second. */
    void tick(Player p) {
        Step s = step(p);
        if (s == null) return;
        World.Environment env = p.getWorld().getEnvironment();
        switch (s.kind()) {
            case SHABBAT -> {
                String base = jp(p) + "shabbat.";
                if (FaithManager.shabbat()) {
                    long id = FaithManager.shabbatId();
                    if (data().getLong(base + "id", -1) != id) {
                        data().set(jp(p) + "shabbat", null);
                        data().set(base + "id", id);
                        FaithManager.tell(p, "Shabbat has started. Rest until sunset tomorrow.", Faith.JUDAISM.color);
                    }
                } else if (data().has(base + "id")) {
                    boolean broken = data().getString(base + "broken", null) != null;
                    data().set(jp(p) + "shabbat", null);
                    if (broken) FaithManager.tell(p, "Not quite a day of rest. Try again next Shabbat.", NamedTextColor.GRAY);
                    else advance(p);
                }
            }
            case NETHER_ENTER -> {
                if (env == World.Environment.NETHER) {
                    FaithManager.tell(p, "Hot in here. Now stay.", NamedTextColor.DARK_RED);
                    advance(p);
                }
            }
            case NETHER_STAY -> {
                if (env != World.Environment.NETHER) {
                    if (count(p) > 0) {
                        setCount(p, 0);
                        FaithManager.tell(p, "You left the Nether. The clock resets.", NamedTextColor.RED);
                    }
                    return;
                }
                int c = count(p) + 1;
                setCount(p, c);
                if (c % 60 == 0 && c < s.n()) {
                    p.sendActionBar(Component.text((s.n() - c) / 60 + " minutes to go.", NamedTextColor.DARK_RED));
                }
                if (c >= s.n()) {
                    FaithManager.tell(p, "Ten minutes in the Nether and nobody came to help. Interesting.", NamedTextColor.DARK_RED);
                    advance(p);
                }
            }
            case NETHER_ITEMS -> {
                if (Friend.countPlain(p.getInventory(), Material.GHAST_TEAR) > 0
                        && Friend.countPlain(p.getInventory(), Material.WITHER_SKELETON_SKULL) > 0) {
                    FaithManager.tell(p, "A tear from something that cries forever, and a skull from something that never rests.",
                            NamedTextColor.DARK_RED);
                    advance(p);
                }
            }
            case LAVA -> {
                if (p.isInLava() && p.hasPotionEffect(PotionEffectType.FIRE_RESISTANCE)) {
                    int c = count(p) + 1;
                    setCount(p, c);
                    p.sendActionBar(Component.text("Bathing in lava: " + c + "/" + s.n(), NamedTextColor.GOLD));
                    if (c >= s.n()) {
                        FaithManager.tell(p, "Nothing struck you down. Noted.", NamedTextColor.DARK_RED);
                        advance(p);
                    }
                } else if (count(p) > 0 && !p.isInLava()) {
                    setCount(p, 0);
                }
            }
            case LEAVE_NETHER -> {
                if (env == World.Environment.NORMAL) {
                    if (Friend.countPlain(p.getInventory(), Material.GHAST_TEAR) == 0) {
                        if (count(p) == 0) {
                            setCount(p, 1);
                            FaithManager.tell(p, "You need the Ghast Tear with you.", NamedTextColor.GRAY);
                        }
                        return;
                    }
                    Friend.removePlain(p.getInventory(), Material.GHAST_TEAR, 1);
                    Location l = p.getLocation();
                    l.getWorld().spawnParticle(Particle.LARGE_SMOKE, l.add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.02);
                    advance(p);
                }
            }
            default -> {}
        }
    }

    // ---------------------------------------------------------------- buttons

    /** Lines describing the journey, with ticks for finished steps. */
    List<Component> describe(Player p) {
        List<Component> out = new ArrayList<>();
        Faith t = target(p);
        if (t == null) return out;
        List<Step> steps = steps(t);
        int at = stepIndex(p);
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            NamedTextColor c = i < at ? NamedTextColor.GREEN : i == at ? NamedTextColor.WHITE : NamedTextColor.DARK_GRAY;
            String mark = i < at ? "✔ " : i == at ? "➜ " : "  ";
            String extra = "";
            if (i == at) {
                switch (s.kind()) {
                    case PRACTICE, ASK -> extra = " (" + count(p) + "/" + s.n() + ")";
                    case NETHER_STAY -> extra = " (" + count(p) / 60 + "m " + count(p) % 60 + "s)";
                    case LAVA -> extra = " (" + count(p) + "/" + s.n() + "s)";
                    default -> {}
                }
            }
            out.add(Component.text(mark + s.text() + extra, c));
        }
        return out;
    }

    /**
     * Buttons for the current step that need a person to hand things to (offerings, asking, the
     * final talk). Shown by that faith's clergy, or by /faith when the server has no clergy for it.
     */
    List<Menus.Button> actions(Player p, Runnable reopen) {
        List<Menus.Button> out = new ArrayList<>();
        Step s = step(p);
        Faith t = target(p);
        if (s == null || t == null) return out;
        switch (s.kind()) {
            case OFFER -> {
                int have = count(p, s.offer());
                if (have >= s.offer().amount()) {
                    out.add(Menus.Button.of("Give " + s.offer().label(), pl -> {
                        if (count(pl, s.offer()) < s.offer().amount()) return;
                        take(pl, s.offer());
                        FaithManager.tell(pl, offerThanks(t), t.color);
                        advance(pl);
                        reopen.run();
                    }));
                } else {
                    out.add(new Menus.Button(Component.text("Need " + s.offer().label() + " (you have " + have + ")",
                            NamedTextColor.GRAY), null));
                }
            }
            case ASK -> {
                long last = data().getLong(jp(p) + "asked", -1);
                if (last == FaithManager.day()) {
                    out.add(new Menus.Button(Component.text("You already asked today", NamedTextColor.GRAY), null));
                } else {
                    out.add(Menus.Button.of("Ask to become Jewish", pl -> {
                        data().set(jp(pl) + "asked", FaithManager.day());
                        int c = count(pl) + 1;
                        setCount(pl, c);
                        String reply = switch (c) {
                            case 1 -> "Why would you want this? It's a lot of rules and not much glory. Go home and think about it.";
                            case 2 -> "You came back. Hm. Come back another day if you still mean it.";
                            default -> "Three times. All right. We'll learn together.";
                        };
                        FaithManager.tell(pl, "The Rabbi: " + reply, Faith.JUDAISM.color);
                        if (c >= s.n()) advance(pl);
                        reopen.run();
                    }));
                }
            }
            case RETURN -> out.add(Menus.Button.of(t == Faith.BUDDHISM ? "Take refuge" : "I'm ready", pl -> {
                pl.closeDialog();
                advance(pl);
            }));
            default -> {}
        }
        return out;
    }

    private static String offerThanks(Faith t) {
        return switch (t) {
            case ISLAM -> "The Imam: \"It will go to families who need it. JazakAllah khair.\"";
            case CHRISTIANITY -> "The Pastor: \"The food bank thanks you. So do I.\"";
            case JUDAISM -> "The Rabbi: \"Tzedakah. Justice, not just charity. Good.\"";
            case HINDUISM -> "The Pandit sets the flowers out with care.";
            case BUDDHISM -> "The Monk bows, and accepts your alms in silence.";
            case NONE -> "";
        };
    }

    private static int count(Player p, Offer o) {
        int n = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) {
            if (s != null && o.accepts().test(s.getType()) && dev.friendnpcs.Items.kindOf(s) == null) n += s.getAmount();
        }
        return n;
    }

    private static void take(Player p, Offer o) {
        int left = o.amount();
        ItemStack[] contents = p.getInventory().getStorageContents();
        for (int i = 0; i < contents.length && left > 0; i++) {
            ItemStack s = contents[i];
            if (s == null || !o.accepts().test(s.getType()) || dev.friendnpcs.Items.kindOf(s) != null) continue;
            int take = Math.min(left, s.getAmount());
            s.setAmount(s.getAmount() - take);
            left -= take;
        }
        p.getInventory().setStorageContents(contents);
    }
}
