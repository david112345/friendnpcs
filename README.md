# FriendNPCs

A Paper plugin (Minecraft 26.4) that puts the boys in the game as NPCs, plus a religion system.
Server-side only: players join with a normal client.

## Install

On the server's machine (or VM), as root (or put `sudo` before `bash` if you're not root):

```bash
curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/install.sh | bash
```

It finds the Paper server folder and drops `dist/FriendNPCs.jar` into `plugins/`. If the server
runs as a systemd service, it warns players over RCON (if RCON is on) and restarts the service.
If it finds the wrong folder or several, give it the right one:

```bash
curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/install.sh | SERVER_DIR=/path/to/server bash
```

Run the same line again to update.

Manual install: copy `dist/FriendNPCs.jar` into `plugins/` and restart (not `/reload`).

## What's in it

**Friends.** Luke, Alex, Derek, Cooper and Landon. None of them exist until something strange
happens in the world (`/friends` gives hints). Each has their own behaviour, mechanics and loot.
Right-click to talk (dialogue menus with choices), build friendship for rewards, collect each
friend's token to craft The Group Chat.

**Derek's Mustang.** A red convertible you can drive, parked next to Derek's home. Right-click it
to get in (needs 40 friendship with Derek, or a Mustang Key on you), space honks, sneak gets out.
It runs over mobs. Derek's big reward is his Spare Key, which calls the car to you.

**Skins.** Drawn skins ship in a small resource pack that players are offered on join. It's served
from the Minecraft port itself, so there's nothing to forward. Put a Minecraft username in a
friend's `skin:` in `config.yml` to use that account's skin instead.

**Faith.** Everyone picks Islam, Christianity, Judaism, Hinduism, Buddhism or None on first join.
Each faith has a daily practice, rules and blessings that roughly balance out, festivals on a
28-day cycle, and its own path to convert. Leaving religion means an ordeal in the Nether.
Pray by crouching with an empty hand and holding still.

**Vote it off.** Tired of it? `/friends vote off`. When 3 players vote, everything switches off:
friends, faith, the Mustang and skins. It stays off across restarts until 3 players
`/friends vote on` (or an op runs `/friends enable`). Nothing is lost: friendship, faiths and homes
are all still there when it comes back.

## Commands

| Command | Who | What |
|---|---|---|
| `/friends` | everyone | status and hints |
| `/friends vote off` / `/friends vote on` | everyone | vote to switch the whole plugin off or back on (3 votes, within 5 minutes) |
| `/friends vote status` | everyone | is it on, and how's the vote going |
| `/friends disable` / `/friends enable` | op | switch it off or on without a vote |
| `/friends setmustang` | op | park Derek's Mustang where you stand (or `<world> <x> <y> <z> [yaw]`) |
| `/faith` | everyone | your faith, piety, rules, changing faith |
| `/faith calendar` | everyone | what's on today |
| `/faith build <faith>` | op | build a place of worship (entrance where you stand) with its clergy |
| `/faith set <player> <faith>`, `/faith piety`, `/faith reset` | op | admin |
| `/friends sethome\|spawn\|despawn\|intro\|give\|reset\|reload` | op | admin (`/friends help`) |

`/faith build` and `/friends intro`/`sethome` also take coordinates, so they work from the console or RCON.

## Building

Java 25 and Maven: `mvn package` gives `target/FriendNPCs-1.0.0.jar`.
Skins are drawn by `tools/skins.py` (needs Pillow): `python3 tools/skins.py preview.png`.
