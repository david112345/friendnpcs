# ChestSearch

Finds an item in every chest on the server, in every world, also where nobody is. And clears it if you want. For any Paper 26.4 server.
It doesn't need FriendNPCs.

```bash
curl -fsSL https://raw.githubusercontent.com/david112345/friendnpcs/main/chestsearch/install.sh | SERVER_DIR=/path/to/server bash
```

Or put `dist/ChestSearch.jar` in `plugins/` and restart.

| Command (ops) | |
|---|---|
| `/chests find <item>` | how many there are and where, most first. Click a line to teleport there |
| `/chests page <n>` | the rest of the list |
| `/chests clear <item>` | the same, then asks. `/chests confirm` within 3 minutes deletes all of it |
| `/chests undo` | puts the last clear back, and again for the one before |
| `/chests stop` | stops whatever's running |

`<item>` is an item (`diamond`, `diamond sword`) or part of a name an item was given (`bee crown`). If a name is also an item, write `name:diamond`.

It looks in chests, barrels, shulker boxes, hoppers, furnaces and everything else that stores items, chest minecarts and chest boats, and inside
shulker boxes and bundles. It doesn't look in players' inventories or ender chests, or in dungeon chests nobody has opened yet.

Clearing only touches the containers in the list, so something moved to another chest in between stays. What's taken is written to
`plugins/ChestSearch/removed/` first. If a chest is gone or full, undo keeps the rest for next time.
