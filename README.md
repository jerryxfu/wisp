# Wisp

Personal client-side Fabric mod for Minecraft 26.3, written in Kotlin with the mixins in Java.
It guides elytra flight, draws in the world, records packets, and can drop or delay them.

## Menu

Open it with `J` (change it under Controls), the Wisp button on the pause screen, `/wisp menu`, or
Mod Menu. Every feature has a switch, and `Expand` shows its options. The numbers behind a name are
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

Entity boxes and packet drop and delay break the rules of most public servers. On Auto they only run
in singleplayer and on servers on your list, whatever their own switches say. Everywhere else the
menu marks them "Off here".

Add the server you are on with `Allow on this server`, or type an address on the Servers page.
Addresses have to match exactly: `example.net` and `play.example.net` are two entries. When a
server transfers you to another address, that address has to be on the list too. Realms cannot be
added.

## Elytra guide

While gliding, your speed, `Y`, height above the ground (`▲`) and the top of your latest climb (`▲`
with a line on top) are left of the crosshair. The top is green when it beats the one before, red when
it does not. Below that is how long your elytra lasts, yellow under two minutes, orange under one
and red under 30 seconds. With Unbreaking it is an average, marked with `~`.

On the right of the crosshair is the angle you look at, beside a ribbon that fades out at the ends. The band on it is where to look, with its middle angle as a number: blue while
you are outside it, green inside. An orange arrow shows the way when it is too far to be on the ribbon.

The little plane, a circle with wings, is the flight path marker: it sits where you are really going, which
is mostly above where you look. It is your direction at this moment, not the curve ahead. It gets fainter
towards the edges of the screen, and when that spot is not on the screen, an arrow at the edge points to it.
It has its own switch and also shows in the Off mode.

The larger the window and the smaller the GUI scale, the farther everything is from the crosshair.

The instruction is under the crosshair. The bar under it fills up until the next turn. Closer to it the bar and your speed turn
yellow, then orange, and a white outline or arrow shows where the band goes next.

The mode is shown above the numbers. Sneak in the air to go to the next one:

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

In that last case the mode is in parentheses, with the reason on a red sign under the instruction, or above the crosshair in a small window. How low is too low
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

## Commands

Everything is under the client command `/wisp` (never sent to the server). The commands change the
same settings as the menu. A flag without a value toggles it.

| Command | Effect |
|---|---|
| `/wisp` | Current status |
| `/wisp menu` | Open the menu |
| `/wisp mode auto\|safe\|on\|off` | Master switch |
| `/wisp esp` | Toggle entity boxes |
| `/wisp esp tracers\|labels\|walls [true\|false]` | Lines from the crosshair, name and distance labels, draw through walls |
| `/wisp esp target players\|hostile\|passive\|items` | Toggle a category |
| `/wisp esp range <blocks>` | Maximum distance |
| `/wisp mark` | Mark or unmark the block you are looking at; `/wisp mark clear` removes all |
| `/wisp packets record [true\|false]` | Record packets. Off by default; `log`, `chat`, `include` and `exclude` turn it on |
| `/wisp packets tail [count]` | Most recent packets |
| `/wisp packets show <seq>` | Fields of one packet, by the `#` number from `tail` |
| `/wisp packets stats` | Packet counts by type; `stats reset` clears counts and the buffer |
| `/wisp packets log [true\|false]` | Write every recorded packet with its fields to `logs/latest.log` |
| `/wisp packets chat [true\|false]` | Echo recorded packets to chat (set an `include` first) |
| `/wisp packets include\|exclude <text>` | Add or remove a substring filter on what gets recorded |
| `/wisp packets control [true\|false]` | Switch for drop and delay; setting either one turns it on |
| `/wisp packets drop <text>` | Add or remove a pattern; matching packets are discarded |
| `/wisp packets filters clear` | Remove all include, exclude and drop patterns |
| `/wisp packets delay out\|in\|both <ms>` | Hold packets back for that long (0 to 10000) |

Packet ids look like `clientbound/minecraft:set_entity_motion`; patterns match any part of the id.
Drop and delay only apply while in a world, not during login or configuration.

## Layout

| Path | What |
|---|---|
| `src/client/kotlin/.../render` | `Draw` (boxes, lines, tracers, labels on top of vanilla gizmos), `EntityEsp`, `BlockMarks`, and `WorldRender`, the per-frame hook |
| `src/client/kotlin/.../net` | `PacketTap` (decides pass, drop or delay), `PacketLog`, `PacketFilter`, `PacketDelay`, `PacketDescriber` |
| `src/client/kotlin/.../flight` | `ElytraGuide` (where to look), `ElytraHud` (what is shown), `PathMarker` (the little plane), `ElytraTime` (how long the elytra lasts) |
| `src/client/kotlin/.../settings` | `Features` (every feature and its options), `MasterSwitch` (what may run now), `ServerAccess` (where you are and the server list), `SettingsFile` |
| `src/client/kotlin/.../menu` | `WispScreen`, its rows and widgets, and `MenuAccess`, the ways to open it |
| `src/client/java/.../mixin` | `ConnectionMixin` (packets in and out), `ConnectScreenMixin` (which server), `LevelExtractorMixin` (frame hook) |
| `src/gametest` | End-to-end test that runs against a real client |

To add a feature, give it an entry in `Features`: that is its row in the menu and its place in the
settings file. Its code must check `MasterSwitch.allowsSafe`, or `allowsRestricted` with
`needsPermission = true`.

## Development

Needs JDK 25. Open the folder in IntelliJ and let it import the Gradle project; Loom generates the
`Minecraft Client` run configuration.

| Command | What |
|---|---|
| `./gradlew build` | Build the jar into `build/libs/` |
| `./gradlew runClient` | Start the dev client |
| `./gradlew runClient -Paudit` | Start, apply every mixin of every mod, quit. Fails if an injection no longer matches |
| `./gradlew runClientGameTest` | Join a temporary world and a local server, exercise rendering, the packet tap, the menu, the server list and the elytra guide, save screenshots in `build/run/clientGameTest/screenshots/` |
| `./gradlew runClientGameTest -Ponly=elytra` | Only that test, or `menu` for the other one |
| `./gradlew genSources` | Decompile Minecraft so IntelliJ can show and search its source |

The dev client also loads Mod Menu.

To use the mod in a launcher instance, copy `build/libs/wisp-<version>.jar` into the instance's
`mods` folder next to Fabric API and Fabric Language Kotlin.
