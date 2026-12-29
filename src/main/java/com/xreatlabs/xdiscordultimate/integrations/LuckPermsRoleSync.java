package com.xreatlabs.xdiscordultimate.integrations;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.events.PlayerUnlinkedEvent;
import com.xreatlabs.xdiscordultimate.events.PlayerVerifiedEvent;
import com.xreatlabs.xdiscordultimate.events.XDiscordEventBus;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRemoveEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRoleAddEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRoleRemoveEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.event.EventSubscription;
import net.luckperms.api.event.user.UserDataRecalculateEvent;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps LuckPerms groups and Discord roles the same for linked players, in one or both directions.
 * Only differences are changed, so a change that came from the other side does not travel back.
 */
public final class LuckPermsRoleSync extends ListenerAdapter implements Listener {

    private static final String DEFAULT_GROUP = "default";

    private final XDiscordUltimate plugin;
    private final LuckPerms luckPerms;
    private final Map<String, String> mappings;
    private final boolean toDiscord;
    private final boolean toMinecraft;
    private final LinkListener linkListener = new LinkListener();
    private EventSubscription<UserDataRecalculateEvent> subscription;

    private LuckPermsRoleSync(XDiscordUltimate plugin, LuckPerms luckPerms, Map<String, String> mappings, String direction) {
        this.plugin = plugin;
        this.luckPerms = luckPerms;
        this.mappings = mappings;
        this.toMinecraft = direction.equals("both") || direction.equals("discord-to-minecraft");
        this.toDiscord = !direction.equals("discord-to-minecraft");
    }

    /** Start syncing. The Discord bot must be connected. Returns null when there is nothing to sync. */
    public static LuckPermsRoleSync start(XDiscordUltimate plugin) {
        Object raw = plugin.getLuckPerms();
        if (!(raw instanceof LuckPerms)) {
            plugin.getLogger().info("LuckPerms not available - role sync disabled");
            return null;
        }
        ConfigurationSection config = plugin.getConfig().getConfigurationSection("integrations.luckperms-role-sync");
        ConfigurationSection section = config == null ? null : config.getConfigurationSection("mappings");
        Map<String, String> mappings = new HashMap<>();
        if (section != null) {
            for (String group : section.getKeys(false)) {
                String role = section.getString(group);
                if (role != null && !role.isEmpty()) mappings.put(group.toLowerCase(Locale.ROOT), role);
            }
        }
        if (mappings.isEmpty()) {
            plugin.getLogger().info("LuckPerms role sync enabled but no mappings are configured");
            return null;
        }
        String direction = config.getString("direction", "minecraft-to-discord").toLowerCase(Locale.ROOT);

        LuckPermsRoleSync sync = new LuckPermsRoleSync(plugin, (LuckPerms) raw, mappings, direction);
        try {
            sync.subscription = sync.luckPerms.getEventBus()
                .subscribe(plugin, UserDataRecalculateEvent.class, event -> sync.syncToDiscord(event.getUser()));
        } catch (Throwable e) {
            plugin.getLogger().warning("Could not subscribe to LuckPerms events: " + e.getMessage());
            return null;
        }
        plugin.getServer().getPluginManager().registerEvents(sync, plugin);
        plugin.getDiscordManager().getJDA().addEventListener(sync);
        XDiscordEventBus.register(sync.linkListener);
        plugin.getLogger().info("LuckPerms role sync enabled for " + mappings.size() + " group mapping(s), " + direction);
        return sync;
    }

    public void stop() {
        XDiscordEventBus.unregister(linkListener);
        HandlerList.unregisterAll(this);
        if (plugin.getDiscordManager() != null && plugin.getDiscordManager().getJDA() != null) {
            plugin.getDiscordManager().getJDA().removeEventListener(this);
        }
        try {
            if (subscription != null) subscription.close();
        } catch (Throwable ignored) {
        }
    }

    // ---- When to sync ----

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        syncPlayer(event.getPlayer().getUniqueId());
    }

    private final class LinkListener {
        @SuppressWarnings("unused") // called by XDiscordEventBus
        public void onLink(PlayerVerifiedEvent event) {
            syncPlayer(event.getPlayerUuid());
        }

        @SuppressWarnings("unused") // called by XDiscordEventBus
        public void onUnlink(PlayerUnlinkedEvent event) {
            Member member = member(event.getDiscordId());
            // Roles that came from Minecraft ranks belong to the link
            if (toDiscord && member != null) applyRoles(member, Set.of());
            if (!toDiscord) applyGroups(event.getPlayerUuid(), mappings.keySet(), Set.of());
        }
    }

    private void syncPlayer(UUID player) {
        String discordId = plugin.getDatabaseManager().links().discordId(player);
        if (discordId == null) return;
        if (toDiscord) {
            luckPerms.getUserManager().loadUser(player).thenAccept(this::syncToDiscord);
        } else {
            Member member = member(discordId);
            if (member != null) applyGroups(player, mappings.keySet(), roleKeys(member.getRoles()));
        }
    }

    @Override
    public void onGuildMemberRoleAdd(GuildMemberRoleAddEvent event) {
        rolesChanged(event.getMember(), event.getRoles());
    }

    @Override
    public void onGuildMemberRoleRemove(GuildMemberRoleRemoveEvent event) {
        rolesChanged(event.getMember(), event.getRoles());
    }

    @Override
    public void onGuildMemberRemove(GuildMemberRemoveEvent event) {
        UUID player = plugin.getDatabaseManager().links().player(event.getUser().getId());
        if (toMinecraft && player != null && isMainGuild(event.getGuild())) applyGroups(player, mappings.keySet(), Set.of());
    }

    private void rolesChanged(Member member, List<Role> changed) {
        if (!toMinecraft || !isMainGuild(member.getGuild())) return;
        UUID player = plugin.getDatabaseManager().links().player(member.getId());
        // Only look at the changed roles: others may still be on their way from Minecraft to Discord
        Set<String> affected = groupsFor(mappings, roleKeys(changed));
        if (player == null || affected.isEmpty()) return;
        applyGroups(player, affected, roleKeys(member.getRoles()));
    }

    // ---- Minecraft to Discord ----

    private void syncToDiscord(User user) {
        if (!toDiscord) return;
        String discordId = plugin.getDatabaseManager().links().discordId(user.getUniqueId());
        Member member = discordId == null ? null : member(discordId);
        if (member != null) applyRoles(member, groups(user));
    }

    private static Set<String> groups(User user) {
        Set<String> groups = new HashSet<>();
        groups.add(user.getPrimaryGroup().toLowerCase(Locale.ROOT));
        for (InheritanceNode node : user.getNodes(NodeType.INHERITANCE)) {
            if (node.getValue() && !node.hasExpired()) groups.add(node.getGroupName().toLowerCase(Locale.ROOT));
        }
        return groups;
    }

    private void applyRoles(Member member, Set<String> groups) {
        Set<Role> wanted = new HashSet<>();
        Set<Role> mapped = new HashSet<>();
        mappings.forEach((group, spec) -> {
            Role role = resolveRole(member.getGuild(), spec);
            if (role == null) return;
            mapped.add(role);
            if (groups.contains(group)) wanted.add(role);
        });
        for (Role role : mapped) {
            boolean has = member.getRoles().contains(role);
            if (wanted.contains(role) == has) continue;
            String action = has ? "removed " + role.getName() + " from " : "gave " + role.getName() + " to ";
            (has ? member.getGuild().removeRoleFromMember(member, role) : member.getGuild().addRoleToMember(member, role))
                .queue(success -> plugin.getLogger().info("Role sync: " + action + member.getUser().getName()),
                    error -> plugin.getLogger().warning("Role sync: could not change " + role.getName() + " for "
                        + member.getUser().getName() + ": " + error.getMessage()));
        }
    }

    // ---- Discord to Minecraft ----

    private void applyGroups(UUID player, Set<String> affected, Set<String> roleKeys) {
        Set<String> wanted = groupsFor(mappings, roleKeys);
        luckPerms.getUserManager().loadUser(player).thenAccept(user -> {
            Set<String> current = new HashSet<>();
            for (InheritanceNode node : user.getNodes(NodeType.INHERITANCE)) {
                if (node.getValue()) current.add(node.getGroupName().toLowerCase(Locale.ROOT));
            }
            for (String group : affected) {
                // Everyone is in the default group
                if (group.equals(DEFAULT_GROUP) || wanted.contains(group) == current.contains(group)) continue;
                boolean add = wanted.contains(group);
                (add ? LuckPermsBridge.addToGroup(luckPerms, player, group)
                    : LuckPermsBridge.removeFromGroup(luckPerms, player, group))
                    .whenComplete((done, failure) -> {
                        String action = add ? "add " + player + " to group " + group : "remove " + player + " from group " + group;
                        if (failure == null) plugin.getLogger().info("Role sync: " + action);
                        else plugin.getLogger().warning("Role sync: could not " + action + ": " + failure.getMessage());
                    });
            }
        });
    }

    /** IDs and lower case names of roles, since a mapping can use either. */
    private static Set<String> roleKeys(Collection<Role> roles) {
        Set<String> keys = new HashSet<>();
        for (Role role : roles) {
            keys.add(role.getId());
            keys.add(role.getName().toLowerCase(Locale.ROOT));
        }
        return keys;
    }

    static Set<String> groupsFor(Map<String, String> mappings, Set<String> roleKeys) {
        Set<String> groups = new HashSet<>();
        mappings.forEach((group, role) -> {
            if (roleKeys.contains(role.toLowerCase(Locale.ROOT))) groups.add(group);
        });
        return groups;
    }

    // ---- Discord lookups ----

    private boolean isMainGuild(Guild guild) {
        return guild.equals(plugin.getDiscordManager().getMainGuild());
    }

    private Member member(String discordId) {
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) return null;
        Guild guild = plugin.getDiscordManager().getMainGuild();
        return guild == null ? null : guild.getMemberById(discordId);
    }

    private static Role resolveRole(Guild guild, String spec) {
        if (spec.matches("\\d+")) {
            Role byId = guild.getRoleById(spec);
            if (byId != null) return byId;
        }
        return guild.getRolesByName(spec, true).stream().findFirst().orElse(null);
    }
}
