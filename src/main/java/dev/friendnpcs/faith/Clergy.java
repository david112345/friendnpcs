package dev.friendnpcs.faith;

import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.NpcBody;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * One clergy member per faith, standing in that faith's place of worship (/faith build).
 * They explain the rules, give blessings to their own, and walk people through converting.
 */
public final class Clergy implements Listener {

    private final FriendNPCsPlugin plugin;
    private final FaithManager faiths;
    private final Map<Faith, Mannequin> bodies = new EnumMap<>(Faith.class);

    Clergy(FriendNPCsPlugin plugin, FaithManager faiths) {
        this.plugin = plugin;
        this.faiths = faiths;
    }

    // ---------------------------------------------------------------- places

    public Location place(Faith f) {
        if (f == null || !f.religious()) return null;
        String b = "faith.place." + f.id() + ".";
        World w = Bukkit.getWorld(plugin.data().getString(b + "world", ""));
        if (w == null) return null;
        return new Location(w, plugin.data().getLong(b + "x", 0) + 0.5, plugin.data().getLong(b + "y", 0),
                plugin.data().getLong(b + "z", 0) + 0.5, (float) plugin.data().getInt(b + "yaw", 0), 0);
    }

    public void setPlace(Faith f, Location at, float yaw) {
        String b = "faith.place." + f.id() + ".";
        plugin.data().set(b + "world", at.getWorld().getName());
        plugin.data().set(b + "x", (long) at.getBlockX());
        plugin.data().set(b + "y", (long) at.getBlockY());
        plugin.data().set(b + "z", (long) at.getBlockZ());
        plugin.data().set(b + "yaw", Math.round(yaw));
        plugin.data().save();
        despawn(f);
    }

    public void clearPlace(Faith f) {
        plugin.data().set("faith.place." + f.id(), null);
        despawn(f);
    }

    // ---------------------------------------------------------------- bodies

    private NamespacedKey key() {
        return new NamespacedKey(plugin, "npc");
    }

    static String owner(Faith f) {
        return "clergy_" + f.id();
    }

    private Faith of(Entity e) {
        if (!e.getScoreboardTags().contains(NpcBody.ENTITY_TAG)) return null;
        String o = e.getPersistentDataContainer().get(key(), PersistentDataType.STRING);
        if (o == null || !o.startsWith("clergy_")) return null;
        return Faith.parse(o.substring(7));
    }

    void tick() {
        for (Faith f : Faith.values()) {
            Location at = place(f);
            Mannequin m = bodies.get(f);
            if (at == null) {
                if (m != null) despawn(f);
                continue;
            }
            if (m != null && m.isValid()) {
                lookAtNearest(m, at);
                continue;
            }
            if (!at.isChunkLoaded()) continue;
            bodies.put(f, spawn(f, at));
        }
    }

    private Mannequin spawn(Faith f, Location at) {
        return at.getWorld().spawn(at, Mannequin.class, m -> {
            m.setPersistent(false);
            m.addScoreboardTag(NpcBody.ENTITY_TAG);
            m.getPersistentDataContainer().set(key(), PersistentDataType.STRING, owner(f));
            m.customName(Component.text("The " + f.clergy, f.color));
            m.setCustomNameVisible(true);
            m.setDescription(null);
            m.setImmovable(true);
            m.setInvulnerable(true);
            m.setGravity(false);
            m.setCollidable(false);
            m.setSilent(true);
            m.setRemoveWhenFarAway(false);
        });
    }

    private void lookAtNearest(Mannequin m, Location home) {
        Player near = null;
        double best = 36;
        for (Player p : m.getWorld().getPlayers()) {
            double d = p.getLocation().distanceSquared(m.getLocation());
            if (d < best) {
                best = d;
                near = p;
            }
        }
        float yaw = home.getYaw();
        if (near != null) {
            double dx = near.getX() - m.getX(), dz = near.getZ() - m.getZ();
            yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        }
        if (Math.abs(m.getYaw() - yaw) > 2) m.setRotation(yaw, 0);
    }

    void despawn(Faith f) {
        Mannequin m = bodies.remove(f);
        if (m != null) m.remove();
    }

    void despawnAll() {
        for (Faith f : Faith.values()) despawn(f);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEntityEvent e) {
        Faith f = of(e.getRightClicked());
        if (f == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        talk(e.getPlayer(), f);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent e) {
        if (of(e.getEntity()) != null) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- conversation

    private static String greeting(Faith f, Player p) {
        String n = p.getName();
        return switch (f) {
            case ISLAM -> "As-salamu alaykum, " + n + ".";
            case CHRISTIANITY -> "Peace be with you, " + n + ".";
            case JUDAISM -> "Shalom, " + n + ".";
            case HINDUISM -> "Namaste, " + n + ".";
            case BUDDHISM -> n + ". Sit, if you like.";
            case NONE -> "";
        };
    }

    void talk(Player p, Faith f) {
        Faith mine = faiths.faith(p);
        Faith target = faiths.journeys.target(p);
        List<Component> body = new ArrayList<>();
        body.add(Component.text(greeting(f, p), NamedTextColor.WHITE));
        List<Menus.Button> buttons = new ArrayList<>();
        Runnable reopen = () -> talk(p, f);

        if (mine == f) {
            int piety = faiths.piety(p);
            body.add(Component.text("Piety " + piety + " (" + FaithManager.tier(piety) + ")", f.color));
            body.add(Component.text("Today: " + faiths.doneToday(p, "prayed").size() + "/" + FaithManager.dailyKeys(f)
                    + (FaithManager.occasion(f).isEmpty() ? "" : "   " + FaithManager.occasion(f)), NamedTextColor.GRAY));
            long last = plugin.data().getLong(FaithManager.path(p.getUniqueId()) + "blessed", -1);
            if (faiths.flag(p, "shunned")) {
                body.add(Component.text("The " + f.clergy + " won't bless you today. Come back tomorrow.", NamedTextColor.RED));
            } else if (piety >= 40 && last != FaithManager.day()) {
                buttons.add(Menus.Button.of("Ask for a blessing", pl -> {
                    plugin.data().set(FaithManager.path(pl.getUniqueId()) + "blessed", FaithManager.day());
                    pl.addPotionEffect(new PotionEffect(PotionEffectType.LUCK, 20 * 600, 0));
                    pl.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 20, 0));
                    FaithManager.tell(pl, "The " + f.clergy + " blesses you. (Luck for 10 minutes.)", f.color);
                    pl.closeDialog();
                }));
            } else if (piety < 40) {
                body.add(Component.text("Come back for a blessing once your piety is 40.", NamedTextColor.DARK_GRAY));
            }
        } else if (target == f) {
            body.add(Component.text("Your journey toward " + f.display + ":", f.color));
            body.addAll(faiths.journeys.describe(p));
            buttons.addAll(faiths.journeys.actions(p, reopen));
        } else if (target == null) {
            String why = faiths.journeys.cannotStart(p, f);
            if (why == null) {
                buttons.add(Menus.Button.of("I'd like to become " + f.adjective, pl -> confirmStart(pl, f)));
            } else if (mine != null) {
                body.add(Component.text(why, NamedTextColor.GRAY));
            }
        } else {
            body.add(Component.text("You're on your way to " + target.display + ". Go well.", NamedTextColor.GRAY));
        }

        buttons.add(Menus.Button.of("What does " + f.display + " ask of me?", pl -> FaithMenus.rules(faiths, pl, f, reopen)));
        buttons.add(Menus.Button.of("Goodbye", Player::closeDialog));
        Menus.show(p, Component.text("The " + f.clergy, f.color), body, buttons, true);
    }

    private void confirmStart(Player p, Faith f) {
        List<Component> body = new ArrayList<>();
        body.add(Component.text("It's a real commitment. Here's the path:", NamedTextColor.WHITE));
        for (Journeys.Step s : Journeys.steps(f)) body.add(Component.text("• " + s.text(), NamedTextColor.GRAY));
        Faith mine = faiths.faith(p);
        if (mine != null && mine.religious()) {
            body.add(Component.text("You stay " + mine.adjective + " until the end, and your piety starts over.", NamedTextColor.RED));
        }
        Menus.show(p, Component.text("Become " + f.adjective + "?", f.color), body, List.of(
                Menus.Button.of("Begin", pl -> {
                    faiths.journeys.start(pl, f);
                    talk(pl, f);
                }),
                Menus.Button.of("Not yet", pl -> talk(pl, f))), true);
    }
}
