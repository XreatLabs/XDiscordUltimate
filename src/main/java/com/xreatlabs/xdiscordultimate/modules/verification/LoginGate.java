package com.xreatlabs.xdiscordultimate.modules.verification;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Turns players away at login when they are not linked, or lack a Discord role. New players get a
 * code on the disconnect screen that they enter in Discord with /link.
 */
class LoginGate implements Listener {

    private final XDiscordUltimate plugin;
    private final LoginCodes codes;

    private volatile boolean requireLink;
    private volatile String requiredRole = "";
    private volatile boolean allowWhenOffline;
    private volatile List<String> bypass = List.of();

    LoginGate(XDiscordUltimate plugin, LoginCodes codes) {
        this.plugin = plugin;
        this.codes = codes;
    }

    void configure(ConfigurationSection config) {
        requireLink = config.getBoolean("require-link-to-join", false);
        requiredRole = config.getString("required-role", "").trim();
        allowWhenOffline = config.getBoolean("allow-when-discord-offline", false);
        bypass = config.getStringList("bypass-players");
        if (isActive() && !Bukkit.getOnlineMode()) {
            plugin.getLogger().warning("This server runs in offline mode. If no proxy in online mode is in front of it, anybody can"
                + " join with the name of a player who is not linked yet and link that name to their own Discord account.");
        }
    }

    boolean isActive() {
        return requireLink || !requiredRole.isEmpty();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED || !isActive()) return;
        String refusal = check(event.getUniqueId(), event.getName());
        if (refusal != null) event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, refusal);
    }

    /** The message for a player who may not join, or null when they may. Runs on the login thread. */
    private String check(UUID player, String name) {
        if (mayBypass(player, name)) return null;
        boolean online = plugin.getDiscordManager() != null && plugin.getDiscordManager().isReady();
        if (!online && allowWhenOffline) return null;

        String discordId;
        try {
            discordId = plugin.getDatabaseManager().refreshLink(player);
        } catch (Exception e) {
            plugin.getLogger().warning("Could not read the link of " + name + ", using the last known one: " + e.getMessage());
            discordId = plugin.getDatabaseManager().links().discordId(player);
        }

        if (discordId == null) {
            if (!online) return message("login-discord-offline", Map.of());
            String code = codes.forPlayer(player, name);
            if (code == null) return message("login-try-later", Map.of());
            return message("login-link-required", Map.of("%code%", code,
                "%minutes%", String.valueOf(codes.minutes()), "%invite%", invite()));
        }
        if (requiredRole.isEmpty()) return null;
        if (!online) return message("login-discord-offline", Map.of());
        return checkRole(discordId);
    }

    private String checkRole(String discordId) {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild == null) return message("login-discord-offline", Map.of());
        Member member = guild.getMemberById(discordId);
        if (member == null) {
            try {
                member = guild.retrieveMemberById(discordId).complete();
            } catch (net.dv8tion.jda.api.exceptions.ErrorResponseException e) {
                boolean left = e.getErrorResponse() == net.dv8tion.jda.api.requests.ErrorResponse.UNKNOWN_MEMBER
                    || e.getErrorResponse() == net.dv8tion.jda.api.requests.ErrorResponse.UNKNOWN_USER;
                return left ? message("login-not-in-discord", Map.of("%invite%", invite()))
                    : message("login-discord-offline", Map.of());
            }
        }
        boolean hasRole = com.xreatlabs.xdiscordultimate.utils.DiscordRoles.hasAny(member, requiredRole);
        return hasRole ? null : message("login-role-required", Map.of("%role%", roleName(guild), "%invite%", invite()));
    }

    private String roleName(Guild guild) {
        net.dv8tion.jda.api.entities.Role role = requiredRole.matches("\\d+") ? guild.getRoleById(requiredRole) : null;
        return role != null ? role.getName() : requiredRole;
    }

    private boolean mayBypass(UUID player, String name) {
        for (String entry : bypass) {
            if (entry.equalsIgnoreCase(name) || entry.equalsIgnoreCase(player.toString())) return true;
        }
        return Bukkit.getOperators().stream().anyMatch(op -> player.equals(op.getUniqueId()));
    }

    private String invite() {
        return plugin.getConfig().getString("discord.invite-url", "");
    }

    private String message(String key, Map<String, String> placeholders) {
        return plugin.getMessageManager().getMessage("verification." + key, placeholders);
    }

    /** Codes shown on the disconnect screen. A player keeps the same code until it expires. */
    static final class LoginCodes {
        private static final int LIMIT = 5000;

        private final Map<String, Entry> byCode = new java.util.HashMap<>();
        private final Map<UUID, Entry> byPlayer = new java.util.HashMap<>();
        private final Supplier<String> generator;
        private final java.util.function.LongSupplier clock;
        private volatile int minutes = 5;

        LoginCodes(Supplier<String> generator, java.util.function.LongSupplier clock) {
            this.generator = generator;
            this.clock = clock;
        }

        void setMinutes(int minutes) {
            this.minutes = Math.max(1, minutes);
        }

        int minutes() {
            return minutes;
        }

        /** Null when too many people are waiting, so a bot attack cannot fill the memory. */
        synchronized String forPlayer(UUID player, String name) {
            removeExpired();
            Entry entry = byPlayer.get(player);
            if (entry == null) {
                if (byCode.size() >= LIMIT) return null;
                String code;
                do {
                    code = generator.get();
                } while (byCode.containsKey(code));
                entry = new Entry(player, name, code);
                byCode.put(code, entry);
                byPlayer.put(player, entry);
            }
            entry.expires = clock.getAsLong() + minutes * 60_000L;
            return entry.code;
        }

        /** Use up a code. Null when it does not exist or has expired. */
        synchronized Entry take(String code) {
            removeExpired();
            Entry entry = byCode.remove(code.trim().toUpperCase(java.util.Locale.ROOT));
            if (entry != null) byPlayer.remove(entry.player);
            return entry;
        }

        private void removeExpired() {
            long now = clock.getAsLong();
            byCode.values().removeIf(entry -> entry.expires <= now);
            byPlayer.values().removeIf(entry -> entry.expires <= now);
        }

        static final class Entry {
            final UUID player;
            final String name;
            final String code;
            private long expires;

            Entry(UUID player, String name, String code) {
                this.player = player;
                this.name = name;
                this.code = code;
            }
        }
    }
}
