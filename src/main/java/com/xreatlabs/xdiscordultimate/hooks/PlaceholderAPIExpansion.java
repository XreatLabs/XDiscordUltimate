package com.xreatlabs.xdiscordultimate.hooks;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import net.dv8tion.jda.api.entities.User;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.modules.stats.PlayerStatsModule;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class PlaceholderAPIExpansion extends PlaceholderExpansion {

    private static final long ASK_AGAIN = 10 * 60 * 1000L;

    private final XDiscordUltimate plugin;
    private final Map<String, User> foundUsers = new ConcurrentHashMap<>();
    private final Map<String, Long> lastAsked = new ConcurrentHashMap<>();

    public PlaceholderAPIExpansion(XDiscordUltimate plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "xdiscord";
    }

    @Override
    public @NotNull String getAuthor() {
        return plugin.getDescription().getAuthors().isEmpty() ? "XreaLabs" : plugin.getDescription().getAuthors().get(0);
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(OfflinePlayer player, @NotNull String params) {
        switch (params.toLowerCase()) {
            case "bot_status":
                return getBotStatus();
            case "guild_name":
                return getGuildName();
            case "guild_members":
                return getGuildMemberCount();
            case "guild_online":
                return getGuildOnlineCount();
        }

        if (player == null) {
            return "";
        }

        UUID uuid = player.getUniqueId();

        String lower = params.toLowerCase();
        if (lower.startsWith("stats_")) {
            return getStatPlaceholder(player, lower.substring("stats_".length()));
        }

        switch (lower) {
            case "verified":
                return isVerified(uuid) ? "true" : "false";
            case "linked":
                return isVerified(uuid) ? "Yes" : "No";
            case "discord_name":
                return getDiscordName(uuid);
            case "discord_id":
                return getDiscordId(uuid);
            case "discord_tag":
                return getDiscordTag(uuid);
            case "discord_avatar":
                return getDiscordAvatar(uuid);
            case "has_nitro":
                return hasNitro(uuid) ? "true" : "false";
            case "is_booster":
                return isBooster(uuid) ? "true" : "false";
            default:
                return null;
        }
    }

    private String getStatPlaceholder(OfflinePlayer player, String statId) {
        PlayerStatsModule statsModule = plugin.getModuleManager().getModule(PlayerStatsModule.class);
        if (statsModule == null || !statsModule.isEnabled()) {
            return "";
        }

        String lower = statId.toLowerCase(java.util.Locale.ROOT);

        if (lower.startsWith("top_")) {
            String rest = lower.substring("top_".length());
            boolean nameOnly = rest.endsWith("_name");
            if (nameOnly) {
                rest = rest.substring(0, rest.length() - "_name".length());
            }
            int split = rest.lastIndexOf('_');
            if (split <= 0) return "";
            String stat = rest.substring(0, split).replace('_', '-');
            int position;
            try {
                position = Integer.parseInt(rest.substring(split + 1));
            } catch (NumberFormatException e) {
                return "";
            }
            return statsModule.getTopPlaceholder(stat, position, nameOnly);
        }

        String normalized = lower.replace('_', '-');
        return statsModule.getStatPlaceholder(player, normalized);
    }

    private boolean isVerified(UUID uuid) {
        return plugin.getAdminUtils().getDiscordId(uuid) != null;
    }

    private String getDiscordId(UUID uuid) {
        String discordId = plugin.getAdminUtils().getDiscordId(uuid);
        return discordId != null ? discordId : "N/A";
    }

    /**
     * A Discord user from memory, because placeholders are read on the main thread. A user who is not
     * known yet is asked for in the background, for the next time. Null when not linked or not known.
     */
    private User discordUser(UUID uuid) {
        String discordId = plugin.getAdminUtils().getDiscordId(uuid);
        JDA jda = plugin.getDiscordManager() == null ? null : plugin.getDiscordManager().getJDA();
        if (discordId == null || jda == null) return null;
        User user = jda.getUserById(discordId);
        if (user != null) return user;
        long now = System.currentTimeMillis();
        Long asked = lastAsked.get(discordId);
        if (asked == null || now - asked > ASK_AGAIN) {
            lastAsked.put(discordId, now);
            jda.retrieveUserById(discordId).queue(found -> foundUsers.put(discordId, found), error -> { });
        }
        return foundUsers.get(discordId);
    }

    private String getDiscordName(UUID uuid) {
        User user = discordUser(uuid);
        return user == null ? "Not Linked" : user.getName();
    }

    private String getDiscordTag(UUID uuid) {
        User user = discordUser(uuid);
        if (user == null) return "Not Linked";
        return user.getName() + (user.getDiscriminator().matches("0+") ? "" : "#" + user.getDiscriminator());
    }

    private String getDiscordAvatar(UUID uuid) {
        User user = discordUser(uuid);
        return user == null ? "" : user.getEffectiveAvatarUrl();
    }

    private boolean hasNitro(UUID uuid) {
        String discordId = plugin.getAdminUtils().getDiscordId(uuid);
        Guild guild = plugin.getDiscordManager() == null ? null : plugin.getDiscordManager().getMainGuild();
        Member member = discordId == null || guild == null ? null : guild.getMemberById(discordId);
        return member != null && member.isBoosting();
    }

    private boolean isBooster(UUID uuid) {
        return hasNitro(uuid);
    }

    private String getBotStatus() {
        JDA jda = plugin.getDiscordManager().getJDA();
        if (jda == null) return "Offline";
        return jda.getStatus().name().equals("CONNECTED") ? "Online" : "Offline";
    }

    private String getGuildName() {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        return guild != null ? guild.getName() : "N/A";
    }

    private String getGuildMemberCount() {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        return guild != null ? String.valueOf(guild.getMemberCount()) : "0";
    }

    private String getGuildOnlineCount() {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild == null) return "0";

        try {
            return String.valueOf(guild.getMembers().stream()
                .filter(m -> m.getOnlineStatus().name().equals("ONLINE") ||
                            m.getOnlineStatus().name().equals("IDLE") ||
                            m.getOnlineStatus().name().equals("DO_NOT_DISTURB"))
                .count());
        } catch (Exception e) {
            return "0";
        }
    }
}
