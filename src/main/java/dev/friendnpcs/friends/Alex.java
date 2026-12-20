package dev.friendnpcs.friends;

import dev.friendnpcs.Casino;
import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.Items;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Mule;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Alex: gambling, Zyn and snus, and a brand-new Civic he keeps modding.
 *  - Right-click: open Alex's Casino (slots for emeralds, buy tins of Zyn).
 *  - Give the Civic part he's asking for: Civic Key + emeralds + friendship.
 *  - Give a tin of Zyn: big friendship + a free spin.
 *  - Sneak + right-click: what the Civic needs right now.
 *  - Big reward: "Alex's Civic", a tamed mule with a chest. Reliable. Gets you there.
 */
public final class Alex extends WalkingFriend {

    private final Set<UUID> freeSpins = new HashSet<>();

    public Alex(FriendNPCsPlugin plugin) {
        super(plugin, "alex", NamedTextColor.GREEN);
    }

    public Request civicRequest() {
        Request r = Request.parse(data().getString("alex.request", null));
        if (r == null) r = newRequest();
        return r;
    }

    private Request newRequest() {
        Request r = Request.parse(pick(lines("civic-requests")));
        if (r == null) r = new Request(Material.IRON_INGOT, 8, "the Civic needs a new exhaust");
        data().set("alex.request", r.serialize());
        return r;
    }

    public boolean consumeFreeSpin(Player p) {
        return freeSpins.remove(p.getUniqueId());
    }

    public boolean hasFreeSpin(Player p) {
        return freeSpins.contains(p.getUniqueId());
    }

    @Override
    protected void onInteract(Player p, ItemStack hand, boolean sneaking) {
        pause(8000);
        if (dev.friendnpcs.Poker.seated(p)) {
            dev.friendnpcs.Poker.reopen(p);
            return;
        }

        if (Items.is(hand, Items.Kind.MANGO_POD)) {
            hand.setAmount(hand.getAmount() - 1);
            say(pick(lines("pod-gift-lines")));
            freeSpins.add(p.getUniqueId());
            body.location().getWorld().spawnParticle(Particle.CLOUD, body.location().add(0, 1.7, 0), 12, 0.2, 0.1, 0.2, 0.02);
            gainFriendship(p, 8, "alex-pod", 60_000);
            return;
        }

        Request req = civicRequest();
        if (hand.getType() == req.material() && Items.kindOf(hand) == null) {
            if (countPlain(p.getInventory(), req.material()) < req.amount()) {
                sayTo(p, "I need " + req.itemName() + ", not a sample size");
                return;
            }
            removePlain(p.getInventory(), req.material(), req.amount());
            say(pick(lines("civic-done-lines")));
            give(p, Items.create(Items.Kind.CIVIC_KEY), new ItemStack(Material.EMERALD, rng().nextInt(2, 6)));
            data().addFriendship(p.getUniqueId(), id, 10);
            showFriendship(p);
            hearts();
            newRequest();
            return;
        }

        if (!sneaking && openDialogue(p)) return;
        Casino.open(p, this);
    }

    @Override
    public Map<String, String> placeholders(Player p) {
        Map<String, String> m = super.placeholders(p);
        Request r = civicRequest();
        m.put("civic_problem", r.text());
        m.put("civic_part", r.itemName());
        m.put("pod_cost", String.valueOf(podCost()));
        return m;
    }

    @Override
    public void dialogueAction(Player p, String action) {
        switch (action) {
            case "casino" -> Casino.open(p, this);
            case "civic" -> {
                Request r = civicRequest();
                sayTo(p, r.text() + ". bring me " + r.itemName() + " (just hand it to me)");
            }
            case "free_spin" -> freeSpins.add(p.getUniqueId());
            default -> super.dialogueAction(p, action);
        }
    }

    /** Called by the casino after each spin. */
    public void reactToSpin(Player p, int payout, int bet, boolean jackpot) {
        if (jackpot) {
            say(pick(lines("jackpot-lines")));
            give(p, Items.create(Items.Kind.CIVIC_KEY));
        } else if (payout > bet) {
            if (rng().nextInt(2) == 0) sayTo(p, pick(lines("win-lines")));
        } else if (payout == 0) {
            if (rng().nextInt(3) == 0) sayTo(p, pick(lines("lose-lines")));
        }
        // Being his gambling buddy counts for something.
        gainFriendship(p, 1, "alex-spin", 30_000);
    }

    public int podCost() {
        return cfg().getInt("pod-cost-emeralds", 2);
    }

    @Override
    protected Items.Kind token() {
        return Items.Kind.CIVIC_KEY;
    }

    @Override
    protected void giveBigReward(Player p) {
        Mule civic = p.getWorld().spawn(p.getLocation(), Mule.class, m -> {
            m.customName(Component.text("Alex's Civic", NamedTextColor.GREEN));
            m.setCustomNameVisible(true);
            m.setTamed(true);
            m.setOwner(p);
            m.setAdult();
            m.setCarryingChest(true);
            m.getInventory().setSaddle(new ItemStack(Material.SADDLE));
            var hp = m.getAttribute(Attribute.MAX_HEALTH);
            if (hp != null) hp.setBaseValue(30);
            m.setHealth(30);
            var speed = m.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) speed.setBaseValue(0.28);
            m.setJumpStrength(0.6);
        });
        civic.getWorld().playSound(civic.getLocation(), Sound.ENTITY_DONKEY_AMBIENT, 1f, 1f);
        say("she's yours. brand new, 200 miles on her. if you curb the wheels I'm taking her back.");
    }

    @Override
    protected List<ItemStack> knockoutLoot() {
        List<ItemStack> l = new ArrayList<>();
        l.add(chance(0.25, Items.create(Items.Kind.CIVIC_KEY)));
        l.add(some(Material.EMERALD, 1, 3));
        l.add(some(Material.GOLD_NUGGET, 2, 5));
        l.add(chance(0.5, Items.create(Items.Kind.MANGO_POD)));
        return l;
    }
}
