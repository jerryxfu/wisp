# Wisp

Personal client-side Fabric mod for Minecraft 26.4, written in Kotlin with the mixins in Java.
It guides elytra flight, shows how the server is doing, draws in the world, shows packets, and can delay, hold or drop them.

## Menu

Open it with `J` (change it under Controls), the Wisp button on the pause screen, `/wisp menu`, or
Mod Menu. Every feature has a switch, and a click on its row shows its options. The search finds features and
options that have every word you type, in any order. Settings are saved in `config/wisp.json`.

`Reset settings` puts everything on the open page back to its default, and `Reset Wisp` at the top does that for all of Wisp. Both ask first. Your
safelist, saved packets and notes always stay, and Baritone's own settings are only reset on the Baritone page.

The master switch in the banner counts for the whole mod. A feature's own switch still has to be on.

| Master switch | What can run |
|---|---|
| Auto | Safe features everywhere, the rest in singleplayer and on servers on your safelist |
| Safe only | Safe features, even on your safelist |
| All on | All features, even on servers that are not on your safelist. Goes back to Auto when you leave, and is never saved |
| All off | No features |

## Server page

At the top is the server you are on:

| Shown | Where it comes from |
|---|---|
| TPS, ping | Measured by Wisp, see [Server health display](#server-health-display) |
| Players | The player list, and the limit the server gives |
| Software | What the server calls itself, such as `Paper` or a proxy in front of it. It can say anything |
| Version | From the server list. `-` when you did not join from there, or were transferred |
| Online mode, secure chat, view distance, simulation distance | What the server says when you join. Behind a proxy, online mode is often off |

`Plugins and mods found` lists what gives itself away, by a command with its name in front, such as
`essentials:home`, or by a channel for packets of its own. There can always be more.

### Safelist

ESP, Storage ESP and packet control break the rules of most public servers. On Auto they only run
in singleplayer and on servers on your safelist. Everywhere else the menu marks them "Off here".

Add the server you are on with `Add to safelist`, or type an address on the Server page.
Addresses have to match exactly: `example.net` and `play.example.net` are two entries. When a
server transfers you to another address, that address has to be on the list too. Realms cannot be
added.

## Layout

`Edit layout` in the menu, or `/wisp layout`, shows every part of the display that is switched on, to drag where you want it.

- Parts stick to the edges, to the middle of the screen and to each other. Hold Shift to move freely.
- The arrow keys move the last one you clicked by one pixel, with Shift by ten.
- Right-click resets a part, `Reset all` resets everything.

In Lunar Client, `HUD Caching` draws everything on the screen only 20 times per second. Disable it for a smoother interface, above all while flying.

## ESP

Extrasensory perception: boxes around players, mobs, items and the rest.

| Category | What is in it |
|---|---|
| Hostile mobs | What attacks on sight, also in water |
| Neutral mobs | What only attacks when provoked, such as endermen, wolves, bees and iron golems |
| Aquatic mobs | Fish, squid, dolphins, axolotls, turtles and nautiluses |
| Passive mobs | All other mobs |
| Villagers | Also wandering traders |
| Boats and minecarts | Also those with a chest |
| Other | Whatever fits nowhere else: armor stands, holograms, item frames, arrows, experience orbs |

Every category has a switch for its boxes, one for its tracers, the lines from the crosshair, and one for its labels, the name and distance above it.
Each works without the others. Boxes and labels reach 128 blocks and tracers 64, until you change it.
Both fade with distance, and boxes also over the last 10 blocks towards you.

A crossed-out eye in the middle marks a player or mob that is invisible. Invisible armor stands and item frames do not get one.

The closer you get, the more a box opens into only its corners. For a hostile mob that means something: **once its box is only corners, it can notice you.**
That is 16 blocks for a creeper or skeleton, 35 for a zombie and 100 for a ghast, and a fifth less while you sneak. It still has to see you.
These are the game's normal ranges, and a plugin can have changed them. Wardens, creakings, the wither
and the ender dragon have other ways to find you, so their boxes open like the rest, between 24 and 16 blocks.

The game itself stops drawing small mobs early, so you can see a box without its mob. To see them further away,
raise `Entity Distance` in the game's video settings.

## Storage ESP

The same for chests and other blocks that hold something, with its own switch and ranges.

| Category | What is in it |
|---|---|
| Chests and barrels | Also trapped and copper chests. A double chest has one box |
| Shulker boxes | All colors |
| Ender chests | Ender chests |
| Hoppers and machines | Hoppers, droppers, dispensers, crafters, furnaces, smokers, blast furnaces, brewing stands, and pistons while they move |
| Pots and shelves | Decorated pots, shelves, chiseled bookshelves |
| Spawners and vaults | Also trial spawners |
| Other | Every other block entity, such as signs, banners, beacons and bells |

The first three are on until you change it. It only knows the chunks the server has sent, and not what is inside.
Chests in minecarts and boats are entities, so those are under `Boats and minecarts` in ESP.

## Block markers

`Shift` + middle click highlights the block you look at in a random color, up to 256 blocks away, and shows how far it is. It goes away by itself, after a minute until you change that,
or when you do the same again. Markers are gone when you leave. When you change the game's `Pick Block` key, this goes along.

## Notes

Your own notes, separate for every world and server. The panel next to your inventory has them all, with a box for a new one.

| On the panel | What it does |
|---|---|
| The text | Click it to change it. Enter applies it |
| `Add with location` | Adds a note with your coordinates and dimension |
| `Mark` | Shows its location in the world, like a [block marker](#block-markers), however far away it is |
| `Send` | Sends it in the chat, to everyone |
| `Pin` | Shows it on the screen while you play. Move that with `Edit layout` |
| `×` | Deletes it, and asks first |

They are in `config/wisp-notes.json`.

## Speedrun

Tools to find the stronghold the way speedrunners do. You throw and measure the eyes, and Wisp does the maths.

1. Stand still and throw an eye of ender.
2. Aim at it and hold `Z`. The game is squeezed into the middle of the screen, and its center is enlarged on the left with the pixels numbered.
   The mouse is slow meanwhile, which `Mouse speed while zooming` changes.
3. The middle of the eye is the left edge of its dark slit. Press the left and right arrow keys until the line is on it.
4. Press `F3` + `C`. The arrow keys still correct it until you let go of `Z`.
5. Click `[Calculate]` in the chat.

One eye gives a few places with how likely each is. Walk 200 blocks to the side and throw another, and it is nearly always one. The places have links to mark
them in the world, to save them in your [notes](#notes) and to send them in the chat. In the Nether, `[Mark]` shows where to build the portal.

`F3` + `C` also works without the zoom, but that is far less exact. A friend can throw the second eye: they press `F3` + `C` and send you what it
copied, you copy that, and click `[Add friend's throw]`. It does not work on servers that hide the coordinates.

### Pie chart

On the right in the eye zoom is a part of the game's own pie chart of `F3`: what it does to get the world ready to draw. Only what is in view counts, and in
the zoom that is a narrow strip. So near a stronghold, look around and watch `Block entities`: when it goes up, a spawner or chests are that way, also behind
walls. The number is small: a single spawner makes it go from about 0.7% to 3%. `In view` is how many entities are in that strip, of all there are.

`Show without the eye zoom too` keeps it on the screen, where it counts everything you see. You can move that one with `Edit layout`.

### Timer

Switch on `Speedrun timer` in the menu. It starts by itself in a new singleplayer world in survival. Anywhere else, press `U` or type `/wisp timer start`, and
the same key stops it and goes on again.

- **In game** goes by the ticks of the world, so it stands still while singleplayer is paused. Runs are compared by this one.
- **Real** goes on for as long as you are in the world.

It notices by itself when you reach the Nether, a bastion, a fortress, the stronghold and the End, when the dragon dies, and when you go through the portal
after it, which ends the run. With `Count what friends reach too`, an advancement of anybody on the server counts. What you already had before the run is only
noticed for the Nether and the End.

Behind each split is how much earlier or later you were than in your best run. There is one best run for playing alone and one for playing with others. Each
world keeps its own run, so you can go on another day. Everything is in `config/wisp-timer.json`.

### Keys

The keys are under Controls. The game's `F3` + `C` still copies your location as always.

## Chat lock

With it on, a chat message is not sent. It shows in your own chat as `Not sent`, with `[Send it]` in front to send it after all.
Commands always go through, also `/msg` and those of Baritone, such as `#goto`.

## Client page

At the top is how your own game is doing: frames per second, memory, and how many entities and particles there are.
Below it is `Crash protection`, for when there is far too much to draw, by accident or because someone wants your game to crash:

| Limit | What happens |
|---|---|
| Max entities drawn | Only the nearest ones are drawn, 1000 until you change it. What you ride and other players come first |
| Suspend entities above | Always twice the limit for drawing. Hidden entities then also stop ticking, moving, making sounds and spawning particles |
| Max new particles per tick | 32,768. One packet can ask for billions, so the rest of such a packet is skipped |

`EXCESSIVE ENTITIES` or `EXCESSIVE PARTICLES` shows for as long as it lasts. `LOW MEMORY` shows when more than 90% is still in use after
Java cleaned the memory: the game can soon freeze or crash. Protection only changes what you see, and the server cannot tell.
It makes a crash less likely, not impossible.

`Pin` puts a panel with the frames, entities and particles and the entity slider next to your inventory and every other menu with slots.

## Packets

A packet is one message between the game and the server. The Packets page has every kind there is while playing, with what it does,
its name in the game, how often it was seen, and in orange what goes wrong without it.

| Choice | What happens to the packet |
|---|---|
| `Normal` | It goes through |
| `Delay` | It waits for the time on the slider, or the one you type next to it, up to 10000 ms |
| `Hold` | It waits until you release it |
| `Drop` | It never arrives |

Anything but `Normal` turns on Packet control, and only works in singleplayer and on servers on your safelist.

`Delay sent` and `Delay received`, above the list, delay every packet that goes that way and has no time of its own.

`Actions >` opens a packet, with what was in the latest one:

- `Log` shows every one in chat, five per tick at most, with what is in it when you point at it.
- `Pin` puts it on the panel in your inventory.
- One that you can send, you can also change and `Send`, up to 100 times at once. Looking and `Log` work everywhere, sending
  only where `Hold` and `Drop` do.
- `Save` keeps it on the Saved tab and on a second panel in your inventory, each with a `Send` button.

`Open menu` behind a value means that it is taken from the menu that is open when you send it, because every menu has a new number.
What you send does not wait behind what is on hold. A strange value can get you kicked by the server.

The panels are next to your inventory and every other menu with slots while Packet control is on.
`container_click` and `container_close` are pinned from the start. Click the top of a panel to fold it, or drag it to move the panel. `→` is a packet
you send, `←` one you receive.

- `Release`, or the `K` key (change it under Controls), sends everything on hold at once and in order. The server handles
  packets that arrive together in the same tick.
- `Drop`, next to it, forgets everything on hold. The server never hears of it, so what you see in a menu can be wrong until it corrects you.
- Choosing `Normal` or `Delay` also releases what was on hold for that packet, and `Drop` drops that too.
- Some packets never overtake each other: those of menus, of moving, and of chat. So closing a chest waits behind the clicks
  on hold.
- `Hold` goes back to `Normal` when you leave the world and is never saved. The rest is.
- Everything on hold is released when Packet control goes off or may not run anymore.
- The server kicks you when `keep_alive` is on hold for about 15 seconds.

## Elytra flight directors

It only shows where to look, it never steers.

- **On the left** are the mode and your speed, then `Y` and the height above the ground (`▲`), and under
  those how long your elytra lasts and the top of your latest climb (`▲` with a line on top). The top is green when it beats the one before, red when
  it does not. With Unbreaking the time is an average, marked with `~`. Under one minute `ELYTRA LOW` also shows at the top.
- **On the right** is the angle you look at, beside a ribbon. The band on it is where to look: blue while
  you are outside it, green inside. An orange arrow shows the way when it is too far to be on the ribbon.
- **Below the crosshair** is the instruction. The bar under it fills up until the next turn. Closer to it the bar and your speed turn
  yellow, then orange, and a white outline or arrow shows where the band goes next.
- **The little plane**, a circle with wings, is the flight path marker: it sits where you are really going, which
  is mostly above where you look. When that spot is not on the screen, an arrow at the edge points to it.

Sneak in the air to go to the next mode. It changes when you let go:

| Mode | What it does |
|---|---|
| Speed | Up and down, to gain height or to go fast: the slider says how much of each. This is the main one |
| Glide | One flat range, 0 to 5 degrees down, to go far without doing much: 10 blocks per block lost. Only the ribbon shows it, without an instruction or firework |
| Off | Only the numbers, your exact angle and the flight path marker |

The slider is under the instruction. `Shift` + scroll moves it in the air, up for more speed. It has five steps, and all the way to the left the mode is
called Height:

| Step | Forward | Height per 1000 blocks | What it does |
|---|---|---|---|
| 1, Height | 22 m/s | 50 gained | Short dives and steep climbs, about 13 blocks up per round |
| 2 | 30 m/s | None lost | Dives of 12 seconds |
| 3 | 37 m/s | 50 lost | Dives of 17 seconds |
| 4 | 44 m/s | 100 lost | Dives of 29 seconds. This is where a new player starts |
| 5 | 63 m/s | 200 lost | One angle to hold, about 43 degrees down, without turns |

That is without fireworks and with room to spare. When there are less than about 100 blocks below, steps 2 to 5 gain height first.

| Instruction | Meaning |
|---|---|
| `DESCEND` | Dive to build up speed |
| `CLIMB` | Pull up, then look down again bit by bit as the speed goes |
| `HOLD` | Keep this angle. In Speed below step 5: a dive or a climb would not work out right now |

In that last case the mode is in parentheses, with the reason on a red sign: `TOO SLOW` when a bit more speed is enough at this height, or
`TOO LOW` when not even the speed of a firework would be enough.

The firework rocket beside the instruction is crossed out when one would slow you down: in a dive, or faster than the 34 m/s it pulls you
towards. It goes by how you fly, not by whether you have any.

These signs show in every mode, only the most urgent one:

| Sign | Meaning |
|---|---|
| `PULL UP` | You are about to crash. Look up now. If you wait another second, that will not be enough anymore |
| `TURN AWAY` | What is ahead is too high to get over, even when you pull up right now |
| `STALL` | You keep looking up without the speed for it. Look nearly level: that is where you fall slowest, and get speed back |

They stay until the danger is over. For a crash they look 4 seconds ahead through the real blocks, so they also work in caves and the Nether, but not further than the chunks you have.

Nothing shows for a short hop: it starts after 2 seconds, or as soon as you go faster than 15 m/s.
For a clear view while landing, the instruction, the signs and everything around them fade from 20 blocks above the ground and are gone at 15. They stay while you are faster than 24 m/s,
and come back as soon as you are. The numbers, your exact angle and the flight path marker always stay clear.

The angles follow from your speed on every tick. They were found by searching with the game's own glide formula and simulated pilots who react late and aim
badly. `ElytraGameTest` flies them in the real game. If an update changes gliding, it fails, and the
numbers in `ElytraGuide` have to be searched again.

## Baritone

With [Baritone](https://github.com/cabaletta/baritone) installed, the menu has a page with all its
settings. It is a mod of its own: Wisp works without it and does not contain it.
Baritone is not out for Minecraft 26.4 yet, and the page comes back when it is.

The most used settings come first, with a plainer name in front of Baritone's own. The page and Baritone's `#set` command
change the same settings, and both save them in Baritone's own `baritone/settings.txt`.

A name in blue means the setting is not at its default, and `Reset` puts it back. Text you type is applied on Enter or when you leave the box. It
is orange until then, and red when Baritone cannot use it.

Baritone has a switch of its own, under the master switch: the safelist and
the master switch do not count for Baritone. Off stops what it is doing for good, and it does nothing until it
is on again.

## Server health display

At the top left, until you move it: how fast the server runs, in ticks per second (20 is full speed, averaged over 5 seconds), and
your ping. The line hides behind F3. When something is wrong, an alert at the top counts the seconds:

| Sign | Meaning |
|---|---|
| `SERVER HANGING` | The server answers pings, but has done nothing else for 2 seconds. It is stuck, your connection is fine |
| `CONNECTION LOST` | Nothing comes in at all, not even answers to pings. The game gives up after 30 seconds |
| `NO RESPONSE` | Nothing comes in, and this server never answered pings, so it could be either |
| `BACK AFTER` | How long it took, for a few seconds after it is over |

TPS shows `-` when a server does not send its real clock, and `Frozen` after `/tick freeze`. It sends one packet per second: the same ping the game sends while its own ping
chart (F3 + 3) is open.

## Commands

Everything is under the client command `/wisp` (never sent to the server). The commands change the
same settings as the menu. Without a value, a command shows the current one, such as `ESP: true`. With a
value it says what changed, such as `ESP: true -> false`.

| Command | Effect |
|---|---|
| `/wisp` | Where you are, and which features are on, off, or off here |
| `/wisp menu` | Open the menu |
| `/wisp layout` | Move the parts of the display |
| `/wisp mode [auto\|safe\|on\|off]` | Master switch |
| `/wisp elytra [true\|false]` | Elytra flight directors |
| `/wisp elytra speed\|glide\|numbers` | Choose the flight mode; `numbers` is the mode Off, with only the numbers |
| `/wisp elytra slider [1 to 5]` | Move the slider, from height to speed, and choose Speed |
| `/wisp server [true\|false]` | Server health display |
| `/wisp protection [true\|false]` | Crash protection |
| `/wisp protection max [entities]` | Max entities drawn (100 to 5000) |
| `/wisp esp [true\|false]` | ESP |
| `/wisp esp tracers\|labels [true\|false]` | Tracers, or name and distance, for everything that has a box |
| `/wisp esp through_walls [true\|false]` | Draw through walls |
| `/wisp esp target [category] [true\|false]` | What has a box |
| `/wisp esp range [blocks]` | How far boxes reach |
| `/wisp esp tracers range [blocks]` | How far tracers reach |
| `/wisp storage ...` | Storage ESP, with everything that `/wisp esp` has |
| `/wisp mark` | Mark or unmark the block you are looking at; `/wisp mark clear` removes all |
| `/wisp mark through_walls [true\|false]` | Show block markers through walls |
| `/wisp note <text>` | Add a note. `/wisp note here [text]` adds your coordinates too |
| `/wisp notes` | The notes of this world, with their numbers |
| `/wisp notes mark\|send\|pin\|delete <number>` | The same as the buttons on the panel. `delete` does not ask |
| `/wisp notes true\|false` | Notes on or off |
| `/wisp eye` | The eyes you measured, with the links |
| `/wisp eye calculate\|undo\|clear\|paste` | The same as the links. `paste` is for a friend's throw |
| `/wisp timer` | The times and splits of this run |
| `/wisp timer start\|stop\|reset` | Start or go on, stop, or start over |
| `/wisp timer best` | Your best run. `/wisp timer best clear` forgets it |
| `/wisp timer true\|false` | Timer on or off |
| `/wisp chatlock [true\|false]` | Chat lock |
| `/wisp packets` | What you chose for packets, how many are held, and the recorder |
| `/wisp packets normal\|hold\|drop <packet>` | Choose what happens to a packet |
| `/wisp packets delay <packet> <ms>` | Delay a packet (0 to 10000) |
| `/wisp packets delay sent\|received\|both [ms]` | Delay everything that is sent or received |
| `/wisp packets release` | Send everything on hold; `/wisp packets drop held` drops it |
| `/wisp packets send <name>` | Send a packet you saved |
| `/wisp packets log <packet> [true\|false]` | Log a packet in chat |
| `/wisp packets pin <packet> [true\|false]` | Pin a packet to the panel next to your inventory |
| `/wisp packets reset` | Every packet back to Normal, and none logged |
| `/wisp packets control [true\|false]` | Switch for delay, hold and drop; choosing one of them turns it on |
| `/wisp packets record [true\|false]` | Remember the latest 1024 packets. Off by default; `include` and `exclude` turn it on |
| `/wisp packets recent [count]` | Most recent packets |
| `/wisp packets show <number>` | Fields of one packet, by the `#` number from `recent` or chat |
| `/wisp packets stats` | Packet counts by type; `stats reset` clears the counts and the recorded packets |
| `/wisp packets include\|exclude <text>` | Add or remove a text for what gets recorded |
| `/wisp packets filters clear` | Remove all of those texts |

A packet is a name such as `container_click`. When both directions have it, it is `sent.container_close` or
`received.container_close`. `include` and `exclude` match any part of an id such as `clientbound/minecraft:set_entity_motion`.
Nothing is delayed, held or dropped during login or configuration.

## Source

| Path | What |
|---|---|
| `src/client/kotlin/.../render` | `Draw` (boxes, lines, tracers, labels on top of vanilla gizmos), `EntityEsp` and `StorageEsp` (what has a box), `Esp` (what those two share), `HiddenEye` (the mark for what is invisible), `BlockMarks`, and `WorldRender`, the per-frame hook |
| `src/client/kotlin/.../net` | `PacketTap` (every packet passes here), `PacketKinds` (every kind and what you chose for it), `PacketNames` (what they do, in plain words), `PacketDelay` (what waits), `PacketForm` (takes a packet apart and makes a new one), `OwnPackets` (sent and saved by you), `PacketLog`, `PacketFilter`, `PacketDescriber` |
| `src/client/kotlin/.../flight` | `ElytraGuide` (where to look), `ElytraHud` (what is shown), `PaceSlider` (the slider under the instruction), `BoostIcon` (the firework rocket), `TerrainWarning` (whether a crash or a stall is coming, and the way out), `PathMarker` (the little plane), `ElytraTime` (how long the elytra lasts) |
| `src/client/kotlin/.../notes` | `Notes` (what was noted, per world, and its file), `PinnedNotes` (what is on the screen) |
| `src/client/kotlin/.../speedrun` | `EyeZoom` (the tall picture and the line), `EyeThrows` (what was measured, and the chat), `StrongholdFinder` (the maths), `RunTimer` (the run, its splits and the best ones), `TimerDisplay` (what is shown), `PieDisplay` (the pie chart) |
| `src/client/kotlin/.../chat` | `ChatLock` (messages that wait for a click) |
| `src/client/kotlin/.../protect` | `CrashProtection` (what is left out when there is too much) |
| `src/client/kotlin/.../health` | `HealthMeter` (what the packets say about the server), `ServerHealth` (the ping it sends and what is shown), `ServerInfo` (what the server tells about itself) |
| `src/client/kotlin/.../hud` | `HudPart` (a part of the display and its place), `HudLayout` (all of them), `Alerts` (the signs that something is wrong, stacked), `LayoutScreen` (moves them), `GuardedElement` (switches a part off when drawing it fails, instead of closing the game), `Shapes` |
| `src/client/kotlin/.../settings` | `Features` (every feature and its options), `MasterSwitch` (what may run now), `ServerAccess` (where you are and the safelist), `SettingsFile` |
| `src/client/kotlin/.../baritone` | `BaritoneSettings` (the only code that touches Baritone, and only its `baritone.api`), `Baritone` (what the menu gets from it) |
| `src/client/kotlin/.../menu` | `WispScreen`, its rows and widgets, `MenuAccess`, the ways to open it, `PacketScreen`, the actions of one packet, and `PacketPanel`, `SavedPanel`, `ProtectionPanel` and `NotesPanel`, the panels in the inventory |
| `src/client/java/.../mixin` | `ConnectionMixin` (packets in and out), `ConnectScreenMixin` (which server), `LevelExtractorMixin` (frame hook, and which entities are drawn), `IrisShadowMixin` (which ones have a shadow with Iris), `ParticleEngineMixin` and `ParticlePacketMixin` (particle limit), `ClientLevelMixin` (freezes hidden entities), `MinecraftMixin` (Shift and a middle click), `MouseHandlerMixin` (Shift and the mouse wheel, and the slow mouse of the eye zoom), `GameRendererMixin` and `CameraMixin` (the tall picture of the eye zoom), `KeyboardHandlerMixin` (F3 + C), `ProfilerPieChartMixin` (what the pie chart shows) |
| `src/gametest` | End-to-end test that runs against a real client |

To add something to the display, draw it through a `GuardedElement`, and give it a `HudPart` in `HudLayout` to make it movable.

To add a feature, give it an entry in `Features`, in one of its groups: that is its row in the menu and its place in the
settings file. Its code must check `MasterSwitch.allowsSafe`, or `allowsRestricted` with
`needsPermission = true`.

After an update of the game, `PacketsGameTest` names the packets that are new or gone. Give new ones a line in `PacketNames`.

## Development

Needs JDK 25. Open the folder in IntelliJ and let it import the Gradle project; Loom generates the
`Minecraft Client` run configuration.

| Command | What |
|---|---|
| `./gradlew build` | Build the jar into `build/libs/` |
| `./gradlew runClient` | Start the dev client |
| `./gradlew runClient -Paudit` | Start, apply every mixin of every mod, quit. Fails if an injection no longer matches |
| `./gradlew runClientGameTest` | Join a temporary world and a local server, exercise rendering, packets, the menu, the server list and the elytra flight directors, save screenshots in `build/run/clientGameTest/screenshots/` |
| `./gradlew runClientGameTest -Ponly=elytra` | Only that test, or `speed` (every step of the slider, takes minutes), `menu`, `baritone`, `health`, `layout`, `packets`, `protection` or `extras` for another one |
| `./gradlew runClientGameTest -Pbaritone=none` | Without Baritone, or with another build of it: `-Pbaritone=<path of the jar>` |
| `./gradlew genSources` | Decompile Minecraft so IntelliJ can show and search its source |

The dev client also loads Mod Menu. For Baritone, put its jar in `run/mods`. The game tests get the
release named in `gradle.properties`, which Wisp also compiles against. Until there is one for Minecraft 26.4, that is the one for 26.3:
the game does not start with it, so the tests need `-Pbaritone=none`, and `run/mods` has to be without it.

To use the mod in a launcher instance, copy `build/libs/wisp-<version>.jar` into the instance's
`mods` folder next to Fabric API and Fabric Language Kotlin.
