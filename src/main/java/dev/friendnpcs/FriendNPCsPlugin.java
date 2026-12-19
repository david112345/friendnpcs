package dev.friendnpcs;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.util.List;

public final class FriendNPCsPlugin extends JavaPlugin {

    private static FriendNPCsPlugin instance;

    private DataStore data;
    private FriendManager friends;
    private Dialogue dialogue;
    private dev.friendnpcs.intro.Intros intros;
    private dev.friendnpcs.faith.FaithManager faiths;
    private SkinPack skinPack;
    private Mustang mustang;

    public static FriendNPCsPlugin get() {
        return instance;
    }

    public DataStore data() {
        return data;
    }

    public FriendManager friends() {
        return friends;
    }

    public dev.friendnpcs.intro.Intros intros() {
        return intros;
    }

    public dev.friendnpcs.faith.FaithManager faiths() {
        return faiths;
    }

    public Mustang mustang() {
        return mustang;
    }

    public Dialogue dialogue() {
        return dialogue;
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        Items.init(this);
        skinPack = new SkinPack(this);
        skinPack.start();
        data = new DataStore(this);
        dialogue = new Dialogue(this);
        friends = new FriendManager(this);
        friends.cleanupStrays();

        getServer().getPluginManager().registerEvents(new Listeners(this), this);
        intros = new dev.friendnpcs.intro.Intros(this);
        getServer().getPluginManager().registerEvents(intros, this);
        FriendsCommand cmd = new FriendsCommand(this);
        var pc = getCommand("friends");
        if (pc != null) {
            pc.setExecutor(cmd);
            pc.setTabCompleter(cmd);
        }
        registerRecipes();

        mustang = new Mustang(this);
        getServer().getPluginManager().registerEvents(mustang, this);

        faiths = new dev.friendnpcs.faith.FaithManager(this);
        faiths.start();
        var fc = getCommand("faith");
        if (fc != null) {
            var faithCmd = new dev.friendnpcs.faith.FaithCommand(faiths);
            fc.setExecutor(faithCmd);
            fc.setTabCompleter(faithCmd);
        }

        Bukkit.getScheduler().runTaskTimer(this, friends::tick, 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, mustang::tick, 20L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, this::headsetTick, 40L, 40L);
        getLogger().info("The boys are out there somewhere. /friends shows hints.");
    }

    @Override
    public void onDisable() {
        dev.friendnpcs.intro.Scene.stopAll();
        if (faiths != null) faiths.stop();
        if (skinPack != null) skinPack.stop();
        if (mustang != null) mustang.despawn();
        if (friends != null) friends.despawnAll();
        if (data != null) data.save();
    }

    private void registerRecipes() {
        // Gamer Fuel: water bottle + sugar + glowstone dust + cocoa beans
        ItemStack water = new ItemStack(Material.POTION);
        PotionMeta pm = (PotionMeta) water.getItemMeta();
        pm.setBasePotionType(PotionType.WATER);
        water.setItemMeta(pm);
        ShapelessRecipe fuel = new ShapelessRecipe(new NamespacedKey(this, "gamer_fuel"), Items.create(Items.Kind.GAMER_FUEL));
        fuel.addIngredient(new RecipeChoice.ExactChoice(water));
        fuel.addIngredient(Material.SUGAR);
        fuel.addIngredient(Material.GLOWSTONE_DUST);
        fuel.addIngredient(Material.COCOA_BEANS);
        addRecipe(fuel);

        // The Group Chat: one token from each friend + a gold block
        ShapelessRecipe chat = new ShapelessRecipe(new NamespacedKey(this, "group_chat"), Items.create(Items.Kind.GROUP_CHAT));
        for (Items.Kind k : List.of(Items.Kind.CONTROLLER, Items.Kind.CIVIC_KEY, Items.Kind.MUSTANG_KEY, Items.Kind.PITCHFORK, Items.Kind.RING_LIGHT)) {
            chat.addIngredient(new RecipeChoice.ExactChoice(Items.create(k)));
        }
        chat.addIngredient(Material.GOLD_BLOCK);
        addRecipe(chat);
    }

    private void addRecipe(ShapelessRecipe r) {
        Bukkit.removeRecipe(r.getKey());
        Bukkit.addRecipe(r);
    }

    /** Luke's Gamer Headset gives Night Vision while worn. */
    private void headsetTick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (Items.is(p.getInventory().getHelmet(), Items.Kind.GAMER_HEADSET)) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, 20 * 15, 0, true, false, true));
            }
        }
    }
}
