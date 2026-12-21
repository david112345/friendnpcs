package dev.friendnpcs.webconsole;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.bukkit.Bukkit;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The web side: a login, the page itself, and a small API.
 *
 *   GET  /api/status          who's online, TPS, memory (JSON)
 *   GET  /api/events          live stream (server-sent events): log lines and status
 *   POST /api/command         run a console command (form field "command")
 *   GET  /api/complete?line=  suggestions, usage and errors for a command line (like the game)
 *   POST /api/login, /api/logout
 *
 * Only addresses in the config's allow list get an answer. Everything but the page and the login
 * needs a session cookie; anything that changes something also needs the X-WebConsole header,
 * which another site's page can't send, so links and forms elsewhere can't run commands.
 */
final class Web {

    private static final String COOKIE = "wc_session";
    private static final int MAX_STREAMS = 16;

    private final WebConsolePlugin plugin;
    private final LogTail tail;
    private HttpServer server;
    private ExecutorService pool;
    private final Map<String, Long> sessions = new ConcurrentHashMap<>();
    private final Map<String, int[]> failures = new ConcurrentHashMap<>(); // ip -> {count, lockedUntil seconds}
    private final AtomicInteger streams = new AtomicInteger();
    private final SecureRandom random = new SecureRandom();
    private final List<String> allow;

    Web(WebConsolePlugin plugin, LogTail tail) {
        this.plugin = plugin;
        this.tail = tail;
        this.allow = plugin.getConfig().getStringList("allow");
    }

    void start() throws IOException {
        int port = plugin.getConfig().getInt("port", 8123);
        String bind = plugin.getConfig().getString("bind", "0.0.0.0");
        server = HttpServer.create(new InetSocketAddress(bind, port), 32);
        pool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "WebConsole-HTTP");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(pool);
        server.createContext("/", this::handle);
        server.start();
    }

    void stop() {
        if (server != null) server.stop(0);
        if (pool != null) pool.shutdownNow();
    }

    void logoutAll() {
        sessions.clear();
    }

    // ================================================================ routing

    private void handle(HttpExchange ex) throws IOException {
        try {
            InetAddress from = ex.getRemoteAddress().getAddress();
            if (!allowed(from)) {
                send(ex, 403, "text/plain", "Not from this address. (Add it to allow: in plugins/WebConsole/config.yml.)");
                return;
            }
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            switch (path) {
                case "/", "/index.html" -> resource(ex, "web/index.html", "text/html; charset=utf-8");
                case "/app.js" -> resource(ex, "web/app.js", "text/javascript; charset=utf-8");
                case "/style.css" -> resource(ex, "web/style.css", "text/css; charset=utf-8");
                case "/api/login" -> {
                    if (!method.equals("POST") || !fromPage(ex)) {
                        send(ex, 405, "text/plain", "POST only");
                        return;
                    }
                    login(ex, from);
                }
                default -> {
                    if (!path.startsWith("/api/")) {
                        send(ex, 404, "text/plain", "Not found");
                        return;
                    }
                    if (session(ex) == null) {
                        send(ex, 401, "application/json", "{\"error\":\"login\"}");
                        return;
                    }
                    switch (path) {
                        case "/api/status" -> send(ex, 200, "application/json", plugin.status());
                        case "/api/events" -> events(ex);
                        case "/api/complete" -> complete(ex);
                        case "/api/command" -> {
                            if (!method.equals("POST") || !fromPage(ex)) {
                                send(ex, 405, "text/plain", "POST only");
                                return;
                            }
                            command(ex, from);
                        }
                        case "/api/logout" -> {
                            if (!method.equals("POST") || !fromPage(ex)) {
                                send(ex, 405, "text/plain", "POST only");
                                return;
                            }
                            sessions.remove(session(ex));
                            ex.getResponseHeaders().add("Set-Cookie", COOKIE + "=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict");
                            send(ex, 200, "application/json", "{}");
                        }
                        default -> send(ex, 404, "text/plain", "Not found");
                    }
                }
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            try {
                send(ex, 500, "text/plain", "Error: " + e.getMessage());
            } catch (IOException ignored) {
            }
        } finally {
            ex.close();
        }
    }

    // ================================================================ login

    private void login(HttpExchange ex, InetAddress from) throws IOException {
        String ip = from.getHostAddress();
        long now = System.currentTimeMillis() / 1000;
        int[] f = failures.computeIfAbsent(ip, k -> new int[2]);
        if (f[1] > now) {
            send(ex, 429, "application/json", "{\"error\":\"Too many tries. Wait a minute.\"}");
            return;
        }
        Map<String, String> form = form(ex);
        String given = form.getOrDefault("password", "");
        String real = plugin.password();
        boolean ok = !real.isEmpty() && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), real.getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            if (++f[0] >= 5) {
                f[0] = 0;
                f[1] = (int) (now + 60);
                plugin.getLogger().warning("5 wrong web console passwords from " + ip + ". Locked out for a minute.");
            }
            send(ex, 403, "application/json", "{\"error\":\"Wrong password.\"}");
            return;
        }
        failures.remove(ip);
        byte[] b = new byte[32];
        random.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        long days = Math.max(1, plugin.getConfig().getLong("session-days", 30));
        sessions.put(token, System.currentTimeMillis() + days * 86_400_000L);
        ex.getResponseHeaders().add("Set-Cookie", COOKIE + "=" + token + "; Path=/; Max-Age=" + days * 86400 + "; HttpOnly; SameSite=Strict");
        plugin.getLogger().info("Web console login from " + ip);
        send(ex, 200, "application/json", "{}");
    }

    private String session(HttpExchange ex) {
        String cookies = ex.getRequestHeaders().getFirst("Cookie");
        if (cookies == null) return null;
        for (String c : cookies.split(";")) {
            String[] kv = c.trim().split("=", 2);
            if (kv.length == 2 && kv[0].equals(COOKIE)) {
                Long until = sessions.get(kv[1]);
                if (until == null) return null;
                if (until < System.currentTimeMillis()) {
                    sessions.remove(kv[1]);
                    return null;
                }
                return kv[1];
            }
        }
        return null;
    }

    /** Requests made by our own page carry this header; other sites' pages can't add it. */
    private static boolean fromPage(HttpExchange ex) {
        return "1".equals(ex.getRequestHeaders().getFirst("X-WebConsole"));
    }

    // ================================================================ the API

    private void command(HttpExchange ex, InetAddress from) throws Exception {
        String cmd = form(ex).getOrDefault("command", "").trim();
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        if (cmd.isEmpty()) {
            send(ex, 400, "application/json", "{\"error\":\"empty\"}");
            return;
        }
        String run = cmd;
        String shown = run.toLowerCase(java.util.Locale.ROOT).startsWith("webconsole password") ? "webconsole password ****" : run;
        plugin.getLogger().info("[" + from.getHostAddress() + "] ran: " + shown);
        Future<Boolean> f = Bukkit.getScheduler().callSyncMethod(plugin,
                () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), run));
        boolean known;
        try {
            known = f.get(10, TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            send(ex, 200, "application/json", "{\"ok\":true,\"note\":\"still running\"}");
            return;
        } catch (java.util.concurrent.ExecutionException e) {
            // A vanilla command with a typo throws here instead of printing "Incorrect argument"
            // the way the real console does; show the innermost message instead.
            Throwable t = e;
            String msg = null;
            while (t != null) {
                if (t.getMessage() != null && !(t instanceof java.util.concurrent.ExecutionException)) msg = t.getMessage();
                t = t.getCause() == t ? null : t.getCause();
            }
            if (msg == null) msg = "That command failed.";
            for (String l : msg.split("\n")) plugin.getLogger().warning(l);
            send(ex, 200, "application/json", "{\"ok\":false,\"error\":" + json(msg) + "}");
            return;
        }
        send(ex, 200, "application/json", "{\"ok\":" + known + "}");
    }

    /**
     * Tab completion like the game's chat box: suggestions for the word at the cursor (from the
     * server's console completer, which knows items, players, selectors...), plus, from the
     * server's own command tree, the usage of what comes next ("<targets> <item> [<count>]") and
     * the error if the command so far doesn't parse.
     * Answers {"start":n,"list":[{"t":..}],"usage":[..],"error":..}; start is where in the line
     * (without a leading slash) the suggestions replace from.
     */
    private void complete(HttpExchange ex) throws Exception {
        String raw = query(ex).getOrDefault("line", "");
        String line = raw.startsWith("/") ? raw.substring(1) : raw;
        Future<Object[]> f = Bukkit.getScheduler().callSyncMethod(plugin, () -> {
            List<String> list = Bukkit.getCommandMap().tabComplete(Bukkit.getConsoleSender(), line);
            Object[] tree = null;
            try {
                tree = tree(line);
            } catch (Throwable t) {
                if (!treeWarned) {
                    treeWarned = true;
                    plugin.getLogger().info("Command hints unavailable (suggestions still work): " + t);
                }
            }
            return new Object[]{list, tree};
        });
        Object[] r = f.get(5, TimeUnit.SECONDS);
        @SuppressWarnings("unchecked") List<String> list = (List<String>) r[0];
        Object[] tree = (Object[]) r[1];
        int start = line.lastIndexOf(' ') + 1;
        StringBuilder sb = new StringBuilder("{\"start\":").append(start).append(",\"list\":[");
        if (list != null) {
            int n = 0;
            for (String s : list) {
                if (n >= 200) break;
                if (start == 0) s = s.replaceFirst("^/", "");
                sb.append(n++ > 0 ? "," : "").append("{\"t\":").append(json(s)).append('}');
            }
        }
        sb.append("],\"usage\":[");
        if (tree != null) {
            @SuppressWarnings("unchecked") List<String> usage = (List<String>) tree[0];
            for (int i = 0; i < usage.size(); i++) sb.append(i > 0 ? "," : "").append(json(usage.get(i)));
        }
        sb.append(']');
        if (tree != null && tree[1] != null) sb.append(",\"error\":").append(json((String) tree[1]));
        send(ex, 200, "application/json", sb.append('}').toString());
    }

    private volatile boolean treeWarned;

    /** From the server's command tree: {usage of what comes next, the parse error or null}. Main thread. */
    @SuppressWarnings("unchecked")
    private static Object[] tree(String line) throws Exception {
        Object craft = Bukkit.getServer();
        Object mc = craft.getClass().getMethod("getServer").invoke(craft);
        Object commands = mc.getClass().getMethod("getCommands").invoke(mc);
        var d = (com.mojang.brigadier.CommandDispatcher<Object>) dispatcherOf(commands);
        Object source = mc.getClass().getMethod("createCommandSourceStack").invoke(mc);
        var parse = d.parse(line, source);
        List<String> usage = new java.util.ArrayList<>();
        var ctx = parse.getContext().findSuggestionContext(line.length());
        if (ctx.parent != d.getRoot()) { // not while still typing the command's name
            // the arguments already typed after the last part the tree understood
            int from = Math.min(line.length(), ctx.startPos);
            String after = line.substring(from);
            int typed = 0;
            for (String w : after.split(" ", -1)) if (!w.isEmpty()) typed++;
            if (!after.endsWith(" ") && typed > 0) typed--; // the one being typed now still shows
            for (String u : d.getSmartUsage(ctx.parent, source).values()) {
                List<String> parts = usageParts(u);
                if (typed >= parts.size()) continue;
                usage.add(String.join(" ", parts.subList(typed, parts.size())));
                if (usage.size() >= 6) break;
            }
        }
        String error = null;
        if (parse.getReader().canRead()) {
            if (parse.getExceptions().size() == 1) error = parse.getExceptions().values().iterator().next().getMessage();
            else if (parse.getContext().getRange().isEmpty() && parse.getContext().getNodes().isEmpty())
                error = "Unknown or incomplete command";
            // the console can't check every kind of argument, so only say what it's sure of
            if (error != null && (error.contains("Invalid context") || error.contains("Incorrect argument"))) error = null;
        }
        return new Object[]{usage, error};
    }

    /** "<targets> (<a>|<b>) [<count>]" -> ["<targets>", "(<a>|<b>)", "[<count>]"]: brackets keep their spaces. */
    private static List<String> usageParts(String u) {
        List<String> out = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int depth = 0;
        for (char c : u.toCharArray()) {
            if (c == '(' || c == '[' || c == '<') depth++;
            if (c == ')' || c == ']' || c == '>') depth--;
            if (c == ' ' && depth <= 0) {
                if (cur.length() > 0) out.add(cur.toString());
                cur.setLength(0);
            } else cur.append(c);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /** The server's command tree. Its name has moved between versions, so look for it. */
    private static Object dispatcherOf(Object commands) throws Exception {
        try {
            return commands.getClass().getMethod("getDispatcher").invoke(commands);
        } catch (NoSuchMethodException ignored) {
        }
        for (String name : new String[]{"upstreamDispatcher", "dispatcher"}) {
            try {
                return commands.getClass().getField(name).get(commands);
            } catch (NoSuchFieldException ignored) {
            }
        }
        for (java.lang.reflect.Field fl : commands.getClass().getDeclaredFields()) {
            if (com.mojang.brigadier.CommandDispatcher.class.isAssignableFrom(fl.getType())) {
                fl.setAccessible(true);
                return fl.get(commands);
            }
        }
        throw new NoSuchFieldException("no command dispatcher on " + commands.getClass().getName());
    }

    /** The live stream: log lines as they're written, and the status every 2 seconds. */
    private void events(HttpExchange ex) throws IOException {
        if (streams.incrementAndGet() > MAX_STREAMS) {
            streams.decrementAndGet();
            send(ex, 503, "text/plain", "Too many open consoles");
            return;
        }
        try {
            long after = -1;
            String last = ex.getRequestHeaders().getFirst("Last-Event-ID");
            if (last != null) {
                try {
                    after = Long.parseLong(last.trim());
                } catch (NumberFormatException ignored) {
                }
            }
            ex.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
            ex.getResponseHeaders().add("Cache-Control", "no-cache");
            ex.sendResponseHeaders(200, 0);
            OutputStream out = ex.getResponseBody();
            out.write("retry: 2000\n\n".getBytes(StandardCharsets.UTF_8));
            String lastStatus = "";
            long lastStatusMs = 0;
            while (!Thread.currentThread().isInterrupted() && plugin.isEnabled()) {
                List<LogTail.Line> lines = tail.since(after, 1000);
                StringBuilder sb = new StringBuilder();
                for (LogTail.Line l : lines) {
                    sb.append("id: ").append(l.seq()).append("\nevent: log\ndata: ").append(json(l.text())).append("\n\n");
                    after = l.seq();
                }
                long now = System.currentTimeMillis();
                String st = plugin.status();
                if (!st.equals(lastStatus) || now - lastStatusMs > 15_000) {
                    sb.append("event: status\ndata: ").append(st).append("\n\n");
                    lastStatus = st;
                    lastStatusMs = now;
                }
                if (sb.isEmpty()) sb.append(": ping\n\n");
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (InterruptedException ignored) {
        } catch (IOException ignored) {
            // the browser went away
        } finally {
            streams.decrementAndGet();
        }
    }

    // ================================================================ helpers

    private void resource(HttpExchange ex, String path, String type) throws IOException {
        try (InputStream in = plugin.getResource(path)) {
            if (in == null) {
                send(ex, 404, "text/plain", "Not found");
                return;
            }
            byte[] body = in.readAllBytes();
            ex.getResponseHeaders().add("Content-Type", type);
            ex.getResponseHeaders().add("Cache-Control", "no-cache");
            headers(ex);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
        }
    }

    private static void headers(HttpExchange ex) {
        var h = ex.getResponseHeaders();
        h.add("X-Frame-Options", "DENY");
        h.add("X-Content-Type-Options", "nosniff");
        h.add("Referrer-Policy", "no-referrer");
        h.add("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; frame-ancestors 'none'");
    }

    private static void send(HttpExchange ex, int code, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", type);
        ex.getResponseHeaders().add("Cache-Control", "no-store");
        headers(ex);
        ex.sendResponseHeaders(code, b.length);
        ex.getResponseBody().write(b);
    }

    private static Map<String, String> form(HttpExchange ex) throws IOException {
        byte[] body = ex.getRequestBody().readNBytes(64 * 1024);
        return parse(new String(body, StandardCharsets.UTF_8));
    }

    private static Map<String, String> query(HttpExchange ex) {
        String q = ex.getRequestURI().getRawQuery();
        return parse(q == null ? "" : q);
    }

    private static Map<String, String> parse(String s) {
        Map<String, String> m = new HashMap<>();
        for (String part : s.split("&")) {
            if (part.isEmpty()) continue;
            String[] kv = part.split("=", 2);
            m.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return m;
    }

    static String json(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20 || c == 0x2028 || c == 0x2029) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('"').toString();
    }

    private boolean allowed(InetAddress a) {
        if (allow.isEmpty()) return true;
        for (String cidr : allow) if (inCidr(a, cidr)) return true;
        return false;
    }

    static boolean inCidr(InetAddress a, String cidr) {
        try {
            String[] parts = cidr.trim().split("/");
            InetAddress net = InetAddress.getByName(parts[0]);
            byte[] x = a.getAddress(), y = net.getAddress();
            if (x.length != y.length) {
                // IPv4 written as IPv6 (::ffff:a.b.c.d)
                if (x.length == 16 && y.length == 4 && isMapped(x)) x = java.util.Arrays.copyOfRange(x, 12, 16);
                else return false;
            }
            int bits = parts.length > 1 ? Integer.parseInt(parts[1]) : x.length * 8;
            for (int i = 0; i < x.length && bits > 0; i++, bits -= 8) {
                int mask = bits >= 8 ? 0xFF : (0xFF << (8 - bits)) & 0xFF;
                if ((x[i] & mask) != (y[i] & mask)) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isMapped(byte[] b) {
        for (int i = 0; i < 10; i++) if (b[i] != 0) return false;
        return (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF;
    }
}
