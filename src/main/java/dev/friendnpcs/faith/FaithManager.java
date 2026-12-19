package dev.friendnpcs.faith;

import dev.friendnpcs.DataStore;
import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.Items;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.WaterMob;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/**
 * Religion: every player picks a faith on their first join and lives by its rules.
 *
 * Piety (0-100) goes up for keeping the daily practice and festivals, and down for breaking
 * rules or skipping a whole day. Blessings switch on at 50 (Devout) and get stronger at 80.
 * Below 10 you're Lapsed and carry Bad Luck around until you start again.
 *
 * Praying is one gesture for everyone: crouch with an empty main hand and hold still
 * (head bowed for most faiths; Buddhists just sit still for longer).
 */
public final class FaithManager implements Listener {

    public static final int START_PIETY = 30;
    static final int DEVOUT = 50;
    static final int EXEMPLARY = 80;

    private final FriendNPCsPlugin plugin;
    final Journeys journeys;
    final Clergy clergy;

    // In-memory, per player
    private final Map<UUID, Gesture> gestures = new HashMap<>();
    private final Map<UUID, Long> graceSaidMs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastMeatMs = new HashMap<>();
    private final Map<UUID, Long> lastMilkMs = new HashMap<>();
    private final Map<String, Long> rateLimit = new HashMap<>();
    /** Monster entity id -> (player -> last time it targeted or hit them). */
    private final Map<UUID, Map<UUID, Long>> threats = new HashMap<>();
    private long ticks;

    public FaithManager(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        this.journeys = new Journeys(plugin, this);
        this.clergy = new Clergy(plugin, this);
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getPluginManager().registerEvents(clergy, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 5L);
        for (Player p : Bukkit.getOnlinePlayers()) promptIfNeeded(p, 40L);
    }

    public void stop() {
        clergy.despawnAll();
    }

    public Clergy clergy() {
        return clergy;
    }

    public Journeys journeys() {
        return journeys;
    }

    DataStore data() {
        return plugin.data();
    }

    // ================================================================ state

    static String path(UUID id) {
        return "faith.p." + id + ".";
    }

    public Faith faith(Player p) {
        return Faith.parse(data().getString(path(p.getUniqueId()) + "faith", null));
    }

    public int piety(Player p) {
        return data().getInt(path(p.getUniqueId()) + "piety", START_PIETY);
    }

    public void setPiety(Player p, int value) {
        data().set(path(p.getUniqueId()) + "piety", Math.max(0, Math.min(100, value)));
    }

    /** Sets a player's faith outright: used by the first-join choice, conversions and admins. */
    public void setFaith(Player p, Faith f) {
        String base = path(p.getUniqueId());
        data().set(base + "faith", f.id());
        data().set(base + "piety", START_PIETY);
        data().set(base + "today", null);
        data().set(base + "shabbat", null);
        data().set(base + "since", day());
        gestures.remove(p.getUniqueId());
        p.removePotionEffect(PotionEffectType.UNLUCK);
    }

    public void clear(Player p) {
        data().set("faith.p." + p.getUniqueId(), null);
    }

    void addPiety(Player p, int delta, String why) {
        Faith f = faith(p);
        if (f == null || !f.religious() || delta == 0) return;
        int before = piety(p);
        int after = Math.max(0, Math.min(100, before + delta));
        setPiety(p, after);
        NamedTextColor c = delta > 0 ? NamedTextColor.GREEN : NamedTextColor.RED;
        p.sendMessage(Component.text((delta > 0 ? "+" : "") + delta + " piety ", c)
                .append(Component.text("(" + why + ")", NamedTextColor.GRAY)));
        if (before < DEVOUT && after >= DEVOUT) tell(p, "You're Devout now. Your blessings are active.", NamedTextColor.GOLD);
        if (before < EXEMPLARY && after >= EXEMPLARY) tell(p, "Exemplary. Your blessings are at full strength.", NamedTextColor.GOLD);
        if (before >= DEVOUT && after < DEVOUT) tell(p, "You've slipped below Devout. Your blessings have faded.", NamedTextColor.RED);
        if (after < 10 && before >= 10) tell(p, "You've lapsed. Things feel unlucky until you get back to it.", NamedTextColor.RED);
    }

    public static String tier(int piety) {
        if (piety >= EXEMPLARY) return "Exemplary";
        if (piety >= DEVOUT) return "Devout";
        if (piety >= 20) return "Practicing";
        if (piety >= 10) return "Wavering";
        return "Lapsed";
    }

    /** Piety as far as blessings are concerned: zero while shunned for repeated sins. */
    int grace(Player p) {
        return flag(p, "shunned") ? 0 : piety(p);
    }

    private double severity() {
        return Math.max(0.1, plugin.getConfig().getDouble("faith.punishment-multiplier", 2.0));
    }

    private boolean smiteOn() {
        return plugin.getConfig().getBoolean("faith.smite", true);
    }

    boolean devout(Player p, Faith f) {
        return faith(p) == f && grace(p) >= DEVOUT;
    }

    boolean exemplary(Player p, Faith f) {
        return faith(p) == f && grace(p) >= EXEMPLARY;
    }

    // ---------------------------------------------------------------- today's record

    private String today(Player p) {
        return path(p.getUniqueId()) + "today.";
    }

    Set<String> doneToday(Player p, String bucket) {
        return Set.copyOf(data().getStringList(today(p) + bucket));
    }

    void markDone(Player p, String bucket, String key) {
        List<String> l = new ArrayList<>(data().getStringList(today(p) + bucket));
        if (!l.contains(key)) l.add(key);
        data().set(today(p) + bucket, l);
    }

    int counter(Player p, String key) {
        return data().getInt(today(p) + key, 0);
    }

    void bump(Player p, String key) {
        data().set(today(p) + key, counter(p, key) + 1);
    }

    boolean flag(Player p, String key) {
        return data().getString(today(p) + key, null) != null;
    }

    void setFlag(Player p, String key) {
        data().set(today(p) + key, "1");
    }

    // ================================================================ calendar

    public static World calendarWorld() {
        return Bukkit.getWorlds().get(0);
    }

    /**
     * The faith day. It rolls over at 22500 (just before dawn) rather than at 0,
     * so pre-dawn prayers count for the day that's about to start.
     */
    public static long day() {
        return (calendarWorld().getFullTime() + 1500) / 24000;
    }

    public static long tod() {
        return calendarWorld().getTime();
    }

    /** Day within the 28-day festival cycle, 0-based. */
    public static int cycle() {
        return (int) (day() % 28);
    }

    static int weekday() {
        return (int) (day() % 7);
    }

    static boolean morning(long t) {
        return t >= 22500 || t < 6000;
    }

    static boolean daylight(long t) {
        return t < 12000;
    }

    static boolean night(long t) {
        return t >= 12500 && t < 22500;
    }

    static boolean isSunday() {
        return weekday() == 0;
    }

    static boolean sundayRest() {
        return isSunday() && tod() < 6000;
    }

    /** Shabbat runs from sunset before weekday 6 to sunset on it. */
    static boolean shabbat() {
        long t = tod();
        int w = weekday();
        boolean dusk = t >= 12000 && t < 22500;
        return (w == 5 && dusk) || (w == 6 && !dusk);
    }

    static long shabbatId() {
        return weekday() == 5 ? day() + 1 : day();
    }

    static boolean ramadan() {
        return cycle() <= 2;
    }

    static boolean lent() {
        int c = cycle();
        return c >= 7 && c <= 10;
    }

    static boolean passover() {
        int c = cycle();
        return c >= 14 && c <= 16;
    }

    static boolean ekadashi() {
        int c = cycle();
        return c == 10 || c == 24;
    }

    static boolean diwali() {
        int c = cycle();
        return c == 19 || c == 20;
    }

    static boolean hanukkah() {
        int c = cycle();
        return c >= 22 && c <= 24;
    }

    static boolean holi() {
        return cycle() == 5;
    }

    /** Moon phase 0 is full, 4 is new. */
    static boolean uposatha() {
        long phase = (calendarWorld().getFullTime() / 24000) % 8;
        return phase == 0 || phase == 4;
    }

    /** What's on today, for a faith. Empty if nothing. */
    static String occasion(Faith f) {
        int c = cycle();
        return switch (f) {
            case ISLAM -> ramadan() ? "Ramadan (day " + (c + 1) + " of 3)" : c == 3 ? "Eid al-Fitr" : c == 16 ? "Eid al-Adha"
                    : weekday() == 5 ? "Jumu'ah" : "";
            case CHRISTIANITY -> lent() ? "Lent" : c == 11 ? "Easter" : c == 24 ? "Christmas" : isSunday() ? "Sunday" : "";
            case JUDAISM -> c == 1 ? "Rosh Hashanah" : passover() ? "Passover" : hanukkah() ? "Hanukkah"
                    : shabbat() ? "Shabbat" : "";
            case HINDUISM -> holi() ? "Holi" : diwali() ? "Diwali" : ekadashi() ? "Ekadashi" : "";
            case BUDDHISM -> c == 14 ? "Vesak" : uposatha() ? "Uposatha" : "";
            case NONE -> "";
        };
    }

    /** Upcoming festivals for /faith calendar. */
    static List<String> calendar(Faith f) {
        return switch (f) {
            case ISLAM -> List.of("Ramadan: days 1-3", "Eid al-Fitr: day 4", "Eid al-Adha: day 17", "Jumu'ah: every 7th day (weekday 6)");
            case CHRISTIANITY -> List.of("Lent: days 8-11", "Easter: day 12", "Christmas: day 25", "Sunday: weekday 1");
            case JUDAISM -> List.of("Rosh Hashanah: day 2", "Passover: days 15-17", "Hanukkah: days 23-25",
                    "Shabbat: sunset of weekday 6 to sunset of weekday 7");
            case HINDUISM -> List.of("Holi: day 6", "Ekadashi: days 11 and 25", "Diwali: days 20-21");
            case BUDDHISM -> List.of("Vesak: day 15", "Uposatha: every full and new moon");
            case NONE -> List.of();
        };
    }

    // ================================================================ the choice

    void promptIfNeeded(Player p, long delay) {
        if (faith(p) != null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && faith(p) == null) FaithMenus.choose(this, p);
        }, delay);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        promptIfNeeded(e.getPlayer(), 60L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        gestures.remove(id);
        graceSaidMs.remove(id);
        lastMeatMs.remove(id);
        lastMilkMs.remove(id);
    }

    // ================================================================ ticking

    private void tick() {
        ticks++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            gesture(p);
            if (ticks % 4 == 0) secondly(p);
        }
        if (ticks % 4 == 0) clergy.tick();
        if (ticks % 1200 == 0) {
            threats.values().removeIf(m -> {
                m.values().removeIf(t -> System.currentTimeMillis() - t > 30_000);
                return m.isEmpty();
            });
        }
    }

    private void secondly(Player p) {
        Faith f = faith(p);
        if (f == null) {
            if (ticks % 240 == 0) FaithMenus.choose(this, p); // closed it somehow; ask again
            return;
        }
        rollover(p, f);
        if (counter(p, "seen") < 300) bump(p, "seen");
        journeys.tick(p);
        if (!f.religious()) return;
        long t = tod();
        UUID id = p.getUniqueId();

        int pv = piety(p);
        if (pv < 10) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.UNLUCK, 20 * 4, 0, true, false, false));
            p.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 20 * 4, 0, true, false, true));
        }
        if (pv == 0) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 20 * 4, 0, true, false, true));
            p.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 20 * 4, 0, true, false, true));
        }

        switch (f) {
            case ISLAM -> {
                if (ramadan()) {
                    if (daylight(t)) setFlag(p, "fasting");
                    else if (flag(p, "fasting") && !flag(p, "fastBroken") && !flag(p, "iftar") && t < 22500) {
                        setFlag(p, "iftar");
                        addPiety(p, 6, "a day of fasting kept");
                        tell(p, "The sun has set. Break your fast.", NamedTextColor.GREEN);
                        p.playSound(p.getLocation(), Sound.BLOCK_BELL_USE, 0.6f, 1.2f);
                    }
                }
            }
            case JUDAISM -> {
                String base = path(id) + "shabbat.";
                if (shabbat()) {
                    long sid = shabbatId();
                    if (data().getLong(base + "id", -1) != sid) {
                        data().set(path(id) + "shabbat", null);
                        data().set(base + "id", sid);
                        tell(p, "Shabbat shalom. Rest: no mining, building, crafting or fire until sunset tomorrow.",
                                NamedTextColor.BLUE);
                    }
                    if (data().getString(base + "violated", null) == null && grace(p) >= 20) {
                        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 3, 0, true, false, true));
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SATURATION, 20 * 3, 0, true, false, true));
                    }
                } else if (data().has(base + "id") && data().getString(base + "awarded", null) == null) {
                    data().set(base + "awarded", "1");
                    if (data().getString(base + "violated", null) == null) {
                        addPiety(p, 12, "Shabbat kept");
                        tell(p, "Shavua tov. A good week to you.", NamedTextColor.BLUE);
                    }
                }
            }
            default -> {}
        }
    }

    /** End-of-day bookkeeping when the faith day changes. */
    private void rollover(Player p, Faith f) {
        String key = today(p) + "day";
        long stored = data().getLong(key, -1);
        long now = day();
        if (stored == now) return;
        if (stored >= 0 && f.religious()) {
            int practiced = data().getStringList(today(p) + "prayed").size();
            boolean around = data().getInt(today(p) + "seen", 0) >= 300; // online 5+ minutes that day
            if (practiced == 0 && around) addPiety(p, -(int) Math.ceil(6 * severity()), "a whole day without practice");
            if (f == Faith.HINDUISM && data().getString(today(p) + "ateMeat", null) == null
                    && data().getInt(today(p) + "meals", 0) > 0) {
                addPiety(p, 3, "a vegetarian day");
            }
        }
        data().set(path(p.getUniqueId()) + "today", null);
        data().set(key, now);
        if (f.religious()) {
            String occ = occasion(f);
            if (!occ.isEmpty() && !occ.equals("Shabbat")) tell(p, "Today: " + occ + ".", f.color);
        }
    }

    // ================================================================ prayer gesture

    private static final class Gesture {
        Location at;
        long startMs;
        boolean finished;
    }

    /** Crouch, empty hand, stand still. Head bowed for everyone but Buddhists. */
    private void gesture(Player p) {
        Faith f = faith(p);
        Faith target = journeys.target(p);
        Faith who = f != null && f.religious() ? f : target != null && target.religious() ? target : null;
        UUID id = p.getUniqueId();
        if (who == null) {
            gestures.remove(id);
            return;
        }
        boolean meditate = who == Faith.BUDDHISM;
        boolean posture = p.isSneaking() && p.isOnGround() && p.getInventory().getItemInMainHand().getType().isAir()
                && p.getGameMode() != GameMode.SPECTATOR && (meditate || p.getLocation().getPitch() >= 40);
        Gesture g = gestures.get(id);
        if (!posture) {
            gestures.remove(id);
            return;
        }
        if (g == null) {
            g = new Gesture();
            g.at = p.getLocation();
            g.startMs = System.currentTimeMillis();
            gestures.put(id, g);
            return;
        }
        if (g.finished) return;
        if (g.at.getWorld() != p.getWorld() || g.at.distanceSquared(p.getLocation()) > 0.02) {
            g.at = p.getLocation();
            g.startMs = System.currentTimeMillis();
            return;
        }
        long need = meditate ? 10_000 : 3_000;
        long held = System.currentTimeMillis() - g.startMs;
        if (held < 600) return;
        int bars = (int) Math.min(10, held * 10 / need);
        p.sendActionBar(Component.text(meditate ? "Meditating " : "Praying ", NamedTextColor.GRAY)
                .append(Component.text("■".repeat(bars), who.color))
                .append(Component.text("■".repeat(10 - bars), NamedTextColor.DARK_GRAY)));
        if (held >= need) {
            g.finished = true;
            if (f != null && f.religious()) practice(p, f, false);
            if (target != null && target.religious() && target != f) practice(p, target, true);
        }
    }

    /** Works out which prayer this is (if any) and rewards it. */
    private void practice(Player p, Faith f, boolean journey) {
        long t = tod();
        String bucket = journey ? "jprayed" : "prayed";
        Set<String> done = doneToday(p, bucket);
        String key;
        String name;
        switch (f) {
            case ISLAM -> {
                if (t >= 22500) { key = "fajr"; name = "Fajr"; }
                else if (t >= 5500 && t < 8000) { key = "dhuhr"; name = "Dhuhr"; }
                else if (t >= 8000 && t < 11800) { key = "asr"; name = "Asr"; }
                else if (t >= 11800 && t < 13000) { key = "maghrib"; name = "Maghrib"; }
                else if (t >= 13000) { key = "isha"; name = "Isha"; }
                else {
                    deny(p, "It's between prayers. Dhuhr starts at midday.");
                    return;
                }
            }
            case CHRISTIANITY -> {
                if (morning(t)) { key = "morning"; name = "Morning prayer"; }
                else if (t >= 11000 && t < 18000) { key = "evening"; name = "Evening prayer"; }
                else {
                    deny(p, "God hears you. (Morning and evening prayers are the ones that count.)");
                    return;
                }
            }
            case JUDAISM -> {
                float yaw = ((p.getLocation().getYaw() % 360) + 360) % 360; // 270 = east
                if (Math.abs(yaw - 270) > 45) {
                    deny(p, "Face east to pray.");
                    return;
                }
                if (morning(t)) { key = "shacharit"; name = "Shacharit"; }
                else if (t < 12000) { key = "mincha"; name = "Mincha"; }
                else { key = "maariv"; name = "Maariv"; }
            }
            case HINDUISM -> {
                if (!nearOffering(p.getLocation())) {
                    deny(p, "Pray near a lit candle, lantern, torch, campfire or a flower pot.");
                    return;
                }
                if (morning(t)) { key = "puja"; name = "Morning puja"; }
                else if (t >= 11000 && t < 15000) { key = "aarti"; name = "Evening aarti"; }
                else {
                    deny(p, "Puja is in the morning; aarti at dusk.");
                    return;
                }
            }
            case BUDDHISM -> {
                if (!p.getNearbyEntities(12, 6, 12).stream().filter(e -> e instanceof Enemy).toList().isEmpty()) {
                    deny(p, "Too much danger nearby to settle your mind.");
                    return;
                }
                if (morning(t)) { key = "morning"; name = "Morning meditation"; }
                else if (t >= 11000 && t < 22500) { key = "evening"; name = "Evening meditation"; }
                else {
                    deny(p, "A calm moment. (Morning and evening sittings are the ones that count.)");
                    return;
                }
            }
            default -> {
                return;
            }
        }
        if (done.contains(key)) {
            deny(p, "You've already done " + name + " today.");
            return;
        }
        markDone(p, bucket, key);
        int total = dailyKeys(f);
        int count = done.size() + 1;
        p.getWorld().spawnParticle(Particle.ENCHANT, p.getLocation().add(0, 1.2, 0), 30, 0.4, 0.6, 0.4, 0.5);
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.1f);
        if (journey) {
            p.sendActionBar(Component.text(name + " (" + count + "/" + total + " today, for your " + f.display + " journey)", f.color));
            journeys.practiced(p, f, key, count >= total, atPlace(p, f));
            return;
        }
        p.sendActionBar(Component.text(name + " (" + count + "/" + total + " today)", f.color));
        addPiety(p, perPrayer(f), name);
        if (count >= total) tell(p, "That's everything for today.", f.color);
        blessingsOnPrayer(p, f);
        bonusesOnPrayer(p, f, key);
        festivalGift(p, f);
    }

    static int dailyKeys(Faith f) {
        return switch (f) {
            case ISLAM -> 5;
            case JUDAISM -> 3;
            case CHRISTIANITY, HINDUISM, BUDDHISM -> 2;
            case NONE -> 0;
        };
    }

    private static int perPrayer(Faith f) {
        return switch (f) {
            case ISLAM -> 3;
            case JUDAISM -> 4;
            default -> 6;
        };
    }

    private void deny(Player p, String msg) {
        p.sendActionBar(Component.text(msg, NamedTextColor.GRAY));
    }

    boolean atPlace(Player p, Faith f) {
        Location place = clergy.place(f);
        return place != null && place.getWorld() == p.getWorld() && place.distanceSquared(p.getLocation()) <= 32 * 32;
    }

    private static boolean nearOffering(Location at) {
        World w = at.getWorld();
        int bx = at.getBlockX(), by = at.getBlockY(), bz = at.getBlockZ();
        for (int x = -4; x <= 4; x++) {
            for (int y = -2; y <= 3; y++) {
                for (int z = -4; z <= 4; z++) {
                    Block b = w.getBlockAt(bx + x, by + y, bz + z);
                    Material m = b.getType();
                    String n = m.name();
                    if (n.startsWith("POTTED_") || m == Material.FLOWER_POT || m == Material.LANTERN
                            || m == Material.SOUL_LANTERN || m == Material.TORCH || m == Material.WALL_TORCH
                            || m == Material.SOUL_TORCH || m == Material.SOUL_WALL_TORCH) return true;
                    if (n.endsWith("CANDLE") || n.endsWith("CAMPFIRE")) {
                        BlockData d = b.getBlockData();
                        if (d instanceof Lightable l && l.isLit()) return true;
                    }
                }
            }
        }
        return false;
    }

    private void blessingsOnPrayer(Player p, Faith f) {
        int piety = grace(p);
        switch (f) {
            case ISLAM -> {
                if (piety >= EXEMPLARY) p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 10, 0));
            }
            case CHRISTIANITY -> {
                if (piety >= DEVOUT) {
                    for (Entity e : p.getNearbyEntities(8, 4, 8)) {
                        if (e instanceof Player other) {
                            other.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 15, 0));
                            other.sendMessage(Component.text(p.getName() + " prayed for everyone nearby.", NamedTextColor.GOLD));
                        }
                    }
                    p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 15, 0));
                }
            }
            case BUDDHISM -> {
                if (piety >= EXEMPLARY) p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 20 * 120, 1));
            }
            default -> {}
        }
    }

    private void bonusesOnPrayer(Player p, Faith f, String key) {
        boolean place = atPlace(p, f);
        boolean built = clergy.place(f) != null;
        switch (f) {
            case ISLAM -> {
                if (weekday() == 5 && key.equals("dhuhr")) {
                    if (place) addPiety(p, 8, "Jumu'ah at the mosque");
                    else if (!built) addPiety(p, 4, "Jumu'ah");
                    else tell(p, "Jumu'ah prayer counts for more at the mosque.", NamedTextColor.GRAY);
                }
            }
            case CHRISTIANITY -> {
                if (isSunday() && key.equals("morning")) {
                    if (place) addPiety(p, 8, "Sunday service");
                    else if (!built) addPiety(p, 4, "Sunday prayer");
                    else tell(p, "Sunday prayer counts for more at the church.", NamedTextColor.GRAY);
                }
            }
            case JUDAISM -> {
                if (place && !flag(p, "minyan")) {
                    setFlag(p, "minyan");
                    addPiety(p, 2, "praying at the synagogue");
                }
            }
            case BUDDHISM -> {
                if (uposatha() && night(tod()) && !flag(p, "uposatha")) {
                    setFlag(p, "uposatha");
                    addPiety(p, 8, "Uposatha");
                }
            }
            default -> {}
        }
    }

    private void festivalGift(Player p, Faith f) {
        if (grace(p) < 20) return;
        int c = cycle();
        String fest = null;
        List<ItemStack> gift = new ArrayList<>();
        switch (f) {
            case ISLAM -> {
                if (c == 3) {
                    fest = "Eid al-Fitr";
                    gift.add(new ItemStack(Material.CAKE));
                    gift.add(new ItemStack(Material.COOKIE, 12));
                    gift.add(new ItemStack(Material.EMERALD, 4));
                } else if (c == 16) {
                    fest = "Eid al-Adha";
                    gift.add(new ItemStack(Material.COOKED_MUTTON, 12));
                    gift.add(new ItemStack(Material.EMERALD, 4));
                }
            }
            case CHRISTIANITY -> {
                if (c == 11) {
                    fest = "Easter";
                    gift.add(new ItemStack(Material.EGG, 16));
                    gift.add(new ItemStack(Material.GOLDEN_CARROT, 6));
                    gift.add(new ItemStack(Material.EMERALD, 3));
                } else if (c == 24) {
                    fest = "Christmas";
                    Material[] presents = {Material.DIAMOND, Material.GOLDEN_APPLE, Material.NAME_TAG, Material.SADDLE,
                            Material.EXPERIENCE_BOTTLE};
                    gift.add(new ItemStack(presents[ThreadLocalRandom.current().nextInt(presents.length)], 2));
                    gift.add(new ItemStack(Material.PUMPKIN_PIE, 6));
                }
            }
            case JUDAISM -> {
                if (c == 1) {
                    fest = "Rosh Hashanah";
                    gift.add(new ItemStack(Material.APPLE, 8));
                    gift.add(new ItemStack(Material.HONEY_BOTTLE, 3));
                    gift.add(new ItemStack(Material.EMERALD, 2));
                } else if (c == 14 && night(tod())) {
                    fest = "the Passover seder";
                    gift.add(new ItemStack(Material.GOLDEN_APPLE, 2));
                    gift.add(new ItemStack(Material.BAKED_POTATO, 8));
                } else if (c == 24) {
                    fest = "Hanukkah";
                    gift.add(new ItemStack(Material.GOLD_NUGGET, 24));
                    gift.add(new ItemStack(Material.WHITE_CANDLE, 9));
                    gift.add(new ItemStack(Material.EMERALD, 2));
                }
            }
            case HINDUISM -> {
                if (c == 5) {
                    fest = "Holi";
                    for (Material m : List.of(Material.PINK_DYE, Material.YELLOW_DYE, Material.LIME_DYE,
                            Material.LIGHT_BLUE_DYE, Material.ORANGE_DYE, Material.MAGENTA_DYE)) gift.add(new ItemStack(m, 8));
                } else if (c == 20) {
                    fest = "Diwali";
                    gift.add(new ItemStack(Material.LANTERN, 8));
                    gift.add(new ItemStack(Material.FIREWORK_ROCKET, 12));
                    gift.add(new ItemStack(Material.COOKIE, 12));
                    gift.add(new ItemStack(Material.GOLD_INGOT, 4));
                }
            }
            case BUDDHISM -> {
                if (c == 14) {
                    fest = "Vesak";
                    gift.add(new ItemStack(Material.LANTERN, 8));
                    gift.add(new ItemStack(Material.EXPERIENCE_BOTTLE, 16));
                    gift.add(new ItemStack(Material.CHERRY_SAPLING, 4));
                }
            }
            default -> {}
        }
        if (fest == null) return;
        String key = path(p.getUniqueId()) + "fest." + fest.replace(' ', '_').replace("'", "");
        if (data().getLong(key, -1) == day()) return;
        data().set(key, day());
        tell(p, "Happy " + fest.replace("the ", "") + "! A gift for the occasion.", f.color);
        p.getWorld().spawnParticle(Particle.FIREWORK, p.getLocation().add(0, 1.5, 0), 40, 0.5, 0.6, 0.5, 0.05);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.3f);
        addPiety(p, 5, fest);
        dev.friendnpcs.friends.Friend.give(p, gift.toArray(ItemStack[]::new));
    }

    // ================================================================ rules

    /**
     * Something a faith frowns on happened. Members lose piety; people on a journey toward that
     * faith lose their practice progress instead. Repeats within 20s are ignored, so mining a
     * tunnel on Shabbat costs a few points, not hundreds.
     */
    private void violate(Player p, Faith f, int amount, String reasonKey, String msg) {
        String rl = p.getUniqueId() + ":" + reasonKey;
        long now = System.currentTimeMillis();
        Long last = rateLimit.get(rl);
        if (last != null && now - last < 20_000) return;
        rateLimit.put(rl, now);
        if (faith(p) == f) {
            addPiety(p, -(int) Math.ceil(amount * severity()), msg);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.6f);
            punish(p, amount, reasonKey);
        }
        if (journeys.target(p) == f) journeys.violated(p, msg);
    }

    /**
     * What breaking a rule does to you, on top of the piety. Small things slow you down,
     * bigger ones make you sick, grave ones (pork, beef, killing a cow or a person) bring
     * lightning. Every sin counts toward the day: the 3rd brings lightning whatever it was,
     * the 5th gets you shunned (no blessings, no festival gifts) until the next day.
     */
    private void punish(Player p, int amount, String reasonKey) {
        bump(p, "sins");
        int sins = counter(p, "sins");
        int t = (int) Math.round(20 * severity() / 2.0); // ticks per "second" at this severity
        boolean work = reasonKey.equals("shabbat") || reasonKey.equals("sunday");
        if (amount <= 3) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30 * t, 0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, (work ? 60 : 30) * t, work ? 1 : 0));
        } else if (amount < 10) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 8 * t, 0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 60 * t, 0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 30 * t, reasonKey.equals("fast") ? 2 : 0));
        } else {
            p.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 10 * t, 0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 120 * t, 1));
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60 * t, 1));
        }
        if (amount >= 10 || sins == 3 || (sins > 3 && sins % 2 == 1)) smite(p);
        if (sins == 3) tell(p, "Three sins today. You're testing it.", NamedTextColor.DARK_RED);
        if (sins >= 5 && !flag(p, "shunned")) {
            setFlag(p, "shunned");
            tell(p, "Five sins in one day. You're shunned until tomorrow: no blessings, no gifts, "
                    + "and the clergy won't bless you.", NamedTextColor.DARK_RED);
            p.playSound(p.getLocation(), Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.8f, 0.8f);
        }
    }

    /** Lightning, 3 hearts and a moment on fire. Doesn't start fires in the world. */
    private void smite(Player p) {
        if (!smiteOn()) return;
        p.getWorld().strikeLightningEffect(p.getLocation());
        p.damage(6.0);
        p.setFireTicks(Math.max(p.getFireTicks(), 60));
        tell(p, "Struck down.", NamedTextColor.DARK_RED);
    }

    /** Faiths whose rules apply to this player right now: their own, and the one they're converting to. */
    private Set<Faith> bound(Player p) {
        Set<Faith> s = EnumSet.noneOf(Faith.class);
        Faith f = faith(p);
        if (f != null && f.religious()) s.add(f);
        Faith t = journeys.target(p);
        if (t != null && t.religious()) s.add(t);
        return s;
    }

    private static final Set<Material> PORK = EnumSet.of(Material.PORKCHOP, Material.COOKED_PORKCHOP);
    private static final Set<Material> BEEF = EnumSet.of(Material.BEEF, Material.COOKED_BEEF);
    private static final Set<Material> MEAT = EnumSet.of(Material.BEEF, Material.COOKED_BEEF, Material.PORKCHOP,
            Material.COOKED_PORKCHOP, Material.CHICKEN, Material.COOKED_CHICKEN, Material.MUTTON, Material.COOKED_MUTTON,
            Material.RABBIT, Material.COOKED_RABBIT, Material.RABBIT_STEW, Material.ROTTEN_FLESH);
    private static final Set<Material> TREIF = EnumSet.of(Material.PORKCHOP, Material.COOKED_PORKCHOP, Material.RABBIT,
            Material.COOKED_RABBIT, Material.RABBIT_STEW, Material.PUFFERFISH, Material.TROPICAL_FISH);
    private static final Set<Material> LEAVENED = EnumSet.of(Material.BREAD, Material.COOKIE);

    @EventHandler
    public void onChat(AsyncChatEvent e) {
        String msg = PlainTextComponentSerializer.plainText().serialize(e.message()).toLowerCase(Locale.ROOT);
        Faith f = Faith.parse(data().getString(path(e.getPlayer().getUniqueId()) + "faith", null));
        if (f == null || f.graceWord == null) return;
        if (Pattern.compile("\\b" + f.graceWord + "\\b").matcher(msg).find()
                || (f == Faith.ISLAM && msg.contains("bismallah"))) {
            graceSaidMs.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        Player p = e.getPlayer();
        ItemStack item = e.getItem();
        Material m = item.getType();
        boolean food = m.isEdible();
        long now = System.currentTimeMillis();
        long t = tod();
        UUID id = p.getUniqueId();
        Faith mine = faith(p);
        boolean brownie = Items.is(item, Items.Kind.SPECIAL_BROWNIE);

        if (food && mine != null && mine.religious()) {
            bump(p, "meals");
            Long said = graceSaidMs.remove(id);
            if (said != null && now - said < 60_000 && counter(p, "grace") < 3) {
                bump(p, "grace");
                addPiety(p, 1, "grace before eating");
            }
            if (MEAT.contains(m)) setFlag(p, "ateMeat");
        }

        for (Faith f : bound(p)) {
            switch (f) {
                case ISLAM -> {
                    if (PORK.contains(m)) violate(p, f, 10, "pork", "ate pork");
                    if (brownie) violate(p, f, 8, "intox", "intoxicants");
                    if (food && ramadan() && daylight(t)) {
                        if (faith(p) == f) setFlag(p, "fastBroken");
                        violate(p, f, 6, "fast", "broke the Ramadan fast");
                    }
                }
                case CHRISTIANITY -> {
                    if (lent() && MEAT.contains(m) && m != Material.ROTTEN_FLESH) violate(p, f, 5, "lent", "meat during Lent");
                }
                case JUDAISM -> {
                    if (TREIF.contains(m)) violate(p, f, 8, "treif", "not kosher");
                    if (passover() && LEAVENED.contains(m)) violate(p, f, 6, "chametz", "leavened bread on Passover");
                    if (m == Material.MILK_BUCKET) {
                        Long meat = lastMeatMs.get(id);
                        if (meat != null && now - meat < 60_000) violate(p, f, 5, "milkmeat", "milk with meat");
                    } else if (MEAT.contains(m)) {
                        Long milk = lastMilkMs.get(id);
                        if (milk != null && now - milk < 60_000) violate(p, f, 5, "milkmeat", "meat with milk");
                    }
                }
                case HINDUISM -> {
                    if (BEEF.contains(m)) violate(p, f, 10, "beef", "ate beef");
                    if (ekadashi() && LEAVENED.contains(m)) violate(p, f, 3, "ekadashi", "grains on Ekadashi");
                }
                case BUDDHISM -> {
                    if (brownie) violate(p, f, 5, "intox", "intoxicants");
                }
                default -> {}
            }
        }
        if (m == Material.MILK_BUCKET) lastMilkMs.put(id, now);
        else if (MEAT.contains(m)) lastMeatMs.put(id, now);
    }

    // ---------------------------------------------------------------- days of rest

    private void work(Player p, String what) {
        for (Faith f : bound(p)) {
            if (f == Faith.JUDAISM && shabbat()) {
                if (faith(p) == f) data().set(path(p.getUniqueId()) + "shabbat.violated", "1");
                if (journeys.target(p) == f) journeys.brokeShabbat(p);
                violate(p, f, 3, "shabbat", what + " on Shabbat");
            }
            if (f == Faith.CHRISTIANITY && sundayRest()) violate(p, f, 2, "sunday", what + " on a Sunday morning");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (e.getPlayer().getGameMode() == GameMode.CREATIVE) return;
        work(e.getPlayer(), "mining");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE) return;
        Material m = e.getBlockPlaced().getType();
        String n = m.name();
        boolean light = n.endsWith("CANDLE") || n.endsWith("LANTERN") || n.endsWith("TORCH") || m == Material.GLOWSTONE
                || m == Material.SEA_LANTERN || m == Material.SHROOMLIGHT || n.endsWith("FROGLIGHT")
                || m == Material.JACK_O_LANTERN || m == Material.REDSTONE_LAMP;
        Faith f = faith(p);
        if (f == Faith.HINDUISM && diwali() && light && night(tod()) && counter(p, "diwali") < 8) {
            bump(p, "diwali");
            addPiety(p, 1, "a Diwali light");
            p.getWorld().spawnParticle(Particle.FLAME, e.getBlockPlaced().getLocation().add(0.5, 0.8, 0.5), 6, 0.2, 0.2, 0.2, 0.01);
        }
        if (f == Faith.JUDAISM && hanukkah() && n.endsWith("CANDLE") && night(tod()) && counter(p, "hanukkah") < 8
                && !shabbat()) {
            bump(p, "hanukkah");
            addPiety(p, 1, "a Hanukkah candle");
        }
        work(p, "building");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent e) {
        if (e.getWhoClicked() instanceof Player p) work(p, "crafting");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (e.getPlayer() != null) work(e.getPlayer(), "lighting a fire");
    }

    // ---------------------------------------------------------------- animals, monsters, people

    private static Player playerBehind(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        return null;
    }

    private static boolean isCow(Entity e) {
        return e instanceof Cow; // mooshrooms are cows too
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Player attacker = playerBehind(e.getDamager());
        Entity victim = e.getEntity();

        // Holi: hitting someone while holding dye throws colour instead of hurting them.
        if (attacker != null && victim instanceof Player target && holi() && faith(attacker) == Faith.HINDUISM
                && attacker.getInventory().getItemInMainHand().getType().name().endsWith("_DYE")) {
            e.setCancelled(true);
            Color c = Color.fromRGB(ThreadLocalRandom.current().nextInt(0xFFFFFF));
            target.getWorld().spawnParticle(Particle.DUST, target.getLocation().add(0, 1, 0), 60, 0.4, 0.7, 0.4,
                    new Particle.DustOptions(c, 1.6f));
            target.playSound(target.getLocation(), Sound.ENTITY_SLIME_SQUISH, 1f, 1.4f);
            if (counter(attacker, "holi") < 5) {
                bump(attacker, "holi");
                addPiety(attacker, 1, "Holi colours");
            }
            return;
        }

        if (attacker != null && isCow(victim)) {
            for (Faith f : bound(attacker)) {
                if (f == Faith.HINDUISM) violate(attacker, f, 10, "cowhit", "hurt a cow");
            }
        }

        if (victim instanceof Player p && e.getDamager() instanceof LivingEntity mob && mob instanceof Enemy) {
            threats.computeIfAbsent(mob.getUniqueId(), k -> new HashMap<>()).put(p.getUniqueId(), System.currentTimeMillis());
            // Karma: Hindu blessing reflects the hit.
            int piety = faith(p) == Faith.HINDUISM ? grace(p) : 0;
            double chance = piety >= EXEMPLARY ? 0.35 : piety >= DEVOUT ? 0.20 : 0;
            if (chance > 0 && ThreadLocalRandom.current().nextDouble() < chance) {
                double dmg = e.getDamage();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (mob.isValid()) {
                        mob.damage(dmg);
                        mob.getWorld().spawnParticle(Particle.ENCHANTED_HIT, mob.getLocation().add(0, 1, 0), 12, 0.3, 0.5, 0.3, 0.1);
                    }
                });
                p.sendActionBar(Component.text("Karma.", NamedTextColor.RED));
            }
        }
        if (victim instanceof Player p && e.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Enemy mob
                && mob instanceof LivingEntity le) {
            threats.computeIfAbsent(le.getUniqueId(), k -> new HashMap<>()).put(p.getUniqueId(), System.currentTimeMillis());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent e) {
        if (e.getEntity() instanceof Enemy && e.getTarget() instanceof Player p) {
            threats.computeIfAbsent(e.getEntity().getUniqueId(), k -> new HashMap<>()).put(p.getUniqueId(), System.currentTimeMillis());
        }
    }

    @EventHandler
    public void onKill(EntityDeathEvent e) {
        LivingEntity dead = e.getEntity();
        Player killer = dead.getKiller();
        Map<UUID, Long> threatened = threats.remove(dead.getUniqueId());
        if (killer == null || dead instanceof Player) return;
        for (Faith f : bound(killer)) {
            if (f == Faith.HINDUISM && isCow(dead)) violate(killer, f, 15, "cowkill", "killed a cow");
            if (f == Faith.BUDDHISM) {
                if (dead instanceof AbstractVillager) violate(killer, f, 15, "kill_person", "took a life");
                else if (dead instanceof Animals || dead instanceof WaterMob) violate(killer, f, 8, "kill_animal", "killed an animal");
                else if (dead instanceof Enemy) {
                    Long when = threatened == null ? null : threatened.get(killer.getUniqueId());
                    if (when == null || System.currentTimeMillis() - when > 20_000) {
                        violate(killer, f, 2, "kill_monster", "killed a monster that wasn't a threat");
                    }
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFeed(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !isCow(e.getRightClicked())) return;
        Player p = e.getPlayer();
        if (faith(p) != Faith.HINDUISM || p.getInventory().getItemInMainHand().getType() != Material.WHEAT) return;
        if (e.getRightClicked() instanceof Cow cow && cow.canBreed() && counter(p, "cows") < 3) {
            bump(p, "cows");
            addPiety(p, 2, "fed a cow");
        }
    }

    // ================================================================ blessings

    /** Islam: hunger drains slower. */
    @EventHandler(ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (e.getFoodLevel() >= p.getFoodLevel()) return;
        if (faith(p) != Faith.ISLAM) return;
        int piety = grace(p);
        double chance = piety >= EXEMPLARY ? 0.40 : piety >= DEVOUT ? 0.25 : 0;
        if (chance > 0 && ThreadLocalRandom.current().nextDouble() < chance) e.setCancelled(true);
    }

    /** Christianity: saving grace, once every 3 days. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (e.getFinalDamage() < p.getHealth()) return;
        if (!exemplary(p, Faith.CHRISTIANITY)) return;
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID || e.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        if (p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) return;
        String key = path(p.getUniqueId()) + "savedDay";
        long last = data().getLong(key, -100);
        if (day() - last < 3) return;
        data().set(key, day());
        e.setCancelled(true);
        p.setHealth(Math.min(8.0, p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue()));
        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 6, 1));
        p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 20 * 4, 2));
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0.05);
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
        tell(p, "Saved by grace. (Again in 3 days.)", NamedTextColor.GOLD);
    }

    /** Buddhism: rebirth keeps your XP. Also lets journeys react to deaths. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        journeys.died(p);
        if (e.getKeepLevel() || faith(p) != Faith.BUDDHISM) return;
        int piety = grace(p);
        if (piety >= EXEMPLARY) {
            e.setKeepLevel(true);
            e.setDroppedExp(0);
            tell(p, "Rebirth. Everything you learned comes with you.", NamedTextColor.YELLOW);
        } else if (piety >= DEVOUT) {
            e.setNewLevel(p.getLevel() / 2);
            e.setDroppedExp(0);
            tell(p, "Rebirth. Half of what you learned comes with you.", NamedTextColor.YELLOW);
        }
    }

    /** Judaism: ores sometimes drop double. */
    @EventHandler(ignoreCancelled = true)
    public void onOre(BlockDropItemEvent e) {
        Player p = e.getPlayer();
        if (faith(p) != Faith.JUDAISM) return;
        Material ore = e.getBlockState().getType();
        if (!ore.name().endsWith("_ORE") && ore != Material.ANCIENT_DEBRIS) return;
        int piety = grace(p);
        double chance = piety >= EXEMPLARY ? 0.30 : piety >= DEVOUT ? 0.20 : 0;
        if (chance == 0 || ThreadLocalRandom.current().nextDouble() >= chance) return;
        for (Item drop : e.getItems()) {
            ItemStack s = drop.getItemStack();
            if (s.getType() == ore) continue; // silk touch
            drop.getWorld().dropItemNaturally(drop.getLocation(), s.clone());
        }
    }

    // ================================================================ helpers

    static void tell(Player p, String msg, net.kyori.adventure.text.format.TextColor color) {
        p.sendMessage(Component.text("✦ ", color).append(Component.text(msg, NamedTextColor.WHITE)));
    }
}
