package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Books one level past what the game allows, a different one from each friend. A vanilla anvil quietly cuts those
 * back to the normal maximum, both when the book goes on and any time the item is combined later, so this doesn't let it.
 */
final class OverBook implements Listener {

    private static final int COST = 15;

    static Enchantment of(String friend) {
        return switch (friend) {
            case "luke" -> Enchantment.POWER;
            case "alex" -> Enchantment.FORTUNE;
            case "derek" -> Enchantment.LOOTING;
            case "cooper" -> Enchantment.EFFICIENCY;
            case HoneyKeeper.ID -> Enchantment.UNBREAKING;
            case JackedPig.ID -> Enchantment.SHARPNESS;
            default -> Enchantment.PROTECTION;
        };
    }

    /** "Efficiency 6" */
    static String name(String friend) {
        String k = of(friend).getKey().getKey();
        return Character.toUpperCase(k.charAt(0)) + k.substring(1) + " " + (of(friend).getMaxLevel() + 1);
    }

    static ItemStack create(String friend) {
        Enchantment en = of(friend);
        ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
        book.editMeta(EnchantmentStorageMeta.class, m -> {
            m.addStoredEnchant(en, en.getMaxLevel() + 1, true);
            m.lore(List.of(Component.text("One past the limit. Any anvil, " + COST + " levels.", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false)));
        });
        return book;
    }

    private static Map<Enchantment, Integer> on(ItemStack i) {
        if (i == null || i.isEmpty()) return Map.of();
        return i.getItemMeta() instanceof EnchantmentStorageMeta m ? m.getStoredEnchants() : i.getEnchantments();
    }

    private static boolean over(Map<Enchantment, Integer> all) {
        return all.entrySet().stream().anyMatch(x -> x.getValue() > x.getKey().getMaxLevel());
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onAnvil(PrepareAnvilEvent e) {
        ItemStack item = e.getInventory().getFirstItem(), add = e.getInventory().getSecondItem();
        if (item == null || item.isEmpty()) return;
        Map<Enchantment, Integer> had = on(item), adding = on(add);
        if (add != null && add.getType() == Material.ENCHANTED_BOOK && item.getType() != Material.ENCHANTED_BOOK && over(adding)) {
            apply(e, item, had, adding);
            return;
        }
        // anything else: let the anvil do its thing, then put back what it cut down
        ItemStack out = e.getResult();
        if (out == null || out.isEmpty() || !over(had) && !over(adding)) return;
        Map<Enchantment, Integer> want = new HashMap<>(had);
        adding.forEach((k, v) -> want.merge(k, v, Math::max));
        Map<Enchantment, Integer> got = on(out);
        ItemMeta m = out.getItemMeta();
        want.forEach((k, v) -> {
            if (v <= k.getMaxLevel() || got.getOrDefault(k, 0) == 0 || got.get(k) >= v) return;
            if (m instanceof EnchantmentStorageMeta s) s.addStoredEnchant(k, v, true);
            else m.addEnchant(k, v, true);
        });
        out.setItemMeta(m);
        e.setResult(out);
    }

    private void apply(PrepareAnvilEvent e, ItemStack item, Map<Enchantment, Integer> had, Map<Enchantment, Integer> adding) {
        ItemStack out = item.clone();
        boolean any = false;
        for (var x : adding.entrySet()) {
            Enchantment en = x.getKey();
            if (!en.canEnchantItem(item) || had.getOrDefault(en, 0) >= x.getValue()) continue;
            if (had.keySet().stream().anyMatch(o -> !o.equals(en) && o.conflictsWith(en))) continue;
            out.addUnsafeEnchantment(en, x.getValue());
            any = true;
        }
        if (!any || item.getAmount() != 1) {
            e.setResult(null);
            return;
        }
        String name = e.getView().getRenameText();
        if (name != null && !name.isBlank() && !name.equals(PlainTextComponentSerializer.plainText().serialize(item.effectiveName()))) {
            out.editMeta(m -> m.customName(Component.text(name)));
        }
        e.setResult(out);
        e.getView().setRepairItemCountCost(1);
        e.getView().setRepairCost(COST); // flat, so it never says "Too Expensive!" on gear that's been through a lot
    }
}
