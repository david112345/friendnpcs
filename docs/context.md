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
- `SkinPack` is offered on join and, when the plugin is switched on mid-game, to anyone online who hasn't had it (missing
  pack = purple skins and cards).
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
- Core + theme-score ("close enough") evaluation (`evaluate(friend, scan)` -> `Evaluation` with
  `core`/`coreOk`, `bonuses`/`bonusOk`, `themeScore`/`themeTarget`): scan limits bumped to
  `MAX_VOLUME = 4500`, `MAX_REACH = 28`, `MAX_UP = 18`, `farmlandNear` radius `12`.
- Themes & targets: Luke (`Gaming Cave`, 4 pts), Alex (`Casino`, 5 pts), Derek (`Cool Garage`,
  5 pts), Cooper (`Barn with Plumbing`, 5 pts), Landon (`Aesthetic Lounge`, 4 pts), Honey Keeper
  (`Candlelit Apiary`, 4 pts). Core must-haves include walls/roof/door, `houses.min-floor` (24),
  light, plus 2–3 iconic blocks per resident; remaining checklist items are mix-and-match bonuses.
- Auto move-in within 12 blocks of the door (`houses.auto-move-in`), picking the qualifying
  homeless resident with the highest `themeScore - themeTarget` margin (ties broken by
  `themeScore`); Lease (paper + bed + emerald block) shows core + theme score breakdown;
  `houses.move-in-friendship` 15 once; `houses.friendship-per-check` 1 every
  `houses.check-minutes` while intact.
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
- Retaliation: 2 warnings, then a brawl (see Bosses). With `retaliation.brawl: false`: attacks; `smite-at` 10 hits → finisher. 96 hp; only full netherite +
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

- **Fight overhaul (2026-12-22, user: "make it terraria bossfight like without being clunky, even if that
  means adding movement abilities only available during bossfights").**
  - `FightKit` (one per `BossFight`): `PlayerInputEvent` drives dash (sneak, 8 safe ticks, 20 cooldown),
    double jump + wings (LEVITATION 7, 40 ticks of fuel, then SLOW_FALLING), F = hook. One velocity change
    per move, never per-tick corrections. Transient attribute modifiers under one key, removed on leave/end/quit.
    `motion()` = position delta, because `Player.getVelocity()` is mostly zero; `aim(lead)` uses it.
    `note()` for action bars, otherwise the ability readout overwrites them.
  - `BossFight.hurt` returns false when dodged: only knock back when it's true. `drift()` = inertia
    movement (hoverNear), `finale` is the shared last stand,
    `number()`/`heart()` are TextDisplay hazards. Music: `ExecutionMusic.fight`.
  - **Boss rework (2026-12-22, user: "all the bosses move basically in the same format... heavy inspiration from
    terraria").** The shared swoop and background fire are gone; don't bring back moves every boss shares. `moves()` is a
    fixed cycle per phase. Each boss overrides `hoverNear`/`idle` (how it moves) and `lastStand(at)` (25..129).
    Helpers: `Part` (second body), `Dive` (rear back, lock 5 ticks early, go through), `lance`, `touch`, `inside`, `pose`.
    Luke = a pair, Alex = blinks + shell game (`monte`), Derek = chain dashes, Cooper = burrowing worm (`Wagon`: BlockDisplay
    + invisible Slime, `clampPos` lets him under the floor), Landon = bullet patterns, Honey Keeper = horizontal passes,
    pig = fists then leaps. Take behaviour from that game, not names, art or music.
  - **Finishers (same day, user: "when you cant even turn your head you feel like its just a movie").** Never teleport a
    player every tick or set their yaw. Teleporting their vehicle does it too (`Entity.teleportSameDimension` re-teleports
    riders with an absolute yaw), so `suspendAt` seats them on an invisible ArmorStand (GRAVITY attribute 0) moved by
    `setVelocity`. `unseat()` before any teleport or kill. `glitchWhip` is a hurt tilt. `FinisherEncore` picks the ending (NONE/OWN/RANK, rank about 1 in 8, never
    twice running), and `Scene.shifted` uses that ending's length. `/friends smitetest <id> <variant> <player> own|none|rank`.
  - `Brawl`: sky arena per friend you push past the warnings (`Retaliation.onHit` -> `Bosses.startBrawl`).
    End, x 500, y 140, z 100 per slot; overworld near the build limit without an End. `fight.brawl != null`
    marks one: own health, no grace period, 6 minute limit, no arena rewards. Lethal damage there is
    cancelled, the player is returned and the finisher runs. Return spots are `brawl.return.<uuid>` in data.
    Brawls end from `tick()`, never inside the hit event (it teleports).
- **Replant** (user: "make cooper sell a book that lets hoes replant a whole plot at once, sort of like vein miner"):
  `Items.REPLANT_BOOK`, PDC `replanting` on the hoe. Cooper's button is `Friend.shopButtons`, built in code because existing
  servers keep their old dialogue.yml.
- Zyn (user: "increase mining speed, but they shouldnt allow insta mining stone... small buffs"): Haste I at most.
- **DeathVault** (user: "add something where i can restore peoples inventories after they die"): one yml per
  death in `plugins/FriendNPCs/deaths/<uuid>/`, `/friends restore`. Registered even when voted off.
- Friends' knockout is `Friend.beaten(p, where)`; Honey Keeper and Jacked Pig override it in their identities.

### Honey Keeper (HoneyKeeper.java, BossHoney.java)
- Villager `ID = "honeykeeper"`, home in `data.home("honeykeeper")`, appears on first full-hive
  harvest; trades via a Merchant; `HoneyIdentity` (`Friend` subclass not in `FriendManager`) lets
  Houses, Bosses, Retaliation, Finishers, and Dialogue treat him like the five.
- Vulnerable (no longer `setInvulnerable`): 96-HP yellow `BossBar` knockout system matching `Friend`
  (`maxNetherite` check, `onCombust` cancels fire, honey/comb/block/nectar drops, respawn timer,
  `knocked out (Ns)` in `/friends`).
- Retaliation & finisher: `Retaliation.findFriend` resolves `honeykeeper`; small attack throws
  sticky honey bottles (`fx="honey"` Slowness II), big attack summons 4 `Royal Guard Bee`s + 3
  bottles; finisher `"THE ROYAL HARVEST"` (`ExecutionMusic.Theme.HONEY`, giant floating `Villager`
  + 6 orbiting `Bee`s). `/friends smitetest honeykeeper` supported.
- Dialogue & quests: `dialogue.yml` `honeykeeper:` tree (merged automatically by
  `Dialogue.reload()` from the bundled resource when missing on existing servers), two story quests
  (`Candlelight Feast`, `Royal Tasting`), rotating persisted hive errands (`honeykeeper.errand`,
  default fallback list if missing from `config.yml`), flower gifts, and sneak + right-click quick
  trade shop.
- Real slowed, daily-capped friendship under `honeykeeper` (`honey-love.<uuid>` migrates once via
  `honey-love-migrated.<uuid>`); talking (+2, 5m cooldown), flower gifts, errands, quests, and honey
  trades all build friendship; stock thresholds remain `honey-keeper.love-needed.*` (nectar 8,
  jelly 24, dipper 40, boots 64). Shown in `/friends`.
- House requirements in `Houses.evaluate("honeykeeper", s)` (`Candlelit Apiary`, 4 theme pts: bed,
  2+ beehives/nests nearby, 2+ honey/comb blocks, light + flexible apiary bonuses).
- Boss fight `BossHoney` (giant `Villager` `scale=2.0`; `BossFight.body` generalized to
  `LivingEntity` with overridable `createBody`): apiary arena theme (4+ beehives/nests + 4+ honey
  blocks), entry cost `bosses.honey-blocks-to-fight` (default 16), moves `comb_fan`, `honey_drip`,
  `swarm`, `serenade`, `slow_jam`, `royal_charge`. First win drops `BEE_CROWN`
  (golden leather helmet, diamond armor stats, Prot IV, spawns 2 allied bees on hit with 12s cd).

### Hell Bet Your Life, GTO Solver, Ghost Curse & Execution Music
- `LifeGame.java` builds a temporary sealed Nether chamber + 26-block `-Z` drag tunnel via
  `TempBuild` (fallback Overworld `y=260`), plays an original Danganronpa-style ("psycho-pop") intro
  with chain drag rig (`ItemDisplay`), bold magenta cards, and `ExecutionMusic` (`HELL_INTRO`, then
  quiet toggleable `HELL_LOOP`). Persists `life.return.<uuid>`.
- Runs on `CashTable` in `lifeMode`: 5-seat No-Limit Hold'em (player + Alex + 3 vex girls via
  `TableScene.buildHell` and `SeatLook.vex`), `Style.SOLVER` (no-cheating GTO-style preflop/postflop
  strategy, push/fold <=12 BB, mixed frequencies, blocker bluffs, MDF river bluff-catching, zero
  tilt/noise), escalating blinds (`poker.life.hands-per-level`, default 6), `poker.life.chips` (100),
  no rebuys or sit-ins.
- Losing or forfeiting Bet Your Life keeps inventory and levels (`Retaliation.betLifeLoss`) and
  applies `GhostCurse.java` for `poker.life.ghost-minutes` (20 min = 1 Minecraft day): scoreboard
  team `friendnpcs_ghost` (`canSeeFriendlyInvisibles`), invisibility + aqua glow + soul/dust wisps,
  persisted `ghost.<uuid>.until`; every NPC flees/turns away and refuses interaction.
- `ExecutionMusic.java` is a 1-tick spatial multi-genre sound engine (`PSYCHO_POP`, `SCARY_PIANO`,
  `HYPERPOP`, `MARVEL_CINEMA`, `PHONK_METAL`, `VOID_RIFT`) with stereo panning (`emitPan`), silence
  holds, risers, intensity mode, 8 cinema impact layers, and 5 drop styles (`HOLLOW_BELL`,
  `PIANO_SLAM`, `MACE_THUNDER`, `GLITCH_CRASH`, `PORTAL_IMPLOSION`). Legacy `Theme` API stays intact
  for `LifeGame` (`retaliation.finisher-music`, default true).
- `Finishers.java` + `FinisherCatalog.java` run 21 distinct non-repeating scenes (3 per NPC for all
  7 residents) including cross-dimension `TempBuild` rifts (Nether/End/Sky) with persisted
  `finisher.return.<uuid>` join recovery, `enterSkyStage` indoor safety, `stopAll()`, and non-finisher
  damage protection (`Retaliation.onFinisherProtect`). `/friends smitetest <id> [variant]` tests any.
- System/death narrator copy across `Friend`, `Retaliation`, `GhostCurse`, `Bosses`, `BossFight`,
  `Poker`, `Casino`, `CashTable`, `LifeGame`, `Houses`, and `HousePreview` uses concise storytale
  phrasing (friend dialogue and admin diagnostics unchanged).

### Jacked Pig, Steroids & PCT Demon (JackedPig.java, BossJackedPig.java, SteroidSystem.java)
- Rare wild boss: `EntityBreedEvent` on two pigs gives 1/100 (`jacked-pig.spawn-chance`) swell mutation
  into `BossJackedPig` (`wild` outdoor fight bypassing arena wall checks; `BossFight` exposes
  `startCountdown`, `overrideYaw`, `baseHealth()`, `onBodySpawned()`, `onEnd(boolean)`).
- Multi-stage Skeletron-style boss: `scale = 2.4`, `boss-health = 1800`, two independent floating
  `Fist`s (`Slime` size-3 invisible hitboxes + 3 `BlockDisplay` parts, `fist-health = 450`) guarding
  chest (damage mult `0.20 / 0.45 / 1.0`), moves `slap_combo`, `barbell_slam`, `spin_chase`,
  `plate_toss`, `cursed_skulls`, `deadlift_quake`, `phantom_barrage`. Rematches use Iron Ring arena
  (`4+ IRON_BLOCK`, `2+ ANVIL`, `bosses.pig-iron-blocks-to-fight: 8`).
- Defeating him unlocks `jackedpig.unlocked = 1` and drops `STRENGTH_RECIPE` (unlocks shapeless
  `boars_iron_tonic` recipe: 2x `DIAMOND_BLOCK`, `NETHER_STAR`, `NETHERITE_INGOT`, 2x `GOLDEN_APPLE`,
  `BLAZE_ROD`, `GHAST_TEAR`, `COOKED_PORKCHOP`) crafting `BOARS_TONIC` (permanent `+2.0` transient
  `ATTACK_DAMAGE` modifier, persisted).
- Full NPC (`PigIdentity` extending `Friend`, outer refs qualified `JackedPig.this.*`): 96-HP pink
  `BossBar`, pork refusal, protein gifts, rotating `IRON_CHAIN` errands, `dialogue.yml` `jackedpig:`
  tree (two gym quests), sneak quick-shop (`STEROIDS` for 10 `EMERALD_BLOCK`, `LIFTING_BELT` at 50 fr,
  carbs, chalk, plates), retaliation (`PiglinBrute` Gym Spotters with `setImmuneToZombification(true)`
  + anvil plates), finisher `"THE ONE-REP MAX"` (`ExecutionMusic.Theme.PIG`), ghost lines, Gym house
  (`5` theme pts, `buildPigGym` 11x11 ext sky preview).
- `SteroidSystem.java`: 7 MC days (`+0.11` scale, +2 hearts, Strength I, Resistance I, milk-proof 1t
  reapply) -> 400t whimsical `PctShow` (`0.75`-scale `pctdemon` `Mannequin`, 3 orbiting props, 2
  shrinking `SNOWBALL` spheres in Beat 4, xylophone/chime/bell melody, 6 pharmacokinetics beats) ->
  2 MC days crash (`-0.08` scale, Weakness, Mining Fatigue, Slowness). All online timers persisted.

### Sky Example House Preview (HousePreview.java, TempBuild.java)
- Temporary furnished sky platform at `y=260` (9x9 ext, 7x7 int; Jacked Pig Gym 11x11 ext, 9x9 int)
  built via `TempBuild` for all 7 NPCs (`luke`, `alex`, `derek`, `cooper`, `landon`, `honeykeeper`,
  `jackedpig`), reachable from the Lease checklist's `"Show me an example"` button or
  `/friends example <id>`. Countdown `houses.preview-seconds` (30s), sneak after 1s to return early,
  protected against griefing, persisted `preview.return.<uuid>`. Op `/friends example verify` tests
  all 7 against `Houses.scan` and `Houses.needs`.

### Other features
- Book of Friends (Guide.java): no longer occupies an inventory slot; opened virtually via `/guide`,
  `/friends guide` (`/friends book`), or `sneak + F` (`ignoreCancelled = true`). Legacy `Items.Kind.GUIDE`
  copies are stripped automatically on startup/join/respawn; `Guide.create()` is left untagged.
- Tips & hints toggle: `hints: true` in `config.yml`, persisted `hints.global` and per-player
  `hints.player.<uuid>` (`Friend.hintsOn`/`hintsGlobalOn`), toggled via `/friends hints [off|on|status]`
  (op `all|global on|off`). Gates join nudges (`Listeners.onJoin`), Luke's `[Discord]` broadcasts
  (`LukeBasement`), hotbar tips (`Tips.enabled`), friendship milestone hints (`Friend`, `HoneyKeeper`,
  `JackedPig`), and `/friends` spoilers (`FriendsCommand.status`).
- First netherite (`Tips.checkNetherite`, every 2 s): one-time chat hint about boss fights, flag
  `hinted.netherite.<uuid>`, which also unlocks the `boss*` hotbar tips. Skipped while hints are off.
- Ambient (non-player-initiated) dialogue toggle: defaults to **OFF** (`ambient-chat: false`),
  persisted `chatter.global` and per-player `chatter.player.<uuid>` (`"on"`/`"off"`, with legacy
  `chatter.off.<uuid>` fallback) so players can opt in even when server default is off. Toggled via
  `/friends dialogue|dialog|chatter|chat [off|on|status]` and op `all|global on|off`. Also gates passive
  proximity ghost reactions via `GhostCurse.repelPassive`.
- Finisher fever (`FinisherFever.java`): 256 ticks (8 bars at 150 bpm) inserted at tick 276 of all 21
  scripts, so they run 556 ticks (27.8 s). `Scene.after`/`every` shift anything a script lays out at
  276+ (top level only; a nested timer must not cross 276). Everyone on stage is put back where they
  stood before the last act. Chorus is `ExecutionMusic.playFever`, voiced per style.
- `Retaliation.onFlyKick` cancels every "flying is not enabled" kick, always (the user asked for no fly
  kicks at all, 2026-12-22).
- Finisher loudness: clients never play past full gain, so `loud()` brings layers up to full, ties them to
  the player, doubles the big hits, and uses the MASTER slider (`retaliation.finisher-volume`, 1.7).
- `Scene.strike` retries for up to 5 s: a player still changing dimension ignores all damage, which
  used to make the Nether/End finishers never kill.
- Psycho-pop finishers as first scripted, before fever (`Finishers.java`, `FinisherCatalog.java`, `ExecutionMusic.java`):
  all 21 scenes run ~300 ticks (15.0s) across 4 acts with mandatory 40-tick 8-bit `GAME OVER` arcade
  intro, 64-step 3-tier (`0 -> intensify -> overdrive`) psycho-pop sound engine, neon title flashes,
  confetti spirals, buzzer twists, camera glitch whips, 16-tick breath-hold silence, 18-tick riser, and
  dead-stop lethal `SONIC_BOOM` kill. Safety timeout bumped to 24s; initial smack-talk delayed to tick 42.
- Armor & keep-inventory hardening (`BossFight.java`, `Bosses.java`, `Retaliation.java`, `Finishers.java`,
  `LifeGame.java`): `LOWEST` hit listeners (`onBossAddHit`, `onFriendHitPlayer`), `HIGHEST`
  `PlayerItemDamageEvent` cancellation for all armor/shield/elytra slots (including 30s/25s post-fight
  grace windows and `BossFight.hurting()` guard), arena vertical ceiling raised to `floorY + 28`,
  `retaliation.armor-wears: false`, and lethal `SONIC_BOOM` damage instead of 1000-damage nukes.
- `ArmorGuard.java`: the catch-all on top of the above. Any hit from an owned entity (`markOwned`), a
  friend's projectile, or damage run inside `ArmorGuard.ours(...)` never wears armor, per hit and with no
  time window. New features that hurt players must tag the entity or use `ours`. Tested with fake
  netherite players: it closed bystander finisher props, other owned mobs, allies, and blasts from a
  friend who isn't loaded. Plain mobs still wear armor outside fights.
- Multiplayer boss fights (`BossFight.java`, `Bosses.java`, all 7 `Boss*.java`): threat-weighted
  rotating aggro (never repeating the same target back-to-back in 2+ player fights, rotating on new
  moves and high DPS), per-shot `homingTarget` tracking, `spreadAddTarget` load-balancing for adds,
  target splitting across multi-part attacks/fists/clones/Landon's partner, wider `inArena` bounds
  (`radius + 4` for arena fights; `radius + 16` / `±28` Y for wild Jacked Pig), auto-join on hit,
  synchronous `refreshFighters()` in `Bosses.onDeath`, and a configurable `bosses.empty-grace-seconds`
  (default 20s) empty-arena waiting window instead of instant despawn.
- Fight dialogue on-screen (never chat): `Friend.showFightLine` / `showFightLineNearby` / `sayFight`
  render via Adventure `Title` subtitles (and `BossFight.sayAt` / `Finishers.Scene.sayOnScreen` fall
  back to `ActionBar` during active title banners). `Retaliation.onHit` returns `boolean spoke` so
  generic hit lines don't overwrite warnings/taunts on the same tick.
- WebConsole (`webconsole/`, port 8123): MC-style autocomplete (commit 8868efa): ghost text, Tab
  cycles, ↑↓ pick, usage hints, red errors.
- Vote off: 3 players `/friends vote off`.

---

## 4. Cross-cutting facts
- `FriendNPCsPlugin.startFeatures()` registers everything and timers; `stopFeatures()` tears down
  (including `LifeGame.stopAll()`, `HousePreview.stopAll()`, `TempBuild.undoAll()`, `ghost.stopAll()`).
- `NpcBody.markOwned(entity, owner)` tags every plugin entity; owners like `cash:<uuid>`,
  `boss:<id>`, `life:<uuid>`, `summon:<id>:...`. TableSafety and boss logic rely on these tags.
- `Friend.privately(p, r)` sends friend lines to one player; `Friend.give(p, items)` drops overflow.

---

## 5. Proposed / not built
- **Car-mod part quests**: ideas proposed in chat only; not implemented in code yet.

## 6. Open items
- Real-client visual/audio checks for Hell drag camera, `ExecutionMusic` note-block balance,
  and `GhostCurse` translucency (all server-side mechanics verified on live Paper 26.4 test server).
- The user's server config.yml still has old default text (e.g. Derek's "the boys" line); tell
  them when a change only lands in fresh configs.

### Rule: characters diverge (user, 2026-12-22)
- "each character needs to diverge significantly from thet last, whether its bossfights, discovery or items." Anything per
  character gets its own mechanic, pacing and rewards. Never one system with seven colour schemes.
- `FinisherRide.java`: one ride per friend, played at the start of a finisher or at tick 276 (before the encore; `Scene.gap` =
  ride + encore ticks). It runs high above the victim in the same world (no loading screen). Scenery is block displays that each
  get ONE long teleport (`teleportDuration` up to 58) and the client glides them. Set the duration on the spawn tick and teleport a
  tick later: the server sends a move before changed metadata, so changing both at once uses the old duration.
- Rewards: `Bosses.friendLoot` (each friend pays in their own stuff), brawls pay per player via `brawlReward`.
- Boss health: two thirds of the original on every boss ("Lets do 2/3rds of their original health", 2026-12-22), through
  `bosses.health-scale` 0.667 in code so old configs get it. +70% per extra player unchanged. Before that: 900 brawl.
- What the user likes generalises as a reason, not as an idea (2026-12-22): "interdimensional finishers sound cool, that doesnt mean everyone
  needs one". Best finisher so far is Landon's: cinematic, scary, takes a harmless part of the character and twists it.
- Cash game bots are "a happy medium" on request: in self-play about half of hands see a flop, ~25 all-ins per 100 hands.
  `/friends pokertest` prints fold/call/raise rates; compare before and after touching `Style`.
- `OverBook`: the over-max books. Vanilla anvils clamp to max level, so it handles PrepareAnvilEvent itself (and restores levels on later combines).
- Finisher camera (user, 2026-12-22: "your head should lock for certain parts", our judgement on which): `Scene.look` eases the
  head to a target for 13-45 ticks, then lets go. Used at the start of each act and the last second before the kill (`watchStar`),
  when a car appears, on anything that teleports or dives at them (`Scene.snap`: Luke's blinks, ???, the exes), and on each ride's big moment. It gives up on anything circling faster than ~7 degrees a tick. Never lock a
  whole scene: they complained earlier that not being able to turn made it feel like a movie.
- Ride pieces sit at the player and are drawn far away with an interpolated translation (`FinisherRide.move`). Do not teleport them
  in from a distance: anything beyond the server's view distance is never sent, so the road and the cable vanished after the first
  couple of seconds on the user's server (2026-12-22). Test at view-distance 4 or less, from the packets the player gets.

### Rule: music goes beyond note blocks (user, 2026-12-22)
- "the music has been decent but go beyond the classic hypixel piano style. Take inspiration from dangonropa, terraria calamity
  mod". Use mob, block, tool and weapon sounds as instruments, a real genre per character. Original riffs only.
- `Metal.java` is Landon's: SLUDGE / DJENT / THRASH (one per script; the boss fight climbs through them by phase). Chugs are cut with
  `stopSound`, which is what makes them palm mutes. The DJENT riff is 11/8 against a 4/4 drummer.
- Rides: `line()` + `extend()` + `lay()` build everything on one curve by distance travelled, and each piece leans along it, so there
  are no steps or gaps. Luke's cable is 12 lengthwise strands on purpose: hoops showed every join.
- `/friends finisher`: `Finishers.rehearsal` spares the player at `kill`.
- `FinisherEncore.makeRoom`/`settle`: endings move anyone standing in the camera and put the player back on their mark (Derek's
  Mustang used to leave you in his shoes during the phone minigame).

**Mixing music against the real samples (2026-12-22).** Metal.java was rendered offline with the game's own .ogg files
(from resources.download.minecraft.net) before shipping. Findings that apply to every friend's music: at finisher volume the
note-block bass and basedrum swamp everything, so keep bass around 0.3-0.45 and carry riffs with bit/guitar/brass an octave up;
amethyst and bell_resonate are not tuned to the note-block scale, so use bell/chime/pling for melody; `loud()` pushes most
sounds to the volume ceiling, so scale down first or the balance is lost.

**Songs.java: a genre each (2026-12-22).** The user asked for a better psycho-pop "as well as other songs". Before this, six of
seven characters shared one psycho-pop track. Now each has a genre (Songs.Genre), a tempo and three songs in different keys;
the old Style engines, fever chorus and Theme code are gone. Alex psycho-pop (swung sixes), Luke breakcore, Derek phonk, Cooper
hoedown / stomp / waltz, Honey Keeper reggaeton, Jacked Pig hardstyle, Landon Metal.java. Psycho-pop belongs to Alex only.
- Tuned mobs: `playSound(..., seed)` decides which recording the client plays, so a seed pins the one take that holds a pitch.
  `Songs.V` lists sound, seed, measured pitch and trim. Seeds must be re-measured if a Minecraft update adds takes to a sound.
- A sound bends one octave each way; `play()` folds notes that don't fit, so keep leads within 12-36 (mid voices) or 24-48 (flute).
- Levels were set by rendering against the real samples: about 0.3 rms, 1% over full scale. Nobody has judged it by ear yet
  except the user.

**Text that fits, halls, a duel you can win (2026-12-22).**
- User: "a lot of times the text wont fit on screen". Titles, subtitles and the action bar never wrap. Always send them through
  `Screen.title` / `Screen.bar` (never `showTitle` / `sendActionBar`): they measure the text and cut it into captions that follow each
  other, preferring sentence ends. Limits: title 96, subtitle 194, bar 390 units, for the narrowest auto GUI scale (411 wide).
- User: some finishers happened "in the overworld where you hit alex, which isnt a very intimidating environment". `FinisherStage`
  builds a sealed hall per friend above the victim, each with its own floor plan, and `tick` makes it worse over the scene.
  `Scene.returnToOrigin` goes to the hall; `goHome` really goes back, always before the kill so drops land where they stood. Natural mob
  spawns near the origin are cancelled meanwhile: with nobody down there, night mobs were waiting for them on landing.
  Keep everything within 10 blocks of the middle and under 30 high.
- User: "for lukes if you react fast enough you should get a second life". `quickDraw` is best of three against
  `retaliation.second-life-ms` minus ping; at 0-2 the last draw is worth two. Winning calls `Scene.secondLife`. Luke never rolls another ending.
- Rank screen shelved (2026-12-22). User: "the rank b and points shit often just seems like fluff, lets shelf that for right now unless
  theres a specific finisher you think it fits really well in". None did, so `FinisherEncore.pick` never returns RANK; `FinisherFever` stays
  for `/friends finisher ... rank`. Don't bring scores, combos or ranks back into finishers without asking.
- No overworld between the fight, the finisher and the death screen (2026-12-22). User: "i still land in the overworld for like a sec tho, breaks
  immersion". `Bosses.onBrawlLethal` releases and calls `Retaliation.executeFrom(friend, p, 45)` in one tick (lead ticks = room for the loading
  screen). With `keep-inventory` on you die in the hall and `Finishers.tombs` keeps it standing until respawn, quit or 3 minutes; with it off you
  still go home first so drops land there.
- User, same day: "every boss fight doesnt need a fucking tunnel, and dereks and alexs use the car in the exact same way essentially. No mechanic
  should repeat itself so exactly." and "cut the bosses health in half and make the finishers actually just the last phase, dont do it yet ...
  propose your ideas". Proposal given; nothing built until they pick.

### Progression (`Progress.java`, 2026-12-22)
- User: "We need real progression though. Once again model it after terraria, not directly but you catch my drift", "Like ITEMS.", "New ORES once
  you beat a certain boss", "just model progression after terraria, with our zany dangonropa style death sequences. Thats the core of this."
- World-wide flags `progress.beat.<id>`, set by arena or brawl wins (`Progress.won`), seeded from old `boss.<id>.wins`. Only Cooper, Derek and Luke
  wake an ore; the others each do something else on purpose. Losing still means the finisher.
- Ores are waxed copper bulbs with lit=true (real hardness, no custom block needed), told apart from builders' bulbs by a per-chunk position list in
  the chunk's PDC (`ores`). The pack re-textures the lit state of waxed weathered/exposed/oxidized bulbs. Bulbs aren't occluding, so `buried` allows
  the ore itself as a neighbour (veins were one block long without that). About 12 blocks a chunk.
- Gear stays NETHERITE_* items (so `Friend.maxNetherite` still holds) with `gear_tier`, a model and an equipment asset. `dress` rebuilds attributes
  from defaults + tier + roll. Boss scaling by tier is in `dealing`/`taking`, called from `BossFight.damage`/`hurt`.
- In a damage event the attack cooldown is already reset: tell a full swing from the damage, not `getAttackCooldown`.
- Art: `python3 tools/gear.py`. New item looks go in `SkinPack.LOOKS`.
- Honey Keeper wandered off and got teleported back every few seconds (vanilla villager AI heading for beds, job blocks and bells). He's `setAware(false)`
  now and `HoneyKeeper.step`/`potter` walk him. `lookAt` and the pathfinder's `moveTo` do nothing on an unaware mob; use `face` and `walkTo`.

### XrayWatch (`xraywatch/`, 2026-12-22)
- User: "Add a plugin that can determine if someone is xraying, and bans them for it if its sure", "The plugin should be separate, so i can run it on
  any world". Own Maven project, jar (`dist/XrayWatch.jar`) and installer (`xraywatch/install.sh`); the main install.sh leaves it alone.
- Per-player fake ores from a secret, sent with `sendBlockChange` on `PlayerChunkLoadEvent`, only where two steps all round are solid. A find is
  digging within two steps of one. Score = CUSUM likelihood ratio (`Odds`), so certainty n means honest digging takes 10^n blocks or more on average.
- User, 2026-12-23: "you dont need to be completly sure to ban. Whatever exceeds normally expected amounts should be banned". Limits went from
  10^10/8 finds (alert 10^4) to 10^5/5 finds (alert 10^3): simulated false ban about once per 16M mined blocks. (Lowered further below.)
- 2026-12-23: the user had a friend x-ray as a test and he never got past "probably luck". The earlier test bots only went for fakes; a real x-rayer
  digs up real diamonds about as often as fakes, with ordinary digging between. Now 2+1 fakes a chunk (most at y -60..-38), buried real veins count
  too (`Ores`: rate counted from the world's own chunks), and three `Track`s (bait / +diamonds / +all valuables) each run three `RATIOS`; the worst
  one counts. Simulated: 4x chance = ban after ~550 mined, 2x = ~3,500, honest false ban once per ~600k mined. That was at certainty 5.
- 2026-12-23: "i can pardon at the ready so id rather ban em quick": certainty 3.5, alert 2, least 4. Simulated: 4x = ~330 mined, 2x = ~1,850, honest
  false ban once per ~20k mined (4 would be ~65k, 3 only ~7k). Don't raise it unasked.
- Each fake counts once per player ever (`found`), or refilling a tunnel would fake evidence.

### /home (`HomeCommand.java`, 2026-12-22)
- User: "Add a /home command". One home per player in `state.player-home.<uuid>`, bed as the fallback, works while the mod is voted off. Anything new
  that moves players somewhere they shouldn't leave needs adding to `FriendNPCsPlugin.isBusy`.

### Teleport structures are invulnerable (`BuildGuard.java`, 2026-12-22)
- User: "So the structures that people get teleported into arent invulnerable, tf". Guards used to be per feature and per player: hell had none, and arenas
  only stopped fighters breaking and placing (buckets, beds and explosions got through). Anything built with `TempBuild` is now guarded as a whole box.
  Build new teleport places with it. Lodestone arenas are the players' own builds and aren't covered.

### FairTP (`fairtp/`, 2026-12-22)
- User: "Add a fair tp plugin", after "I tp;ed to my friend when he was in bet your life, could break the fuck outta the place". Own project, jar and
  installer like XrayWatch. Finds out about fights and games by calling `FriendNPCsPlugin.isBusy(Player)` by reflection, so neither needs the other.
- The main install.sh updates XrayWatch, FairTP and ChestSearch only where they're already installed.

### ChestSearch (`chestsearch/`, 2026-12-23)
- User: "i wanna be able to globally find and clear items from chests, like a search. Theres probably a preexisting plugin". None found that does both.
- `/chests find|clear|confirm|page|undo|stop`, ops only. `RegionFiles` reads saved chunks off-thread only to rule them out (byte search for the item id
  plus "Items"); the rest, and all loaded chunks, are loaded 12 at a time and read live. It never writes to region files.
- A clear is written to `plugins/ChestSearch/removed/` before items go, and undo moves that file away first, so neither can lose or double items.
- Containers with a loot table left are skipped: reading them would roll the loot. Players' inventories and ender chests aren't searched.

### Final phases (`LastPhase.java` + `Last*.java`, 2026-12-23)
- User: "Just make the final phase similar to how the finisher functions", then "do all the proposed terraria changes". The last third of every boss is a
  playable finisher with an idea nobody else has: Luke lags (hit him right after the snap), Alex's tells (go quiet = real), Derek in the dark with liars'
  phones, Cooper's chores with a scarecrow that moves unseen, Landon's ??? behind you, the Honey Keeper healing you under, Jacked Pig's spotter.
- Contract: `tick`, `dealt` (turns hits into what counts), `release` (undo everything done to a player: also on logout, death, end), `stop`.
- Finishers changed with it: only Luke keeps the flying tunnel, only Derek the car. Alex's `civic_airstrike` became `winning_streak`. Landon's stayed.
- `FightKit.add` prints the moves once per fight; Jacked Pig's bar takes the moves away and gives them back.
- Only bots have played these. Nobody has checked how they look or feel in a real client.
- Landon: with your back to the edge everything came from the front and standing still won without a scratch. `rim` shoves you back out after ~4 seconds.
- Luke expects Chromite and Landon Lagstone. A good bot in plain netherite loses to Luke; in Chromite it wins in under 30 seconds. Test with the tier.
- `/friends progress` was swallowed by the status page until 2026-12-23 (the early `List.of("hint", ...)` check). `/friends finisher` takes players and `@a`.
