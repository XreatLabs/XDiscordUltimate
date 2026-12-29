# Moderation

Bridges moderation between Minecraft and Discord: logs punishments, mirrors actions between platforms, and provides the chat filter used by auto-moderation.

## Configuration

Keys under `features.moderation`:

| Key | Default | Description |
| --- | --- | --- |
| `enabled` | `false` | Enables the module. |
| `sync-bans` | `true` | Minecraft bans also ban the linked Discord user; Discord bans are applied to linked Minecraft players. |
| `sync-kicks` | `false` | Post Minecraft kicks to Discord. |
| `sync-mutes` | `false` | Sync mutes: Discord timeouts and the muted role mute the player in Minecraft chat. |
| `muted-role` | `"Muted"` | Role ID (preferred) or name used for permanent mute sync. |
| `log-channel` | `"mod-logs"` | Channel for moderation logs. |
| `auto-moderate` | `true` | Enables the chat filter, spam check and Minecraft command logging. |
| `report-cooldown-minutes` | `5` | Cooldown between `/report` uses. |
| `require-verification-for-reports` | `true` | Only verified players can report. |
| `filter-words` | list | Blocked words. Matches whole words and common endings (`-s`, `-es`, `-ed`, `-er`, `-ers`, `-ing`); `*` matches part of a word (`word*`). Entries starting with `regex:` are regular expressions. |

## Chat filter behavior (auto-moderate)

A message is cancelled when it contains a filter word, six or more repeated letters (for example `aaaaaa`), or is longer than 5 characters and more than 70 percent uppercase. Filtered messages are logged to console, the database, and the Discord moderation channel.

Spam detection also needs `auto-moderate`: a repeated message, or more than 3 messages in a row, each sent within 1.5 seconds of the one before, is cancelled with a warning.

## Command logging

With `auto-moderate` enabled, `/ban`, `/tempban`, `/ban-ip`, `/kick`, `/mute`, `/tempmute`, and `/warn` are detected after they run and posted to the log channel. Tempban and tempmute durations are parsed from the command arguments.

## Commands

- `/report <player> <reason>` - report a player. Alias: `/reportplayer`. Permission: `xdiscord.report` (default true).

## Permissions

- `xdiscord.report` - send reports.

## Notes

- Players with `xdiscord.bypass.filter` skip the filter and the spam check. The node is part of `xdiscord.*`, so operators have it.
- Mutes created by a Discord timeout end when the timeout ends.
- Moderation history and muted players are persisted and reloaded when the module is enabled.
- Discord bans are applied as Minecraft name bans with the reason "Discord Ban Sync".
- Invalid or empty filter-word entries and duplicate punishment handlers are the usual cause of a noisy log channel; verify your list first.
