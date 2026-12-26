# Changelog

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
