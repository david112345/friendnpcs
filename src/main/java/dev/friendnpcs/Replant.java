package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cooper's Replanting book. Anvil it onto any hoe and that hoe does a whole connected plot at once: right-click
 * (or break) a ripe crop to pick and replant every ripe one of its kind, right-click bare farmland to plant all
 * of it. Sneak to do just the one.
 */
final class Replant implements Listener {

    /** Crop block to what plants it. */
    private static final Map<Material, Material> SEED = Map.of(
            Material.WHEAT, Material.WHEAT_SEEDS, Material.CARROTS, Material.CARROT, Material.POTATOES, Material.POTATO,
            Material.BEETROOTS, Material.BEETROOT_SEEDS, Material.NETHER_WART, Material.NETHER_WART);
    private static final int LEVELS = 5;

    private final FriendNPCsPlugin plugin;
    private boolean working; // our own break events, on their way round

    Replant(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    // ---------------------------------------------------------------- the anvil

    @EventHandler(priority = EventPriority.HIGH)
    public void onAnvil(PrepareAnvilEvent e) {
        ItemStack hoe = e.getInventory().getFirstItem(), book = e.getInventory().getSecondItem();
        if (hoe == null || !Items.is(book, Items.Kind.REPLANT_BOOK)) return;
        if (!org.bukkit.Tag.ITEMS_HOES.isTagged(hoe.getType()) || Items.replants(hoe)) {
            e.setResult(null);
            return;
        }
        ItemStack out = Items.addReplant(hoe);
        String name = e.getView().getRenameText();
        if (name != null && !name.isBlank()) {
            ItemMeta m = out.getItemMeta();
            String now = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(hoe.effectiveName());
            if (!name.equals(now)) {
                m.customName(Component.text(name));
                out.setItemMeta(m);
            }
        }
        e.setResult(out);
        e.getView().setRepairItemCountCost(1);
        e.getView().setRepairCost(LEVELS);
    }

    // ---------------------------------------------------------------- the field

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        if (e.useInteractedBlock() == Event.Result.DENY || e.useItemInHand() == Event.Result.DENY) return;
        if (!Items.replants(e.getItem())) return;
        Player p = e.getPlayer();
        Block b = e.getClickedBlock();
        if (b == null || p.getGameMode() == GameMode.ADVENTURE || p.getGameMode() == GameMode.SPECTATOR) return;
        if (soil(b) && ripe(b.getRelative(0, 1, 0))) b = b.getRelative(0, 1, 0); // aimed at the dirt under it
        if (ripe(b)) {
            e.setCancelled(true);
            harvest(p, b, p.isSneaking());
        } else if (soil(b) && b.getRelative(0, 1, 0).getType().isAir()) {
            if (plant(p, b, p.isSneaking())) e.setCancelled(true);
        }
    }

    /** Breaking a ripe crop does the same, like a vein miner. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (working || p.isSneaking() || p.getGameMode() == GameMode.CREATIVE) return;
        if (!ripe(e.getBlock()) || !Items.replants(p.getInventory().getItemInMainHand())) return;
        e.setCancelled(true);
        harvest(p, e.getBlock(), false);
    }

    private static boolean ripe(Block b) {
        return SEED.containsKey(b.getType()) && b.getBlockData() instanceof Ageable a && a.getAge() >= a.getMaximumAge();
    }

    private static boolean soil(Block b) {
        return b.getType() == Material.FARMLAND || b.getType() == Material.SOUL_SAND;
    }

    /** All the soil joined to this one: next to it, a step up or down, or across one block of water. */
    private List<Block> plot(Block start) {
        int max = Math.max(1, plugin.getConfig().getInt("friends.cooper.replant-max-blocks", 512));
        Set<Block> seen = new LinkedHashSet<>();
        ArrayDeque<Block> q = new ArrayDeque<>();
        seen.add(start);
        q.add(start);
        while (!q.isEmpty() && seen.size() < max) {
            Block b = q.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    boolean found = false;
                    for (int dy = -1; dy <= 1; dy++) {
                        Block n = b.getRelative(dx, dy, dz);
                        if (!loaded(n) || n.getType() != start.getType()) continue;
                        found = true;
                        if (seen.size() < max && seen.add(n)) q.add(n);
                    }
                    if (found || (dx != 0 && dz != 0) || !loaded(b.getRelative(dx * 2, 0, dz * 2))) continue;
                    Block gap = b.getRelative(dx, 0, dz), over = b.getRelative(dx * 2, 0, dz * 2);
                    boolean wet = gap.getType() == Material.WATER
                            || gap.getBlockData() instanceof org.bukkit.block.data.Waterlogged wl && wl.isWaterlogged();
                    if (wet && over.getType() == start.getType() && seen.size() < max && seen.add(over)) q.add(over);
                }
            }
        }
        return new ArrayList<>(seen);
    }

    private static boolean loaded(Block b) {
        return b.getWorld().isChunkLoaded(b.getX() >> 4, b.getZ() >> 4);
    }

    private void harvest(Player p, Block first, boolean one) {
        Material crop = first.getType(), seed = SEED.get(crop);
        ItemStack hoe = p.getInventory().getItemInMainHand();
        List<ItemStack> haul = new ArrayList<>();
        Block under = first.getRelative(0, -1, 0);
        int n = 0;
        working = true;
        try {
            for (Block s : one || !soil(under) ? List.of(under) : plot(under)) {
                Block b = s.getRelative(0, 1, 0);
                if (b.getType() != crop || !ripe(b)) continue;
                BlockBreakEvent ev = new BlockBreakEvent(b, p); // anything that guards blocks gets its say
                if (!ev.callEvent()) continue;
                Collection<ItemStack> drops = b.getDrops(hoe, p);
                boolean paid = false;
                for (ItemStack d : drops) { // one of them goes back in the ground
                    if (!paid && d.getType() == seed && d.getAmount() > 0) {
                        d.setAmount(d.getAmount() - 1);
                        paid = true;
                    }
                    if (d.getAmount() > 0) haul.add(d);
                }
                Ageable a = (Ageable) b.getBlockData();
                a.setAge(0);
                b.setBlockData(a);
                sparkle(b);
                n++;
            }
        } finally {
            working = false;
        }
        if (n == 0) return;
        for (ItemStack d : haul) {
            for (ItemStack left : p.getInventory().addItem(d).values()) p.getWorld().dropItem(p.getLocation(), left);
        }
        done(p, first, n, Sound.BLOCK_CROP_BREAK, n + (n == 1 ? " crop" : " crops") + " picked and replanted");
    }

    /** Fills bare soil with whatever you've got: the seeds in your other hand first, then your pockets. */
    private boolean plant(Player p, Block soil, boolean one) {
        boolean wart = soil.getType() == Material.SOUL_SAND, free = p.getGameMode() == GameMode.CREATIVE;
        Material crop = null;
        List<ItemStack> look = new ArrayList<>();
        look.add(p.getInventory().getItemInOffHand());
        for (ItemStack i : p.getInventory().getStorageContents()) if (i != null) look.add(i);
        for (ItemStack i : look) {
            for (Map.Entry<Material, Material> s : SEED.entrySet()) {
                if (crop == null && i.getType() == s.getValue() && Items.kindOf(i) == null && (s.getKey() == Material.NETHER_WART) == wart) crop = s.getKey();
            }
        }
        if (crop == null) {
            if (!wart) p.sendActionBar(Component.text("No seeds on you to plant.", NamedTextColor.GRAY));
            return false;
        }
        Material seed = SEED.get(crop);
        int n = 0;
        for (Block s : one ? List.of(soil) : plot(soil)) {
            Block b = s.getRelative(0, 1, 0);
            if (!b.getType().isAir()) continue;
            if (!free && !takeOne(p, seed)) break;
            b.setBlockData(crop.createBlockData());
            sparkle(b);
            n++;
        }
        if (n > 0) done(p, soil, n, Sound.ITEM_CROP_PLANT, n + " planted");
        return n > 0;
    }

    private static boolean takeOne(Player p, Material seed) {
        ItemStack off = p.getInventory().getItemInOffHand();
        if (off.getType() == seed && Items.kindOf(off) == null) {
            off.setAmount(off.getAmount() - 1);
            p.getInventory().setItemInOffHand(off.getAmount() <= 0 ? null : off);
            return true;
        }
        if (dev.friendnpcs.friends.Friend.countPlain(p.getInventory(), seed) < 1) return false;
        dev.friendnpcs.friends.Friend.removePlain(p.getInventory(), seed, 1);
        return true;
    }

    private static void sparkle(Block b) {
        b.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, b.getLocation().add(0.5, 0.4, 0.5), 2, 0.25, 0.2, 0.25, 0);
    }

    /** One wear for every four crops: a whole field shouldn't cost a whole hoe. */
    private static void done(Player p, Block at, int n, Sound sound, String text) {
        p.swingMainHand();
        if (p.getGameMode() != GameMode.CREATIVE) p.damageItemStack(EquipmentSlot.HAND, (n + 3) / 4);
        Location l = at.getLocation().add(0.5, 0.5, 0.5);
        l.getWorld().playSound(l, sound, 1f, 0.9f);
        l.getWorld().playSound(l, Sound.ITEM_BONE_MEAL_USE, 0.7f, 1.2f);
        p.sendActionBar(Component.text(text, NamedTextColor.GREEN));
    }
}
