# Announcements

Sends announcements to players and to Discord: by hand with `/announce`, every few minutes, or at set times. In Minecraft they appear on a boss bar, in chat, as a title or above the hotbar.

## Configuration

Keys under `features.announcements`:

| Key | Default | Description |
| --- | --- | --- |
| `enabled` | `false` | Enables the module. |
| `default-channel` | `"announcements"` | Discord channel used for announcements. |
| `send-to-discord` | `false` | When true, announcements are posted to Discord as embeds. |
| `allowed-roles` | `admin`, `moderator`, `staff` | Discord roles (ID or name) that can send announcements, besides `adminIDs`. `[]` allows only `adminIDs`. |
| `display` | `["bossbar"]` | Where players see them: `bossbar`, `chat`, `title`, `actionbar`. |
| `title-fade-in`, `title-stay`, `title-fade-out` | `10`, `100`, `20` | Ticks, used by `title`. |
| `prefix` | `"&6[&eAnnouncement&6] &f"` | In front of announcements in chat. |
| `sound` | `"ENTITY_EXPERIENCE_ORB_PICKUP"` | Sound name, or a key such as `minecraft:block.bell.use`. `""` for none. |
| `timezone` | `""` | Timezone of `times`, for example `Europe/Berlin`. Empty uses the one of the server. |
| `discord-color` | `"#FFD700"` | Default embed color. |
| `boss-bar.enabled` | `true` | Show each announcement on a boss bar for its duration. |
| `boss-bar.seconds` | `10` | Seconds before the boss bar fades away. |
| `boss-bar.color` | `"BLUE"` | Boss bar color: `BLUE`, `GREEN`, `PINK`, `PURPLE`, `RED`, `WHITE`, `YELLOW`. |
| `boss-bar.style` | `"SOLID"` | Boss bar style: `SOLID`, `SEGMENTED_6`, `SEGMENTED_10`, `SEGMENTED_12`, `SEGMENTED_20`. |
| `boss-bar.shimmer` | `true` | Move the text between two colors. Turn it off to keep the colors of the text. |
| `boss-bar.shimmer-colors` | orange, yellow | The two colors. |
| `scheduled` | `{}` | Map of recurring announcements. |

Each entry under `scheduled.<id>`:

| Key | Default | Description |
| --- | --- | --- |
| `title` | `""` | Announcement title. |
| `messages` | list | Lines broadcast to players. |
| `order` | `all` | `all` sends every message at once, `rotate` one after the other, `random` any one. |
| `interval` | `300` | Seconds between repeats. `0` when `times` is set. |
| `times` | unset | Times of the day: `"18:00"`, `"sat 18:00"`, `"mon, wed 18:00"`, `"weekdays 9:00"`, `"weekend 15:00"`. |
| `channel` | unset | Discord channel for this announcement. |
| `sound`, `boss-bar-color` | unset | Replace the defaults. |
| `enabled` | `true` | Toggle this announcement. |
| `permission` | unset | Only players with this permission receive it. |
| `minecraft` | `true` | Send in-game. |
| `discord` | `true` | Send to Discord. |
| `discord-color` | `"#FFD700"` | Embed color for Discord posts. |

When the clocks change, a time in the hour that happens twice is sent once, and a time in the hour that is left out is sent right after the change.

```yaml
scheduled:
  vote:
    title: "&aVote for us"
    order: "rotate"
    interval: 1800
    messages:
      - "Every vote helps: https://example.com/vote"
      - "Vote today and get a diamond!"
  event:
    title: "&6Event tonight"
    messages: ["The event starts in one hour"]
    times: ["fri 18:00", "weekend 15:00"]
```

## Commands

Discord:
- `/announcement list` - show configured announcements.
- `/announcement send <message> [title]` - send a custom announcement.
- `/announcement test` - send a test announcement.
- Text equivalents: `!announcement list`, `!announcement send <message>`.

Sender must be in `adminIDs` or hold an allowed role. They are set with `allowed-roles`.

In-game:
- `/announce <message>` - broadcast an announcement. Permission: `xdiscord.announce`.

## Permissions

- `xdiscord.announce` - use `/announce`.

## Notes

- Schedule timers start when the module enables; entries with `enabled: false` are skipped.
- A time that is not understood is reported in the console.
- An entry with the id `welcome` is also shown to each player who joins.
- Override the embed style with `messages.embeds.announcement`.
- Colors accept hex values such as `#FFD700`.
