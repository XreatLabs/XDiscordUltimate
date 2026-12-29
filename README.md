# XDiscordUltimate

The most comprehensive Discord integration plugin for Minecraft servers. Features modern slash commands, chat bridge, verification system, tickets, moderation, and much more.

![Version](https://img.shields.io/badge/version-1.6.0-blue)
![Minecraft](https://img.shields.io/badge/minecraft-1.16.5+-green)
![Java](https://img.shields.io/badge/java-16+-orange)
![Discord](https://img.shields.io/badge/discord-JDA_5.0-7289da)
![License](https://img.shields.io/badge/license-MIT-purple)

[![Spigot](https://img.shields.io/spiget/version/127923?label=spigot&color=orange)](https://www.spigotmc.org/resources/xdiscordultimate.127923/)
[![Modrinth](https://img.shields.io/modrinth/v/xdiscordultimate?label=modrinth&color=1bd96a)](https://modrinth.com/plugin/xdiscordultimate)
[![bStats](https://img.shields.io/bstats/servers/34781)](https://bstats.org/plugin/bukkit/XDiscordUltimate/34781)

## Download

- [SpigotMC](https://www.spigotmc.org/resources/xdiscordultimate.127923/)
- [Modrinth](https://modrinth.com/plugin/xdiscordultimate)
- [GitHub Releases](https://github.com/XreatLabs/XDiscordUltimate/releases)

## What's New in 1.6.0

**Tickets**

- **One panel** - the panel is sent once and edited after every restart. The bot now remembers its message, finds it again if the ID is lost, and removes the extra panels that older versions left behind.
- **Your own texts** - every message about tickets in Discord can be changed in config.yml, with color, author, image, fields and footer. The panel and the message in a ticket have the same options.
- **Buttons** - choose label, emoji and style, hide the ones you do not need, use emojis of your server, and add link buttons. A panel shows up to 25 ticket types.
- **Ticket types** - several support roles, roles that are required or blocked, and own limits, cooldown, priority, channel names and questions with a minimum length or one line.
- **Claiming and closing** - only the claimer can write (`claim-lock`), other channel names for claimed and closed tickets, and a category for closed ones.
- **PlaceholderAPI** - show the balance or rank of the player in the ticket.

**Stats**

- **PlaceholderAPI lines** - a line can show any placeholder, such as `%vault_eco_balance_formatted%`. They work in Minecraft, in Discord, on the card and in the player list.
- **Minecraft statistics** - add lines such as diamonds mined or zombies killed, with ranks and top lists.
- **Layout** - change the order, write the whole message yourself, and choose units, playtime format and what an empty value shows.

**Messages**

- **Formatting** - bold and other formats work inside gradients, gradients can have more than two colors, closing a tag brings back the color before it, and emojis, Hindi and Thai are no longer broken by gradients.
- **Languages** - English has the same style as the other languages, all languages use the same placeholders, and commands answer in the language of the player.

**Changed:** after a gradient the text goes back to the color before it. Before, the last color of the gradient continued.

## What's New in 1.5.1

Fixes for problems found in a review of 1.4 and 1.5.

**Security**

- **Role sync and server control** - a role given by ID only matches that role. When several Discord roles share a configured name, none of them counts and the console asks for the ID. Before, somebody with Manage Roles could create a role with the same name and get the rank or the server commands.
- **Tickets** - transcripts are no longer uploaded to the channel with the ticket panel, where everybody could read them. The old default used one channel for both. Only support staff can change the buttons of a ticket.
- **Setup** - a bot token with an invisible character is no longer repeated in the error message.
- **Admin alerts** - IP addresses in commands such as `/ban-ip`, passwords and private messages are hidden.
- **Announcements** - a list of allowed roles from before 1.5 works again.
- **Linking to join** - the console warns when the server runs in offline mode, where players can join with any name.

**Fixed**

- **Updating from 1.3** - features that were missing from an old config.yml stay off. 1.4 and 1.5 turned them on.
- **Broken config.yml** - reconnecting the bot no longer turns off all features, and the setup says when it could not save.
- **Role sync** - with `both`, a role given in Discord is no longer taken away at once. A missing role no longer removes the group from players, and one role above the bot no longer stops the others.
- **Linking another account** - the account that was linked before loses its verified group or role.
- **Tickets** - work without the Administrator permission, several panels fit in one channel, long subjects and close reasons work, and open tickets follow changed settings.
- **Announcements** - set times are sent once when the clocks change, one failing announcement does not stop the others, and Discord announcement channels work.
- **Role menus** - a dropdown can be used again right away, and changes no longer undo other role changes.
- **Server status and stats** - work on Java without fonts and without the Attach Files permission. The winners of the week are posted once.
- **Console channel** - `!status`, `!stats`, `!announce` and `!ticket` work there, and long player and plugin lists are cut instead of failing. Vanished players are only shown to admins.
- **Voice channel name** - no longer shows old numbers after many changes.
- **`/discordhelp`** - closing the menu no longer locks the inventory.
- **Lag** - unlinking and the Discord placeholders no longer wait for the database or Discord on the server thread.

**Please check after updating:** if you updated an old server to 1.4 or 1.5, look in config.yml for features you never turned on. If `transcript-channel` and `ticket-panel-channel` are the same, set a private `transcript-channel` and delete the transcripts that were posted.

## What's New in 1.5.0

- **Announcements** - set times such as "fri 18:00", messages in rotation, your own colors, and a choice of boss bar, chat, title or action bar. The `sound` and `prefix` settings work now.
- **Server status** - choose the texts and fields, see a graph of the last 24 hours, and "Offline" after the server stopped.
- **Role menus** - dropdowns, menus where only one role can be picked, and menus for linked players only.
- **Admin alerts** - a switch for every alert, a cooldown instead of repeated messages, and direct messages to the admins. IP addresses are no longer sent to Discord.
- **Stats** - post the winners of the week, and show `/stats` in Discord as a picture.
- **Languages** - all 20 languages have every message, also on servers with older language files.

**Changed:** `dm-alerts` is on by default but did not send direct messages before. Turn it off if you do not want them.

## What's New in 1.4.0

- **Easier setup** - `/xdiscord setup` checks the token and lists your servers and channels. `/setup` in Discord turns features on and picks channels and roles. No restart needed.
- **Settings are updated for you** - new options are added to your existing config.yml, with your values and comments kept.
- **Require linking to join** - unlinked players see a code on the kick screen and enter it in Discord with `/link`. A Discord role can be required too.
- **Role sync in both directions** - all LuckPerms groups instead of only the primary one, and optionally from Discord to Minecraft.
- **Tickets** - read and answer tickets from Minecraft, reopen, unclaim, confirm before closing, and see staff stats. Transcripts are complete after a restart.
- **Chat** - clickable links, details when pointing at a Discord name, `/dreply` to answer Discord messages, and typing shown above the hotbar.
- **Vanish support** - vanished players are hidden from the player list, player counts and join, leave and death messages.
- **Fixed** - dropdown ticket panels opened the wrong ticket type, channels given by ID were ignored by some features, and text like `R&D` from Discord changed the chat color.

**Changed:** `/help` is Minecraft's own command again; use `/discordhelp`. The `/discord` alias of `/verify` is gone, so `/discord` always shows the invite. On new installs only the chat bridge, verification and player stats are on. Existing servers keep the features they have on.

## What's New in 1.3.1

**Security - please update.** Older versions shipped a Discord user ID (`917098673127694428`) in the default `adminIDs`. That account could run console commands on any server that kept the default config. 1.3.1 removes it from your config.yml once, on the first start after updating. If you cannot update right now, delete it from `adminIDs` yourself.

- **Starts without LuckPerms** - 1.3.0 failed to enable on servers that did not have LuckPerms installed.
- **`/whitelist` works again** - the plugin's own command was hiding the Minecraft one. Players now use `/whitelistrequest`.
- **Private commands stay private** - `/login`, `/register`, `/msg` and similar commands are left out of the Discord command log. If you stream the console to Discord, the command name can still appear there, with everything after it hidden. Command logs go only to your logs channel, never to the chat channel.
- **No unwanted pings** - Minecraft chat sent through a webhook can no longer mention `@everyone` or roles.
- **Database fixes** - MySQL and PostgreSQL work, statistics are no longer reset by other updates, and 1.3.0 SQLite databases are upgraded automatically.
- **Economy** - `/pay` cannot lose or duplicate money when a payment fails.
- **Moderation** - mutes expire, offline players can be muted, and the filter no longer blocks words like "glass".
- **Reload** - `/xdiscord reload` applies module settings, including turning modules on and off.
- **Console** - commands run from Discord show their real output, and `/xdiscord setup` works from the server console.
- **Channel IDs** - the whitelist, announcement and bot console channels accept an ID as well as a name.
- **Also fixed** - chat through a webhook when another bot had made one, `/stats` for new players, placeholders inside gradient messages, the verify button, ticket feedback in DMs, welcome DMs, and block and craft statistics.

## What's New in 1.3.0

- **Ticket upgrades** - per-type open limits, creation cooldown, close reasons, 1-5 star feedback DMs, ticket participants, and HTML transcripts.
- **Stats upgrades** - stat ranks, cached top lists, weekly/monthly snapshots, `/stats compare`, and matching PlaceholderAPI placeholders.
- **Discord role menus** - config-driven panels with buttons that toggle member roles.
- **Two-way moderation sync** - Discord timeouts and mute roles now mute Minecraft chat, mutes persist across restarts, and auto-moderation actions are logged to Discord.
- **Minecraft-side polish** - `/support` opens a ticket GUI, ticket links are clickable in chat, and player stats can be shown in the tab list.
- **Integrations** - LuckPerms group to Discord role sync, Vault rewards for verifying, and a configurable Spigot update-checker ID.
- **Scheduler bridge** - scheduling is routed through a `SchedulerCompat` layer. Folia itself is not supported yet.
- **Ops quality of life** - `/xdiscord reload <module>`, `/xdiscord stats snapshot|reset`, startup config validation, tickets.yml backups, and moderation history persistence.

## What's New in 1.2.0

- **`/unlink` command** - players can unlink their Discord account; admins can unlink anyone via `/xdiscord unlink <player>` (removes Discord role, LuckPerms group, and DB link).
- **Hardened verification codes** - `SecureRandom` generation, configurable failed-attempt cooldown + max-attempts lockout, and consistent code expiry (the `code-expiry-minutes` config is now honored exactly).
- **Fixed config/code default mismatches** - `one-time-only`, `kick-after-minutes`, and `verify-cooldown-seconds` now align with `config.yml`.
- **Fixed a `ConcurrentModificationException`** in the message/localization system that could throw on a player's first localized message.
- **Discord nickname re-sync** - linked members' stored Discord name stays fresh when they change their nickname.

## Features

- **Chat Bridge** - Seamless chat sync between Minecraft and Discord
- **Verification System** - Secure account linking with verification codes, self/admin unlink, brute-force lockout, and Discord nickname sync
- **Support Tickets** - Full ticket system with Discord integration
- **Player Stats** - Track and display player statistics
- **Server Status** - Auto-updating status embed in Discord
- **Moderation** - Ban/kick/mute sync, chat filtering, and report system
- **Login Linking** - Optionally let only linked players, or players with a Discord role, join
- **Role Menus** - Button or dropdown panels that let members pick their own roles
- **Admin Console** - Execute server commands from Discord
- **Announcements** - Broadcast to both Discord and Minecraft
- **Booster Perks** - Reward Discord server boosters
- **Admin Alerts** - Server health monitoring
- **Server Logging** - Log all events to Discord

## Quick Start

1. Download the latest release
2. Place in your `plugins` folder
3. Start server to generate config
4. Run `/xdiscord setup` in-game or in the console and follow the steps
5. Run `/setup` in Discord to turn on features and pick their channels and roles

You can also edit `config.yml` yourself:

```yaml
discord:
  bot-token: "YOUR_BOT_TOKEN"
  guild-id: "YOUR_GUILD_ID"
  channels:
    chat: "CHANNEL_ID"
    logs: "CHANNEL_ID"
```

## Building from source

```bash
./gradlew test shadowJar   # release jar:     build/libs/XDiscordUltimate-1.6.0.jar
./gradlew shadowJar -Pdev  # development jar: build/libs/XDiscordUltimate-1.6.0-DEV.jar
```

The `-Pdev` flag appends a `-DEV` suffix to the plugin version so development builds are easy to tell apart from releases. Requires JDK 17 or newer.

## Documentation

### Getting Started

**New to XDiscordUltimate?** Start here:

| Guide | Description |
|-------|-------------|
| [**Getting Started Guide**](docs/GETTING-STARTED.md) | Step-by-step setup from scratch |
| [Installation Guide](docs/INSTALLATION.md) | Quick installation reference |

### Core Documentation

| Document | Description |
|----------|-------------|
| [Installation Guide](docs/INSTALLATION.md) | Complete setup instructions |
| [Configuration Guide](docs/CONFIGURATION.md) | All configuration options |
| [Commands Reference](docs/COMMANDS.md) | All commands and permissions |
| [Features Guide](docs/FEATURES.md) | Detailed feature explanations |
| [Permissions Reference](docs/PERMISSIONS.md) | All permission nodes |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Common issues and solutions |
| [Messages Configuration](docs/MESSAGES.md) | Customize all messages |
| [Developer API](docs/API.md) | API for developers |
| [Database Reference](docs/DATABASE.md) | Database schema and configuration |

### Module Documentation

| Module | Description |
|--------|-------------|
| [Chat Bridge](docs/modules/CHAT-BRIDGE.md) | Minecraft-Discord chat sync |
| [Verification](docs/modules/VERIFICATION.md) | Account linking system |
| [Server Logging](docs/modules/SERVER-LOGGING.md) | Event logging to Discord |
| [Admin Alerts](docs/modules/ADMIN-ALERTS.md) | Server health monitoring |
| [Tickets](docs/modules/TICKETS.md) | Support ticket system |
| [Moderation](docs/modules/MODERATION.md) | Ban/kick/mute sync, filter, reports |
| [Server Control](docs/modules/SERVER-CONTROL.md) | Remote server management |
| [Player Stats](docs/modules/PLAYER-STATS.md) | Statistics tracking |
| [Server Status](docs/modules/SERVER-STATUS.md) | Auto-updating status embed |
| [Booster Perks](docs/modules/BOOSTER-PERKS.md) | Discord booster rewards |
| [Bot Console](docs/modules/BOT-CONSOLE.md) | Discord console access |
| [Announcements](docs/modules/ANNOUNCEMENTS.md) | Cross-platform broadcasts |
| [Module Manager](docs/modules/MODULE-MANAGER.md) | Managing modules |

## Commands

### Player Commands
| Command | Description |
|---------|-------------|
| `/verify <code>` | Link your Discord account |
| `/unlink` | Unlink your Discord account |
| `/support [message]` | Open the ticket menu or create a ticket |
| `/report <player> <reason>` | Report a player |
| `/stats [player]` | View player statistics |
| `/dreply [#number] <message>` | Answer a Discord message |
| `/discordhelp` | Open help menu |

### Admin Commands
| Command | Description |
|---------|-------------|
| `/xdiscord reload [module]` | Reload configuration or a single module |
| `/xdiscord stats <snapshot\|reset> <weekly\|monthly>` | Manage stats snapshots |
| `/xdiscord status` | Show plugin status |
| `/xdiscord modules` | List all modules |
| `/xdiscord unlink <player>` | Unlink a player from Discord |
| `/announce <message>` | Make an announcement |

### Discord Slash Commands
| Command | Description |
|---------|-------------|
| `/setup` | Choose features, channels and roles |
| `/verify` | Get verification code |
| `/status` | Show server status |
| `/players` | List online players |
| `/stats [player]` | View player statistics |
| `/console <command>` | Execute server command |

## Permissions

| Permission | Description | Default |
|------------|-------------|---------|
| `xdiscord.verify` | Use verification | true |
| `xdiscord.unlink` | Unlink own account | true |
| `xdiscord.support` | Create tickets | true |
| `xdiscord.reply` | Answer Discord messages with `/dreply` | true |
| `xdiscord.report` | Report players | true |
| `xdiscord.admin` | Admin commands | op |
| `xdiscord.console` | Console access | false |
| `xdiscord.announce` | Make announcements | op |
| `xdiscord.bypass.verification` | Bypass verification | false |
| `xdiscord.bypass.filter` | Bypass chat filter | false |

## Requirements

- **Minecraft Server**: Spigot/Paper 1.16.5 – 26.x (latest)
- **Java**: 16 or higher (Minecraft 1.18+ requires Java 17+, 1.20.5+ requires 21+, and 26.x requires 25+)
- **Discord Bot**: With MESSAGE_CONTENT intent enabled

### Optional Dependencies
- LuckPerms - For permission groups
- PlaceholderAPI - For placeholders
- Vault - Economy integration (balance commands and verify rewards)

## Configuration Example

```yaml
# Admin Discord IDs
adminIDs:
  - "123456789012345678"

# Enable features
features:
  chat-bridge:
    enabled: true
    chat-channel-id: "1234567890"
    minecraft-to-discord: true
    discord-to-minecraft: true
  
  verification:
    enabled: true
    verified-role: "Verified"
    code-expiry-minutes: 5
  
  server-logging:
    enabled: true
    logs-channel-id: "1234567890"
    log-join-leave: true
    log-commands: true
  
  tickets:
    enabled: true
    auto-close-hours: 48
    save-transcript: true
  
  player-stats:
    enabled: true
  
  server-status:
    enabled: true
    channel-id: "1234567890"
    update-interval: 60
  
  moderation:
    enabled: true
    sync-bans: true
    auto-moderate: true
  
  admin-alerts:
    enabled: true
    tps-threshold: 15.0
    ram-threshold: 90
  
  booster-perks:
    enabled: true
    permission-group: "booster"

# Discord settings
discord:
  bot-token: "YOUR_TOKEN"
  guild-id: "YOUR_GUILD_ID"
  channels:
    chat: ""
    logs: ""
    tickets: ""
    moderation: ""

# Database
database:
  type: "sqlite"
```

## Support

- **Issues**: [GitHub Issues](https://github.com/xreatlabs/XDiscordUltimate/issues)
- **Discord**: [Join our Discord](https://discord.gg/yAgRafG6JD)

## License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

---

Made with ❤️ by XreatLabs
