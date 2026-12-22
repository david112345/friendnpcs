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
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Derek: loves his Mustang, has too many girlfriends.
 *  - His girlfriends follow him around and nag anyone nearby. Each one wants something.
 *  - Give a girlfriend what she wants: friendship with Derek, and usually a Mustang Key.
 *  - Every so often one dumps him and a new one shows up.
 *  - Sneak/right-click Derek: what everyone wants.
 *  - Big reward: cologne. The car keys are a tier above (see Friend.tryCarKeys and Car.java).
 */
public final class Derek extends WalkingFriend {

    private final List<Girlfriend> girlfriends = new ArrayList<>();
    private long nextBreakupMs;
    private long nextNewGirlfriendMs;

    public Derek(FriendNPCsPlugin plugin) {
        super(plugin, "derek", NamedTextColor.RED);
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onSpawned() {
        nextBreakupMs = System.currentTimeMillis() + cfg().getInt("breakup-every-seconds", 1200) * 1000L;
        int count = cfg().getInt("girlfriend-count", 2);
        for (int i = 0; i < count; i++) addGirlfriend(false);
    }

    @Override
    protected void onDespawning() {
        for (Girlfriend g : girlfriends) g.body.remove();
        girlfriends.clear();
    }

    @Override
    public boolean owns(Entity e) {
        if (super.owns(e)) return true;
        for (Girlfriend g : girlfriends) if (g.body.owns(e)) return true;
        return false;
    }

    private Girlfriend girlfriendFor(Entity e) {
        for (Girlfriend g : girlfriends) if (g.body.owns(e)) return g;
        return null;
    }

    private void addGirlfriend(boolean announce) {
        List<String> names = new ArrayList<>(lines("girlfriend-names"));
        for (Girlfriend g : girlfriends) names.remove(g.name);
        String name = names.isEmpty() ? "Kayleigh" : pick(names);
        List<String> skins = lines("girlfriend-skins");
        String skinName = skins.isEmpty() ? null : pick(skins);

        Location at = body.location();
        NpcBody gb = NpcBody.walker(at, id, Component.text(name, NamedTextColor.LIGHT_PURPLE), NpcBody.Skin.of(skinName));
        Girlfriend g = new Girlfriend(name, gb);
        g.newWant();
        girlfriends.add(g);
        if (announce) sayAmbient(pick(lines("new-girlfriend-lines")).replace("{name}", name));
    }

    @Override
    public void tick(long tick) {
        super.tick(tick);
        if (body == null) return; // knocked out during this tick
        for (Girlfriend g : girlfriends) g.body.sync();
        if (tick % 20 == 0) girlfriendSecond();
    }

    private void girlfriendSecond() {
        long now = System.currentTimeMillis();
        Location d = body.location();

        for (Iterator<Girlfriend> it = girlfriends.iterator(); it.hasNext(); ) {
            Girlfriend g = it.next();
            if (!g.body.isValid()) {
                g.body.remove();
                it.remove();
                continue;
            }
            // Follow Derek around.
            Location here = g.body.location();
            double dist = here.getWorld() == d.getWorld() ? here.distance(d) : 99;
            if (dist > 16) g.body.stop();
            if (dist > 3.5 && !g.body.isMoving()) {
                Location spot = d.clone().add(rng().nextDouble(-1.5, 1.5), 0, rng().nextDouble(-1.5, 1.5));
                g.body.moveTo(spot, dist > 8 ? 1.3 : 1.0);
            } else if (dist <= 3.5 && !g.body.isMoving()) {
                Player p = nearestPlayerTo(here, 5);
                g.body.face(p != null ? p.getLocation() : d);
            }
            // Nag.
            if (now >= g.nextNagMs) {
                g.nextNagMs = now + rng().nextLong(45_000, 100_000);
                if (!here.getNearbyPlayers(12).isEmpty()) g.sayAmbient(nagLine(g));
            }
            if (g.satisfiedUntilMs != 0 && now >= g.satisfiedUntilMs) {
                g.satisfiedUntilMs = 0;
                g.newWant();
                g.sayAmbient("ok but now I want " + g.wantText());
            }
        }

        // Breakups.
        if (now >= nextBreakupMs && !girlfriends.isEmpty()) {
            nextBreakupMs = now + cfg().getInt("breakup-every-seconds", 1200) * 1000L;
            Girlfriend g = girlfriends.remove(rng().nextInt(girlfriends.size()));
            g.sayAmbient(pick(gfLines("breakup-lines")));
            Location l = g.body.location();
            l.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, l.clone().add(0, 2, 0), 5, 0.3, 0.2, 0.3);
            g.body.remove();
            sayAmbient(pick(lines("breakup-derek-lines")));
            nextNewGirlfriendMs = now + 15_000;
        }
        if (nextNewGirlfriendMs != 0 && now >= nextNewGirlfriendMs) {
            nextNewGirlfriendMs = 0;
            if (girlfriends.size() < cfg().getInt("girlfriend-count", 2)) addGirlfriend(true);
        }
    }

    private String nagLine(Girlfriend g) {
        String line = pick(gfLines("nag-lines"));
        if (line == null) return null;
        String other = girlfriends.stream().filter(o -> o != g).map(o -> o.name).findFirst().orElse("that girl");
        return line.replace("{other}", other).replace("{want}", g.wantText());
    }

    private Player nearestPlayerTo(Location l, double r) {
        Player best = null;
        double bestD = r * r;
        for (Player p : l.getNearbyPlayers(r)) {
            if (isGhost(p)) continue;
            double dd = p.getLocation().distanceSquared(l);
            if (dd <= bestD) {
                bestD = dd;
                best = p;
            }
        }
        return best;
    }

    private List<String> gfLines(String key) {
        return plugin.getConfig().getStringList("friends.girlfriend." + key);
    }

    @Override
    protected void onGhostNearby(Player ghost) {
        super.onGhostNearby(ghost);
        Location gLoc = ghost.getLocation();
        for (Girlfriend g : girlfriends) {
            if (!g.body.isValid()) continue;
            Location here = g.body.location();
            double dx = here.getX() - gLoc.getX(), dz = here.getZ() - gLoc.getZ();
            double len = Math.hypot(dx, dz);
            if (len < 0.01) { dx = 1; dz = 0; len = 1; }
            g.body.moveTo(new Location(here.getWorld(), here.getX() + (dx / len) * 7.0, here.getY(), here.getZ() + (dz / len) * 7.0), 1.4);
            here.getWorld().spawnParticle(Particle.SPLASH, here.clone().add(0, 1.8, 0), 3, 0.2, 0.15, 0.2, 0.03);
        }
    }

    @Override
    public void scareInteraction(Player p, Entity clicked) {
        Girlfriend g = girlfriendFor(clicked);
        if (g == null) {
            super.scareInteraction(p, clicked);
            return;
        }
        onGhostNearby(p);
        plugin.ghost().repel(p, Component.text(g.name, NamedTextColor.LIGHT_PURPLE),
                g.body.location(), plugin.ghost().scaredLine("derek_gf"));
    }

    // ---------------------------------------------------------------- interaction

    @Override
    public void interactWith(Player p, Entity clicked) {
        Girlfriend g = girlfriendFor(clicked);
        if (g == null) {
            super.interactWith(p, clicked);
            return;
        }
        g.body.face(p.getLocation());
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (g.satisfiedUntilMs != 0) {
            g.sayTo(p, "I'm good for now. thanks though");
            return;
        }
        if (hand.getType() == g.want && Items.kindOf(hand) == null
                && countPlain(p.getInventory(), g.want) >= g.wantAmount) {
            removePlain(p.getInventory(), g.want, g.wantAmount);
            g.say(pick(gfLines("happy-lines")));
            Location l = g.body.location().add(0, 2, 0);
            l.getWorld().spawnParticle(Particle.HEART, l, 5, 0.3, 0.2, 0.3);
            say("bro you're a lifesaver");
            if (rng().nextDouble() < g.keyChance) {
                give(p, Items.create(Items.Kind.MUSTANG_KEY));
                sayTo(p, "here, take a Mustang key. I have like eight.");
            }
            data().addFriendship(p.getUniqueId(), id, 10);
            showFriendship(p);
            g.satisfiedUntilMs = System.currentTimeMillis() + rng().nextLong(60_000, 150_000);
            return;
        }
        g.sayTo(p, "I want " + g.wantText() + ". Derek won't get it for me.");
    }

    @Override
    public void hitBy(Player p, Entity hitEntity) {
        Girlfriend g = girlfriendFor(hitEntity);
        if (g == null) {
            super.hitBy(p, hitEntity);
            return;
        }
        g.body.hurtAnimation();
        Friend.showFightLine(p, g.nameComponent(), pick(gfLines("hit-lines")));
        Friend.showFightLine(p, nameComponent(), "bro.");
    }

    @Override
    protected void onInteract(Player p, ItemStack hand, boolean sneaking) {
        pause(8000);
        if (!sneaking && openDialogue(p)) return;
        sayTo(p, pick(lines("greet-lines")));
        girlfriendStatus(p);
    }

    @Override
    public Map<String, String> placeholders(Player p) {
        Map<String, String> m = super.placeholders(p);
        m.put("gf_count", String.valueOf(girlfriends.size()));
        m.put("gf1", girlfriends.size() > 0 ? girlfriends.get(0).name : "nobody");
        m.put("gf2", girlfriends.size() > 1 ? girlfriends.get(1).name : "nobody");
        m.put("girlfriends", girlfriends.isEmpty() ? "nobody"
                : String.join(" and ", girlfriends.stream().map(g -> g.name).toList()));
        return m;
    }

    @Override
    public boolean dialogueCondition(Player p, String c) {
        if (c.equals("single")) return girlfriends.isEmpty();
        if (c.equals("taken")) return !girlfriends.isEmpty();
        return super.dialogueCondition(p, c);
    }

    @Override
    public void dialogueAction(Player p, String action) {
        switch (action) {
            case "girlfriends" -> girlfriendStatus(p);
            case "breakup" -> nextBreakupMs = 0; // "you should break up with one of them"
            default -> super.dialogueAction(p, action);
        }
    }

    private void girlfriendStatus(Player p) {
        if (girlfriends.isEmpty()) {
            sayTo(p, "I'm single right now. for like ten minutes probably.");
        }
        for (Girlfriend g : girlfriends) {
            String status = g.satisfiedUntilMs != 0 ? "is happy (for now)" : "wants " + g.wantText();
            p.sendMessage(Component.text("  " + g.name + " ", NamedTextColor.LIGHT_PURPLE)
                    .append(Component.text(status, NamedTextColor.GRAY)));
        }
        showFriendship(p);
    }

    @Override
    protected void onHitReaction(Player p) {
        super.onHitReaction(p);
        if (!girlfriends.isEmpty()) {
            Girlfriend g = girlfriends.get(rng().nextInt(girlfriends.size()));
            Friend.showFightLine(p, g.nameComponent(), "DEREK are you ok??");
        }
    }

    @Override
    protected void onKnockedOut(Player p) {
        for (Girlfriend g : girlfriends) Friend.showFightLine(p, g.nameComponent(), pick(gfLines("scold-lines")));
    }

    @Override
    protected Items.Kind token() {
        return Items.Kind.MUSTANG_KEY;
    }

    @Override
    protected void giveBigReward(Player p) {
        say("you want the Mustang? lol. no. take this instead. maybe one day.");
        give(p, Items.create(Items.Kind.COLOGNE, 3), new ItemStack(Material.EMERALD, 24), new ItemStack(Material.SADDLE));
    }

    @Override
    protected String carKeyLine() {
        return "okay. OKAY. the spare key. if she sees you in it you tell her it's yours. not mine.";
    }

    @Override
    protected List<ItemStack> knockoutLoot() {
        List<ItemStack> l = new ArrayList<>();
        l.add(chance(0.25, Items.create(Items.Kind.MUSTANG_KEY)));
        l.add(some(Material.LEATHER, 2, 4));
        l.add(some(Material.POPPY, 1, 3));
        l.add(chance(0.30, Items.create(Items.Kind.COLOGNE)));
        return l;
    }

    // ---------------------------------------------------------------- girlfriends

    private final class Girlfriend {
        final String name;
        final NpcBody body;
        Material want = Material.POPPY;
        int wantAmount = 12;
        double keyChance = 0.3;
        long satisfiedUntilMs;
        long nextNagMs = System.currentTimeMillis() + rng().nextLong(20_000, 60_000);

        Girlfriend(String name, NpcBody body) {
            this.name = name;
            this.body = body;
        }

        void newWant() {
            String line = pick(gfLines("wants"));
            if (line == null) return;
            String[] parts = line.split(":");
            Material m = Material.matchMaterial(parts[0].trim());
            if (m == null) return;
            want = m;
            wantAmount = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 1;
            keyChance = parts.length > 2 ? Double.parseDouble(parts[2].trim()) : 0.5;
        }

        String wantText() {
            String item = want.name().toLowerCase().replace('_', ' ');
            return wantAmount == 1 ? "a " + item : wantAmount + " " + item;
        }

        Component nameComponent() {
            return Component.text(name, NamedTextColor.LIGHT_PURPLE);
        }

        void say(String line) {
            sayAs(nameComponent(), body.location(), line);
        }

        void sayAmbient(String line) {
            sayAmbientAs(nameComponent(), body.location(), line);
        }

        void sayTo(Player p, String line) {
            if (line == null) return;
            p.sendMessage(Component.text("<", NamedTextColor.GRAY).append(nameComponent())
                    .append(Component.text("> ", NamedTextColor.GRAY))
                    .append(Component.text(line, NamedTextColor.WHITE)));
        }
    }
}
