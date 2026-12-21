# FriendNPCs: project context

Written 2026-12-21. Merged from: the four Claude Code memories for this project (install command,
Honey Keeper limit, "the boys" rule, project overview), the working notes of the long build session
(2026-12-18 to 2026-12-21), the git log (49 commits up to `8324fee`), README.md, config.yml and
install.sh. Nothing from those was dropped, except details that must stay out of a public repo (the
user's account details and a separate private project's name stay in private memory).

Read this before any work on the project. Add new facts to the matching section. Player-facing
mechanics are documented in README.md; this file is for whoever builds the plugin.

---

## 1. Standing rules from the user

1. **End every reply with the install command**, in its own bash block, even short answers:
   ```bash
   curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/install.sh | SERVER_DIR=/opt/minecraft bash
   ```
   Why: the user said (2026-12-21) "Give install command at the end of each message ALWAYS", so they
   can reinstall after each change without scrolling back.
   How to apply: last thing in every message about this project.

2. **Never call the friends "the boys"**: not in player-facing text, item names, config, README,
   code comments or replies. Use "your friends", "friends", "the five", or their names. The guide
   book is "The Book of Friends".
   Why: the user said "Dont call shit \"the boys\"" (2026-12-21).
   How to apply: check new text for "the boys" before committing.

3. **Honey Keeper raunch is capped at the current level.** On 2026-12-21 the user said the line
   "Pollinate me, you beautiful little sluts. ...The flowers. I meant pollinate the flowers." was
   fine and is the limit.
   Why: "that'll be the limit tho. I dont wanna get anyone concerned".
   How to apply: crude innuendo and jokes only, no sex descriptions; never escalate past it.

4. **No slurs in repo content** (two words the user used in chat are listed in private memory;
   neither goes in the plugin). Girls following Alex are named neutrally.

5. **Git**: the repo is public `david112345/friendnpcs`. Push straight to `main`, no pull requests.
   The user updates by rerunning install.sh. Commit messages end with the attribution lines the
   session gives. No model names in repo content.

6. **Builds the user can install**: `dist/FriendNPCs.jar` and `dist/WebConsole.jar` are committed.
   After every push, check the jar on GitHub raw matches the local one (sha256, see section 2).

7. Game rules: build original content; don't recreate another game's characters, art, music or
   exact lines (e.g. the Danganronpa-style sequence below is "the vibe", in our own words and sounds).

---

## 2. Environment, tools and workflow

- **The user's server**: Paper, Minecraft 26.4, in a Debian VM on Proxmox, at `/opt/minecraft`, RCON
  on, reached over Tailscale. Plugin started 2026-12-18. It's a Paper plugin (server-only; friends join
  with vanilla clients), not a Fabric/Forge mod. RCON can run commands but can't upload jars; the
  user installs with install.sh.
- **install.sh**: finds the Paper folder (or `SERVER_DIR=`), downloads `dist/FriendNPCs.jar` and
  `dist/WebConsole.jar` (`WEBCONSOLE=0` skips it) into `plugins/`, warns players over RCON and
  restarts the systemd service if there is one. It never overwrites the user's existing
  `plugins/FriendNPCs/config.yml`, so new config keys fall back to the jar's defaults (Bukkit does
  that per missing key) and **changed default text in config.yml (dialogue lines, comments) never
  reaches the user's server** unless they edit it. Example: Derek's old line
  "babe I said I'm with the boys" is still in their config.yml.
- **Java/Maven**: Java 25 (`JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64`), paper-api
  `26.4.build.71-alpha`, Maven offline.
  - FriendNPCs: `cd friendnpcs && rm -rf target && mvn -q -o package && cp target/FriendNPCs-1.0.0.jar dist/FriendNPCs.jar`
    (quick check: `mvn -q -o compile 2>&1 | grep -E "ERROR.*java"`).
  - WebConsole: `cd webconsole && rm -rf target && mvn -q -o package && cp target/WebConsole-1.0.0.jar ../dist/WebConsole.jar`.
  - Push: `for i in 1 2 3 4; do git -c push.negotiate=true push -q origin main && break; sleep $((i*2)); done`
  - Verify: `curl -s https://raw.githubusercontent.com/david112345/friendnpcs/<sha>/dist/<jar> | sha256sum` against `sha256sum dist/<jar>`.
- **Test server** (cloud sessions; ephemeral scratch folder, rebuild it if gone): a Paper 26.4
  `paper.jar` with both plugins, `online-mode=false`, started through a fifo so console commands can
  be sent:
  `rm -f in.fifo && mkfifo in.fifo && (sleep 100000 > in.fifo &) && (nohup sh -c 'java -Xmx2G -jar paper.jar --nogui < in.fifo > server.log 2>&1' > /dev/null 2>&1 &); sleep 45`
  Commands: `echo "friends hint" > in.fifo`. Stop: `echo stop > in.fifo; sleep 10; pkill -f "sleep 100000"`.
  The authlib "Services are unavailable" errors at startup are just the sandbox's network.
  WebConsole there: port 8123, password `testpass456`; log in with
  `curl --noproxy '*' -c cj -H "X-WebConsole: 1" -d "password=testpass456" http://127.0.0.1:8123/api/login`.
  Browser tests: Playwright script `wc.js`, run with `NODE_PATH=$(npm root -g) node wc.js`.
- `/friends pokertest N` runs an all-bot cash table (about 1.3 s per hand, real time) and checks chips.
- **Never tested with real clients** (only load-tested / console-tested): D/SB/BB badges, bet slider,
  mob and hunger safety at poker, multiplayer sit-in, friendship daily cap, Cooper boxes and farm
  rotation, Luke/Landon reseat, hotbar tips, keep-inventory on friend deaths, /friends hint for non-ops.
- `tools/` has Python generators: cards.py, faces.py, items.py, skins.py (resource-pack art).
- The fan wiki (danganronpa.fandom.com) is blocked from the cloud sandbox; web search works.

### Paper 26.4 internals worth knowing
- `Commands` has a public field `upstreamDispatcher`; there is no `getDispatcher()`.
- MC 26 suggestions use `SuggestionBox`/`SuggestionContext`; the only implementation is
  `ServerPlayerSuggestionContext`, so the console can't use the game's suggestion path, and
  MC-specific argument types throw "Invalid context" with a CommandSourceStack. WebConsole therefore
  gets suggestions from `Bukkit.getCommandMap().tabComplete(console, line)` and only usage/errors
  from the upstream dispatcher (`getSmartUsage`, parse exceptions).
- Mannequin entities are used for NPC bodies (skins via profiles); displays (Block/Item/TextDisplay)
  build tables and props.

---

## 3. The plugin, by area

Code: `src/main/java/dev/friendnpcs/` (~14k lines). Data: `plugins/FriendNPCs/data.yml` via
`DataStore`, saved every minute (`startFeatures()` timer) and on shutdown.

### Friends
- Luke (gaming, black CR-V, hidden basement), Alex (gambling, Zyn/snus, NOT mango pods, blue Civic,
  9 girl followers with neutral names), Derek (too many girlfriends, yellow Mustang), Cooper (lovable
  farm kid, white road-trip wagon whose horn moos), Landon (vague boyfriend "???", lime Kia Soul).
  More personal notes on how each friend is played are kept in private memory, not here.
- Intros (README table): Luke `[Discord]` coords, Alex trial chamber, Derek tame a horse, Cooper
  build a Wither, Landon disc in a jukebox.
- History: on 2026-12-18 the user asked for a religion system (pick a faith on first join and follow
  its rules: Islam, Christianity, Judaism, Hinduism, Buddhism, None; ups and downs roughly balanced; a
  different conversion path for each faith; becoming an atheist meant an ordeal in the Nether). It was
  built into FriendNPCs (package `dev.friendnpcs.faith`, `/faith`), not on another repo of the user's,
  which they said "shouldnt necessarily be a basis" and which was left unmodified. On 2026-12-20 the
  whole system was removed at the user's request (no /faith command, no faith package).

### Friendship (commit c8b5ad2)
- `DataStore.addFriendship`: positive gains go through `slowedGain()`: × `friendship.gain-multiplier`
  (0.5) with probabilistic rounding, capped by `friendship.daily-cap` (12) per player per friend per
  day; stored as `friendship-today.<p>.<f>` = `date|n`. `friendshipCappedToday()`. Action bar adds
  "(that's all for today)". Never decays; hitting/knockouts cost nothing (`knockout.friendship-penalty`
  removed). Only car crashes and rude dialogue lower it. The "degrading" bug was data.yml only saving
  on clean shutdown; fixed with the minute autosave.

### Houses (Houses.java)
- `needs(friend)`: walls/roof/door, `houses.min-floor` (24) floor, light, plus per friend (Luke:
  bed, stair chair next to a Redstone Lamp, 2+ lamps, jukebox/note block, barrel, no glass; Alex: bed,
  emerald block + lever, jukebox, chest, 2+ flower pots, 4+ glass; Derek: 3 beds, brewing stand,
  armor stand, 2+ chests/barrels, bell; Cooper: bed, crafting table, composter, cauldron, 2 hay,
  16+ farmland within 10; Landon: couch = two same-facing bottom stairs side by side, 2 beds, end
  rod or sea lantern, something pink, potted plant, campfire).
- Auto move-in within 12 blocks of the door when the last piece is placed (`houses.auto-move-in`);
  Lease (paper + bed + emerald block) on a door shows the checklist; `houses.move-in-friendship` 15
  once; `houses.friendship-per-check` 1 every `houses.check-minutes` while intact.
- `seat()`/`floorSpot()`; `reseat()` (commit ff47df1): Luke/Landon in a player-built house get up
  and re-sit within ~10 s if their chair/couch is moved (rescan from the door at most every 10 s).
- Stair type doesn't matter; the couch needs two right-side-up stairs side by side, same facing.

### Cooper (commit fedb783)
- Dirt (or Name Tag) renamed "Cooper" = catch-all box; "Cooper <crop>" = that crop only
  (`marker()`, `filters()`, `matches()` handles plurals/"oes"/"seeds"). `findBoxes()` every 10 s.
- `noteBox()` (from `Listeners.onCloseStorage`) records boxes in `cooper.boxes` (max 64); `farms()`
  = home + ticking boxes not near another farm; `maybeMoveFarm()` rotates every `farm-minutes` (2) or
  after 20 s with nothing to do; teleports if > 40 blocks with `tractor-lines`.

### Fight-back, finishers, deaths
- Retaliation: 2 warnings, then attacks; `smite-at` 10 hits → finisher. 96 hp; only full netherite +
  netherite sword/axe does real damage. `/friends calm`.
- Keep inventory (commit 69870e2): `Retaliation.onDeath` keeps items + levels when the death came
  from a finisher, `finishers.busy`, or within 20 s of trading hits with a friend (`fought()` marks
  from `onHit`, `hurt`, `onLethal`); `retaliation.keep-inventory: true`. Bet Your Life deaths are
  excluded via `Retaliation.stake(p)` (called from `Poker.collect`). Boss fights already kept
  inventory (`bosses.keep-inventory`). The user was asked whether Bet Your Life should keep items
  too and didn't answer (they moved on to redesigning it).

### Poker
- High Stakes (Poker.java): heads-up vs Alex for his car keys; Alex's face shows tells (heads-up
  only). Bet Your Life (currently also heads-up in Poker.java; `startLife`, `endLife`, `collect`,
  `forfeit`) → being redesigned, see section 5.
- Cash game (CashTable.java + TableScene.java, commit a33bb7c): chips = emeralds 1:1,
  `poker.cash.buy-in` 50, blinds `small-blind-emeralds` 1 / `big-blind-emeralds` 2; bot styles
  `enum Style {TAG, LAG, STATION, FISH, NIT, MANIAC}` (vpip/pfr/sticky/bluff/passive/noise),
  `assignStyles()` shuffled pool, Alex 70% LAG / 30% MANIAC; tilt (+0.15 + 0.3·lost/start when
  losing ≥ max(8 bb, half a stack), decays ×0.5 after a win, else ×0.75); `roundBet` (whole BBs at
  4+ BB, else whole emeralds); slider step 1; D/SB/BB badges in name tags; net profit in summaries;
  Jynxzi `CLASSICS` lines (40% after a hand, 1/4 on streets; reacts once per hand to all-ins).
  Final tuning run (120 hands): 54 showdowns (45%), 91 flops (60 multiway), 71 all-ins, bots in 42%
  of hands, chips balanced 1947/1947.
- Bots never see other cards; `equity()` simulates against ranges inferred from actions and Alex's
  notes on the human (`Stats`, saved under `poker.stats.<uuid>`).
- TableSafety.java: no hostile targeting/damage near tables, spawns blocked within
  `poker.safe-radius` (32), a 2 s sweep poofs hostiles within 16 blocks (anything with an owner tag
  or custom name is exempt), creeper explosions cancelled, `poker.no-hunger`.

### Bosses
- Bosses.java / BossFight.java (abstract; `friend` field is a `Friend`; body is a `Mannequin`
  spawned by `spawnLook`) / BossLuke, BossAlex, BossDerek, BossCooper, BossLandon / BossLoot.
- Arena: Lodestone centre, round floor `arena-radius` 14, 10 open above, wall 4+ high, lit, themed
  decor (`theme()`). Fight Contract (paper + netherite ingot + nether star) signs a friend (75
  friendship); 5 tokens to fight. `Bosses.inFight(Player)` added for tips.

### Honey Keeper (HoneyKeeper.java)
- Villager `ID = "honeykeeper"`, home in `data.home("honeykeeper")`, appears on first full-hive
  harvest; trades via a Merchant; "love" per player under `honey-love.<uuid>` (sell bottle +1, block
  +4, 6 comb +1); unlocks at `honey-keeper.love-needed.*` (nectar 8, jelly 24, dipper 40, boots 64).

### Other features
- Book of Friends (Guide.java): locked slot `guide-slot` 17; old copies with another title are
  swapped for the current one automatically (`current()` checks the title).
- Tips (Tips.java, commit 8d3fa6d): action-bar tips every `tips.minutes` 10 of active play
  (first after 3, `repeat-minutes` 30 once all seen), progress-gated, skipped during poker, boss
  fights, cutscenes, menus, vehicles, 15 s after damage; `/friends tips on|off|now`; seen list
  under `tips.seen.<uuid>`, opt-out `tips.off.<uuid>`.
- `/friends hint|hints|status|progress` = `/friends` for everyone; unknown subcommands from non-ops
  show status; op-only ones say "That one's for ops" (commit 8324fee).
- WebConsole (`webconsole/`, port 8123): MC-style autocomplete (commit 8868efa): ghost text, Tab
  cycles, ↑↓ pick, usage hints, red errors.
- Vote off: 3 players `/friends vote off`.

---

## 4. Cross-cutting facts
- `FriendNPCsPlugin.startFeatures()` registers everything and timers; `stopFeatures()` tears down.
- `NpcBody.markOwned(entity, owner)` tags every plugin entity; owners like `cash:<uuid>`,
  `boss:<id>`, `summon:<id>:...`. TableSafety and boss logic rely on these tags.
- `Friend.privately(p, r)` sends friend lines to one player; `Friend.give(p, items)` drops overflow.

---

## 5. In progress (started 2026-12-21, not finished)

The user asked (2026-12-21), in order:
1. "Give the honey villager its own friendship, house requirements and bossfight."
2. Bet Your Life "should be like GTO level difficult without cheating, and you temporarily get
   teleported to hell where you play against alex plus 3 of his girls, except they are the vex form."
3. "propose some ideas for quests to find car mod parts or something along those lines" (ideas only).
4. "The animation when you go to hell should be like dangonropa" … "i just mean the general vibe and
   shit. Still pull a reference because i want you to get it right, music included".
5. "make it so theres a way to preview the type of npc house that is wanted by temporarily
   teleporting you to a built example house in thte sky or something".

Done so far: `TempBuild.java` (temporary blocks that remember and restore what was there, clears
dropped items, `undoAll()` for shutdown). Nothing else of this is written yet.

Plan (decisions made, not yet approved by the user beyond their request):
- **Honey Keeper friendship**: replace "love" with real friendship under id `honeykeeper`
  (`DataStore.friendship`, same slowed/capped gains), migrate existing `honey-love` once, keep the
  stock thresholds as friendship values, +small daily gain for talking/flower gifts, show him in
  `/friends`.
- **Honey Keeper house**: add `case "honeykeeper"` to `Houses.needs` (bed, 2+ beehives/nests nearby,
  3+ candles, campfire, flowers, 2 honey blocks, light); include him in the Lease picker, auto move-in
  and upkeep; moving in = `data.setHome("honeykeeper", spot)` (his tick teleports him home).
  Simplest route: a small `Friend` subclass used only as his identity for Houses/Bosses.
- **Honey Keeper boss**: `BossHoney` (body: giant villager, so `BossFight.body` becomes
  `LivingEntity` with an overridable body factory); theme "4+ beehives and 4+ honey blocks"; entry
  paid in honey blocks (he has no token); moves: bee swarms, honey-drip circles that slow, comb
  fans, a sweeping serenade beam, slow-jam shockwaves; a unique drop (e.g. a crown/helmet that sends
  bees after what you hit); keep `HoneyKeeper.tick` despawned while his fight runs.
- **Bet Your Life redesign**: run it on CashTable in a "life" mode: you + Alex + 3 vex girls
  (TableScene `SeatLook` gets a `vex` flag; vexes hover at seats, AI off, owner-tagged so TableSafety
  ignores them, charging pose on their turn); `poker.life.chips` ~100, blinds escalating every ~6
  hands; no buy-in, no sit-ins, busted bots stay out; win when Alex busts (his existing `slain`
  with the reward), lose when you bust (back to the casino, then his finisher; `stake()` so items
  drop); quitting/walking away = losing; on shutdown everyone returns alive.
  New bot style "solver": position-based open ranges (≈22/28/36/45% by players behind), 3-bet ~4%
  value + suited-blocker bluffs, 4-bet ~2%, push/fold under ~12 bb, mixed frequencies at range
  edges; postflop equity vs inferred ranges with more sims, bet sizes 33%/66%/75–125% by street,
  bluff:value ≈ s/(1+2s), MDF-based defence and river bluff-catching, no tilt or noise.
- **Hell arena**: a temporary room built with TempBuild in the Nether far from bases (e.g. around
  x=z=12000, y≈80): enclosed netherrack/blackstone room, magma and soul-fire ring, lanterns and chains,
  liquids next to it sealed first, plus a long tunnel for the drag; restored afterwards; return
  location saved in data so a crash/quit sends them back on join.
- **Intro sequence (Danganronpa vibe, our own words)**: Alex announces it, a big shouted
  "punishment time"-style line of our own, he slams a button (button + anvil sounds, red flash); a
  retro "GAME OVER" card with a "<name> bet their life. Time to collect."-style subtitle and an 8-bit
  note-block jingle over a blackout; a collar/chain snaps on and you're yanked backwards at speed down
  the hell tunnel on an invisible display rig; a bold pink/magenta title card for the game; then the
  table. Music during the game: an upbeat, jazzy/circus electronic loop from note blocks (walking
  bass, square-wave melody, hats/snare, occasional voice hits), quiet and switchable
  (`poker.life.music`). Reference found: the series' executions are called "Punishment Time"; the
  culprit is grabbed by the neck and dragged off to the execution; the music is rhythmic
  electronic/jazz with voice samples (composer Masafumi Takada).
- **Example house preview**: a "Show me an example" button in the Lease checklist (and a
  `/friends example <friend>` command): build a finished example house for that friend high in the
  sky with TempBuild, teleport the player in for a look (countdown, sneak to leave early), then back
  and remove it.
- **Car-part quest ideas**: to propose in chat, not build yet.

## 6. Open items
- Everything in section 5.
- Unanswered: should losing Bet Your Life keep your items (currently no)?
- The user's server config.yml still has old default text (e.g. Derek's "the boys" line); tell
  them when a change only lands in fresh configs.
