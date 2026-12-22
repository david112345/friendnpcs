package dev.friendnpcs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Titles, subtitles and the action bar, made to fit. The game draws all three on one line and lets them run off both
 * sides of the window, so anything too wide is cut into captions that follow each other instead.
 *
 * On automatic GUI scale the window is at least about 411 units wide (16:10; 427 on 16:9). A title is drawn four
 * times the size of chat, a subtitle twice, the action bar once.
 */
public final class Screen {

    static final int TITLE = 96, SUBTITLE = 194, BAR = 390;

    private static final class Now {
        int title;
        int bar;
        String paging;
    }

    private static final Map<UUID, Now> NOW = new HashMap<>();

    private Screen() {
    }

    private static Now now(Player p) {
        return NOW.computeIfAbsent(p.getUniqueId(), k -> new Now());
    }

    static void forget(UUID id) {
        NOW.remove(id);
    }

    private static void later(long ticks, Runnable r) {
        Plugin plugin = JavaPlugin.getProvidingPlugin(Screen.class);
        if (plugin.isEnabled()) Bukkit.getScheduler().runTaskLater(plugin, r, ticks);
    }

    public static void title(Player p, Title t) {
        Now n = now(p);
        int id = ++n.title;
        List<Component> big = pages(t.title(), TITLE), small = pages(t.subtitle(), SUBTITLE);
        int steps = Math.max(big.size(), small.size());
        if (steps == 1) {
            p.showTitle(Title.title(big.getFirst(), small.getFirst(), t.times()));
            return;
        }
        Title.Times times = t.times() != null ? t.times() : Title.DEFAULT_TIMES;
        long each = times.stay().toMillis() / steps;
        long[] hold = new long[steps];
        long at = 0;
        for (int k = 0; k < steps; k++) {
            // words have to be up long enough to read; a slammed title doesn't need long
            hold[k] = Math.max(each, k < small.size() && small.size() > 1 ? 650 + 28L * plain(small.get(k)).length() : 400);
            boolean last = k == steps - 1;
            int step = k;
            Title page = Title.title(big.get(Math.min(k, big.size() - 1)), small.get(Math.min(k, small.size() - 1)),
                    Title.Times.times(k == 0 ? times.fadeIn() : Duration.ZERO, Duration.ofMillis(hold[k] + (last ? 0 : 200)),
                            last ? times.fadeOut() : Duration.ZERO));
            if (k == 0) p.showTitle(page);
            else later(Math.max(1, at / 50), () -> {
                if (!p.isOnline() || n.title > id) return;
                if (n.title == id) p.showTitle(page);
            });
            if (k > 0 && step < small.size()) {
                // something louder took the screen halfway through a sentence: the rest of it goes over the hotbar
                Component rest = small.get(step);
                later(Math.max(1, at / 50), () -> {
                    if (p.isOnline() && n.title != id) bar(p, rest);
                });
            }
            at += hold[k];
        }
    }

    public static void bar(Player p, Component c) {
        List<Component> pages = pages(c, BAR);
        Now n = now(p);
        if (pages.size() == 1) {
            n.bar++;
            n.paging = null;
            p.sendActionBar(pages.getFirst());
            return;
        }
        String text = plain(c);
        if (text.equals(n.paging)) return; // sent again to keep it up: it's still being read out
        n.paging = text;
        int id = ++n.bar;
        for (int k = 0; k < pages.size(); k++) {
            Component page = pages.get(k);
            if (k == 0) p.sendActionBar(page);
            else later(44L * k, () -> {
                if (p.isOnline() && n.bar == id) p.sendActionBar(page);
            });
        }
        later(44L * pages.size(), () -> {
            if (n.bar == id) n.paging = null;
        });
    }

    // ================================================================ measuring and cutting

    private record Word(String text, Style style, boolean spaced) {
        int width() {
            return Screen.width(text, style.hasDecoration(TextDecoration.BOLD));
        }
    }

    /** The text in as few lines as will fit, broken where someone would breathe and otherwise filled evenly. */
    static List<Component> pages(Component c, int max) {
        List<Word> words = new ArrayList<>();
        words(c, Style.empty(), words, new boolean[1]);
        if (width(words) <= max) return List.of(c);
        List<List<Word>> best = cut(words, max);
        List<Component> out = new ArrayList<>();
        for (List<Word> line : best) {
            TextComponent.Builder b = Component.text();
            for (int k = 0; k < line.size(); k++) {
                Word x = line.get(k);
                b.append(Component.text((k > 0 && x.spaced ? " " : "") + x.text, x.style));
            }
            out.add(b.build());
        }
        return out;
    }

    private static int width(List<Word> l) {
        int w = 0;
        for (int k = 0; k < l.size(); k++) w += l.get(k).width() + (k > 0 && l.get(k).spaced ? 5 : 0);
        return w;
    }

    private static List<List<Word>> cut(List<Word> words, int max) {
        int n = words.size();
        double[] cost = new double[n + 1]; // of everything from here on
        int[] next = new int[n + 1];
        for (int from = n - 1; from >= 0; from--) {
            cost[from] = Double.MAX_VALUE;
            for (int to = from + 1; to <= n; to++) {
                double w = width(words.subList(from, to)) / (double) max;
                if (w > 1 && to > from + 1) break;
                String end = words.get(to - 1).text;
                char last = end.charAt(end.length() - 1);
                double breath = to == n ? 0 : ".!?".indexOf(last) >= 0 ? -0.5 : last == ',' ? -0.25 : 0;
                double c = 2 + Math.max(0, 1 - w) * Math.max(0, 1 - w) + breath + cost[to]; // a line costs more than any gap
                if (c < cost[from]) {
                    cost[from] = c;
                    next[from] = to;
                }
            }
        }
        List<List<Word>> out = new ArrayList<>();
        for (int k = 0; k < n; k = next[k]) out.add(words.subList(k, next[k]));
        return out;
    }

    private static void words(Component c, Style from, List<Word> out, boolean[] space) {
        Style style = c.style().merge(from, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
        String text = c instanceof TextComponent t ? t.content() : plain(c.children(List.of()));
        StringBuilder w = new StringBuilder();
        for (int k = 0; k < text.length(); k++) {
            char ch = text.charAt(k);
            if (ch != ' ') w.append(ch);
            if (ch == ' ' || ch == '-' && w.length() > 1) {
                flush(w, style, out, space);
                if (ch == ' ') space[0] = true;
            }
        }
        flush(w, style, out, space);
        for (Component child : c.children()) words(child, style, out, space);
    }

    private static void flush(StringBuilder w, Style style, List<Word> out, boolean[] space) {
        if (w.isEmpty()) return;
        out.add(new Word(w.toString(), style, space[0]));
        w.setLength(0);
        space[0] = false;
    }

    private static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    /** Width in the default font, gaps between letters included. */
    static int width(String s, boolean bold) {
        int[] w = {0};
        s.codePoints().forEach(ch -> w[0] += glyph(ch) + (bold ? 1 : 0));
        return w[0];
    }

    private static int glyph(int ch) {
        if (ch > 0x17F) return ch == 0x2019 || ch == 0x2018 ? 3 : 9;
        return switch (ch) {
            case '!', '\'', ',', '.', ':', ';', 'i', '|' -> 2;
            case '`', 'l' -> 3;
            case ' ', '"', '(', ')', '*', 'I', '[', ']', 't', '{', '}' -> 4;
            case '<', '>', 'f', 'k' -> 5;
            case '@', '~' -> 7;
            default -> 6;
        };
    }
}
