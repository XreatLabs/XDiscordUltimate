# Admin Alerts

Sends security and performance alerts as Discord embeds so staff can react to suspicious activity and resource problems.

## Configuration

Keys under `features.admin-alerts`:

| Key | Default | Description |
| --- | --- | --- |
| `enabled` | `false` | Enables the module. |
| `alert-channel` | `"admin-alerts"` | Channel name or ID where alerts are posted. |
| `tps-threshold` | `15.0` | Alert when the 1-minute TPS drops below this value. |
| `ram-threshold` | `90` | Alert when memory usage exceeds this percentage. |
| `dm-alerts` | `true` | Also send every alert as a direct message to the `adminIDs`. |
| `cooldown-minutes` | `10` | Minutes before the same alert about the same player or problem is sent again. The next one says how many were skipped. |
| `check-interval` | `30` | Seconds between checks of TPS and memory. |
| `alerts.*` | `true` | Turn single alerts off: `low-tps`, `high-memory`, `operator-joins`, `ip-change`, `multiple-accounts`, `commands`, `blocks`. |
| `watched-commands` | see config.yml | Commands that send an alert. |
| `watched-blocks` | see config.yml | Blocks that send an alert when placed or broken. |

## Alerts sent

- A player with OP joins the server.
- A player joins from a different IP than their previous session.
- Multiple accounts join from the same IP.
- Commands from `watched-commands` run by players or the console.
- Blocks from `watched-blocks` placed or broken.
- TPS below `tps-threshold`, or memory above `ram-threshold` in three checks in a row.

## Commands

None. Alerts are pushed automatically.

## Permissions

None. Visibility is controlled by who can see `alert-channel`.

## Notes

- The alert channel can be a name or a numeric ID; alerts are skipped when the channel cannot be resolved.
- IP addresses are never shown in alerts, also not the ones in commands such as `/ban-ip`. Passwords and private messages are hidden too.
- When the server does not report its TPS, no low-TPS alerts are sent.
