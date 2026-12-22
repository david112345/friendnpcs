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
    private SkinPack skinPack;
    private ModVote vote;
    private boolean running;
    private Cars cars;
    private Houses houses;
    private Bosses bosses;
    private Progress progress;
    private Retaliation retaliation;
    private HoneyKeeper honey;
    private JackedPig jackedPig;
    private SteroidSystem steroids;
    private Tips tips;
    private GhostCurse ghost;
    private Guide guide;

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

    private DeathVault deaths;

    public Retaliation retaliation() {
        return retaliation;
    }

    Tips tips() {
        return tips;
    }

    Guide guide() {
        return guide;
    }

    public GhostCurse ghost() {
        return ghost;
    }

    public HoneyKeeper honey() {
        return honey;
    }

    public JackedPig jackedPig() {
        return jackedPig;
    }

    public SteroidSystem steroids() {
        return steroids;
    }

    public Houses houses() {
        return houses;
    }

    Progress progress() {
        return progress;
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
        deaths = new DeathVault(this);
        getServer().getPluginManager().registerEvents(deaths, this);
        FriendsCommand cmd = new FriendsCommand(this);
        var pc = getCommand("friends");
        if (pc != null) {
            pc.setExecutor(cmd);
            pc.setTabCompleter(cmd);
        }

        HomeCommand home = new HomeCommand(this);
        getServer().getPluginManager().registerEvents(home, this);
        for (String name : List.of("home", "sethome")) {
            var hc = getCommand(name);
            if (hc != null) {
                hc.setExecutor(home);
                hc.setTabCompleter(home);
            }
        }

        if (isOff()) {
            removeOurEntities();
            getLogger().info("FriendNPCs is switched off (voted off). /friends vote on, or /friends enable as op.");
            return;
        }
        startFeatures();
        getLogger().info("Your friends are out there somewhere. /friends shows hints.");
    }

    @Override
    public void onDisable() {
        if (running) stopFeatures();
        if (data != null) data.save();
    }

    // ---------------------------------------------------------------- on / off

    DeathVault deaths() {
        return deaths;
    }

    public ModVote vote() {
        return vote;
    }

    /** True when players have voted the whole plugin off. */
    public boolean isOff() {
        return data != null && data.getInt("mods-off", 0) == 1;
    }

    /**
     * True while a player's somewhere they can't just leave, or be dropped in on: fights, finishers, card tables, hell, the example
     * house. FairTP calls this by name, so keep it public.
     */
    public boolean isBusy(Player p) {
        return TableSafety.playing(p.getUniqueId()) || HousePreview.active(p.getUniqueId())
                || bosses != null && bosses.inFight(p)
                || retaliation != null && retaliation.finishers().busy(p.getUniqueId());
    }

    /** True while the friends, cars etc. are running. */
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
        // save friendship and everything else every minute, so a crash or a killed VM loses nothing much
        getServer().getScheduler().runTaskTimer(this, () -> { if (data != null) data.save(); }, 1200L, 1200L);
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
        getServer().getPluginManager().registerEvents(CashTable.listener(), this);
        getServer().getPluginManager().registerEvents(TableScene.listener(), this);
        getServer().getPluginManager().registerEvents(new TableSafety(this), this);
        getServer().getPluginManager().registerEvents(LifeGame.listener(), this);
        getServer().getPluginManager().registerEvents(HousePreview.listener(), this);
        for (org.bukkit.entity.Player online : getServer().getOnlinePlayers()) TableScene.restoreHands(this, online); // after a reload
        getServer().getPluginManager().registerEvents(new ArmorGuard(this), this);
        getServer().getPluginManager().registerEvents(new BuildGuard(), this);
        retaliation = new Retaliation(this);
        getServer().getPluginManager().registerEvents(retaliation, this);
        getServer().getPluginManager().registerEvents(retaliation.finishers(), this);
        getServer().getPluginManager().registerEvents(new Replant(this), this);
        getServer().getPluginManager().registerEvents(new OverBook(), this);
        ghost = new GhostCurse(this);
        getServer().getPluginManager().registerEvents(ghost, this);
        houses = new Houses(this);
        getServer().getPluginManager().registerEvents(houses, this);
        cars = new Cars(this);
        getServer().getPluginManager().registerEvents(cars, this);
        progress = new Progress(this);
        getServer().getPluginManager().registerEvents(progress, this);
        bosses = new Bosses(this);
        getServer().getPluginManager().registerEvents(bosses, this);
        guide = new Guide(this);
        getServer().getPluginManager().registerEvents(guide, this);
        guide.cleanupAll();
        var guideCmd = getCommand("guide");
        if (guideCmd != null) guideCmd.setExecutor((sender, c, l, a) -> {
            if (!(sender instanceof Player gp)) {
                sender.sendMessage(Component.text("Only players can read The Book of Friends.", NamedTextColor.GRAY));
                return true;
            }
            if (!running() || !getConfig().getBoolean("guide-book", true)) {
                gp.sendMessage(Component.text("The guide is switched off.", NamedTextColor.GRAY));
                return true;
            }
            guide.open(gp);
            return true;
        });
        honey = new HoneyKeeper(this);
        getServer().getPluginManager().registerEvents(honey, this);
        steroids = new SteroidSystem(this);
        getServer().getPluginManager().registerEvents(steroids, this);
        jackedPig = new JackedPig(this);
        getServer().getPluginManager().registerEvents(jackedPig, this);
        tips = new Tips(this);
        getServer().getPluginManager().registerEvents(tips, this);

        progress.start();
        Bukkit.getScheduler().runTaskTimer(this, friends::tick, 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, cars::tick, 20L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, bosses::tick, 20L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, this::headsetTick, 40L, 40L);
        Bukkit.getScheduler().runTaskTimer(this, honey::tick, 40L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, jackedPig::tick, 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, steroids::tick, 40L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, ghost::tick, 10L, 10L);
        Bukkit.getScheduler().runTaskTimer(this, tips::tick, 400L, 400L);
        Bukkit.getScheduler().runTaskTimer(this, tips::checkNetherite, 100L, 40L);
        Bukkit.getScheduler().runTaskTimer(this, houses::autoTick, 200L, 40L);
        Bukkit.getScheduler().runTaskTimer(this, houses::tick, 600L, 20L * 60 * getConfig().getLong("houses.check-minutes", 5));
    }

    private void stopFeatures() {
        running = false;
        dev.friendnpcs.intro.Scene.stopAll();
        Poker.stopAll();
        CashTable.stopAll();
        LifeGame.stopAll();
        HousePreview.stopAll();
        if (retaliation != null) retaliation.stopAll();
        TempBuild.undoAll();
        if (bosses != null) bosses.stopAll();
        if (ghost != null) ghost.stopAll();
        if (steroids != null) steroids.stopAll();
        if (skinPack != null) skinPack.stop();
        if (cars != null) cars.despawn();
        if (friends != null) friends.despawnAll();
        if (honey != null) honey.despawn();
        if (jackedPig != null) jackedPig.despawn();
        data.save();
        Bukkit.getScheduler().cancelTasks(this);
        HandlerList.unregisterAll(this);
        if (isEnabled()) { // not while shutting down
            getServer().getPluginManager().registerEvents(vote, this);
            getServer().getPluginManager().registerEvents(deaths, this);
        }
        Bukkit.removeRecipe(new NamespacedKey(this, "gamer_fuel"));
        Bukkit.removeRecipe(new NamespacedKey(this, "group_chat"));
        Bukkit.removeRecipe(new NamespacedKey(this, "lease"));
        Bukkit.removeRecipe(new NamespacedKey(this, "fight_contract"));
        Bukkit.removeRecipe(new NamespacedKey(this, SteroidSystem.TONIC_RECIPE_NAME));
        removeOurEntities();
    }

    /** Removes every entity the plugin made (friends, intro actors, cars) from loaded chunks. */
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

        // Boar's Iron Tonic: endgame permanent slight strength boost (requires blueprint from Jacked Pig)
        ShapelessRecipe tonic = new ShapelessRecipe(new NamespacedKey(this, SteroidSystem.TONIC_RECIPE_NAME), Items.create(Items.Kind.BOARS_TONIC));
        tonic.addIngredient(2, Material.DIAMOND_BLOCK);
        tonic.addIngredient(Material.NETHER_STAR);
        tonic.addIngredient(Material.NETHERITE_INGOT);
        tonic.addIngredient(2, Material.GOLDEN_APPLE);
        tonic.addIngredient(Material.BLAZE_ROD);
        tonic.addIngredient(Material.GHAST_TEAR);
        tonic.addIngredient(Material.COOKED_PORKCHOP);
        addRecipe(tonic);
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
