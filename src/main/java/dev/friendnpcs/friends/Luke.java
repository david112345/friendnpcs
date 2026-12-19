package dev.friendnpcs.friends;

import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.Items;
import dev.friendnpcs.NpcBody;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Luke never gets up. He sits at his setup and grinds XP bottles for whoever comes by.
 *  - Right-click: collect the XP bottles he's banked.
 *  - Give Gamer Fuel: he grinds 4x faster for 10 minutes.
 *  - Give food: friendship (he forgets to eat).
 *  - Sneak + right-click with diamonds: buy a "carry" (Strength/Speed/Resistance) once you're friends.
 *  - Big reward: Luke's Gamer Headset (Night Vision while worn).
 */
public final class Luke extends Friend {

    private float homeYaw;
    private int secondsTowardBottle;

    public Luke(FriendNPCsPlugin plugin) {
        super(plugin, "luke", NamedTextColor.AQUA);
    }

    @Override
    protected NpcBody createBody(Location home) {
        homeYaw = home.getYaw();
        return NpcBody.sitter(home, cfg().getDouble("sit-y-offset", 0.0), id, nameComponent(), skin());
    }

    private int bank() {
        return data().getInt("luke.bank", 0);
    }

    private long boostUntil() {
        return data().getLong("luke.boost-until", 0);
    }

    @Override
    protected void secondTick() {
        boolean boosted = System.currentTimeMillis() < boostUntil();
        int every = boosted ? cfg().getInt("boosted-xp-bottle-every-seconds", 30)
                : cfg().getInt("xp-bottle-every-seconds", 120);
        int cap = cfg().getInt("max-banked-bottles", 16);
        if (bank() < cap && ++secondsTowardBottle >= every) {
            secondsTowardBottle = 0;
            data().set("luke.bank", bank() + 1);
        }

        // He's playing: face the monitor, glance at people who get close.
        Player near = nearestPlayer(4);
        if (near != null) body.face(near.getLocation());
        else body.faceYaw(homeYaw);

        // Button mashing.
        if (rng().nextInt(3) == 0) body.swingArm();
        if (boosted && rng().nextInt(4) == 0) {
            Location l = body.location().add(0, 1.6, 0);
            l.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, l, 4, 0.3, 0.2, 0.3, 0.05);
        }
    }

    @Override
    protected void onInteract(Player p, ItemStack hand, boolean sneaking) {
        if (Items.is(hand, Items.Kind.GAMER_FUEL)) {
            hand.setAmount(hand.getAmount() - 1);
            int secs = cfg().getInt("energy-drink-boost-seconds", 600);
            long base = Math.max(System.currentTimeMillis(), boostUntil());
            data().set("luke.boost-until", base + secs * 1000L);
            body.location().getWorld().playSound(body.location(), Sound.ENTITY_GENERIC_DRINK, 1f, 1f);
            say(pick(lines("drink-lines")));
            gainFriendship(p, 5, "luke-drink", 60_000);
            return;
        }

        if (hand.getType().isEdible() && Items.kindOf(hand) == null) {
            hand.setAmount(hand.getAmount() - 1);
            body.location().getWorld().playSound(body.location(), Sound.ENTITY_GENERIC_EAT, 1f, 1f);
            sayTo(p, pick(lines("food-lines")));
            gainFriendship(p, 3, "luke-food", 120_000);
            return;
        }

        if (!sneaking && openDialogue(p)) return;
        collect(p);
    }

    @Override
    public Map<String, String> placeholders(Player p) {
        Map<String, String> m = super.placeholders(p);
        m.put("bank", String.valueOf(bank()));
        m.put("carry_cost", String.valueOf(cfg().getInt("carry-cost-diamonds", 3)));
        return m;
    }

    @Override
    public boolean dialogueCondition(Player p, String c) {
        if (c.equals("boosted")) return System.currentTimeMillis() < boostUntil();
        if (c.equals("!boosted")) return System.currentTimeMillis() >= boostUntil();
        return super.dialogueCondition(p, c);
    }

    @Override
    public void dialogueAction(Player p, String action) {
        switch (action) {
            case "collect" -> collect(p);
            case "carry" -> tryCarry(p);
            default -> super.dialogueAction(p, action);
        }
    }

    private void collect(Player p) {
        int bank = bank();
        if (bank <= 0) {
            boolean boosted = System.currentTimeMillis() < boostUntil();
            sayTo(p, pick(lines(boosted ? "greet-lines" : "empty-lines")));
            showFriendship(p);
            return;
        }
        data().set("luke.bank", 0);
        give(p, new ItemStack(Material.EXPERIENCE_BOTTLE, bank));
        sayTo(p, pick(lines("collect-lines")) + " (" + bank + " XP bottles)");
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
        showFriendship(p);
    }

    private void tryCarry(Player p) {
        int need = cfg().getInt("carry-friendship-needed", 40);
        int cost = cfg().getInt("carry-cost-diamonds", 3);
        int f = data().friendship(p.getUniqueId(), id);
        if (f < need) {
            sayTo(p, "I don't carry randoms. (friendship " + f + "/" + need + ")");
            return;
        }
        if (countPlain(p.getInventory(), Material.DIAMOND) < cost) {
            sayTo(p, "carries are " + cost + " diamonds. I don't do this for free.");
            return;
        }
        removePlain(p.getInventory(), Material.DIAMOND, cost);
        int ticks = cfg().getInt("carry-seconds", 180) * 20;
        p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, ticks, 1));
        p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, ticks, 1));
        p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, ticks, 0));
        say("fine. I'll carry you. try not to die.");
        p.sendMessage(Component.text("Luke is carrying you.", NamedTextColor.AQUA));
    }

    @Override
    protected Items.Kind token() {
        return Items.Kind.CONTROLLER;
    }

    @Override
    protected String carKeyLine() {
        return "ugh. fine. here are the CR-V keys. don't touch my seat settings. or the RGB.";
    }

    @Override
    protected void giveBigReward(Player p) {
        give(p, Items.create(Items.Kind.GAMER_HEADSET));
        say("here. my old headset. you've earned it. don't touch the mic settings.");
    }

    @Override
    protected List<ItemStack> knockoutLoot() {
        List<ItemStack> l = new ArrayList<>();
        l.add(chance(0.35, Items.create(Items.Kind.CONTROLLER)));
        l.add(some(Material.REDSTONE, 2, 6));
        l.add(some(Material.EXPERIENCE_BOTTLE, 1, 3));
        l.add(chance(0.20, Items.create(Items.Kind.GAMER_FUEL)));
        return l;
    }
}
