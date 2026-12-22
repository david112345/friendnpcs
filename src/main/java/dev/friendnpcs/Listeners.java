package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

final class Listeners implements Listener {

    private final FriendNPCsPlugin plugin;
    private final Map<UUID, Long> podCooldown = new HashMap<>();

    Listeners(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    private FriendManager friends() {
        return plugin.friends();
    }

    // ---------------------------------------------------------------- no trampling

    /** True for our entities (friends' brains and skins, intro actors, cars) and anything riding them. */
    private static boolean ours(Entity e) {
        for (Entity x = e; x != null; x = x.getVehicle()) {
            if (x.getScoreboardTags().contains(NpcBody.ENTITY_TAG)) return true;
        }
        return false;
    }

    private static boolean trampleable(Material m) {
        return m == Material.FARMLAND || m == Material.TURTLE_EGG || m == Material.SNIFFER_EGG || org.bukkit.Tag.CROPS.isTagged(m);
    }

    /** Landing on farmland (or eggs) as a mob tramples it. NPCs walk like they have manners. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTrample(EntityInteractEvent e) {
        if (trampleable(e.getBlock().getType()) && ours(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTrampleChange(EntityChangeBlockEvent e) {
        if (trampleable(e.getBlock().getType()) && ours(e.getEntity())) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- finding them

    /** A nudge on join while some friends still haven't shown up. */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !plugin.running() || plugin.intros() == null || !Friend.hintsOn(p)) return;
            List<String> missing = plugin.intros().missing();
            if (missing.isEmpty()) return;
            String id0 = missing.get(ThreadLocalRandom.current().nextInt(missing.size()));
            p.sendMessage(Component.text(missing.size() + " of the five are still out there. ", NamedTextColor.LIGHT_PURPLE)
                    .append(Component.text("Hint: " + plugin.intros().hint(id0) + ". ", NamedTextColor.GRAY))
                    .append(Component.text("/friends for the rest.", NamedTextColor.DARK_GRAY)));
        }, 200L);
    }

    // ---------------------------------------------------------------- talking to friends

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        Friend f = friends().owner(e.getRightClicked());
        if (f == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (plugin.ghost() != null && plugin.ghost().isGhost(e.getPlayer())) {
            Friend.privately(e.getPlayer(), () -> f.scareInteraction(e.getPlayer(), e.getRightClicked()));
            return;
        }
        Friend.privately(e.getPlayer(), () -> f.interactWith(e.getPlayer(), e.getRightClicked()));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onLeash(PlayerLeashEntityEvent e) {
        if (friends().owner(e.getEntity()) != null) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- punching friends

    @EventHandler(priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent e) {
        Friend f = friends().owner(e.getEntity());
        if (f == null) return;
        e.setCancelled(true); // friends never take real damage
        if (!(e instanceof EntityDamageByEntityEvent byEntity)) return;
        Player p = null;
        Entity damager = byEntity.getDamager();
        if (damager instanceof Player pl) p = pl;
        else if (damager instanceof Projectile proj && proj.getShooter() instanceof Player pl) p = pl;
        if (p != null) {
            Player hitter = p;
            double dmg = e.getDamage();
            Friend.privately(hitter, () -> Friend.withDamage(dmg, () -> f.hitBy(hitter, e.getEntity())));
        }
    }

    @EventHandler
    public void onCombust(EntityCombustEvent e) {
        if (friends().owner(e.getEntity()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onTargeted(EntityTargetEvent e) {
        if (e.getTarget() != null && friends().owner(e.getTarget()) != null) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- casino GUI

    /** Closing a chest or barrel with Cooper dirt in it puts that farm on Cooper's rounds. */
    @EventHandler
    public void onCloseStorage(org.bukkit.event.inventory.InventoryCloseEvent e) {
        var holder = e.getInventory().getHolder(false);
        if (holder instanceof org.bukkit.block.DoubleChest dc && dc.getLeftSide(false) instanceof org.bukkit.block.Container left)
            dev.friendnpcs.friends.Cooper.noteBox(left.getBlock());
        else if (holder instanceof org.bukkit.block.Container c) dev.friendnpcs.friends.Cooper.noteBox(c.getBlock());
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof Casino casino)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getInventory()) return;
        casino.click(p, e.getRawSlot());
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder(false) instanceof Casino) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- Alex's Zyn (internally still "pod")

    @EventHandler
    public void onUsePod(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (e.getHand() != EquipmentSlot.HAND) return;
        ItemStack item = e.getItem();
        if (!Items.is(item, Items.Kind.MANGO_POD)) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        Long until = podCooldown.get(p.getUniqueId());
        if (until != null && now < until) return;
        podCooldown.put(p.getUniqueId(), now + 20_000);

        // Haste I and no higher: II is enough to break stone instantly with an Efficiency V diamond pick
        p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 45 * 20, 0));
        p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 45 * 20, 0));
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.4f, 2f); // tin lid
        p.sendActionBar(Component.text("*pops one in* the head rush hits", NamedTextColor.AQUA));

        int left = Items.podHits(item) - 1;
        if (left <= 0) {
            item.setAmount(item.getAmount() - 1);
            p.sendMessage(Component.text("Tin's empty.", NamedTextColor.GRAY));
        } else {
            Items.setPodHits(item, left);
        }

        UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player pl = Bukkit.getPlayer(id);
            if (pl == null) return;
            pl.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 10 * 20, 0));
            pl.sendActionBar(Component.text("withdrawal...", NamedTextColor.GRAY));
        }, 45 * 20L);
    }

    // ---------------------------------------------------------------- Landon's Special Brownie

    @EventHandler(ignoreCancelled = true)
    public void onEat(org.bukkit.event.player.PlayerItemConsumeEvent e) {
        if (!Items.is(e.getItem(), Items.Kind.SPECIAL_BROWNIE)) return;
        Player p = e.getPlayer();
        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 20, 1));
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40 * 20, 0));
        p.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 30 * 20, 1));
        p.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 6 * 20, 0));
        p.sendActionBar(Component.text("you feel... very relaxed. and starving.", NamedTextColor.DARK_GREEN));
    }

    // ---------------------------------------------------------------- The Group Chat totem

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResurrect(EntityResurrectEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        EquipmentSlot hand = e.getHand();
        if (hand == null) return;
        ItemStack totem = p.getInventory().getItem(hand);
        if (!Items.is(totem, Items.Kind.GROUP_CHAT)) return;
        String[][] lines = {
                {"Luke", "bro I literally can't, I'm in a match... ok fine"},
                {"Alex", "I bet 20 you'd make it"},
                {"Derek", "I'm on my way, she's mad but I'm on my way"},
                {"Cooper", "I brought a pitchfork!!"},
                {"Landon", "we saw it on TikTok first. we're on the way. walking. slowly."}
        };
        NamedTextColor[] colors = {NamedTextColor.AQUA, NamedTextColor.GREEN, NamedTextColor.RED, NamedTextColor.GOLD,
                NamedTextColor.LIGHT_PURPLE};
        for (int i = 0; i < lines.length; i++) {
            int idx = i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> p.sendMessage(
                    Component.text("[The Group Chat] ", NamedTextColor.LIGHT_PURPLE)
                            .append(Component.text(lines[idx][0], colors[idx]))
                            .append(Component.text(": " + lines[idx][1], NamedTextColor.WHITE))), 10L + i * 15L);
        }
    }

    // ---------------------------------------------------------------- keep tokens out of vanilla recipes

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent e) {
        Recipe r = e.getRecipe();
        if (r instanceof org.bukkit.Keyed k && k.getKey().getNamespace().equals(plugin.getName().toLowerCase())) return;
        CraftingInventory inv = e.getInventory();
        for (ItemStack s : inv.getMatrix()) {
            if (Items.isPaperBased(s)) {
                inv.setResult(null);
                return;
            }
        }
    }
}
