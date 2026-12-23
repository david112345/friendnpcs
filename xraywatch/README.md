# XrayWatch

Bans people who x-ray, once luck can't explain it. For any Paper 26.4 server and any world. It doesn't need FriendNPCs.

```bash
curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/xraywatch/install.sh | SERVER_DIR=/path/to/server bash
```

Or put `dist/XrayWatch.jar` in `plugins/` and restart.

**How it knows.** Each player is sent their own fake ores, buried in solid rock where only x-ray shows them (diamond, or ancient debris in a
nether). A fake is taken back before a pickaxe can uncover it, so honest players never see one. Digging near one by accident happens at a
known, tiny rate. Digging to one after another doesn't. Being good or lucky at finding real ore counts for nothing either way.

**How sure.** It bans at 1 in 10^5 with at least 5 fakes found. In a simulation, honest mining set that off about once per 16 million blocks
mined. Ops get a warning at 1 in 10^3, which honest miners do now and then set off. A higher `certainty` takes longer and is wrong less often.

| Command (ops) | |
|---|---|
| `/xray` | everybody online and how suspicious they are |
| `/xray <player>` | one player, and what they were caught for |
| `/xray clear <player>` | start them over |
| `/pardon <player>` | Minecraft's own unban. They come back with a clean slate |

`plugins/XrayWatch/config.yml`: `action` (`ban`, `kick`, or `alert` to only tell ops), `certainty`, `alert-certainty`, `least-finds`, `ignore-worlds`.

**What it can't catch.** Someone who x-rays only for things that aren't faked (caves, chests, spawners), or hardly at all. It watches ops too.
Creative and spectator are ignored, and so is The End.
