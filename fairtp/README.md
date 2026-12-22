# FairTP

Teleport to each other without anyone being able to abuse it. For any Paper 26.4 server and any world. It doesn't need FriendNPCs.

```bash
curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/fairtp/install.sh | SERVER_DIR=/path/to/server bash
```

| Command (everyone) | |
|---|---|
| `/tpa <player>` | ask to teleport to them |
| `/tpahere <player>` | ask them to teleport to you |
| `/tpaccept`, `/tpdeny` | answer, or click the buttons in chat |
| `/tpcancel` | take your request back, or call off the trip |
| `/tptoggle` | stop or start getting requests |

**What's fair about it**

- Both have to agree. Requests run out after a minute.
- Whoever's going stands still for 5 seconds. Moving or getting hurt calls it off.
- No teleporting out of a fight, or into one: 15 seconds after the last hit, for both.
- 5 minutes between teleports for whoever travelled. Logging out doesn't clear it.
- For 5 seconds after arriving, the two can't hurt each other.
- It won't drop anyone in lava or off a cliff.
- With FriendNPCs installed: not during boss fights, finishers, card games, Bet Your Life or the example house.

The times are in `plugins/FairTP/config.yml`. Minecraft's own `/tp` is for ops and doesn't follow any of this.
