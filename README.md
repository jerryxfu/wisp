# Wisp

Personal client-side Fabric mod for Minecraft 26.3, written in Kotlin with the mixins in Java.
It guides elytra flight, shows how the server is doing, draws in the world, shows packets, and can delay, hold or drop them.

## Menu

Open it with `J` (change it under Controls), the Wisp button on the pause screen, `/wisp menu`, or
Mod Menu. Every feature has a switch, and a click on its row shows its options. `Open >` goes to the page that belongs to it. The numbers behind a name are
how many are on. Settings are saved in `config/wisp.json` within a second of a change.

The search finds features and options that have every word you type, in any order.

The master switch in the banner counts for the whole mod. A feature's own switch still has to be on.

| Master switch | What may run |
|---|---|
| Auto | Safe features everywhere, the rest in singleplayer and on servers on your safelist |
| Safe only | Safe features, also on your safelist |
| All on | Everything, also on servers not on your safelist. Goes back to Auto when you leave, and is never saved |
| All off | Nothing |

## Server page

At the top is the server you are on:

| Shown | Where it comes from |
|---|---|
| TPS, ping | Measured by Wisp, see [Server health display](#server-health-display). Also with that feature off, while the page is open |
| Players | The player list, and the limit the server gives |
| Software | What the server calls itself, such as `Paper` or a proxy in front of it. It can say anything |
| Version | From the server list. `-` when you did not join from there, or were transferred |
| Online mode, view distance, simulation, secure chat | What the server says when you join. Behind a proxy, online mode is often off |

`Plugins and mods found` lists what gives itself away, with how: by a command with its name in front, such as
`essentials:home`, or by a channel for packets of its own. There can always be more: a server can hide those names, and many plugins have neither.
Wisp only reads what every player gets, and asks for nothing extra except the ping.

### Safelist

ESP and packet control break the rules of most public servers. On Auto they only run
in singleplayer and on servers on your safelist, whatever their own switches say. Everywhere else the
menu marks them "Off here".

Add the server you are on with `Allow on this server`, or type an address on the Server page.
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

## ESP

Extrasensory perception: boxes around players, mobs, items and the rest. The square in front of a category in the menu is its color.

| Category | What is in it |
|---|---|
| Hostile mobs | What attacks on sight, also in water |
| Neutral mobs | What only attacks when provoked, such as endermen, wolves, bees and iron golems |
| Aquatic mobs | Fish, squid, dolphins, axolotls, turtles and nautiluses |
| Passive mobs | All other mobs |
| Villagers | Also wandering traders |
| Boats and minecarts | Also those with a chest |
| Other | Whatever fits nowhere else: armor stands, holograms, item frames, arrows, experience orbs |

The closer you get, the more a box opens into only its corners. For most things that happens between 24 and 16 blocks, but for a hostile mob it
means something: **once its box is only corners, it can notice you.** That is 16 blocks for a creeper or skeleton, 35 for a zombie and
100 for a ghast. Sneaking makes it a fifth less, and the boxes follow. The mob still has to see you, so behind a wall it only means close enough.
The server does not tell these ranges, so they are the game's normal ones, and a plugin can have changed them. Wardens, creakings, the wither
and the ender dragon have other ways to find you, so their boxes open like the rest.

Over the last 10 blocks towards you they fade to a quarter of their strength, with their name, to not be in the way. The name and distance are gray, above the box. From half the `Box range` on they
fade to 20%, and then they are gone where it ends, at 128 blocks until you change it.

Every category has a switch for its boxes and one for its tracers, the lines from the crosshair. You can have either without the other. Tracers have a
`Tracer range` of their own, 64 blocks until you change it. They are clear up to 10 blocks, soon get weaker, and are at 20% where the range ends.

The game itself stops drawing small mobs early, so you can see a box without its
mob: with a render distance of 8 chunks or less, a chicken is gone from 32 blocks on, and a sheep from 66. To see the mobs further away,
raise `Entity Distance` in the game's video settings.

## Block markers

`Shift` + middle click highlights the block you look at, up to 256 blocks away, and shows how far it is. It goes away by itself, after a minute until you change that,
or when you do the same again. Markers are never saved, and are gone when you leave. Without Shift, a middle click only picks the block, as always.
When you change the game's `Pick Block` key, this goes along.

## Chat lock

With it on, a chat message is not sent. It shows in your own chat as `Not sent`, with `[Send it]` in front to send it after all.
Commands always go through, also `/msg` and those of Baritone, such as `#goto`.

## Client page

At the top is how your own game is doing: frames per second, memory, and how many entities and particles there are.
Below it is `Crash protection`, for when there is far too much to draw, by accident or because someone wants your game to crash:

| Limit | What happens |
|---|---|
| Max entities drawn | Only the nearest ones are drawn, 1000 until you change it. What you ride and other players come first |
| Suspend entities above | Always twice the limit for drawing. Hidden entities then also stop ticking, moving, making sounds and spawning particles, until there are fewer or you get near |
| Max new particles per tick | 32,768, twice what the game shows. One packet can ask for billions, and the game would try to make them all, so the rest of such a packet is skipped |

`TOO MANY ENTITIES` or `TOO MANY PARTICLES` shows for as long as it lasts. `LOW MEMORY` shows when more than 90% has been in use for 3 seconds: being
full for a moment is normal, but when it stays full the game can soon freeze or crash. Protection only changes what you see: hidden entities are
still there, and the server cannot tell. Wisp never throws them away, because the server sends each one only once. ESP leaves out the hidden ones too.

`Pin` puts a panel with the frames, entities and particles and the entity slider next to your inventory and every other menu with slots.
Fold it with a click on its top, or drag it there to move it, like the packet panels.

It makes a crash less likely, not impossible. Data that is too
big can crash the game before there is anything to hide.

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

Anything but `Normal` turns on Packet control, and only works in singleplayer and on servers on your safelist.

`Delay all sent` and `received`, above the list, delay every packet that goes that way and has no time of its own. They need Packet control too.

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

While gliding, the numbers are on the left, beside the instruction: the mode and your speed, then `Y` and the height above the ground (`▲`), and under
those how long your elytra lasts and the top of your latest climb (`▲` with a line on top). The top is green when it beats the one before, red when
it does not. The time is yellow under two minutes, orange under one and red under 30 seconds. With Unbreaking it is an average, marked with `~`.
Under one minute a sign, `ELYTRA LOW`, says so at the top too, and it turns red under 30 seconds.

On the right of the crosshair is the angle you look at, beside a ribbon that fades out at the ends. The band on it is where to look, with its middle angle as a number: blue while
you are outside it, green inside. An orange arrow shows the way when it is too far to be on the ribbon.

The little plane, a circle with wings, is the flight path marker: it sits where you are really going, which
is mostly above where you look. It is your direction at this moment, not the curve ahead. It is see-through, and
more so towards the edges of the screen, and when that spot is not on the screen, an arrow at the edge points to it.
It has its own switch and also shows in the Off mode.

The instruction is below the crosshair, where the ribbon ends. The bar under it fills up until the next turn, and there is none while you hold one angle. Closer to it the bar and your speed turn
yellow, then orange, and a white outline or arrow shows where the band goes next.

Each mode is a flight director of its own. The mode is shown above the numbers, in its own color. Sneak in the air to go to the next one. It changes
when you let go:

| Mode | What it does |
|---|---|
| Speed | Up and down, to gain height or to go fast: the slider says how much of each. This is the main one |
| Glide | One flat range, 0 to 5 degrees down, to go far without doing much: 10 blocks per block lost |
| Off | Only the numbers, your exact angle and the flight path marker |

The slider is under the instruction. `Shift` + scroll moves it in the air, up for more speed, and then your hotbar stays as it is. It is clear while
you hold Shift and for 2 seconds after scrolling, and faint the rest of the time. It is in the menu too, in front of the other modes. It has five steps, and all the way to the left the mode is
called Height:

| Step | Forward | Height per 1000 blocks | What it does |
|---|---|---|---|
| 1, Height | 22 m/s | 50 gained | Short dives and steep climbs, about 13 blocks up per round |
| 2 | 30 m/s | None lost | Dives of 12 seconds |
| 3 | 37 m/s | 50 lost | Dives of 17 seconds |
| 4 | 44 m/s | 100 lost | Dives of 29 seconds. This is where a new player starts |
| 5 | 63 m/s | 200 lost | One angle to hold, about 43 degrees down, without turns |

That is without fireworks and with room to spare. When there are less than about 100 blocks below, steps 2 to 5 gain height first. Close to the ground they all
end up at about 30 m/s. Whatever pushes you up, such as a firework or a trident with Riptide, shows a climb, and after that it goes on.

| Instruction | Meaning |
|---|---|
| `DESCEND` | Dive to build up speed |
| `CLIMB` | Pull up, then look down again bit by bit as the speed goes |
| `HOLD` | Keep this angle. In Speed below step 5: a dive or a climb would not work out right now |

In that last case the mode is in parentheses, with the reason on a red sign under the slider, or in its place when there is no room. How low is too low
depends on your speed: a dive takes about 54 blocks when slow and 35 at 30 m/s, and from about 30 m/s
climbing at once works too.

Nothing shows for a short hop, when you open the elytra by accident while running and jumping: it starts after 2 seconds, or as soon as you go faster than 15 m/s.
Below 14 blocks above the ground the instruction gets fainter, with everything around it, down to a quarter at 2 blocks, because then it is more and more
about landing. The numbers, your exact angle, the flight path marker and the crash warning stay clear.

The firework rocket beside the instruction says whether to use one. It goes by how you fly, not by whether you have any:

| Firework | Meaning |
|---|---|
| On yellow | Height is what is missing: use one while looking up |
| Just there | It would give height, but you do not need it |
| Faint and crossed out | Not now: you are in a dive, or faster than the 34 m/s it pulls you towards, so it would slow you down |

| Alert | Meaning |
|---|---|
| `TOO SLOW` | At this height, a bit more speed is enough |
| `TOO LOW` | Not even the speed of a firework would be enough |

When you are about to crash, a red sign takes the place of the instruction, in every mode:

| Sign | Meaning |
|---|---|
| `PULL UP` | Look up now. If you wait another second, that will not be enough anymore |
| `TURN AWAY` | What is ahead is too high to get over, even when you pull up right now |

It flies your path 4 seconds ahead through the real blocks, so it also works in caves and the Nether. It stays quiet in normal dives near the ground, and
for what does not hurt: a soft landing, or water. It does not see further than the chunks you have.

`STALL` shows under the instruction, also in every mode, when you keep looking up without the speed for it and are about to fall. Look down to get speed
back. Pulling up fast does not set it off, and neither do taking off and landing. Only the most urgent sign shows: a crash that is coming first, then `STALL`, then
`TOO SLOW` or `TOO LOW`.

It only shows where to look, it never steers.

In the Speed mode the angles follow from your speed on every tick, so there is no fixed path to stay on. They were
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

Baritone has a switch of its own, under the master switch. It is only on or off: the safelist and
the master switch do not count for Baritone. Off stops what it is doing, and it does nothing until it
is on again. It does not go on with what it was doing then. Its settings can still be changed.

## Server health display

At the top left, until you move it: how fast the server runs, in ticks per second (20 is full speed, averaged over 5 seconds), and
your ping. The line hides behind F3. When something is wrong, an alert at the top counts the seconds:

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
| `/wisp esp` | Toggle ESP |
| `/wisp esp tracers\|labels\|walls [true\|false]` | Tracers for everything that has a box, name and distance labels, draw through walls |
| `/wisp esp target <category>` | Toggle a category |
| `/wisp esp range\|tracer_range <blocks>` | How far boxes or tracers reach |
| `/wisp mark` | Mark or unmark the block you are looking at; `/wisp mark clear` removes all |
| `/wisp chat off\|on` | Stop sending chat messages, or send them again |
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
| `src/client/kotlin/.../flight` | `ElytraGuide` (where to look), `ElytraHud` (what is shown), `PaceSlider` (the slider under the instruction), `BoostIcon` (the firework rocket), `TerrainWarning` (whether a crash is coming), `StallWarning` (looking up without speed), `PathMarker` (the little plane), `ElytraTime` (how long the elytra lasts) |
| `src/client/kotlin/.../chat` | `ChatLock` (messages that wait for a click) |
| `src/client/kotlin/.../protect` | `CrashProtection` (what is left out when there is too much) |
| `src/client/kotlin/.../health` | `HealthMeter` (what the packets say about the server), `ServerHealth` (the ping it sends and what is shown), `ServerInfo` (what the server tells about itself) |
| `src/client/kotlin/.../hud` | `HudPart` (a part of the display and its place), `HudLayout` (all of them), `Alerts` (the signs that something is wrong, stacked), `LayoutScreen` (moves them), `GuardedElement` (switches a part off when drawing it fails, instead of closing the game), `Shapes` |
| `src/client/kotlin/.../settings` | `Features` (every feature and its options), `MasterSwitch` (what may run now), `ServerAccess` (where you are and the safelist), `SettingsFile` |
| `src/client/kotlin/.../baritone` | `BaritoneSettings` (the only code that touches Baritone, and only its `baritone.api`), `Baritone` (what the menu gets from it) |
| `src/client/kotlin/.../menu` | `WispScreen`, its rows and widgets, `MenuAccess`, the ways to open it, `PacketScreen`, the actions of one packet, and `PacketPanel`, `SavedPanel` and `ProtectionPanel`, the panels in the inventory |
| `src/client/java/.../mixin` | `ConnectionMixin` (packets in and out), `ConnectScreenMixin` (which server), `LevelExtractorMixin` (frame hook, and which entities are drawn), `ParticleEngineMixin` and `ParticlePacketMixin` (particle limit), `ClientLevelMixin` (freezes hidden entities), `MinecraftMixin` (Shift and a middle click), `MouseHandlerMixin` (Shift and the mouse wheel) |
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
release named in `gradle.properties`, which Wisp also compiles against.

To use the mod in a launcher instance, copy `build/libs/wisp-<version>.jar` into the instance's
`mods` folder next to Fabric API and Fabric Language Kotlin.
