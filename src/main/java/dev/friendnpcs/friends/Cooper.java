package dev.friendnpcs.friends;

import dev.friendnpcs.FriendNPCsPlugin;
import dev.friendnpcs.Items;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cooper: lovable idiot, lives on a farm, always doing chores for his dad.
 *  - Works the farmland around his home: harvests ripe crops (drops them on the ground),
 *    replants, plants empty farmland, and fertilizes growing crops. Put his home on YOUR farm.
 *  - Sometimes eats the harvest, tramples empty farmland, or gets yelled at by his dad.
 *  - Help with his dad's chore (give the item he asks for): Pitchfork + farm goods + friendship.
 *  - Big reward: Dad's Old Hoe (Efficiency V, Fortune III, Unbreaking III, Mending).
 */
public final class Cooper extends WalkingFriend {

    private static final Set<Material> CROPS = EnumSet.of(Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS);
    private static final Material[] PLANTABLE = {Material.WHEAT, Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS};

    private enum Job { HARVEST, PLANT, FERTILIZE, TRAMPLE }

    private Block target;
    private Job job;
    private long jobDeadlineMs;
    private int secondsSinceChore;
    private long ignoreChoresUntilMs;

    public Cooper(FriendNPCsPlugin plugin) {
        super(plugin, "cooper", NamedTextColor.GOLD);
    }

    @Override
    protected double radius() {
        return cfg().getDouble("work-radius", 12);
    }

    // ---------------------------------------------------------------- farm AI

    @Override
    protected void secondTick() {
        if (paused()) {
            super.secondTick();
            return;
        }
        long now = System.currentTimeMillis();

        if (target != null) {
            Location here = body.location();
            Location t = target.getLocation().add(0.5, 0, 0.5);
            if (here.getWorld() == t.getWorld() && here.distanceSquared(t) <= 2.6 * 2.6) {
                body.stop();
                body.face(t);
                body.swingArm();
                doJob();
                target = null;
            } else if (now > jobDeadlineMs) {
                target = null; // couldn't get there, whatever
            } else if (!body.isMoving()) {
                body.moveTo(t, 1.0);
            }
            return;
        }

        if (now >= ignoreChoresUntilMs && ++secondsSinceChore >= cfg().getInt("chore-every-seconds", 8)) {
            secondsSinceChore = 0;
            if (rng().nextDouble() < cfg().getDouble("dad-call-chance", 0.04) && !nearbyPlayers(24).isEmpty()) {
                dadCalls();
                return;
            }
            if (pickJob()) return;
        }
        super.secondTick(); // nothing to do: wander
    }

    private void dadCalls() {
        Component dad = Component.text(cfg().getString("dad-name", "Cooper's Dad"), NamedTextColor.DARK_GREEN);
        Location l = body.location();
        sayAs(dad, l, pick(lines("dad-lines")));
        l.getWorld().playSound(l, Sound.ENTITY_VILLAGER_NO, 1f, 0.6f);
        say(pick(lines("dad-reply-lines")));
        body.moveTo(home, 1.6);
        ignoreChoresUntilMs = System.currentTimeMillis() + 15_000;
    }

    private boolean pickJob() {
        List<Block> ripe = new ArrayList<>(), growing = new ArrayList<>(), empty = new ArrayList<>();
        int r = (int) radius();
        Block center = home.getBlock();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = -3; dy <= 3; dy++) {
                    Block b = center.getRelative(dx, dy, dz);
                    Material m = b.getType();
                    if (CROPS.contains(m) && b.getBlockData() instanceof Ageable a) {
                        if (a.getAge() >= a.getMaximumAge()) ripe.add(b);
                        else growing.add(b);
                    } else if (m == Material.FARMLAND && b.getRelative(0, 1, 0).getType().isAir()) {
                        empty.add(b.getRelative(0, 1, 0));
                    }
                }
            }
        }

        if (!empty.isEmpty() && rng().nextDouble() < cfg().getDouble("trample-chance", 0.05)) {
            return assign(empty.get(rng().nextInt(empty.size())), Job.TRAMPLE);
        }
        if (!ripe.isEmpty() && rng().nextDouble() < 0.7) return assign(ripe.get(rng().nextInt(ripe.size())), Job.HARVEST);
        if (!empty.isEmpty() && rng().nextDouble() < 0.7) return assign(empty.get(rng().nextInt(empty.size())), Job.PLANT);
        if (!growing.isEmpty()) return assign(growing.get(rng().nextInt(growing.size())), Job.FERTILIZE);
        if (!ripe.isEmpty()) return assign(ripe.get(rng().nextInt(ripe.size())), Job.HARVEST);
        return false;
    }

    private boolean assign(Block b, Job j) {
        target = b;
        job = j;
        jobDeadlineMs = System.currentTimeMillis() + 15_000;
        body.moveTo(b.getLocation().add(0.5, 0, 0.5), 1.0);
        return true;
    }

    private void doJob() {
        Block b = target;
        Location center = b.getLocation().add(0.5, 0.5, 0.5);
        switch (job) {
            case HARVEST -> {
                if (!CROPS.contains(b.getType()) || !(b.getBlockData() instanceof Ageable a) || a.getAge() < a.getMaximumAge()) return;
                boolean ate = rng().nextDouble() < cfg().getDouble("eat-crop-chance", 0.10);
                if (!ate) {
                    for (ItemStack drop : b.getDrops()) b.getWorld().dropItemNaturally(center, drop);
                    if (rng().nextInt(4) == 0) say(pick(lines("harvest-lines")));
                } else {
                    b.getWorld().playSound(center, Sound.ENTITY_GENERIC_EAT, 1f, 1f);
                    say(pick(lines("eat-lines")));
                }
                a.setAge(0); // replant
                b.setBlockData(a);
                b.getWorld().playSound(center, Sound.BLOCK_CROP_BREAK, 1f, 1f);
            }
            case PLANT -> {
                if (!b.getType().isAir() || b.getRelative(0, -1, 0).getType() != Material.FARMLAND) return;
                b.setType(PLANTABLE[rng().nextInt(PLANTABLE.length)]);
                b.getWorld().playSound(center, Sound.ITEM_CROP_PLANT, 1f, 1f);
                if (rng().nextInt(5) == 0) say(pick(lines("plant-lines")));
            }
            case FERTILIZE -> {
                if (!(b.getBlockData() instanceof Ageable a) || a.getAge() >= a.getMaximumAge()) return;
                a.setAge(Math.min(a.getMaximumAge(), a.getAge() + rng().nextInt(1, 3)));
                b.setBlockData(a);
                b.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, center, 8, 0.3, 0.3, 0.3);
                b.getWorld().playSound(center, Sound.ITEM_BONE_MEAL_USE, 1f, 1f);
            }
            case TRAMPLE -> {
                Block farmland = b.getRelative(0, -1, 0);
                if (farmland.getType() != Material.FARMLAND || !b.getType().isAir()) return;
                farmland.setType(Material.DIRT);
                b.getWorld().playSound(center, Sound.BLOCK_GRAVEL_STEP, 1f, 1f);
                say(pick(lines("trample-lines")));
            }
        }
    }

    // ---------------------------------------------------------------- chores for the player

    public Request chore() {
        Request r = Request.parse(data().getString("cooper.chore", null));
        return r != null ? r : newChore();
    }

    private Request newChore() {
        Request r = Request.parse(pick(lines("chores")));
        if (r == null) r = new Request(Material.WHEAT, 32, "dad says get the wheat in");
        data().set("cooper.chore", r.serialize());
        return r;
    }

    @Override
    protected void onInteract(Player p, ItemStack hand, boolean sneaking) {
        pause(6000);
        target = null;
        Request c = chore();
        if (hand.getType() == c.material() && Items.kindOf(hand) == null) {
            if (countPlain(p.getInventory(), c.material()) < c.amount()) {
                sayTo(p, "dad said " + c.itemName() + ". I can count that high. mostly.");
                return;
            }
            removePlain(p.getInventory(), c.material(), c.amount());
            say(pick(lines("chore-done-lines")));
            give(p, Items.create(Items.Kind.PITCHFORK));
            give(p, farmBundle().toArray(new ItemStack[0]));
            data().addFriendship(p.getUniqueId(), id, 10);
            showFriendship(p);
            hearts();
            newChore();
            return;
        }
        if (!sneaking && openDialogue(p)) return;
        sayTo(p, c.text() + ". can you bring me " + c.itemName() + "?");
        showFriendship(p);
    }

    @Override
    public Map<String, String> placeholders(Player p) {
        Map<String, String> m = super.placeholders(p);
        Request c = chore();
        m.put("chore", c.text());
        m.put("chore_item", c.itemName());
        m.put("dad", cfg().getString("dad-name", "Cooper's Dad"));
        return m;
    }

    @Override
    public void dialogueAction(Player p, String action) {
        switch (action) {
            case "chore" -> {
                Request c = chore();
                sayTo(p, c.text() + ". can you bring me " + c.itemName() + "? (just hand it to me)");
            }
            case "dad" -> dadCalls();
            default -> super.dialogueAction(p, action);
        }
    }

    private List<ItemStack> farmBundle() {
        List<ItemStack> l = new ArrayList<>();
        l.add(some(Material.BREAD, 4, 8));
        l.add(some(Material.GOLDEN_CARROT, 2, 5));
        l.add(some(Material.HAY_BLOCK, 1, 3));
        l.add(chance(0.15, new ItemStack(Material.NAME_TAG)));
        l.add(chance(0.08, new ItemStack(Material.SADDLE)));
        l.removeIf(s -> s == null);
        return l;
    }

    @Override
    protected Items.Kind token() {
        return Items.Kind.PITCHFORK;
    }

    @Override
    protected String carKeyLine() {
        return "okay here's the truck keys. dad doesn't know. if he asks, you found them.";
    }

    @Override
    protected void giveBigReward(Player p) {
        give(p, Items.create(Items.Kind.DADS_HOE));
        say("this was dad's. he's gonna kill me. take it before he notices.");
    }

    @Override
    protected List<ItemStack> knockoutLoot() {
        List<ItemStack> l = new ArrayList<>();
        l.add(chance(0.25, Items.create(Items.Kind.PITCHFORK)));
        l.add(some(Material.WHEAT, 3, 8));
        l.add(some(Material.CARROT, 2, 5));
        l.add(some(Material.EGG, 1, 4));
        l.add(some(Material.BONE_MEAL, 2, 6));
        return l;
    }
}
