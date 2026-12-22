# FakeTabPlayers

Packet-based fake players for the TAB list, server list and chat on Paper 26.3, with an optional
embedded GGUF model that runs inside the server JVM.

## Requirements

| What | Why |
|---|---|
| Paper 26.3 on **Java 25** | Paper 26.x needs Java 25. The plugin's own bytecode is Java 21. |
| [PacketEvents](https://modrinth.com/plugin/packetevents) 2.15.1 | Required. |
| LuckPerms, PlaceholderAPI, Vault | Optional. |
| About 1 GB spare RAM | Only for the local model. |
| `libgomp` | Needed by llama.cpp on Linux; many container images lack it. Install `libgomp1`, or put `libgomp.so.1` in `plugins/FakeTabPlayers/lib/` and restart. |

## Build

```
./gradlew build      # needs JDK 25; output: build/libs/FakeTabPlayers-1.0.0.jar
./gradlew test -PaiDataDir=/some/dir   # also downloads and runs the real model
```

Add `--enable-native-access=ALL-UNNAMED` to the server's Java flags to silence the native access
warning when the local model loads.

## AI backends

`ai.mode: AUTO` uses the cloud API when `ai.cloud.api-key` is set (for Ollama, set any value),
otherwise the local model, otherwise the built-in contextual engine. The contextual engine also
covers the time while the model downloads and any reply a model gets wrong.

The default 0.5B model is small: replies are short and often a bit random. A 1B model such as
`Llama-3.2-1B-Instruct-Q4_K_M.gguf` (set `ai.local.model-file` and `download-url`) or a cloud API
reads better. Chat waves, welcomes and reactions always use the contextual engine.

`ai.local.threads` is what limits CPU use. The inference thread is created with minimum priority,
but Linux JVMs normally ignore Java thread priorities, so leave at least one core for the server.

## Honesty about bots

A fake player never claims to be human. Asked whether it is a bot, AI or real, it says it is a bot
(lines under `chat.honest-bot` in `messages.yml`), and model output claiming to be a person is
discarded. Inflated player counts are against the rules of many server list sites; turn off
`server-list.spoof-count` if yours is listed on one.

## Commands (`faketab.admin`, alias `/ft`)

```
gui
autogen <count> [global|pvp|casual]      add <name> [group] [ping]     remove <name>    clear
toggle <name>                            batch-toggle <online|offline|all>
autoscale <target|off>                   schedule <status|toggle|trigger|peak|chill|auto>
ai <status|mode|download|test <prompt>>  wave [gg|welcome|hype|f]      simulate <death|advancement|duel|pay>
say <name> <message>                     dm <fake> <real> <message>    chatnow [name]
setskin | randomskin | setping | setgroup | setpersona | setmood | info | list | stats | reload
```

`batch-toggle all` flips every fake player. Manual connects and disconnects are respected for
`schedule.manual-hold-minutes`; `schedule trigger` clears those holds.

## Placeholders

| Placeholder | Value |
|---|---|
| `%faketab_online%` | fake players online |
| `%faketab_total%` | real + fake |
| `%faketab_real%` | real players |
| `%faketab_target%` | current fake target |
| `%faketab_schedule%` | schedule phase, or `off` |
| `%faketab_ai_mode%` | backend in use: `CLOUD`, `LOCAL`, `CONTEXTUAL` |

## Behaviour to know about

- `/pay` to a fake player is refused by default so nobody loses money. Set
  `economy.pay-withdraws-money: true` to take it from the sender.
- Fake players exist only as TAB entries: they cannot be seen, hit or teleported to, and `/list`
  does not include them.
- A real player joining with a fake player's name replaces that fake profile.
- Edit `players.yml`, then run `/faketab reload` within a few seconds, or edit it while the server is
  stopped; the running plugin rewrites it when profiles change.
- PacketEvents is GPL-3.0. Check what that means for you before distributing this plugin.
