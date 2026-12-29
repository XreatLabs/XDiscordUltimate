# Player Stats

Tracks per-player statistics, shows them via `/stats` and PlaceholderAPI, and powers leaderboard and rank placeholders.

## Tracked stats

In display order: `kills`, `deaths`, `kd-ratio`, `mob-kills`, `playtime`, `blocks-broken`, `blocks-placed`, `damage-dealt`, `damage-taken`, `distance-walked`, `jumps`, `fish-caught`, `items-crafted`, `advancements`.

Data is recorded in the plugin database as players join, chat, die, and complete advancements.

## Configuration

Keys under `features.player-stats`:

| Key | Default | Description |
| --- | --- | --- |
| `enabled` | `true` | Enables the module. |
| `use-placeholderapi` | `true` | Use PlaceholderAPI in stats texts and for lines with a `placeholder`. |
| `thousands-separator`, `thousands-symbol` | `true`, `","` | Format large numbers. |
| `kd-decimals` | `2` | Decimals for the K/D ratio (clamped to 0-6). |
| `playtime-format` | `"auto"` | `auto`, `clock`, `hours`, `minutes`, or a pattern such as `"{d} days {h} hours {m} min"`. |
| `distance-unit` | `auto` | `auto`, `blocks`, `m`, `km` or `miles`. |
| `empty-value` | `"N/A"` | Shown when there is no value. |
| `hide-empty` | `false` | Leave out lines without a value. |
| `order` | `[]` | Lines to show first. The others follow. |
| `minecraft.show-rank` | `false` | Show the rank in Minecraft too. |
| `minecraft.custom-line` | see config.yml | Text of your own lines, with `%label%` and `%value%`. |
| `minecraft.layout` | `[]` | Write the whole message of `/stats` yourself, see below. |
| `show-rank` | `true` | Append the player rank to values. |
| `rank-format` | `"%value% (#%rank%)"` | Format used when `show-rank` is true. |
| `top-cache-minutes` | `10` | Minutes between leaderboard cache refreshes. |
| `snapshots.auto-reset` | `true` | Reset weekly and monthly snapshots after 7 or 30 days. |
| `weekly-winners.enabled` | `false` | Post who gained the most when the weekly snapshot resets. |
| `weekly-winners.channel` | `""` | Channel ID (preferred) or name. |
| `weekly-winners.stats` | see config.yml | Any stat except `kd-ratio` and `advancements`. |
| `weekly-winners.top` | `3` | Players per stat (1-10). |
| `weekly-winners.title`, `weekly-winners.color` | see config.yml | Title and color of the message. |
| `embed.style` | `fields` | `fields` shows text, `card` a picture with the player's head. |
| `embed.*` | see config.yml | The embed: title, url, description, color, author, footer, thumbnail, image, timestamp, inline-fields, and own `fields`. |
| `embed.show-stats` | `true` | Show the lines as fields. Turn it off to write everything in the description. |
| `lines.<stat>.enabled` | `true` | Toggle a stat line. |
| `lines.<stat>.label` | label with emoji | Label used in-game and as the Discord field name. |
| `tab.enabled` | `false` | Text above and below the player list. |
| `tab.header`, `tab.footer` | see config.yml | Tab text. Takes the same placeholders as a layout, and `%rank%` for the rank in kills. |
| `tab.update-seconds` | `30` | Tab refresh interval (minimum 5). |

A `lines` entry may also be a plain boolean instead of a section.

## Your own lines

Add an entry with any other id to `lines`. Its value comes from PlaceholderAPI or from a statistic of Minecraft:

```yaml
lines:
  balance:
    label: "💰 Balance"
    placeholder: "%vault_eco_balance_formatted%"
    format: "$%value%"
  diamonds:
    label: "💎 Diamonds Mined"
    statistic: MINE_BLOCK
    material: DIAMOND_ORE
  zombies:
    label: "🧟 Zombies Killed"
    statistic: KILL_ENTITY
    entity: ZOMBIE
  time-sneaking:
    label: "Sneaking"
    statistic: SNEAK_TIME
    unit: time
```

| Key | Description |
| --- | --- |
| `placeholder` | A placeholder of PlaceholderAPI. The plugin or expansion behind it must be installed. |
| `statistic` | A [statistic](https://hub.spigotmc.org/javadocs/spigot/org/bukkit/Statistic.html), with a `material` or `entity` if it needs one. |
| `unit` | `number`, `time` (value in ticks) or `distance` (value in centimeters). |
| `format` | Text around the value, with `%value%`. |
| `message` | The line in Minecraft, with `%label%` and `%value%`. |
| `inline`, `rank` | Field in one row with others, and whether the rank is shown. |

These keys also work for the built-in lines, so `kills` can show the kills of another plugin. Lines with a `placeholder` have no rank, no top list and no weekly change, because other plugins often only know the values of players who are online. Many placeholders are also empty for offline players.

Your own lines are shown in Minecraft, in Discord, on the card, in `/stats compare` and as `%xdiscord_stats_<id>%`. Lines with a `statistic` also have ranks, top lists and weekly winners.

## Layout

`minecraft.layout`, the texts of `embed` and the `tab` texts can use `%player%`, `%uuid%`, all placeholders of PlaceholderAPI, and for every line `%<id>%`, `%<id>_label%` and `%<id>_rank%`:

```yaml
minecraft:
  layout:
    - "<gradient:#FFAA00:#FF5555>%player%</gradient> &7%vault_rank%"
    - "&7Kills: &f%kills% &8(#%kills_rank%) &7Deaths: &f%deaths%"
    - "&7Balance: &a%balance%"
```

## Commands

- `/stats [player]` - view stats. Aliases: `/playerstats`, `/pstats`.
- `/xdiscord stats snapshot <weekly|monthly>` - force a snapshot update.
- `/xdiscord stats reset <weekly|monthly>` - reset snapshot values.

Discord: `/stats` slash command.

## Placeholders

With PlaceholderAPI (`%xdiscord_...%`):
- `stats_<stat>` - a single stat value.
- `stats_top_<stat>_<n>` - player name at position n; append `_name` for the name only.
- `stats_weekly_<stat>`, `stats_monthly_<stat>` - change since the last snapshot.
- Also: `verified`, `linked`, `discord_name`, `discord_id`, `discord_tag`, `discord_avatar`, `has_nitro`, `is_booster`, `bot_status`, `guild_name`, `guild_members`, `guild_online`.

## Notes

- Stat ids use hyphens in placeholders, for example `%xdiscord_stats_kd-ratio%`.
- Top placeholders are served from a cache refreshed every `top-cache-minutes`.
- Weekly and monthly values show change since the last snapshot and reset automatically when `snapshots.auto-reset` is true.
- The head on the card comes from minotar.net, like the thumbnail. Without it the card has no head.
- `/xdiscord stats reset weekly` does not post the winners.
- Disabling a line hides it from stats output but does not stop data collection.
