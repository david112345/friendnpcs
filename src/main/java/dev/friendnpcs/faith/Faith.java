package dev.friendnpcs.faith;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import java.util.List;
import java.util.Locale;

/**
 * The faiths a player can follow. Each one has rules (the downs) and blessings (the ups),
 * tuned so they roughly balance out. None has neither.
 *
 * Calendar: one Minecraft day is one "day"; festivals repeat on a 28-day cycle,
 * weekly days use day % 7. See FaithManager for the actual checks.
 */
public enum Faith {

    ISLAM("Islam", "Muslim", NamedTextColor.DARK_GREEN, "Imam", "Mosque", "bismillah",
            "Pray the five daily prayers (crouch, empty hand, head bowed) in their windows: "
                    + "Fajr before dawn, Dhuhr at midday, Asr in the afternoon, Maghrib at sunset, Isha at night.",
            List.of(
                    "Pray the five daily prayers in their time windows.",
                    "No pork. No intoxicants (yes, that includes Landon's brownies).",
                    "Ramadan (days 1-3 of every 28): no eating in daylight. Break the fast at sunset.",
                    "Jumu'ah (every 7th day): pray Dhuhr at the mosque for a big bonus.",
                    "Say \"bismillah\" in chat before you eat for a small bonus."),
            List.of(
                    "Devout (50+): your hunger drains 25% slower. 40% at 80+.",
                    "Exemplary (80+): every prayer gives Regeneration.",
                    "Eid al-Fitr (day 4) and Eid al-Adha (day 17): festival gifts when you pray.")),

    CHRISTIANITY("Christianity", "Christian", NamedTextColor.GOLD, "Pastor", "Church", "amen",
            "Pray in the morning and in the evening (crouch, empty hand, head bowed).",
            List.of(
                    "Pray every morning and every evening.",
                    "Sunday (every 7th day) is a day of rest: no building or mining before noon.",
                    "Lent (days 8-11 of every 28): no meat. Fish is fine.",
                    "Say \"amen\" (grace) in chat before you eat for a small bonus."),
            List.of(
                    "Devout (50+): when you pray, you and everyone near you get Regeneration.",
                    "Exemplary (80+): saving grace. Once every 3 days, a killing blow leaves you alive.",
                    "Easter (day 12) and Christmas (day 25): festival gifts when you pray.")),

    JUDAISM("Judaism", "Jewish", NamedTextColor.BLUE, "Rabbi", "Synagogue", "baruch",
            "Pray three times a day facing east (crouch, empty hand, head bowed): "
                    + "Shacharit in the morning, Mincha in the afternoon, Maariv at night.",
            List.of(
                    "Pray three times a day, facing east.",
                    "Keep kosher: no pork, rabbit, pufferfish or tropical fish. Don't have milk within a minute of meat.",
                    "Shabbat, from sunset before every 7th day to sunset on it: no mining, building, crafting or lighting fires.",
                    "Passover (days 15-17 of every 28): no bread or cookies.",
                    "Say \"baruch\" in chat before you eat for a small bonus."),
            List.of(
                    "Devout (50+): 20% chance of double drops from ores. 30% at 80+.",
                    "Keep Shabbat and it's a real rest: Regeneration and Saturation all through it, and a bonus when it ends.",
                    "Rosh Hashanah (day 2), Passover (day 15) and Hanukkah (day 25): festival gifts.")),

    HINDUISM("Hinduism", "Hindu", NamedTextColor.RED, "Pandit", "Mandir", "om",
            "Morning puja and evening aarti: crouch with an empty hand, head bowed, within 4 blocks "
                    + "of a lit candle, lantern, torch, campfire or flower pot.",
            List.of(
                    "Morning puja and evening aarti near a light or flowers.",
                    "No beef. Never hurt a cow (or a mooshroom).",
                    "Ekadashi (days 11 and 25 of every 28): no bread or cookies.",
                    "Diwali (days 20-21): light the night. Holi (day 6): bring dye.",
                    "Say \"om\" in chat before you eat for a small bonus. Eat no meat all day for a bonus."),
            List.of(
                    "Devout (50+): karma. Mobs that hit you have a 20% chance to take the same damage back. 35% at 80+.",
                    "Feeding cows earns piety.",
                    "Holi (day 6) and Diwali (day 21): festival gifts when you pray.")),

    BUDDHISM("Buddhism", "Buddhist", NamedTextColor.YELLOW, "Monk", "Temple", "gratitude",
            "Meditate: crouch with an empty hand and hold perfectly still for 10 seconds, "
                    + "morning and evening, with no hostile mob nearby.",
            List.of(
                    "Meditate every morning and evening.",
                    "Don't kill animals. Killing a monster that never threatened you also counts against you.",
                    "No intoxicants (Landon's brownies).",
                    "Full and new moons are Uposatha days: meditate at night for a bonus.",
                    "Say \"gratitude\" in chat before you eat for a small bonus."),
            List.of(
                    "Devout (50+): rebirth. Keep half your XP levels when you die. All of them at 80+.",
                    "Exemplary (80+): meditation gives Absorption.",
                    "Vesak (day 15): festival gifts when you meditate.")),

    NONE("None", "Atheist", NamedTextColor.GRAY, null, null, null,
            "Nothing to do.",
            List.of("No rules."),
            List.of("No blessings."));

    public final String display;
    public final String adjective;
    public final TextColor color;
    public final String clergy;
    public final String place;
    public final String graceWord;
    public final String practice;
    public final List<String> rules;
    public final List<String> blessings;

    Faith(String display, String adjective, TextColor color, String clergy, String place, String graceWord,
          String practice, List<String> rules, List<String> blessings) {
        this.display = display;
        this.adjective = adjective;
        this.color = color;
        this.clergy = clergy;
        this.place = place;
        this.graceWord = graceWord;
        this.practice = practice;
        this.rules = rules;
        this.blessings = blessings;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean religious() {
        return this != NONE;
    }

    public static Faith parse(String s) {
        if (s == null) return null;
        String k = s.trim().toUpperCase(Locale.ROOT);
        return switch (k) {
            case "MUSLIM" -> ISLAM;
            case "CHRISTIAN" -> CHRISTIANITY;
            case "JEWISH" -> JUDAISM;
            case "HINDU" -> HINDUISM;
            case "BUDDHIST" -> BUDDHISM;
            case "ATHEIST", "ATHEISM" -> NONE;
            default -> {
                try {
                    yield valueOf(k);
                } catch (IllegalArgumentException e) {
                    yield null;
                }
            }
        };
    }
}
