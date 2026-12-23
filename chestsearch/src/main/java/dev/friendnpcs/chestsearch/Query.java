package dev.friendnpcs.chestsearch;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What's being looked for: a kind of item, or a name somebody or some plugin gave one. */
record Query(Material type, String name) {

    /** {@code diamond}, {@code minecraft:diamond}, {@code diamond sword}, {@code name:bee crown}. Anything that isn't an item is taken as a name. */
    static Query of(String text) {
        String t = text.trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("name:")) return t.length() == 5 ? null : new Query(null, t.substring(5).trim());
        Material m = Material.matchMaterial(t.replace(' ', '_'));
        if (m != null && m.isItem() && !m.isAir()) return new Query(m, null);
        return t.isEmpty() ? null : new Query(null, t);
    }

    @Override
    public String toString() {
        return type != null ? type.getKey().getKey() : "\"" + name + "\"";
    }

    boolean matches(ItemStack i) {
        if (type != null) return i.getType() == type;
        String n = name(i);
        return n != null && n.toLowerCase(Locale.ROOT).contains(name);
    }

    /** The name an item was given, or null. */
    static String name(ItemStack i) {
        ItemMeta m = i.hasItemMeta() ? i.getItemMeta() : null;
        if (m == null) return null;
        if (m.hasDisplayName()) return PlainTextComponentSerializer.plainText().serialize(m.displayName());
        return m.hasItemName() ? PlainTextComponentSerializer.plainText().serialize(m.itemName()) : null;
    }

    /** A saved chunk without any of this can't have the item, so it needn't be loaded. All of one group's entries have to be there. */
    byte[][][] marks() {
        if (type != null) return new byte[][][]{{tag("Items"), tag(type.getKey().toString())}};
        return new byte[][][]{{tag("Items"), tag("minecraft:custom_name")}, {tag("Items"), tag("minecraft:item_name")}};
    }

    /** As saved: the length in two bytes, then the text. */
    private static byte[] tag(String s) {
        byte[] t = s.getBytes(StandardCharsets.UTF_8), out = new byte[t.length + 2];
        out[0] = (byte) (t.length >> 8);
        out[1] = (byte) t.length;
        System.arraycopy(t, 0, out, 2, t.length);
        return out;
    }

    /** What taking the item out of one slot does. {@code after} is null if nothing stays. */
    static final class Cut {
        ItemStack after;
        final List<ItemStack> taken = new ArrayList<>();
        boolean inside;

        int amount() {
            return taken.stream().mapToInt(ItemStack::getAmount).sum();
        }

        int named() {
            return taken.stream().filter(i -> name(i) != null).mapToInt(ItemStack::getAmount).sum();
        }
    }

    /** Looks at a stack and into it (shulker boxes, bundles). Null if there's nothing. Doesn't change the stack. */
    Cut cut(ItemStack i) {
        if (i == null || i.isEmpty()) return null;
        Cut c = new Cut();
        if (matches(i)) {
            c.taken.add(i.clone());
            return c;
        }
        if (!i.hasItemMeta()) return null;
        ItemMeta m = i.getItemMeta();
        if (m instanceof BundleMeta b && b.hasItems()) {
            List<ItemStack> keep = new ArrayList<>();
            for (ItemStack in : b.getItems()) {
                Cut deep = cut(in);
                if (deep != null) c.taken.addAll(deep.taken);
                if (deep == null) keep.add(in);
                else if (deep.after != null) keep.add(deep.after);
            }
            b.setItems(keep);
        } else if (m instanceof BlockStateMeta s && s.hasBlockState()) {
            BlockState state = s.getBlockState();
            if (!(state instanceof InventoryHolder h)) return null;
            var inv = h.getInventory();
            for (int k = 0; k < inv.getSize(); k++) {
                Cut deep = cut(inv.getItem(k));
                if (deep == null) continue;
                c.taken.addAll(deep.taken);
                inv.setItem(k, deep.after);
            }
            if (!c.taken.isEmpty()) s.setBlockState(state);
        }
        if (c.taken.isEmpty()) return null;
        c.inside = true;
        c.after = i.clone();
        c.after.setItemMeta(m);
        return c;
    }
}
