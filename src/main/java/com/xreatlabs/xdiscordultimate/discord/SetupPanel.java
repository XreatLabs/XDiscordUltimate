package com.xreatlabs.xdiscordultimate.discord;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.modules.Module;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.IMentionable;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.EntitySelectInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.GenericComponentInteractionCreateEvent;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.components.ActionRow;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.interactions.components.selections.EntitySelectMenu;
import net.dv8tion.jda.api.interactions.components.selections.StringSelectMenu;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The /setup command in Discord: turn modules on and pick their channels and roles from menus.
 *
 * Discord administrators can use it. Everything that gives access to the Minecraft console is only
 * shown to people in adminIDs, because running a Discord server does not mean owning the Minecraft
 * server.
 */
public class SetupPanel extends ListenerAdapter {

    private static final String PREFIX = "xdu-setup:";
    private static final Set<String> CONSOLE_MODULES = Set.of("bot-console", "server-control");

    private enum Kind { CHANNEL, CATEGORY, VOICE, ROLE }

    private enum Setting {
        CHAT("Chat channel", "chat-bridge", Kind.CHANNEL, "features.chat-bridge.chat-channel-id", "discord.channels.chat"),
        EVENTS("Join, leave and death messages", "chat-bridge", Kind.CHANNEL, "discord.channels.events"),
        LOGS("Server log", "server-logging", Kind.CHANNEL, "features.server-logging.logs-channel-id", "discord.channels.logs"),
        WELCOME("Welcome messages in Discord", null, Kind.CHANNEL, "discord.channels.welcome"),
        VERIFIED("Role for linked players", "verification", Kind.ROLE, "features.verification.verified-role"),
        TICKET_PANEL("Ticket panel", "tickets", Kind.CHANNEL, "features.tickets.ticket-panel-channel", "discord.channels.tickets"),
        TICKET_CATEGORY("Category for new tickets", "tickets", Kind.CATEGORY, "features.tickets.ticket-category"),
        TICKET_TRANSCRIPTS("Ticket transcripts", "tickets", Kind.CHANNEL, "features.tickets.transcript-channel"),
        TICKET_ROLE("Ticket support role", "tickets", Kind.ROLE, "features.tickets.support-role"),
        MOD_LOG("Moderation log", "moderation", Kind.CHANNEL, "features.moderation.log-channel", "discord.channels.moderation"),
        MUTED("Muted role", "moderation", Kind.ROLE, "features.moderation.muted-role"),
        ALERTS("Admin alerts", "admin-alerts", Kind.CHANNEL, "features.admin-alerts.alert-channel"),
        ANNOUNCEMENTS("Announcements", "announcements", Kind.CHANNEL, "features.announcements.default-channel"),
        STATUS("Live server status", "server-status", Kind.CHANNEL, "features.server-status.channel-id"),
        LEADERBOARD("Leaderboard", "leaderboard", Kind.CHANNEL, "features.leaderboard.channel-id"),
        WHITELIST("Whitelist requests", "whitelist", Kind.CHANNEL, "features.whitelist.whitelist-channel"),
        WHITELIST_ROLE("Role that answers whitelist requests", "whitelist", Kind.ROLE, "features.whitelist.support-role"),
        VOICE_HUB("Voice channel that creates rooms", "voice-channels", Kind.VOICE, "features.voice-channels.hub-channel-id"),
        VOICE_STATUS("Voice channel that shows the player count", "voice-channels", Kind.VOICE, "features.voice-channels.status-channel-id"),
        BOOSTER("Extra booster role", "booster-perks", Kind.ROLE, "features.booster-perks.booster-role-id"),
        CONSOLE("Console channel", "bot-console", Kind.CHANNEL, "features.bot-console.console-channel");

        final String label;
        final String module;
        final Kind kind;
        final String[] paths;

        Setting(String label, String module, Kind kind, String... paths) {
            this.label = label;
            this.module = module;
            this.kind = kind;
            this.paths = paths;
        }
    }

    private final XDiscordUltimate plugin;

    public SetupPanel(XDiscordUltimate plugin) {
        this.plugin = plugin;
    }

    public static SlashCommandData command() {
        return Commands.slash("setup", "Set up XDiscordUltimate: modules, channels and roles")
            .setGuildOnly(true)
            .setDefaultPermissions(DefaultMemberPermissions.enabledFor(Permission.ADMINISTRATOR));
    }

    @Override
    public void onSlashCommandInteraction(SlashCommandInteractionEvent event) {
        if (!event.getName().equals("setup")) return;
        if (!allowed(event.getGuild(), event.getMember())) {
            event.reply("Only administrators of this Discord server can use this.").setEphemeral(true).queue();
            return;
        }
        event.replyEmbeds(overview(event.getUser().getId(), null).build())
            .setComponents(home(event.getUser().getId())).setEphemeral(true).queue();
    }

    @Override
    public void onStringSelectInteraction(StringSelectInteractionEvent event) {
        if (!mine(event)) return;
        String userId = event.getUser().getId();
        if (event.getComponentId().equals(PREFIX + "modules")) {
            event.deferEdit().queue();
            List<String> wanted = event.getValues();
            apply(event.getHook(), userId, "Modules saved.", () -> {
                for (String module : visibleModules(userId).keySet()) {
                    plugin.getConfig().set("features." + module + ".enabled", wanted.contains(module));
                }
            });
        } else if (event.getComponentId().equals(PREFIX + "pick")) {
            Setting setting = setting(event.getValues().get(0), userId);
            if (setting != null) showPicker(event, setting);
        }
    }

    @Override
    public void onEntitySelectInteraction(EntitySelectInteractionEvent event) {
        if (!mine(event)) return;
        String userId = event.getUser().getId();
        Setting setting = setting(event.getComponentId().substring(PREFIX.length()), userId);
        if (setting == null || event.getValues().isEmpty()) return;

        IMentionable chosen = event.getValues().get(0);
        String problem = findProblem(event.getGuild(), setting, chosen);
        event.deferEdit().queue();
        apply(event.getHook(), userId, setting.label + ": " + name(setting, chosen) + (problem == null ? "" : "\n⚠️ " + problem), () -> {
            for (String path : setting.paths) plugin.getConfig().set(path, chosen.getId());
            // The live message has to be posted again in the new channel
            if (setting == Setting.STATUS) plugin.getConfig().set("features.server-status.message-id", "");
            if (setting == Setting.LEADERBOARD) plugin.getConfig().set("features.leaderboard.message-id", "");
        });
    }

    @Override
    public void onButtonInteraction(ButtonInteractionEvent event) {
        if (!mine(event)) return;
        String userId = event.getUser().getId();
        String action = event.getComponentId().substring(PREFIX.length());
        if (action.startsWith("enable:")) {
            String module = action.substring("enable:".length());
            if (!visibleModules(userId).containsKey(module)) return;
            event.deferEdit().queue();
            apply(event.getHook(), userId, moduleName(module) + " is on.",
                () -> plugin.getConfig().set("features." + module + ".enabled", true));
        } else {
            event.editMessageEmbeds(overview(userId, null).build()).setComponents(home(userId)).queue();
        }
    }

    // ---- What is shown ----

    private EmbedBuilder overview(String userId, String message) {
        Map<String, Module> modules = visibleModules(userId);
        List<String> on = new ArrayList<>();
        List<String> off = new ArrayList<>();
        modules.forEach((key, module) -> (module.isEnabled() ? on : off).add(module.getName()));

        EmbedBuilder embed = EmbedUtils.infoEmbed("XDiscordUltimate Setup",
            message != null ? message : "Pick the modules you want, then their channels and roles.");
        embed.addField("Modules that are on", on.isEmpty() ? "None" : String.join(", ", on), false);
        if (!off.isEmpty()) embed.addField("Modules that are off", String.join(", ", off), false);

        StringBuilder missing = new StringBuilder();
        for (Setting setting : settings(userId)) {
            if (setting.module == null || !modules.containsKey(setting.module) || !modules.get(setting.module).isEnabled()) continue;
            if (!isSet(setting)) missing.append("• ").append(setting.label).append('\n');
        }
        if (missing.length() > 0) embed.addField("Not found in this server yet", missing.toString(), false);
        return embed;
    }

    private List<ActionRow> home(String userId) {
        Map<String, Module> modules = visibleModules(userId);
        StringSelectMenu.Builder moduleMenu = StringSelectMenu.create(PREFIX + "modules")
            .setPlaceholder("Turn modules on or off")
            .setRequiredRange(0, modules.size());
        List<String> enabled = new ArrayList<>();
        modules.forEach((key, module) -> {
            moduleMenu.addOption(module.getName(), key, shorten(module.getDescription()));
            if (plugin.getConfigManager().isFeatureEnabled(key)) enabled.add(key);
        });
        moduleMenu.setDefaultValues(enabled);

        StringSelectMenu.Builder settingMenu = StringSelectMenu.create(PREFIX + "pick")
            .setPlaceholder("Choose a channel or role");
        for (Setting setting : settings(userId)) {
            settingMenu.addOption(setting.label, setting.name(), shorten("Now: " + currentName(setting)));
        }
        return Arrays.asList(ActionRow.of(moduleMenu.build()), ActionRow.of(settingMenu.build()));
    }

    private void showPicker(StringSelectInteractionEvent event, Setting setting) {
        EntitySelectMenu.Builder menu = EntitySelectMenu.create(PREFIX + setting.name(),
                setting.kind == Kind.ROLE ? EntitySelectMenu.SelectTarget.ROLE : EntitySelectMenu.SelectTarget.CHANNEL)
            .setPlaceholder("Search or pick from the list");
        if (setting.kind == Kind.CHANNEL) menu.setChannelTypes(ChannelType.TEXT);
        if (setting.kind == Kind.CATEGORY) menu.setChannelTypes(ChannelType.CATEGORY);
        if (setting.kind == Kind.VOICE) menu.setChannelTypes(ChannelType.VOICE);

        List<Button> buttons = new ArrayList<>();
        buttons.add(Button.secondary(PREFIX + "back", "Back"));
        String note = "";
        if (setting.module != null && !plugin.getConfigManager().isFeatureEnabled(setting.module)) {
            note = "\n\nThe module **" + moduleName(setting.module) + "** is off, so this has no effect yet.";
            buttons.add(Button.success(PREFIX + "enable:" + setting.module, "Turn on " + moduleName(setting.module)));
        }
        event.editMessageEmbeds(EmbedUtils.infoEmbed(setting.label, "Now: " + currentName(setting) + note).build())
            .setComponents(ActionRow.of(menu.build()), ActionRow.of(buttons)).queue();
    }

    // ---- Saving ----

    private void apply(InteractionHook hook, String userId, String done, Runnable change) {
        SchedulerCompat.runTask(plugin, () -> {
            String message = done;
            try {
                if (plugin.isConfigBroken()) throw new IllegalStateException("config.yml contains a mistake. Look in the console.");
                change.run();
                plugin.saveConfig();
                plugin.reload();
                plugin.getLogger().info("Setup in Discord by " + userId + ": " + done.split("\n")[0]);
            } catch (Exception e) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "Could not save the setup", e);
                message = "This could not be saved: " + e.getMessage();
            }
            hook.editOriginalEmbeds(overview(userId, message).build()).setComponents(home(userId)).queue();
        });
    }

    /** What the bot lacks to use the chosen channel or role, or null when all is fine. */
    private static String findProblem(Guild guild, Setting setting, IMentionable chosen) {
        Member self = guild.getSelfMember();
        if (chosen instanceof Role) {
            Role role = (Role) chosen;
            boolean assigned = setting == Setting.VERIFIED || setting == Setting.MUTED;
            if (role.isPublicRole()) return "Everyone has this role. Pick another one.";
            if (!assigned) return null;
            if (!self.hasPermission(Permission.MANAGE_ROLES)) return "The bot needs the Manage Roles permission to give this role.";
            if (role.isManaged()) return "This role belongs to an integration, so the bot cannot give it.";
            if (!self.canInteract(role)) return "The bot cannot give this role. Move the bot's own role above it in Server Settings.";
            return null;
        }
        if (!(chosen instanceof GuildChannel)) return null;
        EnumSet<Permission> needed = setting.kind == Kind.CHANNEL
            ? EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_EMBED_LINKS)
            : EnumSet.of(Permission.VIEW_CHANNEL, Permission.MANAGE_CHANNEL);
        if (setting == Setting.CHAT) needed.add(Permission.MANAGE_WEBHOOKS);
        List<String> missing = new ArrayList<>();
        for (Permission permission : needed) {
            if (!self.hasPermission((GuildChannel) chosen, permission)) missing.add(permission.getName());
        }
        return missing.isEmpty() ? null : "The bot needs these permissions there: " + String.join(", ", missing);
    }

    // ---- Access ----

    private boolean mine(GenericComponentInteractionCreateEvent event) {
        if (!event.getComponentId().startsWith(PREFIX)) return false;
        if (allowed(event.getGuild(), event.getMember())) return true;
        event.reply("Only administrators of this Discord server can use this.").setEphemeral(true).queue();
        return false;
    }

    private boolean allowed(Guild guild, Member member) {
        return guild != null && member != null && guild.equals(plugin.getDiscordManager().getMainGuild())
            && member.hasPermission(Permission.ADMINISTRATOR);
    }

    private boolean mayUseConsole(String userId) {
        return plugin.getAdminUtils().isTrustedAdmin(userId);
    }

    private Map<String, Module> visibleModules(String userId) {
        Map<String, Module> modules = new TreeMap<>(plugin.getModuleManager().getModules());
        if (!mayUseConsole(userId)) modules.keySet().removeAll(CONSOLE_MODULES);
        return modules;
    }

    private List<Setting> settings(String userId) {
        List<Setting> settings = new ArrayList<>(Arrays.asList(Setting.values()));
        if (!mayUseConsole(userId)) settings.remove(Setting.CONSOLE);
        return settings;
    }

    private Setting setting(String name, String userId) {
        return settings(userId).stream().filter(setting -> setting.name().equals(name)).findFirst().orElse(null);
    }

    // ---- Names ----

    private String moduleName(String key) {
        Module module = plugin.getModuleManager().getModule(key);
        return module == null ? key : module.getName();
    }

    private boolean isSet(Setting setting) {
        return find(setting) != null;
    }

    private String currentName(Setting setting) {
        String found = find(setting);
        if (found != null) return found;
        String value = plugin.getConfig().getString(setting.paths[0], "");
        return value == null || value.isEmpty() ? "not set" : value + " (does not exist)";
    }

    private String find(Setting setting) {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        String value = plugin.getConfig().getString(setting.paths[0], "");
        if (guild == null || value == null || value.trim().isEmpty()) return null;
        String wanted = value.trim();
        if (setting.kind == Kind.ROLE) {
            return guild.getRoles().stream().filter(role -> matches(role.getId(), role.getName(), wanted))
                .map(role -> "@" + role.getName()).findFirst().orElse(null);
        }
        return guild.getChannels().stream()
            .filter(channel -> setting.kind == Kind.CATEGORY ? channel instanceof Category
                : channel.getType() == (setting.kind == Kind.VOICE ? ChannelType.VOICE : ChannelType.TEXT))
            .filter(channel -> matches(channel.getId(), channel.getName(), wanted))
            .map(channel -> "#" + channel.getName()).findFirst().orElse(null);
    }

    private static boolean matches(String id, String name, String wanted) {
        return id.equals(wanted) || name.equalsIgnoreCase(wanted);
    }

    private static String name(Setting setting, IMentionable chosen) {
        return setting.kind == Kind.CATEGORY ? "**" + ((GuildChannel) chosen).getName() + "**" : chosen.getAsMention();
    }

    private static String shorten(String text) {
        return text.length() > 100 ? text.substring(0, 97) + "..." : text;
    }
}
