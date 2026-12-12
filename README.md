# Myriad Essentials

The stock modules and HUD elements for [Myriad](https://myriadclient.dev/) ([source](https://github.com/MyriadClient/myriad-core)). Essentials is an ordinary
addon: it's built on Myriad's public API like any other (the build fails if it touches internals), it's versioned and
released on its own, and Myriad runs without it. Everything here is made for 2b2t and passes Grim by default.

Put `myriad-essentials-<v>.jar` in `mods/` next to `myriad-<v>.jar` (from the
[latest release](https://github.com/MyriadClient/myriad-essentials/releases/latest)) and press **Alt+1** in game to open
the menu.

## Modules

In six windows, one per tag; each module's settings explain its options.

| | |
|---|---|
| Combat | **Kill Aura** (Grim-safe: faces the target with move fix and hits when this tick's or the last sent rotation lands on its hitbox within reach, so the turn and the hit share a tick; full charge, vanilla packet order; Switch holds the best weapon on the server only, from the hotbar or inventory, charging it before the target is in reach, or attacks only while you hold one), **Offhand** (totem, crystal, golden apple or shield, falling back to a totem when it matters; sword gap), **Auto Armor** (best armour; a bind flips chestplate and elytra; pieces worn down to Preserve swapped out or taken off, to be mended), **Velocity**, **Auto Disconnect** (health, totem pops, totems left, armour, players, beds, anchors, crystals, creepers, chosen entities, below or above a height (Hard Deck), near a spot (Destination: coordinates or one of your Xaero waypoints, to log out where a flight ends); turns off or waits for the reason to clear; the disconnect screen then shows when you left and how long ago, with a report of what was going on beside a picture of your screen as you left) |
| Movement | **Elytra Fly**, three ways: **Recast** (highway bouncing: stops only for a hole or a low ceiling where a hop would come down or take off, and flies over the rest; walks round obstacles with Baritone, never through a nether portal, else mines them and fills holes at floor level, gets back onto the lane at its height after a fall, and waits or disconnects when it can't get past; Ground Terrain steers where you look over uneven land instead, hopping up single-block steps and stopping at anything higher, water, or a drop of more than two; with Elytra Tweaks' No Durability the chestplate is worn through each hop and the elytra goes on only for the glide start, on 2b2t too; on 2b2t's Nether highways, as netherhighways.org maps them, Highway Snap puts the lane down the middle of the highway you start beside, and Route To flies to one of your Xaero waypoints, picked from a list, over the network, turning at its crossings, then waits or disconnects, optionally round stretches the map reports blocked), **Altitude** (pitch 40 style flight without fireworks, about 27 b/s, made to be left alone: spare elytras go on in mid-air, it rides out setbacks, waits for chunks, and lands then disconnects when the last elytra is wearing out), **Control** (fly with the movement keys, where the server checks elytras loosely, like 6b6t); Snap, for each type, rounds the way it flies to 45° (Recast's default) or 90°; elytras worn down to Preserve swapped for a fresh one. **Elytra Tweaks** (No Durability keeps the elytra from wearing out, for Elytra Fly and for you: swapped with a chestplate from your inventory where Grim simulates the glide, the swap sounds muted, a short break elsewhere; opens a glide dropped in mid-air again; Glide Bind starts the glide the first moment the server allows), **Rocket Boost** (rockets push as hard as Grim allows, full speed at once, about 34 b/s straight and 42 on diagonals, holding height), **Rotation Lock** (keep flying the way you faced at takeoff, or when you turned it on, whatever the camera does; Elytra Fly's Snap rounds it to 45° or 90°), **Inventory Move** (walk with screens open, arrow keys to look), **No Slow** (full speed while eating, drinking, blocking or drawing a bow; under Grim one tick in three, about twice the speed the item allows; through cobwebs at full speed, Grim too) |
| World | **Scaffold** (blocks under you as you walk, clicking faces you can see; sprints without breaking stride, unaimed as 2b2t clients place, or Rotate to face each block for stricter Grim; bridges corners, towers when you jump), **Air Place** (place blocks in mid-air where you look, through the off hand as 2b2t clients do; current Grim builds refuse it), **Packet Mine** (hit once and the block is mined for you with your hand free, timed to Grim's own allowances so it finishes early without flags; the block stays until the server says it's gone, so none is left that's only gone on your side; Fast mode finishes every block early with decoy starts, as 2b2t clients do, with double break; hold and drag to queue blocks, auto rebreak, tools borrowed from your inventory and put back), **Nuker** (mines every block around you, nearest first, with Packet Mine's breaking: only or all but the blocks you pick (hit one with Pick Bind held), keeping the floor under you, or only ahead; leaves fluids walled in and storage alone), **Highway Builder** (paves a highway as you walk it, a floor of obsidian (or any block) with a rail each side, or digs one through and fills holes in its floor; on 2b2t's Nether highways it follows the highway you start on, axis or diagonal, and leaves the rails off where another one crosses; lava beside, over or in the way is walled off before anything holding it back is broken; walks on as the way ahead is done, throws out the netherrack it doesn't need, and restocks from your shulker boxes, from spare ender chests broken into obsidian a chest a tick, or from shulker boxes in your ender chest; over a stretch that's already finished, Elytra Fly bounces you on to where building starts again), **Reach** (starts at vanilla; Grim flags more), **Wall Interact**, **Baritone** (Baritone's settings in the menu, grouped; while on, what you change from Baritone's defaults is set in Baritone, and its own come back when off, so profiles and control panels can carry Baritone setups; only with Baritone installed; **Custom Render** draws its path as a smooth flowing gradient line, the blocks it will mine and fill marked, and its goal as a ghost of you standing there, in the render mode, in place of Baritone's own drawing) |
| Player | **Inventory Tweaks** (Mod + right-click a shulker box or ender chest in your inventory, or in a chest you have open, to put it down beside you with a tab on core's swap bar, opened at once from your inventory; they go back together, into the container they came from, when you close the screen; Remote Ender Chest keeps an ender chest open after you close it, from anywhere, your inventory key showing it again; shift-drag, drag to collect, scroll to move one; middle-click to sort the container or your inventory under the mouse; Box Grid shows what's in the shulker boxes of a chest you open, in panels down the sides, and a click on one puts that box down on the swap bar; Better Beacons offers all six primary beacon powers at any pyramid level, as Paper servers allow), **Replenish** (tops up hotbar stacks and refills used-up slots), **Middle Click** (friend, experience, rocket or pearl by what you point at, without the hand swinging on screen; from the inventory too), **Auto Reconnect** (joins the server again after a kick or a dropped connection, after a few seconds, and keeps trying; never after Auto Disconnect), **Server Spoof** (shows servers a plain Fabric client: the "fabric" brand and only Fabric API's channels, other mods sending nothing, so their server features such as Xaero's map sync, Servux and voice chat stop working; or Vanilla, for servers that turn Fabric clients away; from the next join) |
| Render | **Chat** (chat in the theme's font and colours, filters, repeats stacked, longer history, [+]/[-] lines as players join and leave (not the list sent as you join, and only a few at a time), and Minecraft's Chat Settings in one place), **Notifier** (chat lines for other players' totem pops, a line each that counts up, and how many they'd popped when they die; what comes into view or leaves it, with a sound if you like; where pearls land, whose they were and how far from you), **Extra Tab** (the player list in Myriad's look, fast with hundreds of players: choose heads, ping, scores and sort order; friends, enemies and you picked out), **Entity ESP**, **Tracers**, **Nametags** (players, mobs, items, pearl owners, remembered once they've gone), **Storage ESP**, **Block ESP** (highlight chosen blocks, like spawners or beds, in their own colours), **Block Highlight** (your own outline for the block you're looking at), **Full Bright** (gamma or night vision), **Time of Day** (lock the time you see), **View Model**, **Zoom**, **Camera Tweaks** (third-person distance, through blocks; Mod + scroll moves it), **Free Look**, **Freecam**, **Tooltips** (shulker, ender chest and map previews, durability, food) |
| Automation | **Auto Eat** (pauses Baritone), **Auto Tool** (silent; borrows tools from your inventory and puts them back; tools worn down to Preserve are left alone, by mining too), **Auto Walk** (Elytra Fly's Control flies forward with it too), **Anti AFK** (swings and taps sneak while you're away, so the server doesn't kick you for idling), **Auto Mend** (throws bottles o' enchanting at your feet until your Mending gear is mended, wearing and holding inventory pieces in turn, then puts everything back), **Auto Sort** (sorts chests, barrels and shulker boxes as you open them, in item, name or count order), **Printer** (builds Litematica schematics around you as you move, every block facing the way the schematic has it; see below), **Auto Portal** (a Nether portal, lit, where you right-click with obsidian or in front of you on a tap bind), **Junk Dropper** (throws out the items on its list as they turn up, such as what you pick up on the highway; hold Add Bind and click an item to add it: left-click for any of its kind, right-click for that one, by its name or map) |

HUD elements: Watermark (with the logo), Module List, Looking At (what the crosshair is on, with a bar as it's broken),
Coordinates (digits grouped in thousands), Gear (your hands and armour, durability as the uses left), Biome, Binds, Chest Count, Direction (yaw and pitch if you like), Effects, FPS, HP,
Player Count, RAM, Speed, Totems, TPS. Baritone options do nothing when Baritone isn't installed.

Modules behave differently on a server running Grim (2b2t) and on one with only the vanilla checks: Myriad's
anti-cheat profile (Auto, Grim, Vanilla) decides, and Essentials stays Grim-safe either way.

Two ready-made control panels put modules together on one bind: **Highway** (Elytra Fly's Recast, Elytra Tweaks, Auto
Eat) and **Cruise** (Elytra Fly's Altitude, Elytra Tweaks, Rotation Lock, Auto Eat). Edit them, or make your own, in
the Control Panels window.

### Printer

Install [Litematica](https://modrinth.com/mod/litematica) 0.29.1 and [MaLiLib](https://modrinth.com/mod/malilib)
0.30.2 next to Essentials (nothing else needs them). Load and place a schematic in Litematica as usual (the layer
range limits what's printed), put the blocks in your inventory and turn the Printer on. It places within Range of your
eyes, so walk along the build; a block that can't be placed from where you are (it's shown outlined) is tried again
as you move or as the blocks around it go in. Repeaters, comparators, note blocks, doors, trapdoors, gates and levers
are clicked into the schematic's setting; candles, sea pickles, snow layers and double slabs get as many as it has.
It runs as a job, so the Jobs window shows what it's doing and waiting for.

- **Grim servers (default)**: Rotate on, Air Place off. A block is clicked with the look its facing needs, and the
  next movement packet looks at it, as Grim checks; the rest go in when you get to a side they can be placed from.
- **2b2t**: Air Place on and Rotate off. It clicks any face in reach, or the empty space itself, from your off hand:
  about 26 blocks a second (Paper allows 30), your off hand and hotbar back in place a tick later.
- It places against chests, doors and other blocks that open when clicked by telling the server you're sneaking for
  just that click. A block it placed that came out wrong is broken and placed again, up to three times; blocks it
  didn't place are left alone. It pauses while a screen is open or you eat.
- Blocks come into any hotbar slot but the one you hold (with a full hotbar, one of yours steps aside), and the hotbar
  and off hand go back as they were when it's done; meanwhile the hotbar shows what was there.
- **Order**: Bottom Up (a layer at a time) or Nearest (what's beside you first, as you walk past). **Skip**: blocks of
  the schematic to leave out. **Walk To Blocks**: once nothing in reach is left, Baritone walks you to beside the
  nearest unbuilt block (without mining or placing on the way). **Restock**: when a block runs out, a stack is fetched
  from the shulker boxes you carry and the chests, barrels and shulker boxes in reach (or within Container Range with
  Walk To Blocks), and printing carries on.

## For addon developers

Essentials is written as a reference for addons: everything goes through Myriad's public API (the addon plugin's
`checkApiOnly` fails the build otherwise). Start with core's `example-addon` for the first steps; read Essentials for
how real modules use the services.

### Reading the code

`src/main/java/dev/myriadclient/essentials/`:

| Package | What's there |
|---|---|
| `modules/<window>` | the modules, one package per window in the menu: `combat`, `movement` (and `movement/elytra` for Elytra Fly and what it's made of), `player`, `render` (and `render/tab` for Extra Tab), `world`, `automation`; a module's package matches the tag it registers with |
| `hud` | HUD elements (coordinates, speed, totems, gear, the module list, ...) |
| `mixin` | every mixin, named after the Minecraft class it targets (`LocalPlayerMixin`, `HudMixin`); a mixin asks a module through its statics (`Reach.blockRange(original)`), never the other way round |
| `litematica` | the Printer's view of Litematica's schematics, loaded only when Litematica is installed |
| `util` | what several modules share (pearl owners, container layouts, the build plan drawing, pop colours) |
| `dev` | commands for testing in a dev client, registered only there |

A module, read in this order:

| To see | Read |
|---|---|
| the smallest module there is | `automation/AutoWalk` (an `InputEvent` handler) |
| a setting and a mixin | `render/TimeOfDay` with `ClientClockManagerMixin` |
| a mixin a module drives | `world/Reach` with `PlayerMixin` |
| core's services (placement, rotations, targets) | `world/PlacementTweaks`, `combat/KillAura` |
| a hook other addons can use | `KillAura.TARGET` |
| the building service | `world/Scaffold` (a blueprint worked out each tick) |
| jobs (long work with steps, status and remedies) | `automation/Printer` |
| saved settings changed between versions | `world/PacketMine`'s `migrateSettings` |
| a HUD element | `hud/CoordinatesPanel` (text), `hud/TotemsPanel` (drawn) |
| drawing in the world | `render/Tracers`, `render/EntityESP` |

Conventions: a module's description says what it does ("Keeps a block under you as you walk."); every setting has a
description; mixin members are prefixed `essentials$`; a renamed or reshaped setting gets a `settingsVersion` and a
`migrateSettings` step so saved profiles carry over.

### Hooks

Other addons can change how some of its modules decide things with hooks (see core's README, "Hooks"), compiling
against Essentials (`compileOnly`) and registering only when it's installed:

| Hook | Decides | Caller |
|---|---|---|
| `ElytraTweaks.BEHAVIOUR` | whether Elytra Tweaks swaps for a flight, and whether each glide start waits for the elytra | the flight: `myriad-essentials:recast`, `:altitude`, `:control`, or Elytra Tweaks itself for you |
| `RotationLock.HEADING` | the yaw a flight flies while Rotation Lock holds its heading | the flight |
| `KillAura.TARGET` | which entity Kill Aura attacks, from the candidates in reach (best first) | Kill Aura |
| `Offhand.FORCE_TOTEM` | whether Offhand forces a totem now, from the reasons it found | Offhand |
| `InventoryTweaks.BOX_GRID` | who handles a chest's Box Grid panels (what a press on a box's slot does); by default a press puts the box down with a swap bar tab | Inventory Tweaks, once per chest opened |

```java
if (FabricLoader.getInstance().isModLoaded("myriad-essentials")) {
    ctx.hook(ElytraTweaks.BEHAVIOUR)
        .named("Recast keeps its elytra on 6b6t")
        .when(Match.caller("myriad-essentials:recast").server("6b6t.org"))
        .handle(call -> call.input().withSwaps(false));
}
```

## Building

Requires JDK 25+. Myriad comes from its maven (`https://maven.myriadclient.dev/releases`); `myriad_version` in
`gradle.properties` picks the release.

```bash
./gradlew build                      # build/libs/myriad-essentials-<v>.jar
./gradlew runClient -PopenUi    # Myriad + Essentials, the menu open on the title screen
./gradlew runClient -PquickPlay="New World"               # …or straight into a singleplayer world
./gradlew runClient -PquickPlayServer=localhost:25565 -Pusername=GrimTester   # …or onto the Grim test server
```

The dev client has ViaFabricPlus and joins servers as 1.20.4, as most 2b2t players do; `-Pvia=native` joins as the
client's own version (or `-Pvia=1.21.4`, any version ViaFabricPlus knows).

```bash
./gradlew build -PcoreDir=../myriad  # against the core jar built in a Myriad checkout next to this one
```

`-PcoreDir` is for changing core and Essentials together: build core's jar there (`./gradlew :core:jar`), build
here against it (Myriad's addon Gradle plugin, which sets up this build, comes from that checkout too), and nothing
needs publishing or a version bump until the core change is released. The other way
round, Myriad's "everything" dev client loads this checkout's jar with `-PessentialsDir=../myriad-essentials`.

## Testing against Grim

[`tools/grim-test/`](tools/grim-test) runs a local 2b2t-like server with Grim, with scripts to run server commands,
drive the dev client and read Grim's flags. The Essentials test suite is [`src/gametest`](src/gametest), run with
[Myriad Testing](https://github.com/MyriadClient/myriad-testing) against that server: every module switched on and
off (`general/selftest`), then each main module in a scene of its own, checked on the server and against Grim's flags.
Start the server and `./gradlew runTestClient -Photswap`, then `../myriad-testing/cli/myriad-test run` (or a filter:
`run scaffold`). Run it after changing core or Essentials; add a test when you add a module.

## Releasing

Bump `mod_version` in `gradle.properties`, add the section to `CHANGELOG.md`, then
`git tag v<version> && git push origin v<version>`. The workflow builds, attaches the jar to a GitHub release and
publishes it to Myriad's maven.
