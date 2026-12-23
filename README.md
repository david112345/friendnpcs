# FriendNPCs

A Paper plugin (Minecraft 26.4) that puts your friends in the game as NPCs.
Server-side only: players join with a normal client.

## Install

On the server's machine (or VM), as root (or put `sudo` before `bash` if you're not root):

```bash
curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/install.sh | bash
```

It finds the Paper server folder and drops `dist/FriendNPCs.jar` and `dist/WebConsole.jar` (the
[web console](#web-console)) into `plugins/`. Add `WEBCONSOLE=0` before `bash` to skip the web console. If the server
runs as a systemd service, it warns players over RCON (if RCON is on) and restarts the service.
If it finds the wrong folder or several, give it the right one:

```bash
curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/install.sh | SERVER_DIR=/path/to/server bash
```

Run the same line again to update.

Manual install: copy `dist/FriendNPCs.jar` into `plugins/` and restart (not `/reload`).

## XrayWatch

A separate plugin that bans x-rayers, for any Paper 26.4 server, with or without FriendNPCs. See [xraywatch](xraywatch/README.md).

## FairTP

A separate plugin for teleporting to each other (`/tpa`), for any Paper 26.4 server. See [fairtp](fairtp/README.md).

The line at the top doesn't install either of these, but keeps them up to date once they're in.

## ChestSearch

A separate plugin that finds an item in every chest on the server, and clears it if you want, for any Paper 26.4 server. See [chestsearch](chestsearch/README.md).

## Web console

A website for the server: the live log, who's online (world, ping, health, game mode), and a box
to type commands into, as the server console. Command suggestions pop up as you type, like
in-game chat: the top one shows as grey text, Tab fills it in (press again to cycle, Shift+Tab goes
back), the up and down arrows pick from the list, and once a command is filled in the next argument
shows underneath (`<item> [<count>]`), turning red if something's wrong. With no list open, up and
down go through what you typed before. "Say" mode talks in chat as `[Server]`. Click a player to message,
kick, ban, op/deop them or change their game mode. It works on a phone too.

It's its own plugin, `WebConsole.jar`, and listens on port **8123**. Only Tailscale and home
network addresses get an answer, so it's never on the internet and there's no port to forward.
On a device in your tailnet, open:

```
http://<the VM's Tailscale IP>:8123/
```

(`tailscale ip -4` on the VM prints the IP; the installer and `/webconsole` print the whole address.)

- **Password:** made on first start. It's in `plugins/WebConsole/config.yml`, in the server log,
  and printed at the end of the installer. Change it in game or in the console with
  `/webconsole password <new>`; that logs every browser out.
- A login lasts 30 days on that browser. Five wrong passwords lock that address out for a minute.
- Every command sent from the site goes in the server log with the address it came from.
- `config.yml` has the port, the bind address and the `allow` list of address ranges.
- If `ufw` is on, allow the port on the Tailscale interface:
  `ufw allow in on tailscale0 to any port 8123 proto tcp`.
- Remove it: delete `plugins/WebConsole.jar` and restart.

## What's in it

**Friends.** Luke, Alex, Derek, Cooper and Landon. None of them exist until something strange
happens in the world. `/friends` gives a hint for each one still missing, and the hints get
clearer as more of them are found. You get one on join too, and the friends you've already
found sometimes tell you where the others are. Each has their own behaviour, mechanics and loot.

Alex never goes anywhere without his crowd of 9 girls trailing behind him (names, count, size
and what he calls them are under `friends.alex.followers` in config.yml).

Cooper farms the crops around his home, and around every Cooper box. To make one, rename a piece
of Dirt on an anvil to "Cooper" plus the crop ("Cooper Wheat", "Cooper Carrots", "Cooper Potatoes",
"Cooper Beetroot", "Cooper Seeds", "Cooper Wheat Seeds") and put it in a chest or barrel. He carries
that crop to that box in loads. Dirt named just "Cooper" takes everything that doesn't have a box of
its own; anything with no box at all he drops on the ground. Once you close a box with Cooper dirt in
it, that farm is on his rounds wherever it is: he works each farm for a couple of minutes (less if
there's nothing to pick or plant) and moves on, walking to close ones and getting driven to far ones.
He only goes to farms someone is near enough to keep loaded, since crops don't grow anywhere else.
He also sells a **Replanting Book** (talk to him, 24 emeralds, `friends.cooper.replant-book-emeralds`). Put it on any
hoe in an anvil (5 levels): right-click or break a ripe crop to pick and replant every ripe one of that kind in the
plot, right-click bare farmland to plant all of it with seeds you're carrying. Sneak to do just one.
He never tramples farmland. (The old Name Tag named "Cooper" still works as a box for everything.)

| Friend | How they show up (spoilers) |
|---|---|
| Luke | Every so often he posts coordinates in chat as `[Discord]`. His basement is there, 250 to 600 blocks out. |
| Alex | Walk into a Trial Chamber. |
| Derek | Tame a horse, donkey or mule. |
| Cooper | Build a Wither. |
| Landon | Put a music disc in a jukebox. |

Right-click to talk (dialogue menus with choices), build friendship for rewards, collect each
friend's token to craft The Group Chat.

Friendship is slow to earn and never wears off. Every gain counts for half what it says
(`friendship.gain-multiplier`), and each friend only warms up to you 12 points a day
(`friendship.daily-cap`); the action bar says "that's all for today" once you've hit it. Hitting them,
even knocking them out, doesn't cost any; it only goes down if you crash their car or say the
wrong thing. Friendship (and
everything else) is saved every minute, so a crash or a hard restart doesn't lose any.

**The Book of Friends.** A guide written like an old book of folk tales: how to find each friend
(as riddles), talking and favour, tokens, houses, cars, cards, boss fights, the Honey Keeper and
Jacked Pig. It doesn't take up an inventory slot (any old locked copy is cleared automatically on
join). Read it anytime with sneak + F, `/guide`, or `/friends guide`. `guide-book: false` turns it off.

**Tips & hints.** Every 10 minutes or so of actual play, a short tip shows over your hotbar for a few
seconds, picked for where you're at: Cooper box tips once Cooper's shown up, house tips once a friend
wants a house, boss tips once you're close enough to fight one. Ones you haven't seen come first; once
you've seen everything that applies to you they slow to one every 30 minutes. They never show during
poker, boss fights, cutscenes, menus or right after you've been hit, and AFK time doesn't count.
`/friends tips off` (or `on`) switches just hotbar tips for yourself, `/friends tips now` shows one right away.
Timings are under `tips:` in config.yml. To hide *all* hints at once (join nudges, Luke's `[Discord]`
coordinate pings, hotbar tips, friendship milestone hints, and `/friends` spoilers), use `/friends hints off`
(`on` to bring them back; ops: `/friends hints all off|on`, config: `hints: true`).

**Private & ambient dialogue.** When you talk to a friend, give them something, do their quests, play poker, use
their car or hit them, what they say back goes only to you. Set `private-chat: false` to make replies public.
Non-player-initiated NPC dialogue (idle talk, Cooper's farming remarks, Derek's girlfriend drama, Alex's
crew chatter, Honey Keeper/Jacked Pig idle lines and harvest remarks, and passive ghost proximity lines)
is **off by default** (`ambient-chat: false`). Turn it on or off for yourself with `/friends dialogue on|off`
(alias: `/friends chatter on|off`), or server-wide as op with `/friends dialogue all on|off`. Fight dialogue
(hits, knockouts, retaliation warnings/taunts, boss lines, and finisher lines) appears on-screen (subtitle /
action bar) instead of flooding chat. All 21 finishers run as full ~28-second psycho-pop spectacles with
an 8-bit `GAME OVER` intro, neon flashes, confetti spirals, buzzer twists, and sudden dead-stop drops.

**Cars.** Everyone has one, parked next to their home: Derek's yellow Mustang convertible, Alex's
blue Civic (the newest one, winged, and he still
stalls it), Luke's black CR-V (with underglow), Cooper's boxy old road-trip wagon with a loaded roof
rack (the horn moos) and Landon's lime Kia Soul (hotboxed). Right-click a car to get in, space honks, sneak gets
out, and it runs over mobs. You need that car's keys on you to drive it, and they're hard to get:
90 friendship with the friend, then hand them 6 of their tokens at once. Alex's keys can only be
won off him at poker.

**High Stakes Poker.** A button in Alex's casino. Heads-up Texas Hold'em against Alex for his car
keys: buy in with 3 Civic Keys and 32 emeralds (60 friendship needed), take all his chips and you
get the keys plus your buy-in back. Lose and the buy-in's gone. Alex is very good: he simulates
the odds, bets hard and bluffs. He can't see your cards, but you can watch his face: it reacts to
his cards, the board and your bets. It's honest most of the time, not always. A grin almost always
means a monster; sweating usually means he's weak or bluffing. The deck is four-colour: spades
white, hearts red, diamonds blue, clubs green. Bets are made with a slider (any amount from the
minimum raise to all in), plus Pot and All in buttons. Alex takes longer over close decisions
(up to 4 seconds) and snaps off easy ones, with the odd random snap or tank so the clock doesn't
give him away.

**Bet Your Life.** Can't afford any buy-in? The casino's skull button (or the [Bet your life] link
Alex sends when you come up short) plays a psycho-pop intro sequence and drags you down a tunnel
into a temporary Nether arena for **Hell's Table**: 5-seat no-limit Hold'em against Alex and 3 of
his girls in vex form. All four run a no-cheating GTO-style solver (`SOLVER`), blinds escalate
every 6 hands (`poker.life.hands-per-level`), there are no rebuys or sit-ins, and an upbeat
note-block track plays quietly in the background (toggleable between hands or via
`poker.life.music`). Take Alex's chips and you return to collect his life savings (40 emeralds).
Lose or forfeit and you **keep your inventory and levels**, but you are cursed into a **ghost**
for a full Minecraft day (`poker.life.ghost-minutes`, 20 real minutes): translucent and glowing
aqua, and every NPC is terrified of you, flees or turns away, and refuses to interact. Survival
mode only.

**Cash Game.** After your first High Stakes game, the casino's Cash Game button opens (once you've
won his car, the High Stakes button takes you there too, since he won't put the car up again): full-table
no-limit Hold'em for emeralds, you against Alex and six of his girls (`poker.cash.table-girls`), at
a real oval poker table that appears in front of you. Everyone sits in a circle round it, Jynxzi deals in a suit (name and skin are under
`poker.cash.dealer`), and you hold your two cards in your hands, right and left. The board is laid on
the felt, name tags over each seat show stacks and what everyone just did, and chips slide to whoever
wins the pot (sparkles, chimes and fireworks when it's you, only if you actually made something:
getting your own emeralds back isn't a win). Every bet is in emeralds: one chip is one emerald,
blinds 1 and 2. Every seat has its stack in front of it (black 50s, blue 10s, red 5s, white 1s) and
its bet pushed out towards the middle, and [D], [SB] and [BB] badges sit in the name tags over
whoever has them this hand. The menu only pops up on your
turn; while you wait, the board and your two cards stay in your action bar, and the board also floats
over the pot. Other players only ever see the backs of the cards in your hands. Bet with the slider. The bots think for longer on close decisions (0 to 4 seconds). After
every hand you get a summary of what happened (who won, with what, who they beat, why a pot was
split, or who everyone folded to, and what each player is actually up or down on the hand), every
hand that went to showdown is turned face up on the felt and listed, and Jynxzi has something to
say about it, usually yelling one of his classics at chat. He loses it when someone goes all in.

While you're playing poker, hostile mobs leave you alone (they won't target or hit you, none spawn
near a cash table, and any that wander up vanish in a puff) and you don't get hungry.
`poker.safe-from-mobs`, `poker.safe-radius` and `poker.no-hunger` switch it.

**Friends can sit in.** When you sit down, players nearby get a [Sit in] link, and anyone can
right-click a girl at the table. They pay the same buy-in and take one of the girls' seats from the
next hand (up to seven players at a full table). Everyone gets their own menu on their turn; with more than one
player a turn times out after 45 seconds (check or fold) and the next hand starts once everyone
clicks Ready, or after 20 seconds. Cash out and the girl sits back down; the table packs up when
the last player leaves. Your
own hand items are put aside while you play and handed back when you leave. Buy in for 50 emeralds
(`poker.cash.buy-in`) and sit down with 50; cash out whatever's in front of you. It plays like a decent live game,
somewhere between a home game and a solver: every girl gets her own style when the table opens. About half play solid or
aggressive poker, and the rest have a leak (calls too much, plays too many hands, raises too much, waits for aces). They
fold trash, need a pair or a draw to call you down, and still bluff each other. Alex is one of the good ones. Lose a big pot and they go on tilt for a while (Jynxzi
will tell you). Alex also keeps notes on how you play (how often you raise, bluff, or fold to a
bet) from game to game and plays against it. Nobody cheats: no bot ever sees anyone else's cards. There's no face to read at this table, just the betting.

**They fight back.** Hit a friend and you get two warnings. Hit them again and they drag you (and anyone
else who was hitting them) to **their own arena in the sky** for a real boss fight, with the same
[fight moves](#fight-moves) and attacks as the big bosses but far less health (`bosses.brawl-health`, 900, times `bosses.health-scale`: about 600).

- **Win** and you're put back where you were, and everyone who helped gets their own 6-10 diamonds, 1-2 netherite scrap,
  1,500 XP, a 10% chance at their unique drop, 3 of their tokens, and whatever that friend pays in: Luke a maxed enchanted book and
  32 XP bottles, Alex 6 emerald blocks and 4 gold blocks (he flips a coin for triple), Derek 14 more diamonds and cologne, Cooper
  32 golden carrots and 6 golden apples, Landon a totem and brownies, the Honey Keeper nectar, honey and an enchanted golden apple,
  Jacked Pig steroids, 3 ancient debris and 12 iron blocks. They stay away for a few minutes.
- **Lose** and you're put back where you were, and their finisher does the killing.
- **`/friends flee`** gets you out. So does quitting: you're back where you started when you rejoin.
- Without full netherite only 35% of your damage counts (`bosses.brawl-weak-damage`).

With `retaliation.brawl: false`, or when they can't start one, they hit back on the spot instead, each in
their own way: Luke throws his controller and then aimbots you with arrows, Alex flicks a Zyn tin
at your face and then makes it rain tins, Derek sprays a stream of cologne in your eyes and calls
his girlfriends on you, Cooper throws his pitchfork and yells for his dad, Landon boxes you in with
smoke columns and sends ??? after you. Their hits never kill you outright: the blow that would is where one of their **3 distinct finishers**
takes over (21 scenes total, anti-repeat rotation) — including cross-dimension rift throws into the
Nether and End, aerial Marvel-style juggles, car launches, haunted scarecrow fields, and reality
shatters. Everyone has their own genre, with a song per finisher and all of it played on game sounds: Alex is psycho-pop
(a casino big band losing its mind), Luke is breakcore with real packet loss, Derek is drift phonk, Cooper is a hoedown sung by
cows, sheep and goats, the Honey Keeper is reggaeton with bees holding the chords, the Jacked Pig is hardstyle, and Landon is
heavy metal. The boss fights use the same bands and change song with each phase
(`retaliation.finisher-music: false` turns it off, `retaliation.finisher-volume` sets how loud).
Every finisher happens in that friend's own sealed hall, built high above you and gone afterwards: Luke's failing server room, Alex's
roulette wheel in hell, Derek's street with the neighbours watching, Cooper's barn with something behind the planks, the inside of
Landon's phone, the Honey Keeper's hive and Jacked Pig's cage. Each one gets worse as the scene goes on
(`retaliation.finisher-stages: false` keeps you where you stood). Luke's always ends in a quick draw you can win: best of three, beat
350 ms (your ping is taken off) and you walk away with a second life (`retaliation.second-life-ms`).
Finishers also throw you somewhere (at the start or halfway), and each of them has their own: Luke's cable (one long smooth pipe) at 60 blocks a second,
which lags; Alex's roulette wheel, where you're the ball (click to switch between red and black until the bets close, for all the good it does); Derek's motorway, the wrong way, at night, up to 110 blocks a second (WASD dodges the cars, nothing dodges the truck); Cooper's corn maze, where the
scarecrow is closer every time the lightning goes (**loud jumpscare**); Landon's feed; a cell in the Honey Keeper's comb, which he seals up while the days race by outside; and five
walls with Jacked Pig. `retaliation.finisher-rides: false` turns them off.
Your head gets turned to the big moments (whoever's doing it, the truck, the scarecrow, the final blow) and is yours the rest of the
time (`retaliation.finisher-look: false` leaves it alone): look around, push yourself about with WASD and jump, and hit whoever's doing it (they
flinch, it won't save you). Endings change too. Sometimes it's straight to the kill, usually it's that friend's own bit,
which you play along with and lose (a quick draw with Luke, one pull on Alex's slots, blocking Derek's texts, tug of war
with Cooper's tractor, Landon's live poll, the Honey Keeper's jar, Jacked Pig's last set). The old D-to-PSYCHO rank screen
is shelved and only plays if you ask for it (`/friends finisher ... rank`). `retaliation.finisher-fever: false` always goes straight to the kill.
Dying while you're fighting a friend (to their finisher, their hits, something
they sent after you, or anything else within 20 seconds of trading hits) keeps your whole inventory
and your levels (`retaliation.keep-inventory`). Losing Bet Your Life also keeps your items and levels,
turning you into a ghost for 1 Minecraft day instead.

**Knocking them out takes max netherite.** Friends have 96 health, shown in a boss bar at the top of
your screen when you hit them (it goes away 15 seconds after the last hit).
Only full netherite armour plus a netherite sword or axe in hand does real damage; anything less
does 3%. A Sharpness V netherite sword knocks one out in 9 hits, just before they'd finish you on
the 10th. They're back to full health after 15 seconds without a hit. Luke lag-switches, bounces you
through End/Nether server shards, or clips an aerial trickshot. Alex surrounds you with his 9,
repossesses you across Hell and the End, or puts you on a winning streak: you can't
lose a hand, and every win costs you a heart. Derek swarms you with exes,
juggles you with his Mustang, or shatters you inside a Cologne Mirror Dimension. Cooper lifts you in
a chicken tornado, calls Cooper's Dad for an orbital launch, or drops you into a haunted Nether
pumpkin field. Landon creeps up with ???, swipes you into the algorithm void, or traps you on Cloud
Nine. The Honey Keeper seals you in amber, lifts you into a sky-borne honey coffin, or caramelizes
you in a Nether apiary. Jacked Pig drops the one-rep-max barbell, runs an aerial sky superset, or
punches you through the Nether, End, and back. A totem still saves you. Grudges cool off over time.
Nothing breaks blocks. `/friends calm <player>` ends it (and clears the ghost curse);
`/friends smitetest <id|honeykeeper|jackedpig> [variant] [player | world x y z]` previews one.

**Houses.** Build one of them (or the Honey Keeper) a house. Once someone has found a friend, a house that ticks
everything on their list makes them move in on their own: just be within about 12 blocks of the door when you
place the last block (no Lease needed; if multiple homeless residents qualify, the best thematic fit moves in).
To check progress, craft a Lease (paper + any bed + emerald block) and right-click the door with it. Every
house uses a **"close enough" core + theme score**: hit the universal basics (closed walls/roof/door, 24+
floor blocks, light), 2–3 core must-haves, and mix & match optional theme blocks until you hit the friend's
theme target (4 or 5 points). Click **Show me an example** (or run `/friends example <id>`) to teleport into
a temporary sky-built model house for 30 seconds (`houses.preview-seconds`, sneak to leave early).
- **Luke (Gaming Cave):** bed, stair chair next to a Redstone Lamp, zero glass + 4 theme pts (dark palette, dual monitors, RGB/wiring, speakers, mini fridge, mood light).
- **Alex (Casino):** bed, slot machine (emerald/gold/diamond block + lever or button), green/lime felt or music + 5 theme pts (casino palette, slot row, poker table, flashy lights/blocks, windows to watch the Civic, music, Zyn stash/bar, flower pots).
- **Derek (Cool Garage):** bed, tool/workbench (anvil, smithing table, grindstone, blast furnace, stonecutter or crafting table), garage hardware or concrete/stone + 5 theme pts (concrete/stone palette, bay door/hoist hardware, tool wall variety, black/yellow car trim, shop lights, 3+ beds, cologne lab/mirror, stereo/bell).
- **Cooper (Barn with Plumbing):** bed, plumbing fixture (cauldron, copper, lightning-rod pipe, hopper, tripwire-hook faucet, iron-trapdoor drain, water, sponge or valve lever), hay bales or nearby farmland + 5 theme pts (barn/timber palette, plumbing variety & run length, hay loft, farm outside, workbench/composter, storage, farmhouse touches).
- **Landon (Aesthetic Lounge):** couch (two same-facing bottom stairs side by side), 2 beds, something pink + 4 theme pts (pastel palette, ring light, campfire, greenery, music, cozy decor).
- **Honey Keeper (Candlelit Apiary):** bed, 2+ beehives/nests nearby, 2+ honey or honeycomb blocks + 4 theme pts (warm apiary palette, candles, flower garden, bee smoker campfire, extra hives, storage/lanterns).
- **Jacked Pig (Gym):** bed, 2+ weights/plates (anvil, iron block, heavy core), 2+ gym racks/bars (iron bars, iron chain, piston, end rod) + 5 theme pts (gym flooring/mats, extra weights, squat rack/bars, mirrors, high ceiling, protein bar/locker, speakers/PR bell, benches, gym lighting).
Once they move in you get friendship, then a bit more every few minutes while the house still passes. Luke sits at his chair and Landon on his couch; move them
somewhere else in the house and they get up and sit at the new spot within about 10 seconds.

**Boss fights (endgame, optional).** Each friend — plus the Honey Keeper and Jacked Pig — can be fought as a multi-phase boss. Build an
arena: a Lodestone in the middle of a round floor 29 blocks across, 10 blocks of open space above
it, a wall at least 4 high all the way round, lit everywhere, and decorated their way (Luke: 4
redstone lamps and a jukebox; Alex: 4 emerald and 4 gold blocks; Derek: a bell and 6 red flowers;
Cooper: 8 hay bales and a composter; Landon: 6 pink blocks and a campfire; Honey Keeper: 4+ beehives
or nests and 4+ honey blocks; Jacked Pig: 4+ iron blocks and 2+ anvils). Craft a Fight Contract
(paper + netherite ingot + nether star), right-click the Lodestone with it and sign a friend to
the arena (75 friendship). Then right-click the Lodestone and pay 5 of their tokens (16 honey
blocks for the Honey Keeper, `bosses.honey-blocks-to-fight`; 8 iron blocks for Jacked Pig,
`bosses.pig-iron-blocks-to-fight`) to fight.
<a id="fight-moves"></a>
**Fight moves.** During any boss fight, and only then, everyone in it can:

| Key | Move |
|---|---|
| **Sneak** | Dash the way you're moving. Nothing can hit you mid-dash, and dashing into the boss hurts it |
| **Jump in the air** | Double jump. Keep holding to fly for 2 seconds, then glide |
| **F** (swap hands) | Grapple to the boss, or to the block you're looking at |

Dash *through* an attack for a **perfect dodge**: the dash comes straight back and your hits do x1.75 for
2 seconds. You also run and swing faster, reach further, can't be hit twice in quick succession and take no
fall damage. Hearts fly out of the boss as you hurt it. Bosses go through their attacks in a set order, so you can learn
them, and each makes a last stand near the end that leaves it wide open. Each fight has its own music
(`bosses.music-volume`, 0 turns it off). `bosses.fight-moves: false` turns the moves off.

No two move alike:

- **Luke** is two people: one shoots from your side while the other dives at you, then they swap.
- **Alex** never moves, he's just somewhere else. He shuffles himself in with copies: find the real one to stun him.
- **Derek** never stops driving. Chains of charges that leave fire, laps, twisters, and then the lights go out.
- **Cooper** pulls a long train of hay wagons that burrows and breaches. Any wagon can be hit. Phase 3, two trains.
- **Landon** floats overhead making bullet patterns: hearts, lances, petals, sweeping rays.
- **The Honey Keeper** flies straight across at your height, back and forth, then rains honey from above.
- **Jacked Pig** has fists to break first. Without them he jumps on you.

The last third of each fight is something else entirely, and hitting him harder isn't the way through:

- **Luke** starts lagging. Hit him right after he snaps back.
- **Alex** deals. Stand by the right card, he'll give it away.
- **Derek** turns the lights off. One of the phones in the dark is really his.
- **Cooper** wants his chores done. Keep an eye on the scarecrow.
- **Landon** has somebody behind you. Don't turn around fast.
- **The Honey Keeper** heals you. Don't let him.
- **Jacked Pig** spots you. Don't trust his counting.

Everyone standing in the arena joins, and each extra player adds 70% boss health. Every boss has two thirds of
the health in the config (`bosses.health-scale`). Bosses fly,
dash, fire bullet patterns, telegraph circles on the floor, send shockwaves you have to jump,
sweep beams and call adds. Their damage mostly ignores enchantments (armor still halves it at
best), so dodging is what wins. Nothing they do breaks a block. The first win always drops that
friend's unique item:

| Boss | Unique drop |
|---|---|
| Luke, the Tryhard | Luke's Aimbot: Power VI bow whose arrows bend toward monsters and bosses |
| Alex, the House | Alex's Lucky Pod: in your offhand, 1 in 5 hits miss you |
| Derek, the Player | Derek's Little Black Book: three of his exes fight for you for 30s |
| Cooper, the Farmhand | Dad's Pitchfork: 14-damage trident, Loyalty III; crops grow while you hold it |
| Landon, the Algorithm | Landon's Stash: Regeneration, Absorption and Resistance, never runs out |
| Honey Keeper, the Sovereign of the Hive | Sovereign's Bee Crown: golden helmet with Protection IV, diamond armor stats; spawns 2 allied bees when you hit something (12s cooldown) |
| Jacked Pig, the Unstoppable Bulk | Boar's Iron Tonic Blueprint: unlocks the tough shapeless recipe for a permanent +2.0 Attack Damage tonic |

Every win also gives everyone who helped 14-20 diamonds (32 the first time), 2-3 netherite ingots (4),
an enchanted golden apple (2), 8 tokens, 4,000 XP and double what that friend pays out in a brawl. `bosses.reward-multiplier` scales it.

One win in five (`bosses.over-book-chance`), brawl or arena, also drops a book one level past the normal maximum: Luke Power 6,
Alex Fortune 4, Derek Looting 4, Cooper Efficiency 6, Landon Protection 5, the Honey Keeper Unbreaking 4, Jacked Pig Sharpness 6.
It goes on in any anvil for 15 levels and stays when you combine the item later.

Lose and the
entry cost is gone. In multiplayer, bosses rotate and split aggro, multi-part attacks, homing projectiles, and adds across all fighters (eligible players auto-join when hitting the boss), and stay alive when one player dies; if the arena empties out completely, the boss waits `bosses.empty-grace-seconds` (default 20s) for challengers to run back in before ending the fight. Your armor and shields don't wear down during boss fights, friend fights, finishers, or Bet Your Life (`bosses.armor-wears`, `retaliation.armor-wears`), and dying keeps your inventory and XP (`bosses.keep-inventory`, `retaliation.keep-inventory`). `/friends` shows hints as your friendship grows (unless hints are turned off with `/friends hints off`), and your first piece of netherite (scrap counts) gets you a message on how boss fights work, plus hotbar tips about them.

**The ladder.** Netherite is where it starts. The first time anybody on the server beats someone (arena or brawl), it changes
something. `/friends progress` shows where you are. Any order works, but this one hurts least:

| Beat | In | And you get |
|---|---|---|
| Cooper | Netherite | **Cooperite** wakes up deep in the overworld (below y 0) |
| The Honey Keeper | Cooperite | A **Honey Heart** every win: one more heart for good, five at most |
| Derek | Cooperite | **Chromite** wakes up in the Nether |
| Jacked Pig | Cooperite | The Iron Tonic: +2 damage for good |
| Alex | Chromite | Three **Loaded Dice** every win: anvil one onto a sword or axe and gamble on it. It can get worse |
| Luke | Chromite | **Lagstone** wakes up in the End. It isn't always where you just hit it |
| Landon | Lagstone | 8 **Algorite**: the last weapon |

Ore shows up in every chunk, explored ones too, the next time it's loaded, and only inside untouched rock. Each needs the pickaxe
from the tier before. Put it on your gear in an anvil (8 levels) and the piece goes up a tier, keeping its enchantments, name and trim:
helmet 5, chestplate 8, leggings 7, boots 4, sword 4, pickaxe 4.

| Tier | Sword | Full armor set |
|---|---|---|
| Cooperite | *Reaper*, 10 damage: every 5th hit cuts everything around you | Hearts grow back when nobody's hit you for 6 seconds |
| Chromite | *Burnout*, 12, and quick | Run for 3 seconds: faster, and your next hit is x1.5 |
| Lagstone | *Desync*, 14: every 3rd hit lands twice | A killing blow puts you back where you were 3 seconds ago (every 2 minutes) |
| Algorite | *Infinite Scroll*, 17: each hit in a row is harder and jumps to another mob | |

Each piece also adds armor, toughness and half a heart per tier. Nobody's locked: go in a tier short and you deal 25% less and take 20%
more, per tier. Wins from before this count. `progression.enabled: false` turns it off.

**Jacked Pig & Steroids.** Breeding two pigs has a 1/100 chance (`jacked-pig.spawn-chance`) to mutate
the piglet into a **2.4×-scale Skeletron-style boss** right where it stood: two independent floating
fists guard his chest (breaking them drops his armor from 80% down to 55% to 0%), with slap combos,
barbell slams, spinning chases, homing skulls, deadlift quakes, and phantom barrages. Defeating him
drops the **Boar's Iron Tonic Blueprint** (shapeless recipe: 2 diamond blocks, nether star, netherite
ingot, 2 golden apples, blaze rod, ghast tear, cooked porkchop) for a **permanent +2.0 Attack Damage**
boost, and unlocks him as a full resident NPC (friendship, dialogue, two gym quests, rotating errands,
retaliation with anvil plates and Gym Spotters, `"THE ONE-REP MAX"` finisher with metal music, ghost
fear lines, and a Gym house).

Right-click him to talk (sneak + right-click for the Iron Shop; don't hold porkchops!). His headline
item is **Anabolic Steroids** for **10 Emerald Blocks** (90 emeralds, `jacked-pig.steroid-emerald-blocks`):
drinking a vial makes you visibly jacked (+0.11 scale, +2 hearts, Strength I, Resistance I) for a
full in-game week (7 MC days). Once the week ends, the **PCT Demon** visits with a whimsical
xylophone-and-bell animation, visually shrinking snowballs, and a cheerful pharmacokinetics lecture on
ester hydrolysis, HPG negative feedback (GnRH/LH/FSH shutdown), Leydig/Sertoli disuse atrophy, and
terminal half-life washout while applying 2 MC days of crash debuffs (−0.08 scale, Weakness, Mining
Fatigue, Slowness). `/friends pig` manages him, spawns a wild fight, or triggers/clears PCT.

**The Honey Keeper.** Not one of the five: a villager in love with honey, slow-jam R&B style. He
shows up the first time anyone bottles (or shears) a full beehive, with a swarm of bees, and lives
where he appeared. Right-click him to open his conversation menu (banter, two story quests, rotating
hive errands, and honey trades; sneak + right-click to jump straight into trades, or hand him a
flower for friendship). Hold sugar and he won't trade with you at all. He can also be fought and
knocked out just like the five (96 HP bar, honey/comb/block/nectar drops, retaliation with sticky
honey bottles and Royal Guard Bees, and a `"THE ROYAL HARVEST"` finisher with note-block music).
Trades restock every Minecraft day. He has real slowed, daily-capped friendship under
`honeykeeper` (existing `honey-love` migrates automatically), shows up in `/friends`, wants his own
house, and can be fought as a boss (Sovereign of the Hive).

| He sells | Price |
|---|---|
| Honey Bottle | 2 emeralds |
| Honey Block | 7 emeralds |
| 3 Honeycomb | 2 emeralds |
| Beehive / Bee Spawn Egg | 4 / 10 emeralds |
| Campfire / 2 Candles | 1 emerald each |

| He buys | Pays |
|---|---|
| Honey Bottle | 1 emerald |
| Honey Block | 4 emeralds |
| 6 Honeycomb | 1 emerald |

Selling him honey makes him like you (bottle +1, block +4, 6 comb +1; the action bar shows it when
you open his trades), and talking or gifting flowers adds friendship too. As his friendship grows,
his private stock opens up:

| Friendship | Item | Price | What it does |
|---|---|---|---|
| 8 | Golden Nectar | 5 emeralds + honey bottle | Drink: Regeneration II, Absorption II, 3 min Fire Resistance, cures poison |
| 24 | Royal Jelly (x2) | 10 emeralds + honey block | Eat: 5 min Strength, Resistance and Haste II; fills you up |
| 40 | Honey Dipper | 20 emeralds + 2 honey blocks | Right-click a crop or sapling to grow everything 5x5 around it. 64 uses; refill on a full beehive |
| 64 | Honey-Soaked Boots | 32 emeralds + 4 honey blocks | Diamond-boot armor, Protection IV, Depth Strider III, no fall damage, bees never sting you |

He also reacts when you harvest a hive near him, sings near bees, and can't be hurt. Sound effects
are all vanilla (sighs, giggles, humming, glugging, swooning, an R&B riff with a falsetto run);
`honey-keeper.sounds: false` turns them off. `/friends honey` says where he lives;
`/friends honey here` moves him. His lines and the friendship needed for each item are in `config.yml`
under `honey-keeper`.

**Skins.** Drawn skins ship in a small resource pack that players are offered on join. It's served
from the Minecraft port itself, so there's nothing to forward. Put a Minecraft username in a
friend's `skin:` in `config.yml` to use that account's skin instead.

**Vote it off.** Tired of it? `/friends vote off`. When 3 players vote, everything switches off:
friends, cars and skins. It stays off across restarts until 3 players
`/friends vote on` (or an op runs `/friends enable`). Nothing is lost: friendship and homes
are all still there when it comes back.

## Commands

| Command | Who | What |
|---|---|---|
| `/friends` or `/friends hint` | everyone | friendship, hints for anyone still missing, and what's next with each friend (including Honey Keeper and Jacked Pig) |
| `/friends hints [off\|on\|status]` | everyone | toggle hints, join nudges, Luke's `[Discord]` pings, hotbar tips, milestone hints and `/friends` spoilers (ops: `all off\|on`) |
| `/friends example <id\|honeykeeper\|jackedpig>` | everyone | teleport into a temporary sky-built example house for that NPC (sneak to leave early) |
| `/guide` or `/friends guide` | everyone | read The Book of Friends (or sneak + F) |
| `/friends vote off` / `/friends vote on` | everyone | vote to switch the whole plugin off or back on (3 votes, within 5 minutes) |
| `/friends vote status` | everyone | is it on, and how's the vote going |
| `/friends tips off` / `on` / `now` | everyone | hide or bring back the hotbar tips, or get one right now |
| `/friends dialogue [off\|on\|status]` | everyone | turn on or off non-player-initiated NPC dialogue for yourself (alias: `chatter`; off by default; ops: `all off\|on`) |
| `/friends disable` / `/friends enable` | op | switch it off or on without a vote |
| `/friends example verify` | op | build, scan and undo all 7 example houses against `Houses.needs` |
| `/friends honey [here \| world x y z \| remove]` | op | where the Honey Keeper lives; move or remove him |
| `/friends pig [here \| world x y z \| remove \| reset \| spawn \| fight \| pct \| clear]` | op | manage Jacked Pig, spawn a wild encounter, or trigger/clear the PCT Demon |
| `/friends tabletest [world x y z [yaw]]` | op | a 10-second preview of the cash game's table with bots in every seat |
| `/friends pokertest [hands]` | op | plays an all-bot cash game and checks no chips appear or vanish |
| `/friends lifetest [hands]` | op | plays an all-bot Bet Your Life (all-SOLVER) table and checks chips/blinds |
| `/friends helltest [player]` | op | launch Bet Your Life in Hell (forces even in creative) |
| `/friends ghost <player> [seconds\|off]` | op | apply or cure the ghost curse |
| `/friends calm [player]` | op | every friend forgives the player; clears bad effects, ghost curse and summons |
| `/friends setcar <id>` | op | park a friend's car where you stand (or `<id> <world> <x> <y> <z> [yaw]`) |
| `/friends checkhouse <id\|honeykeeper\|jackedpig> [world x y z]` | op | print a house checklist for a door |
| `/friends arena <id\|honeykeeper\|jackedpig> [world x y z]` | op | sign to the arena at a lodestone, skipping the checks |
| `/friends bosstest <id\|honeykeeper\|jackedpig> [phase] [move]` | op | run a boss fight in its arena against a test dummy |
| `/sethome`, `/home` | anyone | one home each; `/home` goes to your bed until you set one. Stand still for 3 seconds. Not during fights, finishers or card games |
| `/friends progress` | anyone | the ladder: who's beaten, who's next, what the ores need. Ops: `beat <friend>`, `forget <friend>`, `gear <1-4>` |
| `/friends finisher [player] [friend] [script] [minigame\|rank\|noending] [ridefirst\|ridemiddle\|noride] [die]` | op | put yourself or another player (`@a` for everybody) in any finisher. Words in any order, tab lists them, anything left out is random. You live unless you add `die` |
| `/friends smitetest <id\|honeykeeper\|jackedpig> [variant] [player \| world x y z]` | op | preview one of an NPC's 3 finishers (it kills!) or run it on a dummy |
| `/friends brawl <id> [player]` | op | start a fight in that friend's sky arena right now |
| `/friends flee` | everyone | leave a fight in a friend's sky arena |
| `/friends restore <player>` | op | list what they were carrying at their last 20 deaths, any cause (`death-backups`) |
| `/friends restore <player> <number>` | op | give it back, levels too (1 = latest). Never replaces what they have now; if they're offline they get it when they join. Add `view` to look first |
| `/friends boss status\|stop\|hit\|move\|loot` | op | boss fight controls (`loot` drops all the unique items) |
| `/friends sethome\|spawn\|despawn\|intro\|give\|reset\|reload` | op | admin (`/friends help`) |
| `/webconsole` | op | the web console's address |
| `/webconsole password <new>` | op | change the web console's password (8+ characters) |

`/friends intro`/`sethome`/`setcar` also take coordinates, so they work from the console or RCON.

## Building

Java 25 and Maven: `mvn package` gives `target/FriendNPCs-1.0.0.jar`. The web console is its own
project: `cd webconsole && mvn package` gives `webconsole/target/WebConsole-1.0.0.jar`.
Skins are drawn by `tools/skins.py` (needs Pillow): `python3 tools/skins.py preview.png`.
