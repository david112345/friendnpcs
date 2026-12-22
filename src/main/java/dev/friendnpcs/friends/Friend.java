package dev.friendnpcs.friends;

import dev.friendnpcs.Screen;
import dev.friendnpcs.DataStore;
import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.Items;
import dev.friendnpcs.NpcBody;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Everything all four friends share: body, chat, punching/knockouts, friendship, big rewards. */
public abstract class Friend {

    protected final FriendNPCsPlugin plugin;
    public final String id;
    protected final TextColor color;
    protected NpcBody body;

    private double hurt; // damage taken since the last reset
    private long lastHitMs;
    private long lastHitLineMs;
    private BossBar healthBar;                       // top-of-screen bar while someone is beating on us
    private final Set<UUID> barViewers = new HashSet<>();
    private long respawnAtMs;
    private long nextIdleLineMs;
    private final Map<String, Long> giftCooldowns = new HashMap<>();

    protected Friend(FriendNPCsPlugin plugin, String id, TextColor color) {
        this.plugin = plugin;
        this.id = id;
        this.color = color;
        this.nextIdleLineMs = System.currentTimeMillis() + 20_000;
    }

    // ---------------------------------------------------------------- config helpers

    protected ConfigurationSection cfg() {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("friends." + id);
        return s != null ? s : plugin.getConfig().createSection("friends." + id);
    }

    public String name() {
        return cfg().getString("name", id);
    }

    protected NpcBody.Skin skin() {
        return NpcBody.Skin.of(cfg().getString("skin", ""), id);
    }

    /** The skin, for intro-scene actors. */
    public NpcBody.Skin look() {
        return skin();
    }

    /** Config value for this friend (used by intros). */
    public ConfigurationSection config() {
        return cfg();
    }

    protected List<String> lines(String key) {
        return cfg().getStringList(key);
    }

    protected DataStore data() {
        return plugin.data();
    }

    protected static ThreadLocalRandom rng() {
        return ThreadLocalRandom.current();
    }

    // ---------------------------------------------------------------- lifecycle

    public boolean isSpawned() {
        return body != null;
    }

    public boolean canRespawnNow() {
        return !away && System.currentTimeMillis() >= respawnAtMs;
    }

    private boolean away;

    /** Away = gone from the world for now (Alex at his own poker table). Back on the next tick after. */
    public void setAway(boolean a) {
        away = a;
        if (a && body != null) despawn();
    }

    public boolean isAway() {
        return away;
    }

    public long respawnInSeconds() {
        return Math.max(0, (respawnAtMs - System.currentTimeMillis()) / 1000);
    }

    public void spawn(Location home) {
        if (body != null) despawn();
        body = createBody(home);
        hurt = 0;
        onSpawned();
    }

    protected abstract NpcBody createBody(Location home);

    protected void onSpawned() {}

    public void despawn() {
        hideHealthBar();
        onDespawning();
        if (body != null) body.remove();
        body = null;
    }

    protected void onDespawning() {}

    /** Called when the chunk unloaded under us; entities are already gone or going. */
    public void lost() {
        despawn();
    }

    public NpcBody body() {
        return body;
    }

    public Location entityLocation() {
        return body == null ? null : body.location();
    }

    public Entity damageSource() {
        return body == null ? null : body.skin();
    }

    public boolean owns(Entity e) {
        return body != null && body.owns(e);
    }

    private final Map<UUID, Long> ghostScareMs = new HashMap<>();

    /** Called every tick while spawned. */
    public void tick(long tick) {
        body.sync();
        if (tick % 20 == 0) {
            if (!barViewers.isEmpty() && System.currentTimeMillis() - lastHitMs
                    > plugin.getConfig().getInt("knockout.hit-reset-seconds", 15) * 1000L) {
                hurt = 0;
                hideHealthBar();
            }
            Player ghost = nearestGhost(8);
            if (ghost != null) {
                onGhostNearby(ghost);
                long now = System.currentTimeMillis();
                if (ghostScareMs.getOrDefault(ghost.getUniqueId(), 0L) <= now) {
                    ghostScareMs.put(ghost.getUniqueId(), now + 14_000L);
                    plugin.ghost().repelPassive(ghost, nameComponent(), body.location(), plugin.ghost().scaredLine(id));
                }
                return;
            }
            secondTick();
            maybeIdleLine();
        }
    }

    protected void secondTick() {}

    protected void onGhostNearby(Player ghost) {
        Location here = body.location();
        Location g = ghost.getLocation();
        double dx = here.getX() - g.getX(), dz = here.getZ() - g.getZ();
        float awayYaw = (float) Math.toDegrees(Math.atan2(-dx, dz)) + rng().nextFloat(-25f, 25f);
        body.faceYaw(awayYaw);
        here.getWorld().spawnParticle(Particle.SPLASH, here.clone().add(0, 1.8, 0), 4, 0.25, 0.15, 0.25, 0.03);
    }

    protected boolean isGhost(Player p) {
        return plugin.ghost() != null && plugin.ghost().isGhost(p);
    }

    protected Player nearestGhost(double radius) {
        if (body == null || plugin.ghost() == null) return null;
        Location here = body.location();
        Player best = null;
        double bestD = radius * radius;
        for (Player p : here.getNearbyPlayers(radius)) {
            if (!plugin.ghost().isGhost(p)) continue;
            double d = p.getLocation().distanceSquared(here);
            if (d <= bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    private void maybeIdleLine() {
        long now = System.currentTimeMillis();
        if (now < nextIdleLineMs) return;
        nextIdleLineMs = now + rng().nextLong(40_000, 90_000);
        if (nearbyPlayers(12).stream().anyMatch(p -> !isGhost(p) && ambientChatterOn(p))) {
            sayAmbient(pick(lines("idle-lines")));
        }
    }

    // ---------------------------------------------------------------- ambient dialogue & hints toggles

    public static boolean ambientChatterGlobalOn() {
        FriendNPCsPlugin pl = FriendNPCsPlugin.get();
        String saved = pl.data().getString("chatter.global", null);
        if ("off".equals(saved)) return false;
        if ("on".equals(saved)) return true;
        return pl.getConfig().getBoolean("ambient-chat", false);
    }

    public static boolean ambientChatterOn(Player p) {
        if (p == null) return ambientChatterGlobalOn();
        FriendNPCsPlugin pl = FriendNPCsPlugin.get();
        String pref = pl.data().getString("chatter.player." + p.getUniqueId(), null);
        if ("on".equals(pref)) return true;
        if ("off".equals(pref)) return false;
        if (pl.data().getInt("chatter.off." + p.getUniqueId(), 0) != 0) return false;
        return ambientChatterGlobalOn();
    }

    public static void setAmbientChatter(Player p, boolean on) {
        if (p == null) return;
        FriendNPCsPlugin pl = FriendNPCsPlugin.get();
        pl.data().set("chatter.player." + p.getUniqueId(), on ? "on" : "off");
        pl.data().set("chatter.off." + p.getUniqueId(), null);
        pl.data().save();
    }

    public static void setAmbientChatterGlobal(boolean on) {
        FriendNPCsPlugin pl = FriendNPCsPlugin.get();
        pl.data().set("chatter.global", on ? "on" : "off");
        if (!on) pl.data().set("chatter.player", null);
        pl.data().save();
    }

    public static boolean hintsGlobalOn() {
        FriendNPCsPlugin pl = FriendNPCsPlugin.get();
        String saved = pl.data().getString("hints.global", null);
        if ("off".equals(saved)) return false;
        if ("on".equals(saved)) return true;
        return pl.getConfig().getBoolean("hints", true);
    }

    public static boolean hintsOn(Player p) {
        if (p == null) return hintsGlobalOn();
        String pref = FriendNPCsPlugin.get().data().getString("hints.player." + p.getUniqueId(), null);
        if ("on".equals(pref)) return true;
        if ("off".equals(pref)) return false;
        return hintsGlobalOn();
    }

    public static void setHints(Player p, boolean on) {
        if (p == null) return;
        FriendNPCsPlugin pl = FriendNPCsPlugin.get();
        pl.data().set("hints.player." + p.getUniqueId(), on ? "on" : "off");
        pl.data().save();
    }

    public static void setHintsGlobal(boolean on) {
        FriendNPCsPlugin pl = FriendNPCsPlugin.get();
        pl.data().set("hints.global", on ? "on" : "off");
        if (!on) pl.data().set("hints.player", null);
        pl.data().save();
    }

    // ---------------------------------------------------------------- talking

    public Component nameComponent() {
        return Component.text(name(), color);
    }

    public void say(String line) {
        if (line == null || body == null) return;
        sayAs(nameComponent(), body.location(), line);
    }

    protected void sayAmbient(String line) {
        if (line == null || body == null) return;
        sayAmbientAs(nameComponent(), body.location(), line);
    }

    protected boolean sayAmbientAs(Component speaker, Location where, String line) {
        if (line == null) return false;
        Component msg = Component.text("<", NamedTextColor.GRAY).append(speaker)
                .append(Component.text("> ", NamedTextColor.GRAY))
                .append(Component.text(line, NamedTextColor.WHITE));
        Player only = audience();
        if (only != null) {
            if (!ambientChatterOn(only)) return false;
            only.sendMessage(msg);
            return true;
        }
        int r = plugin.getConfig().getInt("chat-radius", 20);
        boolean heard = false;
        for (Player p : where.getNearbyPlayers(r)) {
            if (!ambientChatterOn(p)) continue;
            p.sendMessage(msg);
            heard = true;
        }
        return heard;
    }

    protected void sayAs(Component speaker, Location where, String line) {
        if (line == null) return;
        Component msg = Component.text("<", NamedTextColor.GRAY).append(speaker)
                .append(Component.text("> ", NamedTextColor.GRAY))
                .append(Component.text(line, NamedTextColor.WHITE));
        Player only = audience();
        if (only != null) {
            only.sendMessage(msg);
            return;
        }
        int r = plugin.getConfig().getInt("chat-radius", 20);
        for (Player p : where.getNearbyPlayers(r)) p.sendMessage(msg);
    }

    // ---------------------------------------------------------------- on-screen fight dialogue

    public static void showFightLine(Player p, Component speaker, String line) {
        if (p == null || !p.isOnline() || line == null || line.isBlank()) return;
        Component sub = speaker.decoration(TextDecoration.BOLD, true)
                .append(Component.text(": ", NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false))
                .append(Component.text(line, NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false));
        Screen.title(p, Title.title(Component.empty(), sub,
                Title.Times.times(Duration.ofMillis(60), Duration.ofMillis(2000), Duration.ofMillis(350))));
    }

    public static void showFightLineNearby(Component speaker, Location where, double radius, String line) {
        if (line == null || line.isBlank()) return;
        Player only = audience();
        if (only != null) {
            showFightLine(only, speaker, line);
            return;
        }
        if (where == null || where.getWorld() == null) return;
        for (Player p : where.getNearbyPlayers(radius)) showFightLine(p, speaker, line);
    }

    public void sayFight(String line) {
        if (line == null || line.isBlank()) return;
        showFightLineNearby(nameComponent(), entityLocation(), plugin.getConfig().getInt("chat-radius", 20), line);
    }

    // ---------------------------------------------------------------- private chat
    // Anything a friend says because a player did something (talked to them, gave them stuff, a quest,
    // poker, their car, hitting them) goes only to that player. Their own idle chatter is still public.

    private static Player audience;

    /** Who should hear friend chat right now, or null for everyone in range. */
    public static Player audience() {
        if (audience == null || !audience.isOnline()) return null;
        if (!FriendNPCsPlugin.get().getConfig().getBoolean("private-chat", true)) return null;
        return audience;
    }

    /** Runs r with every friend line it causes sent only to p. */
    public static void privately(Player p, Runnable r) {
        Player prev = audience;
        audience = p;
        try {
            r.run();
        } finally {
            audience = prev;
        }
    }

    /** Wraps a task to run later so it keeps whoever is hearing friend chat now. */
    public static Runnable carry(Runnable r) {
        Player p = audience;
        return p == null ? r : () -> privately(p, r);
    }

    protected void sayTo(Player p, String line) {
        if (line == null) return;
        p.sendMessage(Component.text("<", NamedTextColor.GRAY).append(nameComponent())
                .append(Component.text("> ", NamedTextColor.GRAY))
                .append(Component.text(line, NamedTextColor.WHITE)));
    }

    protected static String pick(List<String> list) {
        if (list == null || list.isEmpty()) return null;
        return list.get(rng().nextInt(list.size()));
    }

    protected List<Player> nearbyPlayers(double radius) {
        if (body == null) return List.of();
        return new ArrayList<>(body.location().getNearbyPlayers(radius));
    }

    protected Player nearestPlayer(double radius) {
        Location here = body.location();
        Player best = null;
        double bestD = radius * radius;
        for (Player p : here.getNearbyPlayers(radius)) {
            if (isGhost(p)) continue;
            double d = p.getLocation().distanceSquared(here);
            if (d <= bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- interaction

    /** Right-click on one of this friend's entities while cursed as a ghost. */
    public void scareInteraction(Player p, Entity clicked) {
        if (plugin.ghost() == null || body == null) return;
        onGhostNearby(p);
        plugin.ghost().repel(p, nameComponent(), body.location(), plugin.ghost().scaredLine(id));
    }

    /** Right-click on one of this friend's entities (Derek routes his girlfriends here). */
    public void interactWith(Player p, Entity clicked) {
        interact(p);
    }

    /** A player punched one of this friend's entities. */
    public void hitBy(Player p, Entity hitEntity) {
        hit(p);
    }

    /** Right-click on this friend. */
    public final void interact(Player p) {
        if (body == null) return;
        body.face(p.getLocation());
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (tryBigReward(p, hand)) return;
        onInteract(p, hand, p.isSneaking());
        gossip(p);
    }

    private static final Map<java.util.UUID, Long> gossipMs = new HashMap<>();

    /** Sometimes tells you where a friend who hasn't shown up yet might be. */
    private void gossip(Player p) {
        if (plugin.intros() == null) return;
        long now = System.currentTimeMillis();
        Long last = gossipMs.get(p.getUniqueId());
        if (last != null && now - last < 180_000) return;
        if (rng().nextDouble() >= plugin.getConfig().getDouble("intros.gossip-chance", 0.3)) return;
        List<String> missing = plugin.intros().missing();
        missing.remove(id);
        if (missing.isEmpty()) return;
        String line = plugin.getConfig().getString("intros.gossip." + missing.get(rng().nextInt(missing.size())));
        if (line == null) return;
        gossipMs.put(p.getUniqueId(), now);
        sayTo(p, line);
    }

    protected abstract void onInteract(Player p, ItemStack hand, boolean sneaking);

    // ---------------------------------------------------------------- dialogue hooks

    /** Opens this friend's conversation (dialogue.yml), if they have one. */
    protected boolean openDialogue(Player p) {
        if (!plugin.dialogue().has(this)) return false;
        plugin.dialogue().open(p, this);
        return true;
    }

    /** Things this friend sells, as extra buttons on their first dialogue screen. */
    public Map<String, java.util.function.Consumer<Player>> shopButtons(Player p) {
        return Map.of();
    }

    /** Values for {placeholders} in dialogue text. */
    public Map<String, String> placeholders(Player p) {
        Map<String, String> m = new HashMap<>();
        m.put("friendship", String.valueOf(data().friendship(p.getUniqueId(), id)));
        m.put("name", name());
        return m;
    }

    /** Friend-specific dialogue conditions. Unknown ones are false. */
    public boolean dialogueCondition(Player p, String condition) {
        plugin.getLogger().warning("dialogue.yml: unknown condition '" + condition + "' for " + id);
        return false;
    }

    /** "action <name>" from dialogue.yml: hooks into this friend's mechanics. */
    public void dialogueAction(Player p, String action) {
        if (action.equals("friendship")) {
            showFriendship(p);
            return;
        }
        plugin.getLogger().warning("dialogue.yml: unknown action '" + action + "' for " + id);
    }

    public void changeFriendship(Player p, int delta) {
        data().addFriendship(p.getUniqueId(), id, delta);
        showFriendship(p);
        if (delta > 0) hearts();
        else if (delta < 0 && body != null) {
            Location l = body.location().add(0, 2.1, 0);
            l.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, l, 3, 0.3, 0.2, 0.3);
        }
    }

    /** Shows the player's friendship with this friend in the action bar. */
    protected void showFriendship(Player p) {
        int f = data().friendship(p.getUniqueId(), id);
        hintOnce(p, f);
        Component bar = Component.text("Friendship with " + name() + ": ", NamedTextColor.GRAY)
                .append(Component.text(f + "/100", f >= 60 ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
        if (f < 100 && data().friendshipCappedToday(p.getUniqueId(), id))
            bar = bar.append(Component.text("  (that's all for today)", NamedTextColor.DARK_GRAY));
        Screen.bar(p, bar);
    }

    /** Once you're close enough, each friend drops a hint about the next big thing. */
    private void hintOnce(Player p, int f) {
        if (!hintsOn(p)) return;
        int boss = plugin.getConfig().getInt("bosses.friendship-needed", 75);
        String key = "hinted." + id + "." + p.getUniqueId();
        int done = data().getInt(key, 0);
        if (done < 1 && f >= 20) {
            data().set(key, 1);
            sayTo(p, "honestly I need my own place. like a real house. with my stuff in it. (Lease: paper + bed + emerald block)");
        } else if (done < 2 && f >= boss) {
            data().set(key, 2);
            sayTo(p, "you know what? we should fight. for real. build me an arena and bring a Fight Contract."
                    + " (paper + netherite ingot + nether star, on a Lodestone)");
        }
    }

    /** Adds friendship, but only once per cooldown for a given source (stops gift spam). */
    protected boolean gainFriendship(Player p, int amount, String source, long cooldownMs) {
        String k = p.getUniqueId() + "|" + source;
        long now = System.currentTimeMillis();
        Long until = giftCooldowns.get(k);
        if (until != null && now < until) {
            showFriendship(p);
            return false;
        }
        giftCooldowns.put(k, now + cooldownMs);
        data().addFriendship(p.getUniqueId(), id, amount);
        showFriendship(p);
        hearts();
        return true;
    }

    protected void hearts() {
        if (body == null) return;
        Location l = body.location().add(0, 2.1, 0);
        l.getWorld().spawnParticle(Particle.HEART, l, 3, 0.3, 0.2, 0.3);
    }

    // ---------------------------------------------------------------- big reward (3 tokens + friendship)

    protected abstract Items.Kind token();

    /** This friend's collectable token. */
    public Items.Kind tokenItem() {
        return token();
    }

    /** The friend's big reward. Return a description for the chat, or null if it was handled differently. */
    protected abstract void giveBigReward(Player p);

    private boolean tryBigReward(Player p, ItemStack hand) {
        if (!Items.is(hand, token())) return false;
        int need = plugin.getConfig().getInt("big-reward.tokens-needed", 3);
        int needFriend = plugin.getConfig().getInt("big-reward.friendship-needed", 60);
        int have = countItems(p.getInventory(), token());
        int f = data().friendship(p.getUniqueId(), id);
        if (tryCarKeys(p, have, f)) return true;
        if (have < need || f < needFriend) {
            sayTo(p, "bring me " + need + " of those (you have " + have + ") and get our friendship to "
                    + needFriend + " (it's " + f + ") and I'll hook you up");
            showFriendship(p);
            return true;
        }
        removeItems(p.getInventory(), token(), need);
        giveBigReward(p);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        hearts();
        return true;
    }

    /**
     * The top tier: the friend's car keys. Way more than the big reward: cars.friendship-needed
     * friendship and cars.tokens-needed tokens handed over at once. Alex's keys are poker only.
     */
    private boolean tryCarKeys(Player p, int haveTokens, int friendship) {
        var cars = plugin.cars();
        if (cars == null || !cars.has(id) || id.equals("alex")) return false;
        Items.Kind key = cars.keyOf(id);
        if (countItems(p.getInventory(), key) > 0) return false;
        int needF = plugin.getConfig().getInt("cars.friendship-needed", 90);
        int needT = plugin.getConfig().getInt("cars.tokens-needed", 6);
        if (friendship < needF || haveTokens < needT) {
            if (friendship >= needF - 20 && rng().nextInt(3) == 0) {
                sayTo(p, "you know what, if you ever bring me " + needT + " of these I might let you borrow the "
                        + cars.carName(id).replaceFirst("^[^']*'s ", "") + ". MIGHT.");
            }
            return false;
        }
        removeItems(p.getInventory(), token(), needT);
        give(p, Items.create(key));
        say(carKeyLine());
        p.sendMessage(Component.text(name() + " handed you the keys to " + cars.carName(id)
                + ". Right-click them to call it.", color));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.2f);
        hearts();
        return true;
    }

    /** What the friend says when they hand over their car keys. */
    protected String carKeyLine() {
        return "fine. the keys. if there's one scratch on it I'm taking them back.";
    }

    // ---------------------------------------------------------------- punching / knockouts

    public void hit(Player p) {
        if (body == null) return;
        long now = System.currentTimeMillis();
        int resetMs = plugin.getConfig().getInt("knockout.hit-reset-seconds", 15) * 1000;
        if (now - lastHitMs > resetMs) hurt = 0;
        lastHitMs = now;
        double max = Math.max(1, plugin.getConfig().getDouble("knockout.health", 96));
        boolean geared = maxNetherite(p);
        double dealt = incoming * (geared ? 1.0 : plugin.getConfig().getDouble("knockout.weak-damage", 0.03));
        hurt += dealt;
        boolean spoke = plugin.retaliation() != null && plugin.retaliation().onHit(this, p);
        if (body == null) return;
        body.hurtAnimation();
        Location l = body.location();
        l.getWorld().playSound(l, Sound.ENTITY_PLAYER_HURT, 1f, 1f);
        body.face(p.getLocation());

        healthBar(p, max, geared);
        if (hurt >= max) {
            knockout(p);
            return;
        }
        if (now - lastHitLineMs > 2500) {
            lastHitLineMs = now;
            if (!spoke) sayFight(pick(lines("hit-lines")));
            onHitReaction(p);
        }
    }

    protected void onHitReaction(Player p) {}

    // ---------------------------------------------------------------- how hard you hit

    private static double incoming = 1;

    /** Runs r with the damage of the hit being handled (the weapon's real damage, enchantments included). */
    public static void withDamage(double damage, Runnable r) {
        double prev = incoming;
        incoming = Math.max(0, damage);
        try {
            r.run();
        } finally {
            incoming = prev;
        }
    }

    /** Full netherite armour and a netherite blade in hand. Anything less barely scratches them. */
    public static boolean maxNetherite(Player p) {
        var inv = p.getInventory();
        for (ItemStack piece : new ItemStack[]{inv.getHelmet(), inv.getChestplate(), inv.getLeggings(), inv.getBoots()}) {
            if (piece == null || !piece.getType().name().startsWith("NETHERITE_")) return false;
        }
        String w = inv.getItemInMainHand().getType().name();
        return w.startsWith("NETHERITE_") && (w.endsWith("_SWORD") || w.endsWith("_AXE") || w.endsWith("_SPEAR"));
    }

    private void healthBar(Player p, double max, boolean geared) {
        double left = Math.max(0, max - hurt);
        Component title = Component.text(name(), color)
                .append(Component.text("  " + (int) Math.ceil(left) + " / " + (int) max, NamedTextColor.WHITE));
        float progress = (float) Math.max(0, Math.min(1, left / max));
        if (healthBar == null) {
            healthBar = BossBar.bossBar(title, progress, barColor(), BossBar.Overlay.NOTCHED_10);
        } else {
            healthBar.name(title);
            healthBar.progress(progress);
        }
        if (barViewers.add(p.getUniqueId())) p.showBossBar(healthBar);
        if (!geared) {
            Screen.bar(p, Component.text("Scarcely a scratch \u2014 only full netherite steel bites deep.",
                    NamedTextColor.GRAY));
        }
    }

    private void hideHealthBar() {
        if (healthBar != null) {
            for (UUID id : barViewers) {
                Player v = Bukkit.getPlayer(id);
                if (v != null) v.hideBossBar(healthBar);
            }
        }
        barViewers.clear();
    }

    /** Closest boss-bar colour to the friend's chat colour. */
    private BossBar.Color barColor() {
        int r = color.red(), g = color.green(), b = color.blue();
        Object[][] opts = {
                {BossBar.Color.PINK, 255, 105, 180}, {BossBar.Color.BLUE, 60, 110, 255}, {BossBar.Color.RED, 230, 40, 40},
                {BossBar.Color.GREEN, 60, 220, 60}, {BossBar.Color.YELLOW, 255, 220, 40}, {BossBar.Color.PURPLE, 160, 60, 220},
                {BossBar.Color.WHITE, 235, 235, 235}};
        BossBar.Color best = BossBar.Color.RED;
        long bestD = Long.MAX_VALUE;
        for (Object[] o : opts) {
            long dr = r - (int) o[1], dg = g - (int) o[2], db = b - (int) o[3];
            long d = dr * dr + dg * dg + db * db;
            if (d < bestD) { bestD = d; best = (BossBar.Color) o[0]; }
        }
        return best;
    }

    private void knockout(Player p) {
        beaten(p, body.location());
    }

    /** Knocked out by this player: drops the loot at {@code l} and stays away for a while. */
    public void beaten(Player p, Location l) {
        showFightLineNearby(nameComponent(), l, plugin.getConfig().getInt("chat-radius", 20), pick(lines("knockout-lines")));
        l.getWorld().spawnParticle(Particle.POOF, l.clone().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.02);
        l.getWorld().playSound(l, Sound.ENTITY_PLAYER_DEATH, 1f, 1f);
        for (ItemStack drop : knockoutLoot()) {
            if (drop != null && !drop.getType().isAir()) l.getWorld().dropItemNaturally(l, drop);
        }
        // hitting them (even knocking them out) never costs friendship
        onKnockedOut(p);
        if (plugin.retaliation() != null) plugin.retaliation().onKnockout(this, p);
        despawn();
        hurt = 0;
        respawnAtMs = System.currentTimeMillis() + plugin.getConfig().getInt("knockout.respawn-seconds", 300) * 1000L;
    }

    /** Killed for real (Alex losing his life at poker): last words, a body hitting the floor, back in a while. */
    public void slain(Player by, String lastWords, List<ItemStack> drops) {
        if (body == null) return;
        Location l = body.location();
        if (lastWords != null) sayFight(lastWords);
        l.getWorld().strikeLightningEffect(l);
        l.getWorld().spawnParticle(Particle.SOUL, l.clone().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0.03);
        l.getWorld().spawnParticle(Particle.POOF, l.clone().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.02);
        l.getWorld().playSound(l, Sound.ENTITY_PLAYER_DEATH, 1.2f, 0.9f);
        l.getWorld().playSound(l, Sound.BLOCK_BELL_USE, 1f, 0.5f);
        for (ItemStack drop : drops) {
            if (drop != null && !drop.getType().isAir()) l.getWorld().dropItemNaturally(l, drop);
        }
        despawn();
        hurt = 0;
        respawnAtMs = System.currentTimeMillis() + plugin.getConfig().getInt("knockout.respawn-seconds", 300) * 1000L;
    }

    protected void onKnockedOut(Player p) {}

    protected abstract List<ItemStack> knockoutLoot();

    // ---------------------------------------------------------------- inventory helpers

    protected static ItemStack chance(double p, ItemStack item) {
        return rng().nextDouble() < p ? item : null;
    }

    protected static ItemStack some(Material m, int min, int max) {
        return new ItemStack(m, rng().nextInt(min, max + 1));
    }

    public static int countItems(PlayerInventory inv, Items.Kind kind) {
        if (kind == null) return 0; // never count (or take) plain vanilla items by mistake
        int n = 0;
        for (ItemStack s : inv.getStorageContents()) if (Items.is(s, kind)) n += s.getAmount();
        ItemStack off = inv.getItemInOffHand();
        if (Items.is(off, kind)) n += off.getAmount();
        return n;
    }

    public static void removeItems(PlayerInventory inv, Items.Kind kind, int amount) {
        if (kind == null) return;
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length && amount > 0; i++) {
            ItemStack s = contents[i];
            if (!Items.is(s, kind)) continue;
            int take = Math.min(amount, s.getAmount());
            s.setAmount(s.getAmount() - take);
            amount -= take;
            contents[i] = s.getAmount() <= 0 ? null : s;
        }
        inv.setStorageContents(contents);
    }

    /** Counts plain vanilla items (ignores any of our custom tagged items). */
    public static int countPlain(PlayerInventory inv, Material m) {
        int n = 0;
        for (ItemStack s : inv.getStorageContents()) {
            if (s != null && s.getType() == m && Items.kindOf(s) == null) n += s.getAmount();
        }
        return n;
    }

    public static void removePlain(PlayerInventory inv, Material m, int amount) {
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length && amount > 0; i++) {
            ItemStack s = contents[i];
            if (s == null || s.getType() != m || Items.kindOf(s) != null) continue;
            int take = Math.min(amount, s.getAmount());
            s.setAmount(s.getAmount() - take);
            amount -= take;
            contents[i] = s.getAmount() <= 0 ? null : s;
        }
        inv.setStorageContents(contents);
    }

    /** Gives items, dropping whatever doesn't fit at the player's feet. */
    public static void give(Player p, ItemStack... items) {
        for (ItemStack s : items) {
            if (s == null) continue;
            for (ItemStack left : p.getInventory().addItem(s).values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), left);
            }
        }
    }

    /** A "MATERIAL:amount:text" request line from the config. */
    public record Request(Material material, int amount, String text) {
        public static Request parse(String line) {
            if (line == null) return null;
            String[] parts = line.split(":", 3);
            Material m = Material.matchMaterial(parts[0].trim());
            if (m == null) return null;
            int amount = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 1;
            String text = parts.length > 2 ? parts[2].trim() : "";
            return new Request(m, amount, text);
        }

        public String serialize() {
            return material.name() + ":" + amount + ":" + text;
        }

        public String itemName() {
            return amount + " " + material.name().toLowerCase().replace('_', ' ');
        }
    }

    protected static UUID uuid(Player p) {
        return p.getUniqueId();
    }
}
