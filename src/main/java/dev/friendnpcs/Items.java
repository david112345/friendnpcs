package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** All custom items. Each one carries a "friendnpcs:item" tag so we can recognise it. */
public final class Items {

    public enum Kind {
        CONTROLLER, CIVIC_KEY, MUSTANG_KEY, PITCHFORK, RING_LIGHT,
        GAMER_FUEL, MANGO_POD, COLOGNE,
        GAMER_HEADSET, DADS_HOE, GROUP_CHAT,
        // Left behind by each friend's intro scene; used to revive them.
        GAMING_CHAIR, ALEX_IOU, DEREK_PHONE, COOPER_TOTEM, COUCH_CUSHION,
        SPECIAL_BROWNIE, HOODIE_PINK, HOODIE_BLUE,
        // Car keys (hard to get): drive the friend's car, right-click to call it.
        MUSTANG_FOB, CIVIC_FOB, CRV_KEY, TRUCK_KEY, SOUL_KEY,
        // Crafted: hand a friend a house you built.
        LEASE,
        // Endgame: sign a friend to an arena, and what each boss drops.
        FIGHT_CONTRACT, AIMBOT, LUCKY_POD, BLACK_BOOK, DADS_PITCHFORK, LANDONS_STASH,
        // Sold by the Honey Keeper once he likes you, and dropped by his boss fight.
        GOLDEN_NECTAR, ROYAL_JELLY, HONEY_DIPPER, HONEY_BOOTS, BEE_CROWN,
        // Jacked Pig boss drop, crafted permanent boost, steroid cycle, and gym gear.
        STRENGTH_RECIPE, BOARS_TONIC, STEROIDS, LIFTING_BELT,
        // Sold by Cooper: goes on a hoe in an anvil, does a whole plot at once.
        REPLANT_BOOK,
        // The ladder past netherite (Progress): ores, extra hearts and weapon rolls.
        COOPERITE, CHROMITE, LAGSTONE, ALGORITE, HONEY_HEART, LOADED_DIE,
        // Legacy PDC tag kept for stripping old locked slot books; create(GUIDE) returns a normal unlocked book.
        GUIDE
    }

    private static NamespacedKey ITEM_KEY;
    private static NamespacedKey POD_HITS_KEY;
    private static NamespacedKey DIPPER_KEY;
    private static NamespacedKey REPLANT_KEY;
    public static final int DIPPER_MAX = 64;

    private Items() {}

    static void init(FriendNPCsPlugin plugin) {
        ITEM_KEY = new NamespacedKey(plugin, "item");
        POD_HITS_KEY = new NamespacedKey(plugin, "pod_hits");
        REPLANT_KEY = new NamespacedKey(plugin, "replanting");
        DIPPER_KEY = new NamespacedKey(plugin, "dipper_honey");
    }

    public static Kind kindOf(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) return null;
        String v = stack.getItemMeta().getPersistentDataContainer().get(ITEM_KEY, PersistentDataType.STRING);
        if (v == null) return null;
        try {
            return Kind.valueOf(v);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static boolean is(ItemStack stack, Kind kind) {
        return kindOf(stack) == kind;
    }

    public static boolean isToken(Kind k) {
        return k == Kind.CONTROLLER || k == Kind.CIVIC_KEY || k == Kind.MUSTANG_KEY || k == Kind.PITCHFORK
                || k == Kind.RING_LIGHT;
    }

    public static ItemStack create(Kind kind) {
        return create(kind, 1);
    }

    public static ItemStack create(Kind kind, int amount) {
        ItemStack stack = switch (kind) {
            case CONTROLLER -> token("Luke's Broken Controller", NamedTextColor.AQUA, "minecraft:comparator",
                    "Thrown across the room mid-match.", "One of five. Collect them all.");
            case CIVIC_KEY -> token("Alex's Civic Key", NamedTextColor.GREEN, "minecraft:trial_key",
                    "There's a Zyn tin on the keyring.", "One of five. Collect them all.");
            case MUSTANG_KEY -> token("Derek's Mustang Key", NamedTextColor.RED, "minecraft:ominous_trial_key",
                    "Keychain has three different girls' names on it.", "One of five. Collect them all.");
            case PITCHFORK -> token("Cooper's Pitchfork", NamedTextColor.GOLD, "minecraft:iron_hoe",
                    "Slightly bent. Cooper sat on it.", "One of five. Collect them all.");
            case RING_LIGHT -> token("Landon's Ring Light", NamedTextColor.LIGHT_PURPLE, "minecraft:sea_lantern",
                    "Perfect lighting. Every time.", "One of five. Collect them all.");
            case GUIDE -> Guide.create();
            case GOLDEN_NECTAR -> nectar();
            case ROYAL_JELLY -> royalJelly();
            case HONEY_DIPPER -> dipper();
            case HONEY_BOOTS -> honeyBoots();
            case BEE_CROWN -> beeCrown();
            case STRENGTH_RECIPE -> strengthRecipe();
            case BOARS_TONIC -> boarsTonic();
            case STEROIDS -> steroids();
            case LIFTING_BELT -> liftingBelt();
            case REPLANT_BOOK -> replantBook();
            case COOPERITE -> material(kind, "Cooperite", 0xE08A3C, "Warm, and it smells like a barn.", "Anvil it onto netherite gear.");
            case CHROMITE -> material(kind, "Chromite", 0xF2D43A, "You can see your face in it. Derek does.", "Anvil it onto Cooperite gear.");
            case LAGSTONE -> material(kind, "Lagstone", 0x35E0E8, "It's here. No, wait. Now it's here.", "Anvil it onto Chromite gear.");
            case ALGORITE -> material(kind, "Algorite", 0xFF4FA3, "It already knew you'd pick it up.", "Anvil 8 onto a Lagstone sword.");
            case HONEY_HEART -> material(kind, "Honey Heart", 0xF5A623, "Still beating. Slowly.", "Right-click: one more heart, for good. Five at most.");
            case LOADED_DIE -> material(kind, "Loaded Die", 0x4CD964, "It lands how he wants it to. Mostly.", "Anvil it onto a sword or axe to reroll it.");
            case SPECIAL_BROWNIE -> brownie();
            case HOODIE_PINK -> hoodie(true);
            case HOODIE_BLUE -> hoodie(false);
            case COUCH_CUSHION -> revival(Kind.COUCH_CUSHION, "Landon's Couch Cushion", NamedTextColor.LIGHT_PURPLE,
                    "minecraft:pink_wool", List.of(
                            "Still warm. Smells faintly of... herbs.",
                            "They need somewhere to scroll:",
                            "",
                            "1. Place two stairs side by side (the couch)",
                            "2. Right-click one of them with this"));
            case GAMER_FUEL -> gamerFuel();
            case MANGO_POD -> mangoPod();
            case COLOGNE -> cologne();
            case GAMER_HEADSET -> headset();
            case DADS_HOE -> dadsHoe();
            case GROUP_CHAT -> groupChat();
            case GAMING_CHAIR -> revival(Kind.GAMING_CHAIR, "Luke's Unassembled Gaming Chair", NamedTextColor.AQUA,
                    "minecraft:oak_stairs", List.of(
                            "Luke rage quit. He'll rejoin if the setup is good enough.",
                            "",
                            "1. Place any stairs (the chair)",
                            "2. Put a Redstone Lamp next to it (the monitor)",
                            "3. Right-click the stairs with this"));
            case ALEX_IOU -> revival(Kind.ALEX_IOU, "Alex's IOU", NamedTextColor.GREEN,
                    null, List.of(
                            "\"I.O.U. one (1) friendship. - Alex\"",
                            "He'll come back if you build him a casino:",
                            "",
                            "1. Place an Emerald Block",
                            "2. Stick a Lever on it (the slot machine)",
                            "3. Right-click the Emerald Block with this"));
            case DEREK_PHONE -> revival(Kind.DEREK_PHONE, "Derek's Phone", NamedTextColor.RED,
                    "minecraft:echo_shard", List.of(
                            "Cracked screen. 47 unread messages.",
                            "All from different girls.",
                            "",
                            "Derek can't resist a nice ride:",
                            "Right-click a horse you've tamed while holding this"));
            case MUSTANG_FOB -> carKey(Kind.MUSTANG_FOB, "Derek's Spare Key", NamedTextColor.YELLOW,
                    "\"Don't scratch it. Don't let her drive it.\"", "Derek's Mustang");
            case CIVIC_FOB -> carKey(Kind.CIVIC_FOB, "Alex's Car Keys", NamedTextColor.GREEN,
                    "Won fair and square. Alex says otherwise.", "Alex's Civic");
            case CRV_KEY -> carKey(Kind.CRV_KEY, "Luke's Car Keys", NamedTextColor.AQUA,
                    "There's a Discord Nitro gift card on the keychain.", "Luke's CR-V");
            case TRUCK_KEY -> carKey(Kind.TRUCK_KEY, "Cooper's Truck Keys", NamedTextColor.GOLD,
                    "Technically his dad's. Don't tell his dad.", "Cooper's Truck");
            case SOUL_KEY -> carKey(Kind.SOUL_KEY, "Landon's Car Keys", NamedTextColor.LIGHT_PURPLE,
                    "Smells like a dispensary. Air freshener did not help.", "Landon's Soul");
            case LEASE -> revival(Kind.LEASE, "Lease", NamedTextColor.GOLD, "minecraft:writable_book", List.of(
                    "Build one of your friends a house and they'll move in.",
                    "Every friend wants different things in it.",
                    "",
                    "1. Build a closed house with a roof and a door",
                    "2. Right-click its door with this",
                    "3. Pick who it's for and see their checklist"));
            case FIGHT_CONTRACT -> revival(Kind.FIGHT_CONTRACT, "Fight Contract", NamedTextColor.RED,
                    "minecraft:flow_banner_pattern", List.of(
                            "\"I agree to get absolutely destroyed.\"",
                            "Endgame. Each friend fights in an arena you build.",
                            "",
                            "1. Place a Lodestone in the middle of a big round floor",
                            "2. Wall it in, light it up, decorate it their way",
                            "3. Right-click the Lodestone with this, pick a friend",
                            "4. Fix whatever's red on their checklist"));
            case AIMBOT -> {
                ItemStack bow = special(Kind.AIMBOT, Material.BOW, "Luke's Aimbot", NamedTextColor.AQUA, null, List.of(
                        "\"It's not cheating if it's a gaming chair.\"",
                        "Arrows bend toward monsters (and bosses)."));
                bow.addUnsafeEnchantment(Enchantment.POWER, 6);
                bow.addUnsafeEnchantment(Enchantment.UNBREAKING, 4);
                bow.addUnsafeEnchantment(Enchantment.INFINITY, 1);
                bow.addUnsafeEnchantment(Enchantment.FLAME, 1);
                yield bow;
            }
            case LUCKY_POD -> special(Kind.LUCKY_POD, Material.PAPER, "Alex's Lucky Snus Tin", NamedTextColor.GREEN,
                    "friendnpcs:nic_tin", List.of(
                            "Won it off him. He's still mad.",
                            "Hold it in your offhand: 1 in 5 hits just miss you."));
            case BLACK_BOOK -> special(Kind.BLACK_BOOK, Material.PAPER, "Derek's Little Black Book", NamedTextColor.RED,
                    "minecraft:book", List.of(
                            "Every page is a different girl. Most pages are angry.",
                            "Right-click: three of his exes fight for you for 30s.",
                            "Recharges in 90s."));
            case DADS_PITCHFORK -> {
                ItemStack fork = special(Kind.DADS_PITCHFORK, Material.TRIDENT, "Dad's Pitchfork", NamedTextColor.GOLD, null, List.of(
                        "Cooper's dad says you can borrow it. Bring it back.",
                        "Hits like a truck. Crops grow around you while you hold it."));
                ItemMeta m = fork.getItemMeta();
                m.addAttributeModifier(org.bukkit.attribute.Attribute.ATTACK_DAMAGE, new org.bukkit.attribute.AttributeModifier(
                        new NamespacedKey("friendnpcs", "pitchfork_damage"), 13, org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER,
                        org.bukkit.inventory.EquipmentSlotGroup.MAINHAND));
                m.addAttributeModifier(org.bukkit.attribute.Attribute.ATTACK_SPEED, new org.bukkit.attribute.AttributeModifier(
                        new NamespacedKey("friendnpcs", "pitchfork_speed"), -2.9, org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER,
                        org.bukkit.inventory.EquipmentSlotGroup.MAINHAND));
                fork.setItemMeta(m);
                fork.addUnsafeEnchantment(Enchantment.LOYALTY, 3);
                fork.addUnsafeEnchantment(Enchantment.CHANNELING, 1);
                fork.addUnsafeEnchantment(Enchantment.UNBREAKING, 5);
                fork.addUnsafeEnchantment(Enchantment.KNOCKBACK, 2);
                yield fork;
            }
            case LANDONS_STASH -> special(Kind.LANDONS_STASH, Material.PAPER, "Landon's Stash", NamedTextColor.LIGHT_PURPLE,
                    "minecraft:cookie", List.of(
                            "Never runs out. Don't ask what's in it.",
                            "Right-click: Regeneration, Absorption and Resistance.",
                            "Recharges in 2 minutes."));
            case COOPER_TOTEM -> revival(Kind.COOPER_TOTEM, "Totem of Cooper", NamedTextColor.GOLD,
                    "minecraft:totem_of_undying", List.of(
                            "Cooper died doing what he loved:",
                            "standing way too close to danger.",
                            "",
                            "1. Place a Hay Bale where his farm should be",
                            "2. Put a Carved Pumpkin on top (he's a scarecrow now)",
                            "3. Right-click the pumpkin with this totem"));
        };
        stack.setAmount(Math.max(1, Math.min(amount, stack.getMaxStackSize())));
        return stack;
    }

    // ---------------------------------------------------------------- builders

    private static ItemStack token(String name, TextColor color, String model, String flavor, String hint) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain(name, color).decorate(TextDecoration.BOLD));
        meta.lore(List.of(lore(flavor), lore(hint)));
        meta.setItemModel(NamespacedKey.fromString(model));
        meta.setEnchantmentGlintOverride(true);
        tag(meta, kindFromName(name));
        stack.setItemMeta(meta);
        return stack;
    }

    private static Kind kindFromName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("controller")) return Kind.CONTROLLER;
        if (n.contains("civic")) return Kind.CIVIC_KEY;
        if (n.contains("mustang")) return Kind.MUSTANG_KEY;
        if (n.contains("ring light")) return Kind.RING_LIGHT;
        return Kind.PITCHFORK;
    }

    private static ItemStack gamerFuel() {
        ItemStack stack = new ItemStack(Material.POTION);
        PotionMeta meta = (PotionMeta) stack.getItemMeta();
        meta.displayName(plain("Gamer Fuel", NamedTextColor.GREEN));
        meta.setColor(Color.fromRGB(0x7CFF2B));
        meta.addCustomEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 60, 0), true);
        meta.addCustomEffect(new PotionEffect(PotionEffectType.HASTE, 20 * 60, 0), true);
        meta.lore(List.of(lore("Zero sugar. All the sugar."), lore("Give it to Luke to make him grind faster.")));
        tag(meta, Kind.GAMER_FUEL);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack mangoPod() {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain("Tin of Zyn", NamedTextColor.AQUA));
        meta.setItemModel(new NamespacedKey("friendnpcs", "nic_tin"));
        meta.setMaxStackSize(1);
        tag(meta, Kind.MANGO_POD);
        stack.setItemMeta(meta);
        setPodHits(stack, FriendNPCsPlugin.get().getConfig().getInt("friends.alex.pod-hits", 10));
        return stack;
    }

    public static int podHits(ItemStack stack) {
        Integer v = stack.getItemMeta().getPersistentDataContainer().get(POD_HITS_KEY, PersistentDataType.INTEGER);
        return v == null ? 0 : v;
    }

    public static void setPodHits(ItemStack stack, int hits) {
        ItemMeta meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(POD_HITS_KEY, PersistentDataType.INTEGER, hits);
        List<Component> l = new ArrayList<>();
        l.add(lore("Cool mint. Right-click to pop one in."));
        l.add(lore("Mine and move a bit faster. Then a short crash."));
        l.add(lore("Alex would do anything for one."));
        l.add(plain(hits + " pouches left", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
        meta.lore(l);
        stack.setItemMeta(meta);
    }

    private static ItemStack cologne() {
        ItemStack stack = new ItemStack(Material.POTION);
        PotionMeta meta = (PotionMeta) stack.getItemMeta();
        meta.displayName(plain("Derek's Cologne", NamedTextColor.LIGHT_PURPLE));
        meta.setColor(Color.fromRGB(0x3B2A6B));
        meta.addCustomEffect(new PotionEffect(PotionEffectType.ABSORPTION, 20 * 120, 1), true);
        meta.addCustomEffect(new PotionEffect(PotionEffectType.GLOWING, 20 * 120, 0), true);
        meta.lore(List.of(lore("Four sprays minimum."), lore("Everyone can smell you coming.")));
        tag(meta, Kind.COLOGNE);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack headset() {
        ItemStack stack = new ItemStack(Material.LEATHER_HELMET);
        LeatherArmorMeta meta = (LeatherArmorMeta) stack.getItemMeta();
        meta.displayName(plain("Luke's Gamer Headset", NamedTextColor.AQUA).decorate(TextDecoration.BOLD));
        meta.setColor(Color.fromRGB(0x111111));
        meta.addEnchant(Enchantment.PROTECTION, 3, true);
        meta.addEnchant(Enchantment.RESPIRATION, 3, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.lore(List.of(lore("RGB sold separately."), lore("Night Vision while worn.")));
        tag(meta, Kind.GAMER_HEADSET);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack dadsHoe() {
        ItemStack stack = new ItemStack(Material.DIAMOND_HOE);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain("Dad's Old Hoe", NamedTextColor.GOLD).decorate(TextDecoration.BOLD));
        meta.addEnchant(Enchantment.EFFICIENCY, 5, true);
        meta.addEnchant(Enchantment.FORTUNE, 3, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.addEnchant(Enchantment.MENDING, 1, true);
        meta.lore(List.of(lore("\"Don't tell Dad I gave you this.\""), lore("- Cooper")));
        tag(meta, Kind.DADS_HOE);
        stack.setItemMeta(meta);
        return stack;
    }

    // ---------------------------------------------------------------- Cooper's Replanting book

    private static ItemStack replantBook() {
        ItemStack stack = new ItemStack(Material.ENCHANTED_BOOK);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain("Cooper's Replanting Book", NamedTextColor.GOLD).decorate(TextDecoration.BOLD));
        meta.lore(List.of(plain("Replanting", NamedTextColor.GRAY), lore("\"I wrote down how I do it. it took all night.\""),
                use("Put it on any hoe in an anvil."),
                use("Right-click a ripe crop: picks and replants the plot."),
                use("Right-click bare farmland: plants all of it."),
                use("Sneak to do just one.")));
        tag(meta, Kind.REPLANT_BOOK);
        stack.setItemMeta(meta);
        return stack;
    }

    /** Does this hoe have Cooper's Replanting on it? */
    static boolean replants(ItemStack stack) {
        return stack != null && stack.hasItemMeta() && stack.getItemMeta().getPersistentDataContainer().has(REPLANT_KEY);
    }

    static ItemStack addReplant(ItemStack hoe) {
        ItemStack out = hoe.clone();
        ItemMeta meta = out.getItemMeta();
        List<Component> lore = new ArrayList<>(List.of(plain("Replanting", NamedTextColor.GRAY)));
        if (meta.hasLore()) lore.addAll(meta.lore());
        meta.lore(lore);
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(REPLANT_KEY, PersistentDataType.BYTE, (byte) 1);
        out.setItemMeta(meta);
        return out;
    }

    // ---------------------------------------------------------------- the Honey Keeper's stock

    private static final TextColor HONEY = TextColor.color(0xF2B233);

    private static ItemStack nectar() {
        ItemStack stack = new ItemStack(Material.HONEY_BOTTLE);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain("Golden Nectar", HONEY).decorate(TextDecoration.BOLD));
        meta.setEnchantmentGlintOverride(true);
        meta.lore(List.of(lore("He was saving this one for himself."),
                use("Drink: Regeneration II, Absorption II,"),
                use("Fire Resistance for 3 minutes. Cures poison.")));
        tag(meta, Kind.GOLDEN_NECTAR);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack royalJelly() {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain("Royal Jelly", HONEY).decorate(TextDecoration.BOLD));
        meta.setItemModel(new NamespacedKey("friendnpcs", "royal_jelly"));
        meta.setMaxStackSize(16);
        meta.lore(List.of(lore("Fit for a queen. Barely fit for you."),
                use("Eat: Strength, Resistance and Haste"),
                use("for 5 minutes, and fills you up.")));
        tag(meta, Kind.ROYAL_JELLY);
        stack.setItemMeta(meta);
        stack.setData(io.papermc.paper.datacomponent.DataComponentTypes.CONSUMABLE,
                io.papermc.paper.datacomponent.item.Consumable.consumable().consumeSeconds(1.2f)
                        .animation(io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation.EAT).build());
        stack.setData(io.papermc.paper.datacomponent.DataComponentTypes.FOOD,
                io.papermc.paper.datacomponent.item.FoodProperties.food().nutrition(8).saturation(12f).canAlwaysEat(true).build());
        return stack;
    }

    private static ItemStack dipper() {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain("Honey Dipper", HONEY).decorate(TextDecoration.BOLD));
        meta.setItemModel(new NamespacedKey("friendnpcs", "honey_dipper"));
        meta.setMaxStackSize(1);
        meta.getPersistentDataContainer().set(DIPPER_KEY, PersistentDataType.INTEGER, DIPPER_MAX);
        tag(meta, Kind.HONEY_DIPPER);
        stack.setItemMeta(meta);
        setDipperHoney(stack, DIPPER_MAX);
        return stack;
    }

    public static int dipperHoney(ItemStack stack) {
        Integer v = stack.getItemMeta().getPersistentDataContainer().get(DIPPER_KEY, PersistentDataType.INTEGER);
        return v == null ? 0 : v;
    }

    public static void setDipperHoney(ItemStack stack, int honey) {
        ItemMeta meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(DIPPER_KEY, PersistentDataType.INTEGER, honey);
        meta.lore(List.of(lore("Still sticky. Don't ask what else he used it for."),
                use("Right-click a crop or sapling: grows"),
                use("everything around it (5x5)."),
                use("Empty? Right-click a full beehive."),
                Component.text("Honey: " + honey + "/" + DIPPER_MAX, honey > 0 ? HONEY : NamedTextColor.RED)
                        .decoration(TextDecoration.ITALIC, false)));
        stack.setItemMeta(meta);
    }

    private static ItemStack honeyBoots() {
        ItemStack stack = new ItemStack(Material.LEATHER_BOOTS);
        LeatherArmorMeta meta = (LeatherArmorMeta) stack.getItemMeta();
        meta.displayName(plain("Honey-Soaked Boots", HONEY).decorate(TextDecoration.BOLD));
        meta.setColor(Color.fromRGB(0xE8A317));
        meta.addEnchant(Enchantment.PROTECTION, 4, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.addEnchant(Enchantment.DEPTH_STRIDER, 3, true);
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.ARMOR, new org.bukkit.attribute.AttributeModifier(
                new NamespacedKey(FriendNPCsPlugin.get(), "honey_boots_armor"), 3,
                org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER, org.bukkit.inventory.EquipmentSlotGroup.FEET));
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.ARMOR_TOUGHNESS, new org.bukkit.attribute.AttributeModifier(
                new NamespacedKey(FriendNPCsPlugin.get(), "honey_boots_toughness"), 2,
                org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER, org.bukkit.inventory.EquipmentSlotGroup.FEET));
        meta.lore(List.of(lore("You don't fall. You ooze."),
                use("Never take fall damage."),
                use("Bees never sting you."),
                use("Diamond-boot armor.")));
        tag(meta, Kind.HONEY_BOOTS);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack beeCrown() {
        ItemStack stack = new ItemStack(Material.LEATHER_HELMET);
        LeatherArmorMeta meta = (LeatherArmorMeta) stack.getItemMeta();
        meta.displayName(plain("Crown of the Hive", HONEY).decorate(TextDecoration.BOLD));
        meta.setColor(Color.fromRGB(0xF2B233));
        meta.addEnchant(Enchantment.PROTECTION, 4, true);
        meta.addEnchant(Enchantment.UNBREAKING, 5, true);
        meta.addEnchant(Enchantment.MENDING, 1, true);
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.ARMOR, new org.bukkit.attribute.AttributeModifier(
                new NamespacedKey(FriendNPCsPlugin.get(), "bee_crown_armor"), 3,
                org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER, org.bukkit.inventory.EquipmentSlotGroup.HEAD));
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.ARMOR_TOUGHNESS, new org.bukkit.attribute.AttributeModifier(
                new NamespacedKey(FriendNPCsPlugin.get(), "bee_crown_toughness"), 2,
                org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER, org.bukkit.inventory.EquipmentSlotGroup.HEAD));
        meta.lore(List.of(lore("Worn by the Sovereign of the Hive."),
                use("Hitting an enemy sends angry bees after them (12s cooldown)."),
                use("Bees never sting you."),
                Component.text("Boss drop", NamedTextColor.DARK_RED).decoration(TextDecoration.ITALIC, false)));
        meta.setRarity(org.bukkit.inventory.ItemRarity.EPIC);
        tag(meta, Kind.BEE_CROWN);
        stack.setItemMeta(meta);
        return stack;
    }

    // ---------------------------------------------------------------- Jacked Pig stock & boss drops

    private static final TextColor BOAR_PINK = TextColor.color(0xFF6B8B);

    private static ItemStack strengthRecipe() {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain("Blueprint: Boar's Iron Tonic", BOAR_PINK).decorate(TextDecoration.BOLD));
        meta.setItemModel(NamespacedKey.minecraft("globe_banner_pattern"));
        meta.setEnchantmentGlintOverride(true);
        meta.setMaxStackSize(1);
        meta.setRarity(org.bukkit.inventory.ItemRarity.EPIC);
        meta.lore(List.of(
                lore("Scribbled in gym chalk and iron dust."),
                use("Right-click to learn this permanent strength brew."),
                use("Ingredients (shapeless): 2x Diamond Block, 1x Nether Star,"),
                use("1x Netherite Ingot, 2x Golden Apple, 1x Blaze Rod,"),
                use("1x Ghast Tear, 1x Cooked Porkchop."),
                Component.text("Boss drop", NamedTextColor.DARK_RED).decoration(TextDecoration.ITALIC, false)));
        tag(meta, Kind.STRENGTH_RECIPE);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack boarsTonic() {
        ItemStack stack = new ItemStack(Material.POTION);
        PotionMeta meta = (PotionMeta) stack.getItemMeta();
        meta.displayName(plain("Boar's Iron Tonic", BOAR_PINK).decorate(TextDecoration.BOLD));
        meta.setColor(Color.fromRGB(0xD93848));
        meta.setEnchantmentGlintOverride(true);
        meta.setMaxStackSize(1);
        meta.setRarity(org.bukkit.inventory.ItemRarity.EPIC);
        meta.lore(List.of(
                lore("Brewed from the Iron Boar's blueprint."),
                use("Drink once: permanently grants +2.0 Attack Damage.")));
        tag(meta, Kind.BOARS_TONIC);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack steroids() {
        ItemStack stack = new ItemStack(Material.POTION);
        PotionMeta meta = (PotionMeta) stack.getItemMeta();
        meta.displayName(plain("Anabolic Steroids", TextColor.color(0xFF3366)).decorate(TextDecoration.BOLD));
        meta.setColor(Color.fromRGB(0xE6194B));
        meta.setEnchantmentGlintOverride(true);
        meta.setMaxStackSize(16);
        meta.lore(List.of(
                lore("Uncut swine-grade gear from the Jacked Pig."),
                use("Drink: bulk up (+size, +2 hearts, Strength I, Resistance I)"),
                use("for 7 Minecraft days. The endocrine bill comes due.")));
        tag(meta, Kind.STEROIDS);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack liftingBelt() {
        ItemStack stack = new ItemStack(Material.LEATHER_LEGGINGS);
        LeatherArmorMeta meta = (LeatherArmorMeta) stack.getItemMeta();
        meta.displayName(plain("Iron Boar's Lifting Belt", BOAR_PINK).decorate(TextDecoration.BOLD));
        meta.setColor(Color.fromRGB(0x1F1F24));
        meta.addEnchant(Enchantment.PROTECTION, 4, true);
        meta.addEnchant(Enchantment.UNBREAKING, 4, true);
        meta.addEnchant(Enchantment.MENDING, 1, true);
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.ARMOR, new org.bukkit.attribute.AttributeModifier(
                new NamespacedKey(FriendNPCsPlugin.get(), "lifting_belt_armor"), 6,
                org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER, org.bukkit.inventory.EquipmentSlotGroup.LEGS));
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.ARMOR_TOUGHNESS, new org.bukkit.attribute.AttributeModifier(
                new NamespacedKey(FriendNPCsPlugin.get(), "lifting_belt_toughness"), 2,
                org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER, org.bukkit.inventory.EquipmentSlotGroup.LEGS));
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.KNOCKBACK_RESISTANCE, new org.bukkit.attribute.AttributeModifier(
                new NamespacedKey(FriendNPCsPlugin.get(), "lifting_belt_kb"), 0.2,
                org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER, org.bukkit.inventory.EquipmentSlotGroup.LEGS));
        meta.lore(List.of(
                lore("Never drop your core."),
                use("Diamond-grade armor + Knockback Resistance.")));
        tag(meta, Kind.LIFTING_BELT);
        stack.setItemMeta(meta);
        return stack;
    }

    private static Component use(String s) {
        return Component.text(s, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false);
    }

    private static ItemStack brownie() {
        ItemStack stack = new ItemStack(Material.COOKIE);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain("Landon's Special Brownie", NamedTextColor.DARK_GREEN));
        meta.lore(List.of(lore("Made with love. And grass."), lore("Heals you. Then you get slow. And hungry.")));
        tag(meta, Kind.SPECIAL_BROWNIE);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack hoodie(boolean pink) {
        ItemStack stack = new ItemStack(Material.LEATHER_CHESTPLATE);
        LeatherArmorMeta meta = (LeatherArmorMeta) stack.getItemMeta();
        meta.displayName(plain(pink ? "Matching Hoodie (Pink)" : "Matching Hoodie (Blue)",
                pink ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.BLUE).decorate(TextDecoration.BOLD));
        meta.setColor(Color.fromRGB(pink ? 0xF4A6C8 : 0x8FB8F0));
        meta.addEnchant(Enchantment.PROTECTION, 4, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.lore(List.of(lore("Comes in a set. Give the other one to your person."), lore("- Landon")));
        tag(meta, pink ? Kind.HOODIE_PINK : Kind.HOODIE_BLUE);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack groupChat() {
        ItemStack stack = new ItemStack(Material.TOTEM_OF_UNDYING);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain("The Group Chat", NamedTextColor.LIGHT_PURPLE).decorate(TextDecoration.BOLD));
        meta.lore(List.of(lore("Saves you from death."), lore("They always show up. Eventually.")));
        meta.setEnchantmentGlintOverride(true);
        tag(meta, Kind.GROUP_CHAT);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack revival(Kind kind, String name, TextColor color, String model, List<String> lines) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain(name, color).decorate(TextDecoration.BOLD));
        List<Component> lore = new ArrayList<>();
        for (String l : lines) {
            boolean step = !l.isEmpty() && Character.isDigit(l.charAt(0));
            lore.add(Component.text(l, step ? NamedTextColor.YELLOW : NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, !step));
        }
        meta.lore(lore);
        if (model != null) meta.setItemModel(NamespacedKey.fromString(model));
        meta.setEnchantmentGlintOverride(true);
        meta.setMaxStackSize(1);
        tag(meta, kind);
        stack.setItemMeta(meta);
        return stack;
    }

    /** A boss drop: a real item (bow, trident...) or a paper one with a model, tagged and unstackable. */
    private static ItemStack material(Kind kind, String name, int rgb, String flavor, String use) {
        ItemStack stack = new ItemStack(Material.ECHO_SHARD);
        ItemMeta meta = stack.getItemMeta();
        meta.itemName(Component.text(name, TextColor.color(rgb)));
        meta.lore(List.of(lore(flavor), plain(use, NamedTextColor.YELLOW)));
        meta.setItemModel(new NamespacedKey("friendnpcs", kind.name().toLowerCase(Locale.ROOT)));
        tag(meta, kind);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack special(Kind kind, Material mat, String name, TextColor color, String model, List<String> lines) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plain(name, color).decorate(TextDecoration.BOLD));
        List<Component> lore = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            lore.add(Component.text(lines.get(i), i == 0 ? NamedTextColor.GRAY : NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, i == 0));
        }
        lore.add(Component.text("Boss drop", NamedTextColor.DARK_RED).decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        if (model != null) meta.setItemModel(NamespacedKey.fromString(model));
        if (mat == Material.PAPER) {
            meta.setEnchantmentGlintOverride(true);
            meta.setMaxStackSize(1);
        }
        meta.setUnbreakable(false);
        meta.setRarity(org.bukkit.inventory.ItemRarity.EPIC);
        tag(meta, kind);
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack carKey(Kind kind, String name, TextColor color, String flavor, String car) {
        return revival(kind, name, color, "minecraft:tripwire_hook", List.of(
                flavor,
                "Lets you drive " + car + ".",
                "",
                "1. Right-click to call the car to you",
                "2. Right-click the car to get in",
                "3. Space honks. Sneak to get out"));
    }

    /** Paper-based custom items must never be used as plain paper in vanilla recipes. */
    public static boolean isPaperBased(ItemStack s) {
        return s != null && s.getType() == Material.PAPER && kindOf(s) != null;
    }

    // ---------------------------------------------------------------- helpers

    private static void tag(ItemMeta meta, Kind kind) {
        meta.getPersistentDataContainer().set(ITEM_KEY, PersistentDataType.STRING, kind.name());
    }

    static Component plain(String s, TextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private static Component lore(String s) {
        return Component.text(s, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, true);
    }

    public static Kind parse(String s) {
        try {
            return Kind.valueOf(s.toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
