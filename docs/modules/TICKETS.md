# Tickets

Support ticket system: a panel message in Discord, one private channel per ticket, claiming, priorities, transcripts, and optional ticket types. Players can also open tickets from in-game with `/support`.

## Configuration

Keys under `features.tickets`:

| Key | Default | Description |
| --- | --- | --- |
| `enabled` | `false` | Enables the module. |
| `ticket-category` | `"Support Tickets"` | Category where ticket channels are created. |
| `ticket-panel-channel` | `"create-ticket"` | Channel holding the creation panel. |
| `transcript-channel` | `"ticket-logs"` | Private channel where transcripts are uploaded. Nothing is uploaded when it is also the panel channel. |
| `support-role` | `"Support"` | Role ID (preferred) or name of the staff who manage tickets. One role or a list. |
| `ping-support` | `true` | Ping the support roles in a new ticket. |
| `ping-role` | `""` | More roles to ping. |
| `ping-message` | see config.yml | The message with the pings. `%roles%` and all ticket placeholders. |
| `required-role`, `blocked-role` | `""` | Only members with one of the required roles, and without a blocked role, can open tickets. |
| `default-priority` | `MEDIUM` | Priority of a new ticket. |
| `claim-lock` | `false` | Only the staff member who claimed a ticket can write in it. |
| `max-open-tickets` | `3` | Open tickets allowed per user. |
| `auto-close-hours` | `48` | Close inactive tickets after N hours. `0` disables. |
| `auto-close-warning-enabled` | `true` | Warn before auto-closing. |
| `auto-close-warning-minutes` | `60` | Minutes before closing to send the warning. |
| `player-close` | `true` | Allow creators to close their own tickets. |
| `save-transcript` | `true` | Save and upload transcripts. |
| `close-delete-delay-seconds` | `10` | Delay before deleting a closed channel. `0` keeps it. A closed ticket can be reopened while its channel exists. |
| `creation-cooldown-seconds` | `60` | Cooldown between ticket creations by one user. `0` disables. |
| `close-confirmation` | `true` | Ask before closing with the button, with an option to enter a reason. |
| `in-game-replies` | `true` | Show staff replies in Minecraft to the player who opened the ticket. |
| `feedback-enabled` | `true` | DM a 1-5 rating prompt after closing. |
| `transcript-format` | `text` | `text` or `html`. |
| `channel-name-format` | `"ticket-%id%"` | Ticket channel name. Takes all ticket placeholders. |
| `claimed-channel-name-format`, `closed-channel-name-format` | `""` | Other names for claimed and closed tickets. Discord allows 2 new names in 10 minutes per channel. |
| `closed-category` | `""` | Category for closed tickets, when `close-delete-delay-seconds` is `0`. |
| `channel-topic-format` | topic template | Takes all ticket placeholders. |
| `panel.*` | see config.yml | The panel message: content, title, url, description, color, author, footer, image, thumbnail, timestamp, fields, and button options. |
| `panel.mode` | `buttons` | `buttons` (one per type) or `dropdown` (select menu). Both show up to 25 types. |
| `panel.buttons-per-row` | `5` | 1 to 5. |
| `panel.select-placeholder` | `"Select a ticket type"` | Placeholder for dropdown panels. |
| `welcome.*` | see config.yml | Message posted inside a new ticket. The same parts as the panel, plus `pin`, the information block (`info-title`, `info-text`), the answers (`show-answers`, `answers-title`) and the texts for `%status%`. |
| `buttons.*` | see config.yml | Label, emoji and style of the close, claim, release, reopen and confirm buttons. `close-enabled`, `claim-enabled` and `reopen-enabled` hide them. |
| `buttons.links` | `[]` | Link buttons in every ticket, each with `label`, `url` and `emoji`. |
| `messages.*` | see config.yml | Everything the bot says about tickets in Discord. |
| `menu.*` | see config.yml | Texts of the `/support` menu in Minecraft. |
| `priorities.LOW/MEDIUM/HIGH/URGENT` | see config.yml | Label, emoji, and color per priority. |
| `max-open-tickets-per-type` | unset | Optional per-type limit on top of `max-open-tickets`. |
| `types` | unset | Optional ticket types, one panel entry each. |
| `panels` | unset | Optional multiple panels; see below. |

### Placeholders

Channel names, topics, the welcome message, buttons with links and messages about a ticket take these: `%id%`, `%user%` (mention), `%user_name%`, `%user_id%`, `%user_avatar%`, `%minecraft%`, `%subject%`, `%priority%`, `%priority_emoji%`, `%type%`, `%type_emoji%`, `%status%`, `%claimed_by%`, `%created%`, `%duration%`, `%participants%`, `%description%`, and `%answer_1%` to `%answer_5%` for the answers to the questions.

With PlaceholderAPI installed, its placeholders work in the panel, the welcome message and the `closed` message. In a ticket they show the values of the player who opened it, so `%vault_eco_balance_formatted%` is the balance of that player.

### Messages

Each entry of `messages` has a `title` and a `description`, and can also have `color`, `author`, `author-icon`, `footer`, `footer-icon`, `image`, `thumbnail`, `fields` and `timestamp`. A line whose placeholders are all empty is left out, for example `**Reason:** %reason%` when nobody gave a reason.

```yaml
messages:
  claimed:
    title: "Hello!"
    description: "%claimed_by% takes care of ticket #%id% now."
    color: "#28A745"
```

### Emojis

Normal emojis and emojis of your server work everywhere. Write the ones of your server as `<:name:id>`. You get that text by sending `\:name:` in Discord.

### Ticket types

Each entry under `types` takes the same base keys as before (`label`, `emoji`, `style`, `subject`, `category`, `support-role`, `channel-name-format`, `gui-material`, `welcome-title`, `welcome-description`, `color`) plus:

| Key | Description |
| --- | --- |
| `description` | Option text shown under the type in a dropdown panel. |
| `ping-role` | Extra roles pinged when a ticket of this type opens (name or ID, one or a list). |
| `transcript-channel` | Transcript upload channel override for this type (name or ID). |
| `auto-close-hours` | Auto-close override in hours; `0` uses the global value. |
| `questions` | Up to 5 questions asked in a popup before the ticket is created; answers are added to the welcome embed. |
| `welcome` | A section with the same parts as `welcome` above, such as `image` or `fields`. |
| `ping-message`, `required-role`, `blocked-role`, `default-priority`, `max-open-tickets`, `creation-cooldown-seconds`, `close-delete-delay-seconds`, `channel-topic-format`, `claimed-channel-name-format`, `closed-channel-name-format`, `closed-category` | Like the settings above, for this type only. |

A question is a text, or a section:

| Key | Default | Description |
| --- | --- | --- |
| `question` | | The question. |
| `label` | number and question | Short name above the text box (45 characters). |
| `placeholder` | the question | Gray text in the empty text box. |
| `required` | `false` | Whether it must be answered. |
| `style` | `paragraph` | `short` for one line or `paragraph`. |
| `min-length`, `max-length` | `0`, `500` | Length of the answer (at most 1000). |

### Multiple panels

When `panels` is set, each entry posts its own panel message. It takes `channel`, `types` (a subset of the configured type ids) and everything the `panel` section has. Unset keys fall back to the `panel` section. Panel message ids are stored per panel in `tickets.yml`.

## Commands

In-game:
- `/support` (alias `/ticket`) - opens the ticket GUI. Requires the tickets feature and a verified player. Permission: `xdiscord.support` (default true). The questions of the ticket type are asked in chat.
- `/support reply [number] <message>` - answers a ticket. The number is only needed with more than one open ticket.
- `/support list` - shows your open tickets.

Discord:
- `/ticket create [subject] [priority]`
- `/ticket close [reason]`, `/ticket info`, `/ticket priority <level>`
- `/ticket unclaim` - hands a claimed ticket back to the team
- `/ticket reopen` - opens the closed ticket in this channel again; the Reopen button does the same
- `/ticket stats [days]` - tickets, rating and first reply time per staff member (support staff only)
- `/ticket adduser <user>`, `/ticket removeuser <user>`
- `/ticket edit title|description|priority|addbutton|removebutton` (only support staff can change buttons)
- `/ticket panel [id]` - reposts one panel from `panels` or all of them. Requires Manage Server.

## Notes

- Open tickets are persisted to `tickets.yml`.
- `claim-lock` needs the Manage Roles permission for the bot, and `welcome.pin` needs Manage Messages.
- A panel is sent once. After a restart or reload the same message is edited. When its ID is lost, the bot looks for the panel in the last 100 messages of the channel, uses it again and deletes extra copies that older versions left behind. A new panel is only sent when there is none, or when it moves to another channel.
- If `tickets.yml` loses an open ticket, the module rebuilds it from the tickets database at startup and then when a ticket command is used in that channel.
- Override embed styling with `messages.embeds.ticket-panel`, `ticket-welcome`, and `ticket-closed`.
- Without `types` the panel shows a single default button.
- Transcripts contain up to 2,000 messages, read from Discord when the ticket closes.
- Replies sent while the player is offline are counted and announced on the next join.
- Transcripts are written to the plugin's `transcripts` folder and uploaded when `save-transcript` is true.
