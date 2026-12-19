package dev.friendnpcs.faith;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** The first-join choice, the rules pages, and the /faith menu. */
final class FaithMenus {

    private FaithMenus() {}

    // ---------------------------------------------------------------- first join

    static void choose(FaithManager m, Player p) {
        List<Component> body = List.of(
                Component.text("Before you start: what do you believe?", NamedTextColor.WHITE),
                Component.text("Your faith comes with rules and blessings that roughly balance out. "
                        + "You can change later, but it takes some doing.", NamedTextColor.GRAY));
        List<Menus.Button> buttons = new ArrayList<>();
        for (Faith f : Faith.values()) {
            String label = f.religious() ? f.display : "None";
            buttons.add(new Menus.Button(Component.text(label, f.color), pl -> preview(m, pl, f)));
        }
        Menus.show(p, Component.text("Choose your faith"), body, buttons, false);
    }

    private static void preview(FaithManager m, Player p, Faith f) {
        List<Component> body = new ArrayList<>(page(f));
        Menus.show(p, Component.text(f.religious() ? f.display : "No religion", f.color), body, List.of(
                new Menus.Button(Component.text(f.religious() ? "I'm " + f.adjective : "I don't follow any religion", f.color), pl -> {
                    if (m.faith(pl) != null) return;
                    m.setFaith(pl, f);
                    if (f.religious()) {
                        FaithManager.tell(pl, "You're " + f.adjective + ". " + f.practice, f.color);
                        FaithManager.tell(pl, "/faith shows your rules, piety and the calendar.", NamedTextColor.GRAY);
                    } else {
                        FaithManager.tell(pl, "No religion. No rules, no blessings. /faith if you change your mind.", NamedTextColor.GRAY);
                    }
                    pl.closeDialog();
                }),
                Menus.Button.of("Back", pl -> choose(m, pl))), false);
    }

    static List<Component> page(Faith f) {
        List<Component> out = new ArrayList<>();
        if (!f.religious()) {
            out.add(Component.text("No rules to follow and no blessings to earn.", NamedTextColor.WHITE));
            out.add(Component.text("Joining a religion later takes that faith's full path. "
                    + "Leaving one to become an atheist takes a trip through the Nether.", NamedTextColor.GRAY));
            return out;
        }
        out.add(Component.text("How to pray: " + f.practice, NamedTextColor.WHITE));
        out.add(Component.text("Rules", NamedTextColor.RED));
        for (String r : f.rules) out.add(Component.text("• " + r, NamedTextColor.GRAY));
        out.add(Component.text("Blessings", NamedTextColor.GREEN));
        for (String b : f.blessings) out.add(Component.text("• " + b, NamedTextColor.GRAY));
        out.add(Component.text("Piety starts at " + FaithManager.START_PIETY + ". Blessings start at 50. Breaking a rule costs piety "
                + "and hurts: slowness, sickness, and lightning for grave sins or a 3rd sin in a day. 5 sins in a day "
                + "and you're shunned until tomorrow. A day with no practice costs 12. Below 10 you're weak and unlucky; "
                + "at 0, worse.", NamedTextColor.DARK_GRAY));
        return out;
    }

    static void rules(FaithManager m, Player p, Faith f, Runnable back) {
        List<Component> body = new ArrayList<>(page(f));
        List<String> cal = FaithManager.calendar(f);
        if (!cal.isEmpty()) {
            body.add(Component.text("Calendar (today is day " + (FaithManager.cycle() + 1) + " of 28, weekday "
                    + (FaithManager.weekday() + 1) + " of 7)", NamedTextColor.AQUA));
            for (String c : cal) body.add(Component.text("• " + c, NamedTextColor.GRAY));
        }
        Menus.show(p, Component.text(f.display, f.color), body, List.of(Menus.Button.of("Back", pl -> back.run())), true);
    }

    // ---------------------------------------------------------------- /faith

    static void main(FaithManager m, Player p) {
        Faith f = m.faith(p);
        if (f == null) {
            choose(m, p);
            return;
        }
        Runnable reopen = () -> main(m, p);
        List<Component> body = new ArrayList<>();
        List<Menus.Button> buttons = new ArrayList<>();
        if (f.religious()) {
            int piety = m.piety(p);
            body.add(Component.text(f.adjective + " · piety " + piety + " (" + FaithManager.tier(piety) + ")", f.color));
            body.add(Component.text("Today: " + m.doneToday(p, "prayed").size() + "/" + FaithManager.dailyKeys(f) + " practices"
                    + (FaithManager.occasion(f).isEmpty() ? "" : " · " + FaithManager.occasion(f)), NamedTextColor.GRAY));
            buttons.add(Menus.Button.of("My rules and calendar", pl -> rules(m, pl, f, reopen)));
            Location place = m.clergy.place(f);
            if (place != null) {
                body.add(Component.text("The " + f.place + ": " + place.getBlockX() + ", " + place.getBlockY() + ", "
                        + place.getBlockZ(), NamedTextColor.DARK_GRAY));
            }
        } else {
            body.add(Component.text("No religion.", NamedTextColor.GRAY));
        }

        Faith target = m.journeys.target(p);
        if (target != null) {
            body.add(Component.text(target == Faith.NONE ? "Losing your faith:" : "Becoming " + target.adjective + ":", target.color));
            body.addAll(m.journeys.describe(p));
            Location tp = m.clergy.place(target);
            if (tp == null) {
                buttons.addAll(m.journeys.actions(p, reopen));
            } else if (target.religious()) {
                body.add(Component.text("Talk to the " + target.clergy + " at " + tp.getBlockX() + ", " + tp.getBlockY() + ", "
                        + tp.getBlockZ() + " for offerings and the last step.", NamedTextColor.DARK_GRAY));
            }
            buttons.add(Menus.Button.of("Give up on this", pl -> Menus.show(pl, Component.text("Stop?"),
                    List.of(Component.text("You'll lose all progress.", NamedTextColor.RED)),
                    List.of(Menus.Button.of("Yes, stop", pl2 -> {
                        m.journeys.cancel(pl2);
                        main(m, pl2);
                    }), Menus.Button.of("No", pl2 -> main(m, pl2))), true)));
        } else {
            buttons.add(Menus.Button.of("Change faith...", pl -> change(m, pl)));
        }
        buttons.add(Menus.Button.of("Close", Player::closeDialog));
        Menus.show(p, Component.text("Faith"), body, buttons, true);
    }

    private static void change(FaithManager m, Player p) {
        Faith mine = m.faith(p);
        List<Component> body = new ArrayList<>();
        body.add(Component.text("Every faith has its own way in. Leaving religion behind means going to the Nether.",
                NamedTextColor.GRAY));
        int cd = m.journeys.cooldown(p);
        if (cd > 0) body.add(Component.text("You changed recently. Wait " + cd + " more day" + (cd == 1 ? "" : "s") + ".",
                NamedTextColor.RED));
        List<Menus.Button> buttons = new ArrayList<>();
        for (Faith f : Faith.values()) {
            if (f == mine) continue;
            String label = f.religious() ? f.display : "Become an atheist";
            buttons.add(new Menus.Button(Component.text(label, f.color), pl -> startFromMenu(m, pl, f)));
        }
        buttons.add(Menus.Button.of("Back", pl -> main(m, pl)));
        Menus.show(p, Component.text("Change faith"), body, buttons, true);
    }

    private static void startFromMenu(FaithManager m, Player p, Faith f) {
        String why = m.journeys.cannotStart(p, f);
        List<Component> body = new ArrayList<>();
        if (why != null) {
            body.add(Component.text(why, NamedTextColor.RED));
            Menus.show(p, Component.text(f.display, f.color), body, List.of(Menus.Button.of("Back", pl -> change(m, pl))), true);
            return;
        }
        Location place = m.clergy.place(f);
        for (Journeys.Step s : Journeys.steps(f)) body.add(Component.text("• " + s.text(), NamedTextColor.GRAY));
        if (f.religious() && place != null) {
            body.add(0, Component.text("Start by talking to the " + f.clergy + " at the " + f.place + ": "
                    + place.getBlockX() + ", " + place.getBlockY() + ", " + place.getBlockZ() + ".", NamedTextColor.WHITE));
            Menus.show(p, Component.text(f.display, f.color), body, List.of(Menus.Button.of("Back", pl -> change(m, pl))), true);
            return;
        }
        if (f.religious()) {
            body.add(0, Component.text("There's no " + f.place + " on this server, so you'll do this on your own.", NamedTextColor.WHITE));
        } else {
            body.add(0, Component.text("Atheism. Here's what it takes:", NamedTextColor.WHITE));
        }
        Menus.show(p, Component.text(f.religious() ? f.display : "Atheism", f.color), body, List.of(
                Menus.Button.of("Begin", pl -> {
                    m.journeys.start(pl, f);
                    main(m, pl);
                }),
                Menus.Button.of("Back", pl -> change(m, pl))), true);
    }

    static void calendar(FaithManager m, Player p) {
        p.sendMessage(Component.text("Day " + (FaithManager.cycle() + 1) + " of 28 · weekday " + (FaithManager.weekday() + 1)
                + " of 7", NamedTextColor.AQUA));
        for (Faith f : Faith.values()) {
            if (!f.religious()) continue;
            String occ = FaithManager.occasion(f);
            p.sendMessage(Component.text(f.display + ": ", f.color)
                    .append(Component.text(occ.isEmpty() ? "ordinary day" : occ, NamedTextColor.WHITE)));
        }
    }
}
