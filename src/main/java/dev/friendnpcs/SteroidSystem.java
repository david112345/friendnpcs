package dev.friendnpcs;

import dev.friendnpcs.friends.Friend;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Display;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Manages the permanent Boar's Iron Tonic (and its gated crafting blueprint),
 * Anabolic Steroids cycles (7 MC days of bulk/buffs), the 2-day PCT crash, and
 * the whimsical pharmacokinetics-lecturing PCT Demon visit.
 */
public final class SteroidSystem implements Listener {

    static final String TONIC_RECIPE_NAME = "boars_iron_tonic";
    private static final TextColor DEMON_COLOR = TextColor.color(0xE85DFF);
    private static final TextColor BOAR_PINK = TextColor.color(0xFF6B8B);
    private static final Color ROID_COLOR = Color.fromRGB(0xFF3366);
    private static final Color[] CONFETTI = {
            Color.fromRGB(0xFF55AA), Color.fromRGB(0x55EEFF),
            Color.fromRGB(0xFFEE55), Color.fromRGB(0xAA66FF),
            Color.fromRGB(0x66FF99)
    };

    private final FriendNPCsPlugin plugin;
    final NamespacedKey tonicRecipeKey;
    private final NamespacedKey tonicDmgKey;
    private final NamespacedKey steroidScaleKey;
    private final NamespacedKey steroidHpKey;
    private final NamespacedKey pctScaleKey;
    private final Map<UUID, PctShow> shows = new HashMap<>();
    private int tickCount;

    SteroidSystem(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
        this.tonicRecipeKey = new NamespacedKey(plugin, TONIC_RECIPE_NAME);
        this.tonicDmgKey = new NamespacedKey(plugin, "boars_iron_strength");
        this.steroidScaleKey = new NamespacedKey(plugin, "steroid_scale");
        this.steroidHpKey = new NamespacedKey(plugin, "steroid_hp");
        this.pctScaleKey = new NamespacedKey(plugin, "pct_scale");
    }

    // ---------------------------------------------------------------- recipe & tonic

    boolean hasLearnedRecipe(Player p) {
        if (p == null) return false;
        return plugin.data().getInt("pig.recipe." + p.getUniqueId(), 0) == 1
                || Friend.countItems(p.getInventory(), Items.Kind.STRENGTH_RECIPE) > 0;
    }

    void unlockRecipe(Player p, boolean announce) {
        if (p == null) return;
        UUID id = p.getUniqueId();
        boolean first = plugin.data().getInt("pig.recipe." + id, 0) == 0;
        if (first) {
            plugin.data().set("pig.recipe." + id, 1);
            plugin.data().save();
        }
        p.discoverRecipe(tonicRecipeKey);
        if (announce) {
            p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.3f);
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.3f);
            p.sendMessage(Component.text(
                    (first ? "You memorize the Boar's Iron Tonic blueprint. " : "Blueprint recalled. ")
                            + "Shapeless: 2x Diamond Block, 1x Nether Star, 1x Netherite Ingot, "
                            + "2x Golden Apple, 1x Blaze Rod, 1x Ghast Tear, 1x Cooked Porkchop.",
                    BOAR_PINK));
        }
    }

    @EventHandler
    public void onUseRecipe(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!Items.is(e.getItem(), Items.Kind.STRENGTH_RECIPE)) return;
        e.setCancelled(true);
        unlockRecipe(e.getPlayer(), true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickupRecipe(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (!Items.is(e.getItem().getItemStack(), Items.Kind.STRENGTH_RECIPE)) return;
        unlockRecipe(p, false);
    }

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent e) {
        Recipe r = e.getRecipe();
        if (!(r instanceof org.bukkit.Keyed k) || !k.getKey().equals(tonicRecipeKey)) return;
        boolean allowed = false;
        for (HumanEntity viewer : e.getViewers()) {
            if (viewer instanceof Player p && hasLearnedRecipe(p)) {
                allowed = true;
                break;
            }
        }
        if (!allowed) {
            e.getInventory().setResult(null);
            for (HumanEntity viewer : e.getViewers()) {
                if (viewer instanceof Player p) {
                    p.sendActionBar(Component.text("Only those who've studied the Boar's Blueprint know this brew.", NamedTextColor.GRAY));
                }
            }
        }
    }

    // ---------------------------------------------------------------- consuming items

    private long steroidDurationMs() {
        double days = plugin.getConfig().getDouble("jacked-pig.steroid-days", 7.0);
        double dayMin = plugin.getConfig().getDouble("jacked-pig.day-minutes", 20.0);
        return Math.max(10_000L, Math.round(days * dayMin * 60_000.0));
    }

    private long pctDurationMs() {
        double days = plugin.getConfig().getDouble("jacked-pig.pct-days", 2.0);
        double dayMin = plugin.getConfig().getDouble("jacked-pig.day-minutes", 20.0);
        return Math.max(10_000L, Math.round(days * dayMin * 60_000.0));
    }

    @EventHandler(ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        ItemStack item = e.getItem();
        if (Items.is(item, Items.Kind.BOARS_TONIC)) {
            if (plugin.data().getInt("pig.tonic." + id, 0) == 1) {
                e.setCancelled(true);
                p.sendMessage(Component.text("The Boar's Iron already flows in your veins.", NamedTextColor.GRAY));
                return;
            }
            plugin.data().set("pig.tonic." + id, 1);
            plugin.data().save();
            double bonus = plugin.getConfig().getDouble("jacked-pig.tonic-bonus-damage", 2.0);
            applyTonic(p);
            Location l = p.getLocation().add(0, 1.1, 0);
            p.getWorld().spawnParticle(Particle.FLAME, l, 24, 0.4, 0.5, 0.4, 0.05);
            p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, l, 30, 0.5, 0.6, 0.5, 0.25);
            p.playSound(l, Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.85f);
            p.playSound(l, Sound.ENTITY_PIGLIN_CELEBRATE, 1f, 0.8f);
            p.sendMessage(Component.text("Iron warms your blood. Your blows strike truer forevermore. (+" + bonus + " Attack Damage)", BOAR_PINK));
            return;
        }
        if (Items.is(item, Items.Kind.STEROIDS)) {
            DataStore d = plugin.data();
            long prevRoid = d.getLong("pig.steroid.rem." + id, 0L);
            long prevPct = d.getLong("pig.pct.rem." + id, 0L);
            int blasts = d.getInt("pig.blasts." + id, 0) + 1;
            d.set("pig.blasts." + id, blasts);
            long cycleMs = steroidDurationMs();
            if (prevPct > 0L) {
                stopShow(id);
                d.set("pig.pct.rem." + id, 0L);
                p.sendMessage(Component.text("Back on the gear mid-crash? The PCT Demon scribbles furiously...", DEMON_COLOR));
            } else if (prevRoid > 0L) {
                p.sendMessage(Component.text("Blast and cruise... the PCT Demon takes careful notes.", DEMON_COLOR));
            }
            d.set("pig.steroid.rem." + id, cycleMs);
            d.save();
            removePctModifiers(p);
            applySteroidState(p);
            Location l = p.getLocation().add(0, 1.1, 0);
            p.getWorld().spawnParticle(Particle.DUST, l, 30, 0.5, 0.7, 0.5, 0, new Particle.DustOptions(ROID_COLOR, 1.5f));
            p.getWorld().spawnParticle(Particle.CLOUD, l, 16, 0.4, 0.5, 0.4, 0.04);
            p.playSound(l, Sound.ENTITY_RAVAGER_ROAR, 0.75f, 1.2f);
            p.playSound(l, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.3f);
            double days = plugin.getConfig().getDouble("jacked-pig.steroid-days", 7.0);
            String dayWord = days == Math.rint(days) ? String.valueOf((int) days) : String.valueOf(days);
            p.sendMessage(Component.text("Vein-fire surges through you \u2014 broad of shoulder, heavy of hand. "
                    + dayWord + " days until the reckoning.", TextColor.color(0xFF3366)));
            return;
        }
        if (item.getType() == Material.MILK_BUCKET) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Player pl = Bukkit.getPlayer(id);
                if (pl == null || !pl.isOnline()) return;
                if (plugin.data().getLong("pig.steroid.rem." + id, 0L) > 0L) {
                    applySteroidState(pl);
                } else if (plugin.data().getLong("pig.pct.rem." + id, 0L) > 0L) {
                    applyPctState(pl);
                    pl.sendActionBar(Component.text("No mortal draught restarts a sleepy pituitary.", DEMON_COLOR));
                }
            }, 1L);
        }
    }

    // ---------------------------------------------------------------- modifiers

    private void applyTonic(Player p) {
        if (plugin.data().getInt("pig.tonic." + p.getUniqueId(), 0) != 1) return;
        double bonus = plugin.getConfig().getDouble("jacked-pig.tonic-bonus-damage", 2.0);
        setTransient(p, Attribute.ATTACK_DAMAGE, tonicDmgKey, bonus);
    }

    private void applySteroidState(Player p) {
        double scaleBonus = plugin.getConfig().getDouble("jacked-pig.steroid-scale-bonus", 0.11);
        setTransient(p, Attribute.SCALE, steroidScaleKey, scaleBonus);
        setTransient(p, Attribute.MAX_HEALTH, steroidHpKey, 4.0);
        applyAmbientEffect(p, PotionEffectType.STRENGTH, 70, 0);
        applyAmbientEffect(p, PotionEffectType.RESISTANCE, 70, 0);
    }

    private void removeSteroidModifiers(Player p) {
        removeModifier(p, Attribute.SCALE, steroidScaleKey);
        AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
        if (hp != null) {
            hp.removeModifier(steroidHpKey);
            if (!p.isDead() && p.getHealth() > hp.getValue()) p.setHealth(Math.max(1.0, hp.getValue()));
        }
    }

    private void applyPctState(Player p) {
        setTransient(p, Attribute.SCALE, pctScaleKey, -0.08);
        applyAmbientEffect(p, PotionEffectType.WEAKNESS, 70, 0);
        applyAmbientEffect(p, PotionEffectType.MINING_FATIGUE, 70, 0);
        applyAmbientEffect(p, PotionEffectType.SLOWNESS, 70, 0);
    }

    private void removePctModifiers(Player p) {
        removeModifier(p, Attribute.SCALE, pctScaleKey);
    }

    private static void setTransient(Player p, Attribute attrType, NamespacedKey key, double value) {
        AttributeInstance attr = p.getAttribute(attrType);
        if (attr == null) return;
        attr.removeModifier(key);
        attr.addTransientModifier(new AttributeModifier(key, value, AttributeModifier.Operation.ADD_NUMBER));
    }

    private static void removeModifier(Player p, Attribute attrType, NamespacedKey key) {
        AttributeInstance attr = p.getAttribute(attrType);
        if (attr != null) attr.removeModifier(key);
    }

    private static void applyAmbientEffect(Player p, PotionEffectType type, int duration, int amplifier) {
        PotionEffect existing = p.getPotionEffect(type);
        if (existing != null && existing.getAmplifier() > amplifier) return;
        p.addPotionEffect(new PotionEffect(type, duration, amplifier, true, false, true));
    }

    // ---------------------------------------------------------------- tick loop

    void tick() {
        tickCount++;
        DataStore d = plugin.data();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            applyTonic(p);
            long roid = d.getLong("pig.steroid.rem." + id, 0L);
            if (roid > 0L) {
                long next = roid - 1000L;
                if (next <= 0L) {
                    d.set("pig.steroid.rem." + id, 0L);
                    d.save();
                    visitPctDemon(p);
                } else {
                    d.set("pig.steroid.rem." + id, next);
                    applySteroidState(p);
                    if (!p.isDead()) {
                        Location l = p.getLocation();
                        p.getWorld().spawnParticle(Particle.DUST, l.clone().add(0, 1.35, 0), 2, 0.42, 0.25, 0.42, 0,
                                new Particle.DustOptions(ROID_COLOR, 0.9f));
                        if (tickCount % 3 == 0) {
                            p.getWorld().spawnParticle(Particle.CLOUD, l.clone().add(0, 1.55, 0), 1, 0.38, 0.15, 0.38, 0.01);
                        }
                    }
                }
                continue;
            }
            long pct = d.getLong("pig.pct.rem." + id, 0L);
            if (pct > 0L) {
                long next = pct - 1000L;
                if (next <= 0L) {
                    d.set("pig.pct.rem." + id, 0L);
                    d.save();
                    removePctModifiers(p);
                    p.removePotionEffect(PotionEffectType.WEAKNESS);
                    p.removePotionEffect(PotionEffectType.MINING_FATIGUE);
                    p.removePotionEffect(PotionEffectType.SLOWNESS);
                    if (p.isOnline()) {
                        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 1.3f);
                        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.3f);
                        p.sendMessage(Component.text("Your natural rhythm stirs awake; the PCT Demon's chill fades.", NamedTextColor.GREEN));
                    }
                } else {
                    d.set("pig.pct.rem." + id, next);
                    applyPctState(p);
                    if (tickCount % 8 == 0 && p.getOpenInventory().getType() == org.bukkit.event.inventory.InventoryType.CRAFTING) {
                        p.sendActionBar(Component.text("PCT crash \u2022 " + GhostCurse.formatTime((next + 999L) / 1000L)
                                + " \u2022 HPG axis recovering", DEMON_COLOR));
                    }
                }
            }
        }
        if (tickCount % 30 == 0) d.save();
    }

    // ---------------------------------------------------------------- PCT Demon show

    void visitPctDemon(Player p) {
        if (p == null || !p.isOnline()) return;
        UUID id = p.getUniqueId();
        removeSteroidModifiers(p);
        p.removePotionEffect(PotionEffectType.STRENGTH);
        p.removePotionEffect(PotionEffectType.RESISTANCE);
        plugin.data().set("pig.steroid.rem." + id, 0L);
        plugin.data().set("pig.pct.rem." + id, pctDurationMs());
        plugin.data().save();
        stopShow(id);
        PctShow show = new PctShow(id);
        shows.put(id, show);
        show.start(p);
    }

    private final class PctShow {
        final UUID pid;
        Mannequin demon;
        final List<ItemDisplay> props = new ArrayList<>();
        final List<ItemDisplay> spheres = new ArrayList<>();
        BukkitTask task;
        int t;
        boolean ended;

        PctShow(UUID pid) {
            this.pid = pid;
        }

        void start(Player p) {
            World w = p.getWorld();
            Location start = around(p, 2.8, 0.0, 1.3);
            demon = w.spawn(start, Mannequin.class, m -> {
                NpcBody.markOwned(m, "summon:pct:" + pid);
                m.customName(Component.text("PCT Demon", DEMON_COLOR).decorate(TextDecoration.BOLD));
                m.setCustomNameVisible(true);
                m.setDescription(null);
                m.setImmovable(true);
                m.setGravity(false);
                m.setInvulnerable(true);
                m.setSilent(true);
                m.setCollidable(false);
                m.setRemoveWhenFarAway(false);
                var prof = NpcBody.Skin.of(null, "pctdemon").profile();
                if (prof != null) m.setProfile(prof);
                AttributeInstance sc = m.getAttribute(Attribute.SCALE);
                if (sc != null) sc.setBaseValue(0.75);
            });
            Material[] propMats = {Material.BREWING_STAND, Material.GLASS_BOTTLE, Material.PAPER};
            for (Material mat : propMats) {
                ItemDisplay d = w.spawn(start, ItemDisplay.class, e -> {
                    NpcBody.markOwned(e, "summon:pct:" + pid);
                    e.setItemStack(new ItemStack(mat));
                    e.setBillboard(Display.Billboard.CENTER);
                    e.setTeleportDuration(2);
                    e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                            new Vector3f(0.45f, 0.45f, 0.45f), new AxisAngle4f()));
                });
                props.add(d);
            }
            // Beat 1 (t=0): Grand entrance
            w.spawnParticle(Particle.FIREWORK, start.clone().add(0, 0.7, 0), 30, 0.5, 0.5, 0.5, 0.12);
            w.spawnParticle(Particle.WITCH, start.clone().add(0, 0.6, 0), 25, 0.4, 0.4, 0.4, 0.05);
            p.playSound(p.getLocation(), Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, 1.0f, 1.4f);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1.0f, 1.4f);
            p.showTitle(Title.title(
                    Component.text("THE PCT DEMON", DEMON_COLOR).decorate(TextDecoration.BOLD),
                    Component.text("Time to settle the endocrine ledger!", NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(2600), Duration.ofMillis(600))));
            say(p, "Ta-daaa! Seven glorious days of exogenous anabolics are UP! Time for your Post-Cycle Therapy!");

            task = Bukkit.getScheduler().runTaskTimer(plugin, this::step, 2L, 2L);
        }

        private void step() {
            if (ended) return;
            Player p = Bukkit.getPlayer(pid);
            if (p == null || !p.isOnline() || demon == null || !demon.isValid()) {
                stop();
                return;
            }
            t += 2;
            World w = p.getWorld();
            if (demon.getWorld() != w) {
                stop();
                return;
            }

            // Cheerful pirouetting orbit + figure-8 bobbing around the player
            double rad = t < 230 ? 2.5 : (t < 310 ? 2.2 : 2.6);
            double ang = t * 0.085;
            double bob = 1.25 + Math.sin(t * 0.14) * 0.45 + (t >= 70 && t < 150 ? Math.abs(Math.sin(t * 0.2)) * 0.35 : 0.0);
            Location to = around(p, rad, ang, bob);
            float spinYaw = (float) ((t * 14.0) % 360.0);
            if (t % 20 < 10) {
                double dx = p.getX() - to.getX(), dz = p.getZ() - to.getZ();
                to.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
            } else {
                to.setYaw(spinYaw);
            }
            demon.teleport(to);

            // Orbiting props
            for (int i = 0; i < props.size(); i++) {
                ItemDisplay prop = props.get(i);
                if (!prop.isValid()) continue;
                double pa = -t * 0.14 + i * (Math.PI * 2.0 / props.size());
                Location pl = to.clone().add(Math.cos(pa) * 0.9, 0.75 + Math.sin(t * 0.18 + i) * 0.25, Math.sin(pa) * 0.9);
                prop.teleport(pl);
            }

            // Shrinking spheres juggle during Beat 4 (t = 230..308)
            if (t >= 230 && t <= 310 && !spheres.isEmpty()) {
                float frac = Math.min(1f, (t - 230) / 68f);
                float sz = 0.50f - 0.35f * frac; // 0.50 -> 0.15
                for (int i = 0; i < spheres.size(); i++) {
                    ItemDisplay sp = spheres.get(i);
                    if (!sp.isValid()) continue;
                    double sa = t * 0.22 + i * Math.PI;
                    Location sl = to.clone().add(Math.cos(sa) * 0.65, 1.35 + Math.sin(t * 0.25 + i * Math.PI) * 0.25, Math.sin(sa) * 0.65);
                    sp.teleport(sl);
                    sp.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                            new Vector3f(sz, sz, sz), new AxisAngle4f()));
                }
                if (t % 14 == 0) {
                    float pitch = Math.max(0.55f, 1.6f - frac * 0.95f);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.85f, pitch);
                }
            }

            // Whimsical confetti + playful note-block melody
            if (t % 6 == 0) {
                Color col = CONFETTI[(t / 6) % CONFETTI.length];
                w.spawnParticle(Particle.DUST, to.clone().add(0, 0.8, 0), 5, 0.35, 0.35, 0.35, 0,
                        new Particle.DustOptions(col, 1.15f));
                if (t % 12 == 0) w.spawnParticle(Particle.NOTE, to.clone().add(0, 1.3, 0), 1, 0.3, 0.2, 0.3, 0.2);
                if (t % 18 == 0) w.spawnParticle(Particle.HEART, to.clone().add(0, 1.2, 0), 1, 0.25, 0.2, 0.25, 0);
            }
            playMelody(p, to, t);

            // Narrative pharmacokinetics beats
            if (t == 70) {
                w.spawnParticle(Particle.WITCH, p.getLocation().add(0, 1.2, 0), 22, 0.4, 0.5, 0.4, 0.06);
                p.playSound(p.getLocation(), Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, 0.9f, 1.55f);
                applyAmbientEffect(p, PotionEffectType.WEAKNESS, 120, 0);
                say(p, "First, the pharmacokinetics! That esterified steroid sat in your muscle depot, slowly hydrolyzing into active hormone \u2014 keeping serum levels sky-high all week!");
            } else if (t == 150) {
                w.spawnParticle(Particle.FIREWORK, to.clone().add(0, 0.9, 0), 20, 0.4, 0.4, 0.4, 0.08);
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.7f);
                applyAmbientEffect(p, PotionEffectType.MINING_FATIGUE, 120, 0);
                say(p, "Your hypothalamus and pituitary read that flood via negative feedback and slammed the brakes on GnRH, LH, and FSH! Zero gonadotropin signal!");
            } else if (t == 230) {
                for (int i = 0; i < 2; i++) {
                    ItemDisplay sp = w.spawn(to.clone().add(i == 0 ? -0.6 : 0.6, 1.4, 0), ItemDisplay.class, e -> {
                        NpcBody.markOwned(e, "summon:pct:" + pid);
                        e.setItemStack(new ItemStack(Material.SNOWBALL));
                        e.setBillboard(Display.Billboard.CENTER);
                        e.setTeleportDuration(2);
                        e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                                new Vector3f(0.50f, 0.50f, 0.50f), new AxisAngle4f()));
                    });
                    spheres.add(sp);
                }
                p.playSound(p.getLocation(), Sound.ENTITY_PUFFER_FISH_BLOW_OUT, 1.1f, 1.5f);
                p.playSound(p.getLocation(), Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, 1f, 1.8f);
                applyPctState(p);
                say(p, "Without LH stimulating your Leydig cells \u2014 and with FSH flatlined \u2014 your Sertoli cells and seminiferous tubules went on vacation! Disuse atrophy: THAT'S why your testicles shrank, champ! *giggles*");
            } else if (t == 310) {
                for (ItemDisplay sp : spheres) if (sp.isValid()) sp.remove();
                spheres.clear();
                w.spawnParticle(Particle.FIREWORK, p.getLocation().add(0, 1.2, 0), 30, 0.6, 0.6, 0.6, 0.14);
                p.playSound(p.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1.3f);
                applyAmbientEffect(p, PotionEffectType.HUNGER, 140, 0);
                applyAmbientEffect(p, PotionEffectType.NAUSEA, 100, 0);
                say(p, "Now the terminal half-life finally cleared the ester, your exogenous levels crashed to zero, and your HPG axis is still asleep! Enjoy two whole days of low-T crash while your pituitary wakes back up!");
            } else if (t >= 390) {
                int blasts = plugin.data().getInt("pig.blasts." + pid, 0);
                String extra = blasts > 1 ? " (Cycle #" + blasts + ", by the way \u2014 your pituitary wrote me a strongly worded letter!)" : "";
                say(p, "Toodles! Next time bring some Clomid \u2014 or just eat your veggies! \u2665" + extra);
                w.spawnParticle(Particle.FIREWORK, to.clone().add(0, 0.7, 0), 35, 0.5, 0.5, 0.5, 0.18);
                w.spawnParticle(Particle.HEART, to.clone().add(0, 1.0, 0), 8, 0.4, 0.4, 0.4, 0);
                p.playSound(p.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.9f, 1.5f);
                stop();
            }
        }

        private void playMelody(Player p, Location at, int tick) {
            if (tick % 6 != 0) return;
            int step = (tick / 6) % 16;
            int[] notes = {12, 16, 19, 24, 19, 16, 14, 17, 21, 17, 15, 19, 22, 19, 16, 14};
            int n = notes[step];
            p.playSound(at, Sound.BLOCK_NOTE_BLOCK_XYLOPHONE, 0.55f, ExecutionMusic.pitch(n));
            if (step % 4 == 0) p.playSound(at, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.45f, ExecutionMusic.pitch(n));
            if (step % 8 == 4) p.playSound(at, Sound.BLOCK_NOTE_BLOCK_BELL, 0.4f, ExecutionMusic.pitch(12 + (step / 4)));
        }

        private void say(Player p, String text) {
            p.sendMessage(Component.text("<", NamedTextColor.GRAY)
                    .append(Component.text("PCT Demon", DEMON_COLOR))
                    .append(Component.text("> ", NamedTextColor.GRAY))
                    .append(Component.text(text, NamedTextColor.WHITE)));
        }

        private static Location around(Player p, double dist, double ang, double yOff) {
            Location base = p.getLocation();
            return new Location(base.getWorld(),
                    base.getX() + Math.cos(ang) * dist,
                    base.getY() + yOff,
                    base.getZ() + Math.sin(ang) * dist);
        }

        void stop() {
            if (ended) return;
            ended = true;
            shows.remove(pid);
            if (task != null) {
                task.cancel();
                task = null;
            }
            if (demon != null && demon.isValid()) demon.remove();
            for (ItemDisplay d : props) if (d != null && d.isValid()) d.remove();
            props.clear();
            for (ItemDisplay d : spheres) if (d != null && d.isValid()) d.remove();
            spheres.clear();
        }
    }

    private void stopShow(UUID pid) {
        PctShow s = shows.remove(pid);
        if (s != null) s.stop();
    }

    // ---------------------------------------------------------------- lifecycle / admin

    /** Clears active steroid cycle, PCT crash, and any active PCT Demon (preserves permanent Boar's Iron Tonic). */
    public void clear(Player p) {
        if (p == null) return;
        UUID id = p.getUniqueId();
        stopShow(id);
        plugin.data().set("pig.steroid.rem." + id, 0L);
        plugin.data().set("pig.pct.rem." + id, 0L);
        plugin.data().save();
        removeSteroidModifiers(p);
        removePctModifiers(p);
    }

    void stopAll() {
        for (PctShow s : new ArrayList<>(shows.values())) s.stop();
        shows.clear();
        for (Player p : Bukkit.getOnlinePlayers()) {
            removeModifier(p, Attribute.ATTACK_DAMAGE, tonicDmgKey);
            removeSteroidModifiers(p);
            removePctModifiers(p);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player pl = Bukkit.getPlayer(id);
            if (pl == null || !pl.isOnline()) return;
            applyTonic(pl);
            if (hasLearnedRecipe(pl)) pl.discoverRecipe(tonicRecipeKey);
            if (plugin.data().getLong("pig.steroid.rem." + id, 0L) > 0L) applySteroidState(pl);
            else if (plugin.data().getLong("pig.pct.rem." + id, 0L) > 0L) applyPctState(pl);
        }, 5L);
    }

    @EventHandler
    public void onRespawn(org.bukkit.event.player.PlayerRespawnEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player pl = Bukkit.getPlayer(id);
            if (pl == null || !pl.isOnline()) return;
            applyTonic(pl);
            if (plugin.data().getLong("pig.steroid.rem." + id, 0L) > 0L) applySteroidState(pl);
            else if (plugin.data().getLong("pig.pct.rem." + id, 0L) > 0L) applyPctState(pl);
        }, 2L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        stopShow(e.getPlayer().getUniqueId());
    }
}
