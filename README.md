# Wisp

Client-side Fabric mod for Minecraft 26.3: world-space debug rendering and network packet
inspection. Written in Kotlin, with the mixins in Java.

Use it in singleplayer or on a server you run. Highlighting entities through walls and dropping or
delaying packets breaks the rules of most public servers.

## Commands

Everything is under the client command `/wisp` (never sent to the server). Settings are kept in
memory and reset on restart. A flag without a value toggles it.

| Command | Effect |
|---|---|
| `/wisp` | Current status |
| `/wisp esp` | Toggle entity boxes |
| `/wisp esp tracers\|labels\|walls [true\|false]` | Lines from the crosshair, name and distance labels, draw through walls |
| `/wisp esp target players\|hostile\|passive\|items` | Toggle a category |
| `/wisp esp range <blocks>` | Maximum distance |
| `/wisp mark` | Mark or unmark the block you are looking at; `/wisp mark clear` removes all |
| `/wisp packets tail [count]` | Most recent packets |
| `/wisp packets show <seq>` | Fields of one packet, by the `#` number from `tail` |
| `/wisp packets stats` | Packet counts by type; `stats reset` clears counts and the buffer |
| `/wisp packets log [true\|false]` | Write every recorded packet with its fields to `logs/latest.log` |
| `/wisp packets chat [true\|false]` | Echo recorded packets to chat (set an `include` first) |
| `/wisp packets include\|exclude <text>` | Add or remove a substring filter on what gets recorded |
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
| `src/client/java/.../mixin` | `ConnectionMixin` (packets in and out), `LevelExtractorMixin` (frame hook) |
| `src/gametest` | End-to-end test that runs against a real client |

## Development

Needs JDK 25. Open the folder in IntelliJ and let it import the Gradle project; Loom generates the
`Minecraft Client` run configuration.

| Command | What |
|---|---|
| `./gradlew build` | Build the jar into `build/libs/` |
| `./gradlew runClient` | Start the dev client |
| `./gradlew runClient -Paudit` | Start, apply every mixin of every mod, quit. Fails if an injection no longer matches |
| `./gradlew runClientGameTest` | Join a temporary world, exercise rendering and the packet tap, save `build/run/clientGameTest/screenshots/wisp-esp.png` |
| `./gradlew genSources` | Decompile Minecraft so IntelliJ can show and search its source |

The dev client also loads Meteor Client, taken from Meteor's Maven as a runtime-only dependency.
Set `dev_meteor=false` in `gradle.properties` for a run without it.

To use the mod in a launcher instance, copy `build/libs/wisp-<version>.jar` into the instance's
`mods` folder next to Fabric API and Fabric Language Kotlin.
