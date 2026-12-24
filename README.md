# Wisp

Personal client-side Fabric mod for Minecraft 26.3, written in Kotlin with the mixins in Java.
It guides elytra flight, shows how the server is doing, draws in the world, shows packets, and can delay, hold or drop them.

## Menu

Open it with `J` (change it under Controls), the Wisp button on the pause screen, `/wisp menu`, or
Mod Menu. Every feature has a switch, and a click on its row shows its options. The numbers behind a name are
how many are on. Settings are saved in `config/wisp.json` within a second of a change.

The search finds features and options that have every word you type, in any order.

The master switch in the banner counts for the whole mod. A feature's own switch still has to be on.

| Master switch | What may run |
|---|---|
| Auto | Safe features everywhere, the rest in singleplayer and on servers on your list |
| Safe only | Safe features, also on listed servers |
| All on | Everything, also on servers not on your list. Goes back to Auto when you leave, and is never saved |
| All off | Nothing |

## Server list

Entity boxes and packet control break the rules of most public servers. On Auto they only run
in singleplayer and on servers on your list, whatever their own switches say. Everywhere else the
menu marks them "Off here".

Add the server you are on with `Allow on this server`, or type an address on the Servers page.
Addresses have to match exactly: `example.net` and `play.example.net` are two entries. When a
server transfers you to another address, that address has to be on the list too. Realms cannot be
added.

## Layout

`Edit layout` in the menu, or `/wisp layout`, shows every part of the display with made-up values, to drag where you
want it. Only what is switched on is there.

- Parts stick to the edges, to the middle of the screen, to each other, and to the same distance on the other side of
  the crosshair. Hold Shift to move freely.
- The arrow keys move the last one you clicked by one pixel, with Shift by ten.
- Right-click puts a part back, `Reset all` puts everything back.

In Lunar Client, `HUD Caching` draws everything on the screen only 20 times per second.

Places are saved as a share of the screen, so they fit in another window and at another GUI scale. Text lines up with
whatever is closest, the edge of the screen or the crosshair. The flight path marker has no fixed place, so it is not there.

## Packets

A packet is one message between the game and the server. The Packets page has every kind there is while playing: 68 that you send
and 142 that you receive, in groups that unfold. Each has a line on what it does, its name in the game, how often it was seen
since the game started, and in orange what goes wrong without it.

| Choice | What happens to the packet |
|---|---|
| `Normal` | It goes through |
| `Delay` | It waits for the time on the slider, or the one you type next to it, up to 10000 ms |
| `Hold` | It waits until you release it |
| `Drop` | It never arrives |

Anything but `Normal` turns on Packet control, and only works in singleplayer and on servers on your list.

`Actions >` opens a packet, with what was in the latest one:

- `Log` shows it in chat every time, with what is in it when you point at it. It shows five per tick at most, because the game
  writes its chat to its log file.
- `Pin` puts it on the panel in your inventory.
- One that you can send, you can also change and `Send`, up to 100 times at once. Looking and `Log` work everywhere, sending
  only where `Hold` and `Drop` do.
- `Save` keeps it under the name you type, or else the game's name with a number, such as `container_click 1`. It is on the Saved tab and on a second panel in your inventory, each with a `Send` button.

`Open menu` behind a value means that it is taken from the menu that is open when you send it, because every menu has a new number.
Values that cannot be typed, such as a whole item, stay what they were. A packet that Wisp has not seen yet starts with plain values,
and a few kinds only open after one was seen. What you send does not wait behind what is on hold. A value the game cannot send only
gives a message, but a strange one can still get you kicked by the server.

The panels are next to your inventory and every other menu with slots while Packet control is on.
`container_click` and `container_close` are pinned from the start. Click the top of a panel to fold it, or drag it to move the panel. `→` is a packet
you send, `←` one you receive.

- `Release`, or the `K` key (change it under Controls), sends everything on hold at once and in order. The server handles
  packets that arrive together in the same tick.
- `Throw away` forgets everything on hold. The server never hears of it, so what you see in a menu can be wrong until it corrects you.
- Choosing `Normal` or `Delay` also releases what was on hold for that packet, and `Drop` throws it away.
- Some packets never overtake each other: those of menus, of moving, and of chat. So closing a chest waits behind the clicks
  on hold, or the server would ignore those. If you open another menu before you
  release, that close also closes the new one on the server.
- `Hold` goes back to `Normal` when you leave the world and is never saved. The rest is.
- Everything on hold is released when Packet control goes off or may not run anymore.
- The server kicks you when `keep_alive` is on hold for about 15 seconds.

## Elytra flight directors

While gliding, your speed, `Y`, height above the ground (`▲`) and the top of your latest climb (`▲`
with a line on top) are left of the hotbar. The top is green when it beats the one before, red when
it does not. Below that is how long your elytra lasts, yellow under two minutes, orange under one
and red under 30 seconds. With Unbreaking it is an average, marked with `~`.
Under one minute a sign, `ELYTRA LOW`, says so at the top too, and it turns red under 30 seconds.

On the right of the crosshair is the angle you look at, beside a ribbon that fades out at the ends. The band on it is where to look, with its middle angle as a number: blue while
you are outside it, green inside. An orange arrow shows the way when it is too far to be on the ribbon.

The little plane, a circle with wings, is the flight path marker: it sits where you are really going, which
is mostly above where you look. It is your direction at this moment, not the curve ahead. It is see-through, and
more so towards the edges of the screen, and when that spot is not on the screen, an arrow at the edge points to it.
It has its own switch and also shows in the Off mode.

The numbers move up while the offhand slot is there.

The instruction is below the crosshair, where the ribbon ends. The bar under it fills up until the next turn. Closer to it the bar and your speed turn
yellow, then orange, and a white outline or arrow shows where the band goes next.

Each mode is a flight director of its own. The mode is shown above the numbers, each in its own color, and all are next to each other in the menu. Sneak in the air to go to the next one:

| Mode | What it does |
|---|---|
| Height | Up and down in the best way to gain height, about 13 blocks per round without fireworks |
| Speed | Longer dives and flatter climbs, to go fast without losing height: about 28 m/s forward, against 22 in Height. Gains height first when there are less than about 100 blocks below |
| Glide | One flat range, 0 to 5 degrees down, to go far without doing much: 10 blocks per block lost |
| Off | Only the numbers, your exact angle and the flight path marker |

| Instruction | Meaning |
|---|---|
| `DESCEND` | Dive to build up speed |
| `CLIMB` | Pull up, then look down again bit by bit as the speed goes |
| `HOLD` | Keep this angle. In the height and speed modes: a dive or a climb would not work out right now |

In that last case the mode is in parentheses, with the reason on a red sign under the instruction, or above it when there is no room. How low is too low
depends on your speed: a dive takes about 54 blocks when slow and 35 at 30 m/s, and from about 30 m/s
climbing at once works too.

| Alert | Meaning |
|---|---|
| `TOO SLOW` | At this height, a bit more speed is enough |
| `TOO LOW` | Not even the speed of a firework would be enough |

It only shows where to look, it never steers.

In the height and speed modes the angles follow from your speed on every tick, so there is no fixed path to stay on. They were
found by searching with the game's own glide formula and simulated pilots who react late and aim
badly. `ElytraGameTest` flies them in the real game. If an update changes gliding, it fails, and the
numbers in `ElytraGuide` have to be searched again.

## Baritone

With [Baritone](https://github.com/cabaletta/baritone) installed, the menu has a page with all its
settings. It is a mod of its own: Wisp works without it and does not contain it.

The most used settings come first, with a plainer name in front of Baritone's own. The rest are in
groups that unfold, and the search looks through all of them. The page and Baritone's `#set` command
change the same settings, and both save them in Baritone's own `baritone/settings.txt`.

A name in blue means the setting is not at its default, and `Reset` puts it back. The numbers behind
Baritone and the groups count those. Text you type is applied on Enter or when you leave the box. It
is orange until then, and red when Baritone cannot use it.

Baritone has a switch of its own, under the master switch. It is only on or off: the server list and
the master switch do not count for Baritone. Off stops what it is doing, and it does nothing until it
is on again. It does not go on with what it was doing then. Its settings can still be changed.

## Server health

At the top left, until you move it: how fast the server runs, in ticks per second (20 is full speed, averaged over 5 seconds), and
your ping. The line hides behind F3. When something is wrong, a sign at the top counts the seconds:

| Sign | Meaning |
|---|---|
| `SERVER HANGS` | The server answers pings, but has done nothing else for 2 seconds. It is stuck, your connection is fine |
| `NO CONNECTION` | Nothing comes in at all, not even answers to pings. The game gives up after 30 seconds |
| `NO ANSWER` | Nothing comes in, and this server never answered pings, so it could be either |
| `BACK AFTER` | How long it took, for a few seconds after it is over |

TPS shows `-` when a server does not send its real clock, and `Frozen` after `/tick freeze`. Delays set in Wisp's own
packet control count in the ping. It sends one packet per second: the same ping the game sends while its own ping
chart (F3 + 3) is open.

## Commands

Everything is under the client command `/wisp` (never sent to the server). The commands change the
same settings as the menu. A flag without a value toggles it.

| Command | Effect |
|---|---|
| `/wisp` | Current status |
| `/wisp menu` | Open the menu |
| `/wisp layout` | Move the parts of the display |
| `/wisp mode auto\|safe\|on\|off` | Master switch |
| `/wisp esp` | Toggle entity boxes |
| `/wisp esp tracers\|labels\|walls [true\|false]` | Lines from the crosshair, name and distance labels, draw through walls |
| `/wisp esp target players\|hostile\|passive\|items` | Toggle a category |
| `/wisp esp range <blocks>` | Maximum distance |
| `/wisp mark` | Mark or unmark the block you are looking at; `/wisp mark clear` removes all |
| `/wisp packets normal\|hold\|drop <packet>` | Choose what happens to a packet |
| `/wisp packets delay <packet> <ms>` | Delay a packet (0 to 10000) |
| `/wisp packets delay out\|in\|both <ms>` | Delay everything that is sent or received |
| `/wisp packets release` | Send everything on hold; `discard` throws it away |
| `/wisp packets send <name>` | Send a packet you saved |
| `/wisp packets log <packet>` | Show a packet in chat, or stop that |
| `/wisp packets pin <packet>` | Put a packet on the panel in the inventory, or take it off |
| `/wisp packets reset` | Every packet back to normal, and none in chat |
| `/wisp packets control [true\|false]` | Switch for delay, hold and drop; choosing one of them turns it on |
| `/wisp packets record [true\|false]` | Remember the latest 1024 packets. Off by default; `include` and `exclude` turn it on |
| `/wisp packets tail [count]` | Most recent packets |
| `/wisp packets show <seq>` | Fields of one packet, by the `#` number from `tail` or chat |
| `/wisp packets stats` | Packet counts by type; `stats reset` clears counts and the buffer |
| `/wisp packets include\|exclude <text>` | Add or remove a substring filter on what gets remembered |
| `/wisp packets filters clear` | Remove all include and exclude filters |

A packet is a name such as `container_click`. When both directions have it, it is `sent.container_close` or
`received.container_close`. `include` and `exclude` match any part of an id such as `clientbound/minecraft:set_entity_motion`.
Nothing is delayed, held or dropped during login or configuration.

## Layout

| Path | What |
|---|---|
| `src/client/kotlin/.../render` | `Draw` (boxes, lines, tracers, labels on top of vanilla gizmos), `EntityEsp`, `BlockMarks`, and `WorldRender`, the per-frame hook |
| `src/client/kotlin/.../net` | `PacketTap` (every packet passes here), `PacketKinds` (every kind and what you chose for it), `PacketNames` (what they do, in plain words), `PacketDelay` (what waits), `PacketForm` (takes a packet apart and makes a new one), `OwnPackets` (sent and saved by you), `PacketLog`, `PacketFilter`, `PacketDescriber` |
| `src/client/kotlin/.../flight` | `ElytraGuide` (where to look), `ElytraHud` (what is shown), `PathMarker` (the little plane), `ElytraTime` (how long the elytra lasts) |
| `src/client/kotlin/.../health` | `HealthMeter` (what the packets say about the server), `ServerHealth` (the ping it sends and what is shown) |
| `src/client/kotlin/.../hud` | `HudPart` (a part of the display and its place), `HudLayout` (all of them), `LayoutScreen` (moves them), `GuardedElement` (switches a part off when drawing it fails, instead of closing the game), `Shapes` |
| `src/client/kotlin/.../settings` | `Features` (every feature and its options), `MasterSwitch` (what may run now), `ServerAccess` (where you are and the server list), `SettingsFile` |
| `src/client/kotlin/.../baritone` | `BaritoneSettings` (the only code that touches Baritone, and only its `baritone.api`), `Baritone` (what the menu gets from it) |
| `src/client/kotlin/.../menu` | `WispScreen`, its rows and widgets, `MenuAccess`, the ways to open it, `PacketScreen`, the actions of one packet, and `PacketPanel` and `SavedPanel`, the panels in the inventory |
| `src/client/java/.../mixin` | `ConnectionMixin` (packets in and out), `ConnectScreenMixin` (which server), `LevelExtractorMixin` (frame hook) |
| `src/gametest` | End-to-end test that runs against a real client |

To add something to the display, draw it through a `GuardedElement`, and give it a `HudPart` in `HudLayout` to make it movable.

To add a feature, give it an entry in `Features`: that is its row in the menu and its place in the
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
| `./gradlew runClientGameTest -Ponly=elytra` | Only that test, or `menu`, `baritone`, `health`, `layout` or `packets` for another one |
| `./gradlew runClientGameTest -Pbaritone=none` | Without Baritone, or with another build of it: `-Pbaritone=<path of the jar>` |
| `./gradlew genSources` | Decompile Minecraft so IntelliJ can show and search its source |

The dev client also loads Mod Menu. For Baritone, put its jar in `run/mods`. The game tests get the
release named in `gradle.properties`, which Wisp also compiles against.

To use the mod in a launcher instance, copy `build/libs/wisp-<version>.jar` into the instance's
`mods` folder next to Fabric API and Fabric Language Kotlin.
