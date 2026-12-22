package dev.friendnpcs;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The friends' drawn skins live in a tiny resource pack, offered to players when they join
 * (alongside any server pack you already use).
 *
 * No extra port: the pack is served from the Minecraft port itself. Every new connection gets
 * a look at its first bytes; a Minecraft client's handshake goes straight through untouched,
 * and an HTTP "GET" (the client downloading the pack) gets the zip back.
 */
final class SkinPack implements Listener {

    static final List<String> SKINS = List.of("luke", "alex", "derek", "cooper", "landon", "landon_bf", "girl1", "girl2", "girl3", "dealer", "jackedpig", "pctdemon");
    /** Items with their own model and texture. */
    private static final List<String> LOOKS = looks();

    private static List<String> looks() {
        List<String> l = new java.util.ArrayList<>(List.of("nic_tin", "honey_dipper", "royal_jelly",
                "cooperite", "chromite", "lagstone", "algorite", "honey_heart", "loaded_die", "algorite_sword"));
        for (String t : List.of("cooperite", "chromite", "lagstone")) {
            for (String p : List.of("helmet", "chestplate", "leggings", "boots", "sword", "pickaxe")) l.add(t + "_" + p);
        }
        return l;
    }

    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("friendnpcs:skins".getBytes(StandardCharsets.UTF_8));
    private static final Key HOOK = Key.key("friendnpcs", "skin_pack");
    private static final byte[] GET = "GET ".getBytes(StandardCharsets.US_ASCII);

    private final FriendNPCsPlugin plugin;
    private byte[] zip;
    private String sha1;
    private boolean hooked;
    /** Who has been offered which pack this session. A rejoin is a new Player, so it starts over by itself. */
    private static final java.util.Map<Player, String> SENT = new java.util.WeakHashMap<>();

    SkinPack(FriendNPCsPlugin plugin) {
        this.plugin = plugin;
    }

    void start() {
        if (!plugin.getConfig().getBoolean("skin-pack.enabled", true)) return;
        try {
            zip = build();
            sha1 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(zip));
            Files.createDirectories(plugin.getDataFolder().toPath());
            Files.write(plugin.getDataFolder().toPath().resolve("FriendNPCs-skins.zip"), zip);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Couldn't build the skin pack. Friends will use default skins.", e);
            return;
        }
        if (customUrl() == null) {
            try {
                hook();
                hooked = true;
                plugin.getLogger().info("Serving the skin pack on the Minecraft port. No extra port needed.");
            } catch (Throwable t) {
                plugin.getLogger().log(Level.WARNING, "Couldn't serve the skin pack on the Minecraft port. Upload "
                        + "plugins/FriendNPCs/FriendNPCs-skins.zip somewhere public and put its link in skin-pack.public-url.", t);
                return;
            }
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        // Switched back on mid-game: whoever joined while it was off never got the pack, and would see purple.
        for (Player p : plugin.getServer().getOnlinePlayers()) if (!sha1.equals(SENT.get(p))) send(p);
    }

    void stop() {
        if (!hooked) return;
        try {
            Class.forName("io.papermc.paper.network.ChannelInitializeListenerHolder")
                    .getMethod("removeListener", Key.class).invoke(null, HOOK);
        } catch (Throwable ignored) {
            // server is shutting down anyway
        }
    }

    // ---------------------------------------------------------------- the pack

    private byte[] build() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bytes)) {
            add(z, "pack/pack.mcmeta", "pack.mcmeta");
            for (String s : SKINS) {
                String path = "assets/friendnpcs/textures/entity/friends/" + s + ".png";
                add(z, "pack/" + path, path);
            }
            // Alex's poker faces: font glyphs shown on the poker screen
            add(z, "pack/assets/friendnpcs/font/faces.json", "assets/friendnpcs/font/faces.json");
            for (String m : Poker.FACES) {
                String path = "assets/friendnpcs/textures/font/alex_" + m + ".png";
                add(z, "pack/" + path, path);
            }
            // items with their own look (Alex's tin)
            for (String item : LOOKS) {
                for (String path : new String[]{"assets/friendnpcs/items/" + item + ".json",
                        "assets/friendnpcs/models/item/" + item + ".json", "assets/friendnpcs/textures/item/" + item + ".png"}) {
                    add(z, "pack/" + path, path);
                }
            }
            // the ores in the ground, and what the gear looks like on somebody
            for (String o : List.of("cooperite", "chromite", "lagstone")) {
                String block = switch (o) {
                    case "cooperite" -> "waxed_weathered_copper_bulb";
                    case "chromite" -> "waxed_exposed_copper_bulb";
                    default -> "waxed_oxidized_copper_bulb";
                };
                for (String path : new String[]{"assets/minecraft/blockstates/" + block + ".json", "assets/friendnpcs/models/block/" + o + "_ore.json",
                        "assets/friendnpcs/textures/block/" + o + "_ore.png", "assets/friendnpcs/equipment/" + o + ".json",
                        "assets/friendnpcs/textures/entity/equipment/humanoid/" + o + ".png",
                        "assets/friendnpcs/textures/entity/equipment/humanoid_leggings/" + o + ".png"}) {
                    add(z, "pack/" + path, path);
                }
            }
            // the cash game's playing cards
            for (String c : TableScene.cardNames()) {
                for (String path : new String[]{"assets/friendnpcs/items/card_" + c + ".json",
                        "assets/friendnpcs/models/item/cards/" + c + ".json", "assets/friendnpcs/textures/item/cards/" + c + ".png"}) {
                    add(z, "pack/" + path, path);
                }
            }
        }
        return bytes.toByteArray();
    }

    private void add(ZipOutputStream z, String resource, String entry) throws IOException {
        try (InputStream in = plugin.getResource(resource)) {
            if (in == null) throw new IOException("missing " + resource);
            ZipEntry e = new ZipEntry(entry);
            e.setTime(0);
            z.putNextEntry(e);
            in.transferTo(z);
            z.closeEntry();
        }
    }

    // ---------------------------------------------------------------- sending it

    private String customUrl() {
        String u = plugin.getConfig().getString("skin-pack.public-url", "");
        return u == null || u.isBlank() ? null : u.trim();
    }

    private String url(Player p) {
        String custom = customUrl();
        if (custom != null) return custom;
        // The same address and port the player typed to join.
        InetSocketAddress host = p.getVirtualHost();
        String h = host != null ? host.getHostString() : plugin.getServer().getIp();
        int port = host != null && host.getPort() > 0 ? host.getPort() : plugin.getServer().getPort();
        if (h == null || h.isBlank()) h = "localhost";
        if (h.contains(":") && !h.startsWith("[")) h = "[" + h + "]";
        return "http://" + h + ":" + port + "/friendnpcs-" + sha1.substring(0, 10) + ".zip";
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        send(e.getPlayer());
    }

    private void send(Player p) {
        try {
            ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(PACK_ID, URI.create(url(p)), sha1);
            p.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                    .packs(info)
                    .replace(false)
                    .required(plugin.getConfig().getBoolean("skin-pack.required", false))
                    .prompt(Component.text("Skins for your friends. (Without it they look like Steve.)"))
                    .build());
            SENT.put(p, sha1);
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Couldn't send the skin pack to " + p.getName() + ": " + ex.getMessage());
        }
    }

    // ---------------------------------------------------------------- same-port HTTP

    /** Registers with Paper's hook for new connections (by reflection: it isn't part of the stable API). */
    private void hook() throws Exception {
        Class<?> holder = Class.forName("io.papermc.paper.network.ChannelInitializeListenerHolder");
        Class<?> listener = Class.forName("io.papermc.paper.network.ChannelInitializeListener");
        Object proxy = Proxy.newProxyInstance(listener.getClassLoader(), new Class<?>[]{listener}, (obj, method, args) -> {
            if (method.getName().equals("afterInitChannel")) {
                Channel ch = (Channel) args[0];
                ch.pipeline().addFirst("friendnpcs_skin_pack", new Sniffer());
                return null;
            }
            return switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(obj);
                case "equals" -> obj == args[0];
                case "toString" -> "FriendNPCs skin pack";
                default -> null;
            };
        });
        Method add = holder.getMethod("addListener", Key.class, listener);
        add.invoke(null, HOOK, proxy);
    }

    /** Looks at the first bytes of a connection once, then gets out of the way. */
    private final class Sniffer extends ChannelInboundHandlerAdapter {
        private ByteBuf head;

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (!(msg instanceof ByteBuf buf)) {
                passThrough(ctx, msg);
                return;
            }
            if (head == null) head = buf;
            else {
                head = Unpooled.wrappedBuffer(head, buf);
            }
            int n = Math.min(head.readableBytes(), GET.length);
            for (int i = 0; i < n; i++) {
                if (head.getByte(head.readerIndex() + i) != GET[i]) {
                    passThrough(ctx, null);
                    return;
                }
            }
            if (head.readableBytes() < GET.length) return; // wait for more
            // It's HTTP. Wait for the whole request line before answering.
            String text = head.toString(head.readerIndex(), Math.min(head.readableBytes(), 2048), StandardCharsets.US_ASCII);
            int eol = text.indexOf("\r\n");
            if (eol < 0 && head.readableBytes() < 2048) return;
            String path = text.substring(4, eol < 0 ? text.length() : eol).split(" ")[0];
            head.release();
            head = null;
            ByteBuf out;
            if (path.endsWith(".zip")) {
                String headers = "HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Length: " + zip.length
                        + "\r\nConnection: close\r\n\r\n";
                out = Unpooled.wrappedBuffer(headers.getBytes(StandardCharsets.US_ASCII), zip);
            } else {
                out = Unpooled.wrappedBuffer(("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
            }
            ctx.writeAndFlush(out).addListener(ChannelFutureListener.CLOSE);
        }

        private void passThrough(ChannelHandlerContext ctx, Object extra) {
            ByteBuf h = head;
            head = null; // so handlerRemoved doesn't release it
            ctx.pipeline().remove(this);
            if (h != null) ctx.fireChannelRead(h);
            if (extra != null) ctx.fireChannelRead(extra);
        }

        @Override
        public void handlerRemoved(ChannelHandlerContext ctx) {
            if (head != null) {
                head.release();
                head = null;
            }
        }
    }
}
