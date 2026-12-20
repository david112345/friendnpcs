package dev.friendnpcs;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.event.HandlerList;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
    private ModVote vote;
    private dev.friendnpcs.faith.FaithCommand faithCmd;
    private boolean running;
    private Cars cars;
    private Houses houses;
    private Bosses bosses;
    private Retaliation retaliation;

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

    public Retaliation retaliation() {
        return retaliation;
    }

    public Houses houses() {
        return houses;
    }

    public Bosses bosses() {
        return bosses;
    }

    public Cars cars() {
        return cars;
    }

    public Dialogue dialogue() {
        return dialogue;
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        Items.init(this);
        data = new DataStore(this);

        // These stay on even while the plugin is voted off, so it can be voted back on.
        vote = new ModVote(this);
        getServer().getPluginManager().registerEvents(vote, this);
        FriendsCommand cmd = new FriendsCommand(this);
        var pc = getCommand("friends");
        if (pc != null) {
            pc.setExecutor(cmd);
            pc.setTabCompleter(cmd);
        }
        var fc = getCommand("faith");
        if (fc != null) {
            fc.setExecutor((sender, command, label, args) -> {
                if (faithCmd == null) {
                    sender.sendMessage(Component.text("FriendNPCs is switched off. /friends vote on", NamedTextColor.RED));
                    return true;
                }
                return faithCmd.onCommand(sender, command, label, args);
            });
            fc.setTabCompleter((sender, command, alias, args) ->
                    faithCmd == null ? List.of() : faithCmd.onTabComplete(sender, command, alias, args));
        }

        if (isOff()) {
            removeOurEntities();
            getLogger().info("FriendNPCs is switched off (voted off). /friends vote on, or /friends enable as op.");
            return;
        }
        startFeatures();
        getLogger().info("The boys are out there somewhere. /friends shows hints.");
    }

    @Override
    public void onDisable() {
        if (running) stopFeatures();
        if (data != null) data.save();
    }

    // ---------------------------------------------------------------- on / off

    public ModVote vote() {
        return vote;
    }

    /** True when players have voted the whole plugin off. */
    public boolean isOff() {
        return data != null && data.getInt("mods-off", 0) == 1;
    }

    /** True while the friends, faith, Mustang etc. are running. */
    public boolean running() {
        return running;
    }

    /** Switches everything off (or back on) and remembers it across restarts. */
    public void setOff(boolean off) {
        data.set("mods-off", off ? 1 : 0);
        data.save();
        if (off && running) stopFeatures();
        else if (!off && !running) startFeatures();
    }

    private void startFeatures() {
        running = true;
        skinPack = new SkinPack(this);
        skinPack.start();
        dialogue = new Dialogue(this);
        friends = new FriendManager(this);
        friends.cleanupStrays();

        getServer().getPluginManager().registerEvents(new Listeners(this), this);
        intros = new dev.friendnpcs.intro.Intros(this);
        getServer().getPluginManager().registerEvents(intros, this);
        registerRecipes();

        getServer().getPluginManager().registerEvents(Poker.listener(), this);
        retaliation = new Retaliation(this);
        getServer().getPluginManager().registerEvents(retaliation, this);
        houses = new Houses(this);
        getServer().getPluginManager().registerEvents(houses, this);
        cars = new Cars(this);
        getServer().getPluginManager().registerEvents(cars, this);
        bosses = new Bosses(this);
        getServer().getPluginManager().registerEvents(bosses, this);

        faiths = new dev.friendnpcs.faith.FaithManager(this);
        faiths.start();
        faithCmd = new dev.friendnpcs.faith.FaithCommand(faiths);

        Bukkit.getScheduler().runTaskTimer(this, friends::tick, 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, cars::tick, 20L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, bosses::tick, 20L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, this::headsetTick, 40L, 40L);
        Bukkit.getScheduler().runTaskTimer(this, houses::tick, 600L, 20L * 60 * getConfig().getLong("houses.check-minutes", 5));
    }

    private void stopFeatures() {
        running = false;
        dev.friendnpcs.intro.Scene.stopAll();
        Poker.stopAll();
        if (bosses != null) bosses.stopAll();
        if (faiths != null) faiths.stop();
        if (skinPack != null) skinPack.stop();
        if (cars != null) cars.despawn();
        if (friends != null) friends.despawnAll();
        data.save();
        Bukkit.getScheduler().cancelTasks(this);
        HandlerList.unregisterAll(this);
        if (isEnabled()) getServer().getPluginManager().registerEvents(vote, this); // not while shutting down
        Bukkit.removeRecipe(new NamespacedKey(this, "gamer_fuel"));
        Bukkit.removeRecipe(new NamespacedKey(this, "group_chat"));
        Bukkit.removeRecipe(new NamespacedKey(this, "lease"));
        Bukkit.removeRecipe(new NamespacedKey(this, "fight_contract"));
        faithCmd = null;
        removeOurEntities();
    }

    /** Removes every entity the plugin made (friends, intro actors, clergy, the Mustang) from loaded chunks. */
    private void removeOurEntities() {
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (e.getScoreboardTags().contains(NpcBody.ENTITY_TAG)) e.remove();
            }
        }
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

        // Lease: paper + any bed + an emerald block
        ShapelessRecipe lease = new ShapelessRecipe(new NamespacedKey(this, "lease"), Items.create(Items.Kind.LEASE));
        lease.addIngredient(Material.PAPER);
        lease.addIngredient(new RecipeChoice.MaterialChoice(org.bukkit.Tag.BEDS));
        lease.addIngredient(Material.EMERALD_BLOCK);
        addRecipe(lease);

        // Fight Contract: paper + netherite ingot + nether star (endgame on purpose)
        ShapelessRecipe contract = new ShapelessRecipe(new NamespacedKey(this, "fight_contract"), Items.create(Items.Kind.FIGHT_CONTRACT));
        contract.addIngredient(Material.PAPER);
        contract.addIngredient(Material.NETHERITE_INGOT);
        contract.addIngredient(Material.NETHER_STAR);
        addRecipe(contract);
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
