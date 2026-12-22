package dev.friendnpcs;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Armor never wears from a hit this plugin caused, whoever or whatever landed it.
 *
 * Works per hit: vanilla takes the durability right after the damage event, in the same tick. So
 * anything new that hurts players is covered as long as its entity is tagged ({@link NpcBody#markOwned})
 * or the damage is dealt inside {@link #ours}. Bosses and Retaliation also protect armor from
 * everything (stray zombies included) for the length of a fight.
 */
public final class ArmorGuard implements Listener {

    private static int dealing;

    private final FriendNPCsPlugin plugin;
    /** Player -> the tick our last hit on them landed. */
    private final Map<UUID, Integer> hitAt = new HashMap<>();

    public ArmorGuard(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Runs damage that has no entity of ours behind it (a friend who isn't loaded, a bare blast). */
    static void ours(Runnable damage) {
        dealing++;
        try {
            damage.run();
        } finally {
            dealing--;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHurt(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Entity direct = e.getDamageSource().getDirectEntity(), causing = e.getDamageSource().getCausingEntity();
        Entity damager = e instanceof EntityDamageByEntityEvent by ? by.getDamager() : null;
        boolean boss = BossFight.hurting() || isBoss(direct) || isBoss(causing) || isBoss(damager);
        if (!boss && dealing == 0 && !isOurs(direct) && !isOurs(causing) && !isOurs(damager)) return;
        if (plugin.getConfig().getBoolean(boss ? "bosses.armor-wears" : "retaliation.armor-wears", false)) return;
        hitAt.put(p.getUniqueId(), Bukkit.getCurrentTick());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onWear(PlayerItemDamageEvent e) {
        Integer at = hitAt.get(e.getPlayer().getUniqueId());
        if (at == null || at != Bukkit.getCurrentTick()) return;
        if (Bosses.isArmorOrShield(e.getPlayer(), e.getItem())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        hitAt.remove(e.getPlayer().getUniqueId());
    }

    private boolean isOurs(Entity e) {
        if (e == null) return false;
        if (NpcBody.ownerOf(e) != null || e.getScoreboardTags().contains(NpcBody.ENTITY_TAG)) return true;
        if (e.getPersistentDataContainer().has(new NamespacedKey(plugin, "retaliation_friend"), PersistentDataType.STRING)) return true;
        return e instanceof Projectile pr && pr.getShooter() instanceof Entity s && isOurs(s);
    }

    private static boolean isBoss(Entity e) {
        if (e instanceof Projectile pr && pr.getShooter() instanceof Entity s && isBoss(s)) return true;
        String owner = e == null ? null : NpcBody.ownerOf(e);
        return owner != null && owner.startsWith("boss:");
    }
}
