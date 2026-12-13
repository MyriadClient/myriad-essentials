# Folia test server

A local Folia server set up like grim-test (2b2t as far as is publicly known), for looking at Folia's regions from a
client: region ticking, merges and splits, and what of it a player can see.

| Matches grim-test / 2b2t | Differs |
|---|---|
| Minecraft 1.21.4, a superflat of one white concrete layer (no structures), hard survival, PvP, no spawn protection, view 8 / simulation 6 | Folia, not Paper: Folia's last 1.21.4 build (6, an alpha from 2025-06) |
| GrimAC 2.3.74, ViaVersion and ViaBackwards 5.12.1 (all declare Folia support) | No AnswerClicks (not marked for Folia) |
| Clicks over held keys only flagged, as 2b2t's Grim (`myriad.like2b2t` in permissions.yml) | Ports: game 25567, RCON 25577 |

Folia leaves out commands that reach across regions: `/spreadplayers` and `/data` are gone, `/tp` works.

## Use

Setup binds the offline server to localhost and generates a new RCON password in the ignored
`server/server.properties` file. Re-run setup with the server stopped when upgrading an older local installation.

```bash
./setup.sh                       # once: Folia and the plugins into server/ (pinned in versions.env)
./start.sh                       # in the background; ./stop.sh stops it
./clients FoliaA FoliaB          # dev clients from players/<name>, joined (as 1.20.4) and op'd
./clients stop                   # only the clients in players/
./cmd "tps"                      # every region: where, TPS, chunks, players, entities
../grim-test/client --run tools/folia-test/players/FoliaA "/tps region" "wait 20"   # the region that player is in
```

The clients run Essentials' current build from Loom's launch files (start Essentials' `runClient` once after changing
dependencies). They get a copy of `run`'s options with chat shown: the server ignores commands from a player whose chat
is hidden. A player's `/tps` reply is in `players/<name>/logs/latest.log` (`[CHAT]`).

## ClockWatch (test plugin)

Folia turns command blocks off entirely (`BaseCommandBlock.performCommand` returns false) and drops `/scoreboard`,
`/function` and `/schedule`, so timing can't be watched with commands. `clockwatch/` is a small plugin for it, built
against the server's own jar (`clockwatch/build.sh`; restart to load, Folia has no `/reload`):

| Command | Does |
|---|---|
| `/clockwatch <name>` | watches the block you look at; every power change goes to chat and the log with the region id and tick, the region's redstone clock (what daylight sensors run on) and the world clock, each `%20` |
| `/clockwatch list`, `remove <name>`, `clear` | manage watches (kept in `plugins/ClockWatch/watches.yml`) |
| `/clockwatch chat on\|off` | every power change in chat too (off by default: they're in the boss bars and the log) |
| `/regiontime` | the region you're in: id, tick, both clocks, chunks/players/entities |
| `/eid`, `/eidbump <n>` | the server-wide entity id counter; skip n ids |

Each watch is a boss bar for every player, rewritten in place: coloured by region (same colour, same region), filled by
the block's power, with the last rise (↑) and fall (↓) as redstone `%20`, world `%20` and the ms within the tick.

Watches are checked from players' schedulers, not location tasks (a queued location task holds a chunk ticket and would
keep the watched region alive), so one reports only while a player is in its region. A change shows the tick it was
seen: a daylight sensor's own updates land on redstone `%20=0`.

Two players in separate regions: `./cmd "effect give FoliaB minecraft:slow_falling 120 0 true" "tp FoliaB 20000 200 20000"`.
On 1.21.4 the spawn chunks (49 per dimension) are always loaded, so they're a region of their own, which a player at
spawn joins.
