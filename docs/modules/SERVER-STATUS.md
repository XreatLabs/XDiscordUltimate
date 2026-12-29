# Server Status

Keeps a single status embed up to date in a Discord channel: player count, TPS, memory, uptime, version, health, and an online player list.

## Configuration

Keys under `features.server-status`:

| Key | Default | Description |
| --- | --- | --- |
| `enabled` | `false` | Enables the module. |
| `channel-id` | `""` | Discord channel, ID (preferred) or name. Required. |
| `update-interval` | `60` | Seconds between embed updates. |
| `message-id` | `""` | ID of the status message. Written back automatically. |
| `title`, `description`, `footer` | see config.yml | Texts. Can use `%players%`, `%tps%`, `%memory%`, `%uptime%`, `%version%` and `%status%`. |
| `thumbnail` | `""` | Image URL. |
| `color` | `""` | Fixed color; empty follows the TPS. |
| `fields` | all six | Which of `players`, `tps`, `memory`, `uptime`, `version`, `status` to show, in this order. |
| `show-player-list` | `true` | List the players online. |
| `player-graph` | `true` | Graph of the players in the last 24 hours. |
| `show-offline` | `true` | Change the message to "Offline" when the server stops. |

## Behavior

- Starts when the Discord bot becomes ready.
- Runs the first update about one second after startup, then every `update-interval` seconds.
- Edits the existing message when `message-id` resolves; if the message was deleted it posts a new one and saves the new ID to config.
- The embed color follows TPS: green at 18 or above, yellow at 15 or above, red below 15.

Embed fields: Players, TPS, Memory, Uptime, Version, Status, and Online Players (up to 20 names, then "+N more").

## Commands

None. The module only maintains the embed.

## Permissions

None.

## Notes

- The graph is drawn by the plugin itself; the counts are kept in `player-history.csv`. On Java installs without fonts the status is shown without it.
- After a crash the message still shows the last status, because the plugin had no chance to change it.
- Vanished players are not counted or listed.
- To replace the status message, clear `message-id` and reload; the module posts a fresh message.
- TPS is taken from the 1-minute average and capped at 20.0 for display.
- Updates run asynchronously, so keep the interval reasonable on busy servers.
