# XrayWatch

Bans people who x-ray, once luck can't explain it. For any Paper 26.4 server and any world. It doesn't need FriendNPCs.

```bash
curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/xraywatch/install.sh | SERVER_DIR=/path/to/server bash
```

Or put `dist/XrayWatch.jar` in `plugins/` and restart.

**How it knows.** Each player is sent their own fake ores, buried in solid rock where only x-ray shows them (diamond, or ancient debris in a
nether). A fake is taken back before a pickaxe can uncover it, so honest players never see one. Digging near one by accident happens at a
known, tiny rate. Digging to one after another doesn't. Real ore counts too, but only veins nobody could have seen (solid two blocks deep all round), against how much ore
the plugin has counted in that world. It needs 60 chunks for that first.

**How sure.** It would rather ban quickly than be certain: 1 in 10^3.5, with at least 4 buried ores found. In a simulation, honest mining set that
off about once per 20,000 blocks mined, and `/pardon` undoes it. Someone meeting ore 4 times as often as chance was caught after about 330 blocks,
twice as often after about 1,850. With `certainty: 5`, honest bans drop to about one per 500,000 blocks and catching takes nearly twice as long. Ops
get a warning at 1 in 10^2, which honest miners set off now and then too.

| Command (ops) | |
|---|---|
| `/xray` | everybody online and how suspicious they are |
| `/xray <player>` | one player, and what they were caught for |
| `/xray clear <player>` | start them over |
| `/xray sure <number>` | move the ban line without a restart, e.g. `/xray sure 4`. Lower bans quicker and is wrong more often |
| `/pardon <player>` | Minecraft's own unban. They come back with a clean slate |

`plugins/XrayWatch/config.yml`: `action` (`ban`, `kick`, or `alert` to only tell ops), `certainty`, `alert-certainty`, `least-finds`, `ignore-worlds`.

**What it can't catch.** Someone who x-rays only for things that aren't faked (caves, chests, spawners), or hardly at all. It watches ops too.
Creative and spectator are ignored, and so is The End.
