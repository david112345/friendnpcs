# XrayWatch

Bans people who x-ray, once luck can't explain it. For any Paper 26.4 server and any world. It doesn't need FriendNPCs.

```bash
curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/xraywatch/install.sh | SERVER_DIR=/path/to/server bash
```

Or put `dist/XrayWatch.jar` in `plugins/` and restart.

**How it knows.** Each player is sent their own fake ores, buried in solid rock where only x-ray shows them (diamond, or ancient debris in a
nether). A fake is taken back before a pickaxe can uncover it, so honest players never see one. Digging near one by accident happens at a
known, tiny rate. Digging to one after another doesn't. Being good or lucky at finding real ore counts for nothing either way.

**How sure.** It bans at 1 in 10^10 with at least 8 fakes found. In a simulation of 23 million honestly mined blocks (strip mines, wandering
tunnels, quarries) the closest anybody got was 1 in 10^5. Simulated x-rayers were all caught, usually after 12-17 fakes. Ops get a warning much
earlier, at 1 in 10^4, which honest miners do now and then set off.

| Command (ops) | |
|---|---|
| `/xray` | everybody online and how suspicious they are |
| `/xray <player>` | one player, and what they were caught for |
| `/xray clear <player>` | start them over |
| `/pardon <player>` | Minecraft's own unban. They come back with a clean slate |

`plugins/XrayWatch/config.yml`: `action` (`ban`, `kick`, or `alert` to only tell ops), `certainty`, `alert-certainty`, `least-finds`, `ignore-worlds`.

**What it can't catch.** Someone who x-rays only for things that aren't faked (caves, chests, spawners), or hardly at all. It watches ops too.
Creative and spectator are ignored, and so is The End.
