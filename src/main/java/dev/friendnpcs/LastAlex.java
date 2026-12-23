package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Alex's last third: one more hand. The arena closes in to a card table and nobody gets up from it. He deals big face-down cards.
 * One of them beats him, the rest are his, and he always lies about which. It's read off him, never guessed: he tosses a coin the
 * whole time, and when whoever's hand it is stands by the right card the coin stops, he goes quiet and you can hear his heart.
 * Loud means lying, quiet means scared.
 *
 * Every step he's further behind he gets nicer and hides one more tell: shades (no more glances), then the coin only
 * hiccups, and all in the coin is in the pot too, which leaves the heartbeat.
 */
final class LastAlex extends LastPhase {

    private enum Stage {DEAL, OPEN, FLIP, TILT, LOST, SHOVE}

    private record Back(String word, Material block) {
    }

    private record Coming(Back back, double a) {
    }

    private static final List<Back> BACKS = List.of(new Back("RED", Material.RED_CONCRETE), new Back("BLUE", Material.BLUE_CONCRETE),
            new Back("GREEN", Material.LIME_CONCRETE), new Back("YELLOW", Material.YELLOW_CONCRETE), new Back("PINK", Material.PINK_CONCRETE));

    // by step: just sat down, behind, way behind, all in
    private static final int[] CARDS = {3, 3, 4, 4}, CLOCK = {200, 160, 140, 170}, ATTACK = {58, 50, 44, 50};
    private static final double[] WIN = {0.06, 0.07, 0.08, 0}, LOSE = {13, 14, 16, 20};
    private static final Material[] FELT = {Material.GREEN_CONCRETE, Material.CYAN_CONCRETE, Material.PURPLE_CONCRETE, Material.RED_CONCRETE};
    private static final float[] RAIL = {0.4f, 0.8f, 1.3f, 2.0f};
    private static final Color GOLD = Color.fromRGB(0xFFD700), RED = Color.fromRGB(0xE02020);
    /** The share of his last third where he puts everything in, and where he can't be worn down any further without a card. */
    private static final double ALL_IN = 0.25, FLOOR = 0.2;
    private static final double NEAR = 2.9, CARD_Y = 1.35;
    private static final int RAILS = 24, TOSS = 14, SPIN = 10, WATCH = 5, SEATED = 6;

    private final List<Entity> props = new ArrayList<>();
    private final List<BlockDisplay> rails = new ArrayList<>(), felt = new ArrayList<>(), chips = new ArrayList<>();
    private final List<TextDisplay> notes = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    private final List<Disc> discs = new ArrayList<>();
    private List<Coming> coming = List.of();
    private Rake rake;
    private BlockDisplay coin, shades;
    private TextDisplay sign;
    private boolean gone;

    private Stage stage = Stage.LOST;
    private int stageAt, step, pot, clock, attackIn = 60, attacks, turn, nearFor, chat, coinAt, sweated, goodAt, decoyAt, blinds;
    private double table, big, orbit;
    private float face;
    private Vector fell = new Vector();
    private Card good, decoy, picked, near;
    private Player mark, flipper;
    private boolean scared, paying;
    private double before;
    private String hint = "";

    private final Map<UUID, Integer> out = new HashMap<>(), wrong = new HashMap<>(), told = new HashMap<>(), yanks = new HashMap<>();
    private final Map<UUID, Double> debts = new HashMap<>();
    private final Map<UUID, Tip> tips = new HashMap<>();

    private static final class Tip {
        final Component text;
        int left;

        Tip(String text, int left) {
            this.text = Component.text(text, NamedTextColor.YELLOW);
            this.left = left;
        }
    }

    LastAlex(BossFight f) {
        super(f);
    }

    @Override
    String title() {
        return "ONE MORE HAND";
    }

    @Override
    String subtitle() {
        return "one card beats him. he'll lie.";
    }

    @Override
    String hint() {
        return hint;
    }

    // ================================================================ the table

    @Override
    void start() {
        big = Math.min(f.radius - 2, Math.max(7, Math.min(9, f.radius * 0.5)));
        table = f.radius - 1;
        f.contactDamage = SEATED;
        for (int k = 0; k < 6; k++) felt.add(block(f.center.clone().add(0, 0.015 + k * 0.004, 0), k * 30, FELT[0]));
        for (int k = 0; k < RAILS; k++) rails.add(block(f.center, 0, Material.DARK_OAK_PLANKS));
        Material[] stacks = {Material.GOLD_BLOCK, Material.RED_CONCRETE, Material.EMERALD_BLOCK, Material.WHITE_CONCRETE, Material.GOLD_BLOCK,
                Material.BLUE_CONCRETE, Material.EMERALD_BLOCK};
        for (int k = 0; k < stacks.length; k++) {
            double a = Math.toRadians(k * 60);
            chips.add(block(f.center.clone().add(k == 0 ? 0 : Math.cos(a) * 0.8, 0, k == 0 ? 0 : Math.sin(a) * 0.8), k * 60, stacks[k]));
        }
        coin = block(f.pos, 0, Material.GOLD_BLOCK);
        shape(coin, 0.55f, 0.1f, 0.55f, null, 0);
        coin.setGlowing(true);
        coin.setGlowColorOverride(GOLD);
        sign = text(f.pos, 0, true);
        for (int k = 0; k < 6; k++) notes.add(text(f.center, 0, false));
        close(table, 0);
        pile(0);
        f.add(new BossFight.Hazard() { // the rail slides in while the title is up
            int age;

            @Override
            public boolean tick() {
                if (gone) return false;
                if (++age == 2) {
                    close(big, 40);
                    pile(20);
                    f.sound(Sound.BLOCK_PISTON_EXTEND, 2f, 0.5f);
                }
                if (age > 4 && age < 40 && age % 4 == 0) f.w.playSound(f.center, Sound.BLOCK_WOODEN_TRAPDOOR_CLOSE, 1.2f, 0.6f + age / 60f);
                if (age == 40) f.w.playSound(f.center, Sound.BLOCK_WOODEN_DOOR_CLOSE, 2f, 0.5f);
                return age < 40;
            }
        });
    }

    /** Which way a display has to face for its back to be to the middle. */
    private static float outward(double a) {
        return (float) Math.toDegrees(a) - 90;
    }

    private Location spot(double a, double r, double up) {
        return f.center.clone().add(Math.cos(a) * r, up, Math.sin(a) * r);
    }

    /** Moves the edge of the table, and with it everything that hangs on its size. */
    private void close(double r, int over) {
        table = r;
        float wide = (float) (2 * (r + 0.45) * Math.tan(Math.PI / RAILS)) + 0.04f;
        for (int k = 0; k < RAILS; k++) {
            double a = Math.PI * 2 * k / RAILS;
            BlockDisplay d = rails.get(k);
            shape(d, wide, RAIL[step], 0.45f, new Vector3f(-wide / 2, 0, -0.225f), over);
            put(d, spot(a, r + 0.22, 0), outward(a), over);
        }
        float len = (float) (2 * r * Math.cos(Math.toRadians(15))), side = (float) (2 * r * Math.sin(Math.toRadians(15)));
        for (BlockDisplay d : felt) {
            d.setBlock(FELT[step].createBlockData());
            shape(d, len, 0.012f, side, new Vector3f(-len / 2, 0, -side / 2), over);
        }
        for (int k = 0; k < notes.size(); k++) {
            double a = Math.PI * 2 * k / notes.size() + 0.3;
            TextDisplay d = notes.get(k);
            write(d, Component.text(switch (step) {
                case 0 -> "";
                case 1 -> "one more hand";
                case 2 -> "stay";
                default -> "STAY";
            }, NamedTextColor.WHITE), step == 1 ? 2f : 4f);
            put(d, spot(a, r - 0.05, RAIL[step] + 0.6), outward(a) + 180, over);
        }
    }

    private double potHeight() {
        return 1.05 + step * 0.2 + pot * 0.2; // high enough to cover an arena's lodestone
    }

    private void pile(int over) {
        double h = stage == Stage.TILT ? 0.06 : potHeight();
        for (int k = 0; k < chips.size(); k++) {
            float x = 0.78f, y = (float) (h * (k == 0 ? 1 : 0.55 + (k * 7 % 5) * 0.09));
            shape(chips.get(k), x, y, x, new Vector3f(-x / 2, 0, -x / 2), over);
        }
    }

    // ================================================================ his cards

    private final class Card {
        final Back back;
        final BlockDisplay plate, edge;
        final TextDisplay front, rear;
        Interaction box;
        double a;
        Location p;
        float yaw;
        int spin = -1, flying = 0;
        boolean open, live;

        Card(Back back, double a) {
            this.back = back;
            this.a = a;
            this.p = hand();
            this.yaw = face;
            edge = block(p, yaw, Material.WHITE_CONCRETE);
            shape(edge, 1.66f, 2.36f, 0.05f, null, 0);
            plate = block(p, yaw, back.block);
            shape(plate, 1.5f, 2.2f, 0.09f, null, 0);
            front = text(p, yaw, false);
            rear = text(p, yaw + 180, false);
            print(back.word, NamedTextColor.WHITE, 1.3f / (Screen.width(back.word, true) * 0.025f));
            for (Display d : new Display[]{edge, plate, front, rear}) d.setTeleportDuration(2);
        }

        void print(String s, NamedTextColor c, float size) {
            for (TextDisplay d : new TextDisplay[]{front, rear}) write(d, Component.text(s, c).decorate(TextDecoration.BOLD), size);
        }

        Location home() {
            return spot(a, table * 0.6, CARD_Y);
        }

        void land() {
            live = true;
            box = f.w.spawn(p.clone().subtract(0, CARD_Y, 0), Interaction.class, i -> {
                own(i);
                i.setInteractionWidth(1.7f);
                i.setInteractionHeight(2.6f);
                i.setResponsive(true);
            });
            f.extraBodies.add(box); // so hitting it reaches dealt()
            f.w.playSound(p, Sound.BLOCK_WOOD_PLACE, 1.3f, 0.7f);
            f.w.spawnParticle(Particle.POOF, p.clone().subtract(0, 1.2, 0), 5, 0.5, 0.05, 0.5, 0.02);
        }

        void tick() {
            float turned = 0;
            if (!live) {
                flying++;
                double k = Math.min(1, flying / 10.0);
                Location to = home();
                p = hand().add(to.toVector().subtract(hand().toVector()).multiply(k)).add(0, Math.sin(k * Math.PI) * 1.2, 0);
                turned = (float) ((1 - k) * 720);
                if (k >= 1) land();
            } else if (spin < 0 || this != picked) {
                p = home();
            }
            if (spin >= 0 && spin <= SPIN) { // the back becomes the face while it's edge-on
                turned = spin * 540f / SPIN;
                if (spin == SPIN / 2) turnOver();
                spin++;
            }
            yaw = outward(a) + turned;
            move();
        }

        void move() {
            put(edge, p, yaw, 2);
            put(plate, p, yaw, 2);
            double r = Math.toRadians(yaw), x = -Math.sin(r) * 0.06, z = Math.cos(r) * 0.06;
            put(front, p.clone().add(x, 0, z), yaw, 2);
            put(rear, p.clone().add(-x, 0, -z), yaw + 180, 2);
            if (box != null) box.teleport(p.clone().subtract(0, CARD_Y, 0));
        }

        void turnOver() {
            open = true;
            boolean win = this == good;
            plate.setBlock((win ? Material.GOLD_BLOCK : Material.BLACK_CONCRETE).createBlockData());
            print(win ? "A\u2660" : "HA", win ? NamedTextColor.WHITE : NamedTextColor.RED, win ? 3.6f : 4f);
            edge.setGlowing(true);
            edge.setGlowColorOverride(win ? Color.LIME : RED);
        }

        void remove(boolean poof) {
            if (poof) f.w.spawnParticle(Particle.POOF, p, 6, 0.4, 0.7, 0.4, 0.02);
            for (Entity e : new Entity[]{edge, plate, front, rear, box}) drop(e);
        }
    }

    private Location hand() {
        return f.pos.clone().add(0, f.scale * 1.1, 0);
    }

    private void clearCards(boolean poof) {
        for (Card c : cards) c.remove(poof);
        cards.clear();
        picked = near = good = decoy = null;
        nearFor = 0;
        scared = false;
    }

    // ================================================================ the hand

    private void go(Stage s) {
        stage = s;
        stageAt = 0;
    }

    @Override
    void tick(int at) {
        stageAt++;
        List<Player> ps = players();
        if (at == 0) {
            face = f.body.getLocation().getYaw();
            for (Player p : ps) if (away(p) > table) pull(p);
            tipAll("Hit a card to flip it. Watch HIM, not the cards.", 80);
            f.say("sit down. one more hand.");
            go(Stage.LOST);
        }
        if (mark == null || !ps.contains(mark)) {
            mark = ps.isEmpty() ? null : ps.get(Math.floorMod(turn, ps.size()));
            nearFor = 0;
            if (stage == Stage.OPEN) clock = Math.max(clock, 100);
        }
        switch (stage) {
            case DEAL -> deal();
            case OPEN -> open();
            case FLIP -> flip();
            case TILT -> tilt();
            case SHOVE -> shove();
            case LOST -> {
                if (stageAt >= (at < 30 ? 14 : 26)) next();
            }
        }
        if (gone) return; // that was the last card
        if (step >= 2 && stage == Stage.OPEN) orbit = step == 3 ? 0.6 : 0.4;
        else orbit = 0;
        for (Card c : cards) {
            c.a += Math.toRadians(orbit);
            c.tick();
        }
        if (step < 3 && f.hp > 0) f.hp = Math.max(f.hp, third() * FLOOR);
        him(at);
        attack();
        collect();
        edge(at);
        tips();
    }

    private double third() {
        return f.maxHp / 3;
    }

    /** Clears the table and deals again, or puts everything in when he's nearly out. */
    private void next() {
        clearCards(true);
        double left = f.hp / third();
        int was = step;
        // there's no getting him to un-worry: a hand won back doesn't undo a step
        step = Math.max(step, left <= ALL_IN ? 3 : left <= 0.52 ? 2 : left <= 0.78 ? 1 : 0);
        List<Player> ps = players();
        if (!ps.isEmpty()) mark = ps.get(Math.floorMod(++turn, ps.size()));
        if (step == 3 && was < 3) {
            go(Stage.SHOVE);
            return;
        }
        if (step != was) {
            close(big, 20);
            call();
        }
        pile(10);
        go(Stage.DEAL);
        if (step > 0 && shades == null) {
            wearShades();
            stageAt = -26; // so you see him do it
        }
    }

    private void deal() {
        int n = CARDS[step];
        if (stageAt == 1) {
            List<Back> backs = new ArrayList<>(BACKS);
            Collections.shuffle(backs, BossFight.rng());
            double from = BossFight.rng().nextDouble(Math.PI * 2);
            coming = new ArrayList<>();
            for (int k = 0; k < n; k++) coming.add(new Coming(backs.get(k), from + Math.PI * 2 * k / n));
            goodAt = BossFight.rng().nextInt(n);
            decoyAt = (goodAt + 1 + BossFight.rng().nextInt(n - 1)) % n;
        }
        int gap = step == 0 ? 4 : 3;
        if (stageAt % gap == 1 && cards.size() < n) {
            Coming d = coming.get(cards.size());
            Card c = new Card(d.back, d.a);
            if (cards.size() == goodAt) good = c;
            if (cards.size() == decoyAt) decoy = c;
            cards.add(c);
            f.sound(Sound.ITEM_BOOK_PAGE_TURN, 1.6f, 1.2f + cards.size() * 0.1f);
        }
        if (cards.size() < n || !cards.getLast().live) return;
        clock = CLOCK[step];
        go(Stage.OPEN);
        String c = decoy.back.word;
        talk(switch (step) { // never true, whichever way he puts it
            case 0 -> BossFight.pick("it's " + c + ". obviously.", c + ". I dare you.", "hit " + c + ". trust me.");
            case 1 -> BossFight.pick("it's " + c + ". 'cause I like you.", c + ". free money, buddy.");
            case 2 -> BossFight.pick(c + ". would I lie to you?", c + ". you're like family.");
            default -> BossFight.pick("it's " + c + ". I love you. " + c + ".", c + ". then we go again.");
        });
        if (mark != null && players().size() > 1) {
            Screen.title(mark, Title.title(Component.text("YOUR HAND", NamedTextColor.GOLD), Component.text("get close, read him", NamedTextColor.GRAY),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ofMillis(200))));
        }
    }

    private void open() {
        Card was = near;
        near = null;
        if (mark != null && mark.getLocation().getY() < f.floorY + 4) {
            double best = NEAR;
            for (Card c : cards) {
                double d = Math.hypot(mark.getLocation().getX() - c.p.getX(), mark.getLocation().getZ() - c.p.getZ());
                if (d < best) {
                    best = d;
                    near = c;
                }
            }
        }
        nearFor = near == was ? nearFor + 1 : 0;
        scared = near != null && near == good && nearFor >= WATCH;
        chatter();

        clock--;
        if (clock <= 60 && clock > 0 && clock % (clock <= 20 ? 5 : 10) == 0) f.sound(Sound.BLOCK_COMPARATOR_CLICK, 1.6f, clock <= 20 ? 1.4f : 1f);
        if (clock > 0) return;
        // didn't pick: pays for the privilege, and it's worth more next time
        pot = Math.min(3, pot + 1);
        talk(BossFight.pick("I'll put you down for the blind.", step < 2 ? "no? that's a blind then." : "just a blind. stay."));
        for (LivingEntity e : mark != null ? List.of(mark) : targets()) debts.merge(e.getUniqueId(), 6.0 + pot * 1.5, Math::max);
        if (mark != null && near == null) tip(mark, "Stand by a card and watch him.", 60);
        takeBack(0.02 + 0.01 * pot);
        f.sound(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 2f, 0.5f);
        pile(10);
        clock = 75;
        if (++blinds >= 2) {
            blinds = 0;
            go(Stage.LOST);
        }
    }

    /** What he says while you decide. Next to the right card: nothing at all. */
    private void chatter() {
        if (scared) return;
        chat--;
        if (near != null && nearFor % 55 == 8) {
            String c = near.back.word;
            if (near == decoy && step >= 1) { // hamming it up. Nobody who's scared talks this much
                talk(BossFight.pick("oh nooo. not " + c + ".", "please not " + c + "! (wow)", "ahh! " + c + "! so scary!"));
                sweated = 24;
                f.sound(Sound.ENTITY_VILLAGER_NO, 1.6f, 1.2f);
            } else if (near == decoy) {
                talk(BossFight.pick("yep. that one. do it.", "there you go. hit it."));
                f.sound(Sound.ENTITY_VILLAGER_YES, 1.6f, 0.9f);
            } else if (near != good) {
                talk(step < 2 ? BossFight.pick("ooh. confident.", c + "? sure, why not.", "good eye.") : BossFight.pick("ooh. that one, bestie.", c + "! so smart."));
                f.sound(Sound.ENTITY_VILLAGER_YES, 1.6f, 1.1f);
            }
            return;
        }
        if (chat > 0 || near == good && near != null) return;
        talk(switch (step) {
            case 0 -> BossFight.pick("any day now.", "you gonna pick or what", "clock's running.");
            case 1 -> BossFight.pick("you're fun. you know that?", "you hungry? I got snacks", "nice shirt by the way.");
            case 2 -> BossFight.pick("you're my favourite here.", "don't look at the door.", "same time tomorrow? yeah?");
            default -> BossFight.pick("we never have to stop.", "you're not leaving, right?", "best night of my life.");
        });
    }

    private void talk(String s) {
        f.say(s);
        chat = 70;
    }

    @Override
    double dealt(Player by, Entity what) {
        if (paying) return 1;
        for (Card c : cards) {
            if (!what.equals(c.box)) continue;
            hint = touch(by, c);
            return 0;
        }
        if (stage == Stage.TILT) return 0.75;
        Integer last = told.get(by.getUniqueId());
        if (stage == Stage.OPEN && !tips.containsKey(by.getUniqueId()) && (last == null || f.t - last > 140)) {
            told.put(by.getUniqueId(), (int) f.t);
            f.kit.note(by, Component.text("House money. Barely a scratch. Flip a card.", NamedTextColor.GRAY));
        }
        return 0.12;
    }

    private String touch(Player by, Card c) {
        if (stage == Stage.FLIP) return "One card a hand.";
        if (stage != Stage.OPEN) return "Not yet.";
        if (mark != null && by != mark) return "It's " + mark.getName() + "'s hand.";
        picked = c;
        flipper = by;
        c.spin = 0;
        blinds = 0;
        scared = false;
        f.w.playSound(c.p, Sound.ITEM_BOOK_PAGE_TURN, 2f, 0.6f);
        f.w.playSound(c.p, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
        go(Stage.FLIP);
        return "You turn over " + c.back.word + "...";
    }

    private void flip() {
        boolean win = picked == good;
        if (stageAt == SPIN / 2 + 1) {
            if (win) {
                f.w.playSound(picked.p, Sound.BLOCK_BELL_USE, 2f, 1.6f);
                f.w.playSound(picked.p, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 2f, 0.8f);
            } else {
                f.w.playSound(picked.p, Sound.ENTITY_WITHER_SKELETON_AMBIENT, 2f, 0.6f);
                f.sound(Sound.ENTITY_WITCH_CELEBRATE, 1.6f, 0.9f);
            }
        }
        if (win) {
            // it goes through him
            int from = SPIN + 2;
            if (stageAt >= from) picked.p = BossFight.toward(picked.p, f.chest(), 1.1);
            if (stageAt < from + 7) return;
            if (stageAt == from + 7) before = f.hp;
            if (!pay()) return;
            f.w.spawnParticle(Particle.EXPLOSION, f.chest(), 3, 0.5, 0.6, 0.5);
            f.w.spawnParticle(Particle.ITEM, f.chest(), 60, 0.5, 0.6, 0.5, 0.35, new ItemStack(Material.GOLD_NUGGET));
            f.w.spawnParticle(Particle.ITEM, f.chest(), 40, 0.5, 0.6, 0.5, 0.35, new ItemStack(Material.EMERALD));
            f.sound(Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 2f, 1.2f);
            f.sound(Sound.BLOCK_DECORATED_POT_SHATTER, 2f, 0.7f);
            if (f.hp <= 0) return;
            clearCards(false);
            pot = 0;
            for (Disc d : discs) d.remove();
            discs.clear();
            if (rake != null) rake.remove();
            rake = null;
            go(Stage.TILT);
            f.contactDamage = 0;
            fell = flipper == null ? new Vector(2, 0, 0) : BossFight.unit(flipper.getLocation().toVector().subtract(f.center.toVector()).setY(0)).multiply(2);
            pile(6);
            talk(switch (step) {
                case 0 -> BossFight.pick("ow. okay. beginner's luck.", "OW. ...one more.");
                case 1 -> BossFight.pick("HA. nice. no, really nice.", "ow! you're good. one more?");
                default -> BossFight.pick("you're SO good at this. stay.", "ow. I'm not even mad. stay.");
            });
            return;
        }
        if (stageAt == SPIN + 2) good.spin = 0; // where it was all along
        if (stageAt == SPIN + 4) {
            String c = good.back.word;
            talk(step < 2 ? BossFight.pick("it was " + c + ". one more!", c + ". so close, buddy.") : BossFight.pick("it was " + c + ". again. please.", "aw. " + c + ". don't go."));
        }
        if (flipper != null && stageAt > SPIN / 2 && stageAt < 24 && stageAt % 3 == 0) f.lineWarn(picked.p, BossFight.bodyCenter(flipper), RED);
        if (stageAt < 24) return;
        if (flipper != null) {
            UUID id = flipper.getUniqueId();
            debts.merge(id, LOSE[step] + pot * 2, Math::max);
            int n = wrong.merge(id, 1, Integer::sum);
            tip(flipper, step == 3 ? "No coin now. Listen for his heart." : n == 1 ? "His mouth lies. His coin doesn't."
                    : "By the right card his coin stops and he shuts up.", 80);
        }
        takeBack(0.02 + 0.01 * pot);
        pot = 0;
        go(Stage.LOST);
    }

    /** Takes what the card was worth off him. False when the engine wouldn't have it yet, so it's tried again next tick. */
    private boolean pay() {
        Player by = flipper != null && f.isFighter(flipper) ? flipper : mark;
        double want = step == 3 ? f.hp + 1 : f.maxHp * WIN[step] * (1 + 0.3 * pot), most = step == 3 ? want : f.hp - third() * FLOOR;
        if (by == null) {
            f.hp = Math.max(1, f.hp - Math.min(want, most));
            return true;
        }
        double k = 0.85 * f.kit.power(by) * f.gear(by) * f.plugin.progress().dealing(by, f.friend.id) * f.damageTaken;
        double d = step == 3 ? want : Math.min(want * k / 0.85, most); // worse gear, smaller win; but all in is all in
        if (d < 1) return true;
        paying = true;
        try {
            f.damage(by, d / k, f.body);
        } finally {
            paying = false;
        }
        return f.hp < before || stageAt > 60;
    }

    /** What the house wins it keeps, but never more than he sat down with. */
    private void takeBack(double part) {
        double most = third() * (step == 3 ? ALL_IN : 1);
        if (f.hp >= most) return;
        f.hp = Math.min(most, f.hp + f.maxHp * part);
        f.w.spawnParticle(Particle.HAPPY_VILLAGER, f.chest(), 14, 0.6, 0.9, 0.6);
    }

    /** Knocked off his chips: this is when to hit him. */
    private void tilt() {
        if (stageAt % 3 == 0) f.w.spawnParticle(Particle.CRIT, f.pos.clone().add(0, f.scale * 2, 0), 3, 0.4, 0.1, 0.4, 0.05);
        boolean out = f.hp <= third() * FLOOR + 0.5;
        if (stageAt < (out ? 22 : 55)) return;
        f.contactDamage = SEATED;
        next();
    }

    private void shove() {
        if (stageAt == 1) {
            f.contactDamage = SEATED;
            call();
            close(big * 0.85, 30);
            pile(30);
            for (Player p : players()) {
                Screen.title(p, Title.title(Component.text("ALL IN", NamedTextColor.RED).decorate(TextDecoration.BOLD),
                        Component.text("no coin. just his heart.", NamedTextColor.GRAY),
                        Title.Times.times(Duration.ofMillis(50), Duration.ofMillis(1500), Duration.ofMillis(300))));
            }
            f.sound(Sound.ENTITY_WARDEN_ROAR, 1.4f, 1.3f);
        }
        if (stageAt % 5 == 0 && stageAt < 30) {
            f.w.playSound(f.center, Sound.BLOCK_WOODEN_TRAPDOOR_CLOSE, 1.4f, 0.5f + stageAt / 60f);
            f.w.spawnParticle(Particle.ITEM, f.pos, 14, 0.8, 0.2, 0.8, 0.12, new ItemStack(Material.GOLD_NUGGET));
        }
        if (stageAt == 34) talk("everything I got. on you.");
        if (stageAt < 44) return;
        go(Stage.DEAL);
    }

    // ================================================================ him

    private void wearShades() {
        shades = block(f.pos, face, Material.BLACK_CONCRETE);
        shape(shades, 0.9f, 0.22f, 0.07f, null, 0);
        f.sound(Sound.ITEM_ARMOR_EQUIP_LEATHER, 2f, 1.2f);
        talk("one sec. sunglasses.");
    }

    /** The further behind he is, the better friends you are. */
    private void call() {
        f.body.customName(Component.text(step == 1 ? "Alex :)" : step == 2 ? "your friend Alex" : "your best friend", f.color()).decorate(TextDecoration.BOLD));
    }

    /** Everything you can read off him: where he looks, the coin, the shaking, the sweat. */
    private void him(int at) {
        boolean down = stage == Stage.TILT;
        Location seat = f.center.clone().add(0, down ? 0 : potHeight(), 0);
        if (down) seat.add(fell);
        f.pos = BossFight.toward(f.pos, seat, down ? 0.35 : 0.2);

        LivingEntity look = mark != null ? mark : f.target();
        float want = look == null ? face : BossFight.yawTo(f.pos, look.getLocation());
        if (step == 0 && stage == Stage.OPEN && !scared && clock % 36 < 11) want = BossFight.yawTo(f.pos, good.p); // can't help himself
        float off = ((want - face) % 360 + 540) % 360 - 180;
        face += Math.max(-22, Math.min(22, off));
        f.overrideYaw = face;

        Location head = f.pos.clone().add(0, f.scale * 1.9, 0);
        if (scared) {
            f.pos.add(BossFight.rng().nextDouble(-0.05, 0.05), 0, BossFight.rng().nextDouble(-0.05, 0.05));
            if (nearFor % (step == 3 ? 8 : 10) == WATCH) {
                f.sound(Sound.ENTITY_WARDEN_HEARTBEAT, 2f, step == 3 ? 1.3f : 1.1f);
                f.w.spawnParticle(Particle.DAMAGE_INDICATOR, f.chest(), 2, 0.2, 0.2, 0.2, 0.05); // the same beat, for anyone playing on mute
            }
            if (at % 4 == 0) f.w.spawnParticle(Particle.FALLING_WATER, head, 1, 0.3, 0.05, 0.3, 0);
        }
        if (sweated > 0) {
            sweated--;
            f.w.spawnParticle(Particle.SPLASH, head, 12, 0.4, 0.2, 0.4, 0.1);
        }

        double r = Math.toRadians(face), fx = -Math.sin(r), fz = Math.cos(r);
        // the coin falls back into his hand and stays there; far enough behind he remembers to start again
        boolean frozen = scared && (step < 2 || nearFor < 30);
        if (!frozen || coinAt % TOSS != 0) coinAt++;
        double u = coinAt % TOSS / (double) TOSS;
        boolean has = !down && step < 3 && stage != Stage.SHOVE;
        if (has && coinAt % TOSS == 0 && !frozen) f.sound(Sound.BLOCK_CHAIN_PLACE, 0.8f, 1.9f);
        put(coin, f.pos.clone().add(fx * 0.7 - fz * 0.95, f.scale * 1.05 + 1.9 * 4 * u * (1 - u), fz * 0.7 + fx * 0.95), face, 1);
        Quaternionf flip = new Quaternionf().rotateX((float) (u * Math.PI * 4));
        coin.setInterpolationDelay(0);
        coin.setInterpolationDuration(1);
        float s = has ? 0.6f : 0.001f;
        coin.setTransformation(new Transformation(flip.transform(new Vector3f(-s / 2, -s * 0.09f, -s / 2)), flip, new Vector3f(s, s * 0.18f, s), new Quaternionf()));
        coin.setGlowing(has);
        if (shades != null) put(shades, f.pos.clone().add(fx * f.scale * 0.25, f.scale * 1.61, fz * f.scale * 0.25), face, 1);

        put(sign, f.pos.clone().add(0, f.scale * 2.35, 0), 0, 1);
        if (at % 5 == 0) {
            Component c = Component.empty();
            if (stage == Stage.OPEN) {
                int bars = Math.max(0, Math.min(10, (int) Math.ceil(clock * 10.0 / CLOCK[step])));
                NamedTextColor col = clock <= 60 ? NamedTextColor.RED : NamedTextColor.GOLD;
                c = Component.text("|".repeat(bars), col).append(Component.text("|".repeat(10 - bars), NamedTextColor.DARK_GRAY));
                if (mark != null && players().size() > 1) c = Component.text(mark.getName() + "\n", NamedTextColor.WHITE).append(c);
            }
            write(sign, c, 2.4f);
        }
        if (mark != null && players().size() > 1 && at % 5 == 0 && stage == Stage.OPEN) f.ringParticles(mark.getLocation(), 0.9, GOLD, 0.9f);
    }

    // ================================================================ what he does to you meanwhile

    private void attack() {
        discs.removeIf(d -> !d.tick());
        if (rake != null && !rake.tick()) rake = null;
        if (stage == Stage.TILT || stage == Stage.SHOVE || --attackIn > 0) return;
        attackIn = ATTACK[step];
        int k = attacks++;
        if (step >= 1 && k % 3 == 1 && rake == null) {
            rake = new Rake();
            return;
        }
        LivingEntity tg = f.pickTarget(k);
        if (tg != null) discs.add(new Disc(tg, step == 2 ? 38 : 42));
        if (step == 3 && targets().size() > 1) discs.add(new Disc(f.pickTarget(k + 1), 44));
    }

    /** A chip the size of a table, spinning on its edge the way coins do: faster and lower, faster and lower, flat. */
    private final class Disc {
        static final double R = 2.3;
        final ItemDisplay e;
        final UUID tg;
        final int len;
        final Location at;
        int age;
        float yaw;
        double rattle;

        Disc(LivingEntity tg, int len) {
            this.tg = tg.getUniqueId();
            this.len = len;
            at = f.floorAt(tg.getLocation());
            f.inside(at);
            e = f.w.spawn(at.clone().add(0, 8, 0), ItemDisplay.class, d -> {
                own(d);
                d.setItemStack(BossFight.look(step == 3 ? "music_disc_pigstep" : "music_disc_13"));
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTeleportDuration(1);
                float s = (float) (R * 2 * 16 / 14);
                d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(s, s, s), new Quaternionf()));
            });
            f.w.playSound(at, Sound.ITEM_TRIDENT_RIPTIDE_1, 0.7f, 1.8f);
        }

        boolean tick() {
            age++;
            double k = Math.min(1, age / (double) len), tilt = 90 * Math.pow(k, 3);
            if (age < len - 16) { // wobbles after you, then makes up its mind
                for (LivingEntity t : targets()) {
                    if (!t.getUniqueId().equals(tg)) continue;
                    Location to = f.floorAt(t.getLocation());
                    f.inside(to);
                    Location n = BossFight.toward(at, to, 0.15);
                    at.set(n.getX(), n.getY(), n.getZ());
                }
            }
            if (age <= len) {
                yaw += 24 + (float) k * 30;
                Location l = at.clone().add(0, R * Math.cos(Math.toRadians(tilt)) + 0.12 + Math.max(0, 8 - age) * 0.9, 0);
                l.setYaw(yaw);
                l.setPitch((float) tilt);
                e.teleport(l);
                if (age % 3 == 0) f.ringParticles(at, R, age > len - 16 ? RED : GOLD, age > len - 16 ? 1.3f : 0.9f);
                rattle += 0.1 + k * k * 0.55;
                if (age > 8 && rattle >= 1) {
                    rattle = 0;
                    f.w.playSound(at, Sound.BLOCK_COPPER_HIT, 1.3f, 0.7f + (float) k * 1.2f);
                }
            }
            if (age == len) {
                f.w.playSound(at, Sound.BLOCK_ANVIL_LAND, 0.9f, 0.7f);
                f.w.spawnParticle(Particle.CLOUD, at.clone().add(0, 0.2, 0), 20, 1.4, 0.05, 1.4, 0.08);
                for (LivingEntity t : targets()) {
                    Location l = t.getLocation();
                    if (Math.hypot(l.getX() - at.getX(), l.getZ() - at.getZ()) > R || l.getY() > f.floorY + 1.6) continue;
                    if (f.hurt(t, 6 + step * 0.8)) t.setVelocity(t.getVelocity().setY(0.5));
                }
            }
            if (age < len + 8) return true;
            remove();
            return false;
        }

        void remove() {
            drop(e);
        }
    }

    /** The stick a croupier pulls the chips in with, once round the table at shin height. Jump it. */
    private final class Rake {
        final List<BlockDisplay> parts = new ArrayList<>();
        final int arms = step == 3 ? 2 : 1, dir = BossFight.rng().nextBoolean() ? 1 : -1;
        final double speed = step == 3 ? 5.5 : step == 2 ? 5.2 : 4.6;
        final Set<UUID> hit = new HashSet<>(); // once each: the shove can put you back in front of it
        double deg;
        int age;

        Rake() {
            LivingEntity tg = mark != null ? mark : f.target();
            double at = tg == null ? 0 : angle(tg.getLocation());
            deg = at - dir * (arms == 2 ? 90 : 160);
            float len = (float) table - 0.5f;
            for (int k = 0; k < arms; k++) {
                BlockDisplay stick = block(f.center, 0, Material.STRIPPED_BIRCH_WOOD), blade = block(f.center, 0, Material.RED_CONCRETE);
                shape(stick, 0.2f, 0.2f, len - 1, new Vector3f(-0.1f, -0.1f, 1), 0);
                shape(blade, 2.2f, 0.5f, 0.2f, new Vector3f(-1.1f, -0.25f, len - 0.2f), 0);
                parts.add(stick);
                parts.add(blade);
            }
            place();
            f.sound(Sound.BLOCK_LADDER_STEP, 2f, 0.5f);
        }

        double angle(Location l) {
            return Math.toDegrees(Math.atan2(l.getZ() - f.center.getZ(), l.getX() - f.center.getX()));
        }

        void place() {
            // held up and drawn back first, so you see where it starts and which way it's going
            double up = age < 14 ? 3 : age < 20 ? 3 - (age - 14) * 0.44 : 0.36, back = age < 20 ? dir * 24 * Math.min(1, age / 10.0) : 0;
            for (int k = 0; k < parts.size(); k++) {
                put(parts.get(k), f.center.clone().add(0, up, 0), (float) (deg - back + k / 2 * 180) - 90, 1);
            }
        }

        boolean tick() {
            age++;
            if (age == 20) f.w.playSound(f.center, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.6f, 0.5f);
            if (age > 20) {
                double was = deg;
                deg += dir * speed;
                if (age % 6 == 0) f.w.playSound(f.center, Sound.BLOCK_WOOD_STEP, 1.2f, 0.6f);
                for (LivingEntity t : targets()) {
                    Location l = t.getLocation();
                    double d = Math.hypot(l.getX() - f.center.getX(), l.getZ() - f.center.getZ());
                    if (d < 0.9 || d > table + 0.4 || l.getY() > f.floorY + 0.55 || hit.contains(t.getUniqueId())) continue;
                    for (int k = 0; k < arms; k++) {
                        double ahead = norm((angle(l) - was - k * 180) * dir);
                        if (ahead < 0 || ahead > speed + 1.5) continue;
                        if (!f.hurt(t, 6 + step * 0.8)) continue;
                        hit.add(t.getUniqueId());
                        double a = Math.toRadians(angle(l) + dir * 125); // along with it and inwards: it's for raking in, not off the table
                        t.setVelocity(new Vector(Math.cos(a) * 0.7, 0.42, Math.sin(a) * 0.7));
                    }
                }
            }
            place();
            if (age < 20 + 360 / speed / arms * (arms == 2 ? 1.6 : 1)) return true;
            remove();
            return false;
        }

        static double norm(double deg) {
            return ((deg % 360) + 540) % 360 - 180;
        }

        void remove() {
            for (BlockDisplay d : parts) drop(d);
        }
    }

    /** What's owed gets paid: a dash only puts it off. */
    private void collect() {
        if (debts.isEmpty()) return;
        for (LivingEntity e : targets()) {
            Double owed = debts.get(e.getUniqueId());
            if (owed == null || f.kit.safe(e)) continue;
            debts.remove(e.getUniqueId());
            f.lineWarn(f.chest(), BossFight.bodyCenter(e), RED);
            f.w.playSound(e.getLocation(), Sound.ENTITY_EVOKER_FANGS_ATTACK, 1.4f, 0.8f);
            f.hurt(e, owed);
        }
    }

    // ================================================================ leaving

    private double away(Entity e) {
        Location l = e.getLocation();
        return Math.hypot(l.getX() - f.center.getX(), l.getZ() - f.center.getZ());
    }

    private void pull(Player p) {
        Vector in = f.center.toVector().subtract(p.getLocation().toVector()).setY(0);
        double d = Math.max(0.1, in.length()), high = p.getLocation().getY() - f.floorY;
        p.setVelocity(in.multiply(Math.min(1.7, d * 0.13) / d).setY(high > 3 ? -1 : 0.35));
        f.w.playSound(p.getLocation(), Sound.BLOCK_CHAIN_BREAK, 1.4f, 0.6f);
    }

    /** Off the table (or up out of reach of it): told once, then dragged back, and it costs more every time. */
    private void edge(int at) {
        for (Player p : players()) {
            boolean gone = away(p) > table + 0.7, high = p.getLocation().getY() > f.floorY + 5.5;
            UUID id = p.getUniqueId();
            if (!gone && !high) {
                out.remove(id);
                continue;
            }
            int n = out.merge(id, 1, Integer::sum), wait = high && !gone ? 50 : 20;
            if (at < 50) wait += 20;
            if (n == 2) {
                f.kit.note(p, Component.text(high && !gone ? "GET DOWN HERE" : "SIT BACK DOWN", NamedTextColor.RED).decorate(TextDecoration.BOLD));
                p.playSound(p, Sound.BLOCK_CHAIN_PLACE, 1.5f, 0.5f);
                if (chat < 40 && !scared) talk(step < 2 ? BossFight.pick("where you going?", "hey. we're mid-hand.") : BossFight.pick("please sit down. please.", "no no no. stay. sit."));
            }
            if (n % 4 == 0) f.lineWarn(f.chest(), BossFight.bodyCenter(p), GOLD);
            if (n < wait) continue;
            out.put(id, 0);
            int times = yanks.merge(id, 1, Integer::sum);
            pull(p);
            debts.merge(id, 4.0 + Math.min(8, times * 1.5), Math::max);
        }
    }

    // ================================================================ odds and ends

    private void tip(Player p, String s, int ticks) {
        tips.put(p.getUniqueId(), new Tip(s, ticks));
    }

    private void tipAll(String s, int ticks) {
        for (Player p : players()) tip(p, s, ticks);
    }

    private void tips() {
        for (Player p : players()) {
            Tip x = tips.get(p.getUniqueId());
            if (x == null) continue;
            if (x.left % 20 == 0) f.kit.note(p, x.text);
            if (--x.left <= 0) tips.remove(p.getUniqueId());
        }
    }

    private void own(Entity e) {
        NpcBody.markOwned(e, "boss:" + f.friend.id);
        e.setPersistent(false);
        props.add(e);
    }

    private void drop(Entity e) {
        if (e == null) return;
        f.extraBodies.remove(e);
        props.remove(e);
        e.remove();
    }

    private static Location turned(Location at, float yaw) {
        Location l = at.clone();
        l.setYaw(yaw);
        l.setPitch(0);
        return l;
    }

    private static void put(Display d, Location at, float yaw, int over) {
        if (d.getTeleportDuration() != over) d.setTeleportDuration(over);
        d.teleport(turned(at, yaw));
    }

    private BlockDisplay block(Location at, float yaw, Material m) {
        return f.w.spawn(turned(at, yaw), BlockDisplay.class, d -> {
            own(d);
            d.setBlock(m.createBlockData());
            d.setBrightness(new Display.Brightness(15, 15));
        });
    }

    /** Sizes a block, {@code from} being its near bottom corner; null centres it. */
    private static void shape(BlockDisplay d, float x, float y, float z, Vector3f from, int over) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(over);
        d.setTransformation(new Transformation(from != null ? from : new Vector3f(-x / 2, -y / 2, -z / 2), new Quaternionf(), new Vector3f(x, y, z), new Quaternionf()));
    }

    private TextDisplay text(Location at, float yaw, boolean faceYou) {
        return f.w.spawn(turned(at, yaw), TextDisplay.class, d -> {
            own(d);
            d.setBillboard(faceYou ? Display.Billboard.CENTER : Display.Billboard.FIXED);
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setShadowed(true);
            d.setBrightness(new Display.Brightness(15, 15));
        });
    }

    private static void write(TextDisplay d, Component c, float size) {
        d.text(c);
        d.setTransformation(new Transformation(new Vector3f(0, -0.125f * size, 0), new Quaternionf(), new Vector3f(size, size, size), new Quaternionf()));
    }

    @Override
    void release(Player p) {
        UUID id = p.getUniqueId();
        out.remove(id);
        debts.remove(id);
        tips.remove(id);
        if (p.equals(mark)) mark = null;
        if (p.equals(flipper)) flipper = null;
    }

    @Override
    void stop() {
        gone = true;
        clearCards(false);
        for (Entity e : new ArrayList<>(props)) drop(e);
        discs.clear();
        rake = null;
        f.overrideYaw = null;
        f.contactDamage = 8;
    }
}
