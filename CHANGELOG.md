# Changelog

## 1.3.0

For Minecraft 26.4 on Fabric. Your settings stay.

- **Storage ESP** is new: boxes, tracers and labels for chests, barrels, shulker boxes, ender chests, hoppers, spawners and other block entities.
  It has its own switch in the menu, and `/wisp storage` in chat. Like ESP, on Auto it only runs in singleplayer and on servers on your safelist.
- **Notes** are new: write something down for the world or server you are in, also with your coordinates. There is a panel next to your inventory, and
  `/wisp note` in chat. A note can be pinned to the screen, marked in the world, or sent in the chat.
- **Eye zoom** is new: hold `Z` to see an eye of ender pixel by pixel, as speedrunners do.
- **Pie chart** is new: next to the eye zoom, it shows when there are spawners or chests in the direction you look.
- **Stronghold calculator** is new: press `F3` + `C` while you look at an eye, and click `[Calculate]` in the chat. Two eyes are nearly always enough.
- **Speedrun timer** is new: real and in-game time, automatic splits and your best run. It is off until you switch it on.
- **Block markers** that are far away no longer disappear in the fog.

## 1.2.0

For Minecraft 26.4 on Fabric. Your settings stay. For Minecraft 26.3, use 1.1.1.

- Wisp works on Minecraft 26.4.
- **Baritone** is not out for 26.4 yet. Its page and its switch come back when it is.
- **Packets:** the new packet `add_entity_motion` is in the list.
- **Flight alerts:** `PULL UP` and `STALL` work together. When you are about to hit the ground, you see the one that gets you out best, until
  the danger is over. `STALL` is as large as `PULL UP`, and always means the same: look nearly level.
- **Elytra display:** it fades earlier while you land, from 20 blocks above the ground, and the flight alerts fade with it.

## 1.1.1

For Minecraft 26.3 on Fabric. Your settings stay.

- **ESP:** name and distance have a switch per category, next to those for boxes and tracers, and also work without a box. They get smaller further away.
- **ESP:** a crossed-out eye marks players and mobs that are invisible.
- **Block markers:** every marker gets a random color, never the same twice in a row.
- **Menu:** in a small window, the search no longer covers `Reset settings`.

## 1.1.0

For Minecraft 26.3 on Fabric. Your settings from 1.0.0 stay.

### New

- **Crash protection** hides excessive entities and skips excessive particles to prevent your game from crashing. It alerts
  you when there is too much, or when memory runs low.
- **A slider from height to speed** for the elytra flight directors, with five steps. It replaces the two modes Height and Speed.
  Move it in the menu, or with Shift + scroll in the air.
- **Flight alerts:** `PULL UP` and `TURN AWAY` before you crash, and `STALL` when you look up without the speed for it.
- **A firework icon** beside the instruction is crossed out when a firework would slow you down.
- **Server page:** TPS, ping, players, software and more about the server you are on, and the plugins and mods that give themselves away.
- **Client page:** FPS, memory, entities and particles of your own game.
- **Chat lock** prevents you from accidentally sending chat messages, unless you click on them.

### Better

- **ESP** (called "Entity boxes" before) has more categories, tracers for each of them, and boxes that open into corners when a
  hostile mob can notice you.
- **Block markers:** Shift + middle click marks a block, without typing `/wisp mark`. A marker shows the distance and goes away by itself.
- **Elytra display:** it fades while you land, for a clear view, and Glide shows only the ribbon, without an instruction.
- Alerts about the server count the seconds with one decimal.
- The menu groups the features, one button expands or collapses all of them, and every page has a title.
- `Reset settings` resets a page, and `Reset Wisp` resets all of Wisp. Your safelist and saved packets stay.
- The names, descriptions and messages in the whole mod are clearer.
- Messages in chat have a new `[Wisp]` in front.
- Wisp has an icon, for Mod Menu.

### Changed commands

- A command without a value shows the current one, and no longer toggles it: `/wisp esp` says `ESP: true`.
- Changing something shows the old and the new value: `ESP: true -> false`.
- New: `/wisp elytra`, `/wisp server`, `/wisp protection` and `/wisp chatlock`.

| Before | Now |
|---|---|
| `/wisp esp walls` | `/wisp esp through_walls` |
| `/wisp mark walls` | `/wisp mark through_walls` |
| `/wisp packets delay out`, `in` | `/wisp packets delay sent`, `received` |
| `/wisp packets discard` | `/wisp packets drop held` |
| `/wisp packets tail` | `/wisp packets recent` |

## 1.0.0

First release.
