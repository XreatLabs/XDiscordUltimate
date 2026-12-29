package com.xreatlabs.xdiscordultimate.integrations;

import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import net.dv8tion.jda.api.requests.ErrorResponse;
import net.dv8tion.jda.api.exceptions.PermissionException;
import net.dv8tion.jda.api.exceptions.ErrorHandler;
import com.xreatlabs.xdiscordultimate.utils.DiscordRoles;
import com.xreatlabs.xdiscordultimate.database.LinkCache;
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
    /** Players whose groups are being changed to match Discord, with the number of running changes. */
    private final Map<UUID, Integer> pending = new ConcurrentHashMap<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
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
                .subscribe(plugin, UserDataRecalculateEvent.class, event -> sync.groupsChanged(event.getUser()));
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
            // An account that was linked to another one in the meantime follows the new link
            LinkCache links = plugin.getDatabaseManager().links();
            Member member = links.player(event.getDiscordId()) == null ? member(event.getDiscordId()) : null;
            // Roles that came from Minecraft ranks belong to the link
            if (toDiscord && member != null) applyRoles(member, Set.of());
            if (!toDiscord && links.discordId(event.getPlayerUuid()) == null) applyGroups(event.getPlayerUuid(), mappings.keySet(), Set.of());
        }
    }

    private void syncPlayer(UUID player) {
        String discordId = plugin.getDatabaseManager().links().discordId(player);
        if (discordId == null) return;
        if (toDiscord) {
            luckPerms.getUserManager().loadUser(player).thenAccept(this::syncToDiscord);
        } else {
            Guild guild = guild();
            if (guild == null) return;
            Member cached = guild.getMemberById(discordId);
            if (cached != null) {
                applyAllGroups(player, guild, cached.getRoles());
                return;
            }
            guild.retrieveMemberById(discordId).queue(member -> applyAllGroups(player, guild, member.getRoles()),
                new ErrorHandler(error -> plugin.getLogger().warning("Role sync: could not read the roles of Discord user "
                    + discordId + ": " + error.getMessage()))
                    .handle(ErrorResponse.UNKNOWN_MEMBER, left -> applyAllGroups(player, guild, List.of())));
        }
    }

    private void applyAllGroups(UUID player, Guild guild, Collection<Role> roles) {
        Map<String, String> roleIds = roleIds(guild);
        applyGroups(player, roleIds.keySet(), groupsFor(roleIds, ids(roles)));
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
        if (toMinecraft && player != null && isMainGuild(event.getGuild())) applyAllGroups(player, event.getGuild(), List.of());
    }

    private void rolesChanged(Member member, List<Role> changed) {
        if (!toMinecraft || !isMainGuild(member.getGuild())) return;
        UUID player = plugin.getDatabaseManager().links().player(member.getId());
        // Only look at the changed roles: others may still be on their way from Minecraft to Discord
        Map<String, String> roleIds = roleIds(member.getGuild());
        Set<String> affected = groupsFor(roleIds, ids(changed));
        if (player == null || affected.isEmpty()) return;
        applyGroups(player, affected, groupsFor(roleIds, ids(member.getRoles())));
    }

    // ---- Minecraft to Discord ----

    private void groupsChanged(User user) {
        // Loading a player also ends here, with the groups from before the change that came from Discord
        if (!pending.containsKey(user.getUniqueId())) syncToDiscord(user);
    }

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
            Role role = role(member.getGuild(), spec);
            if (role == null) return;
            mapped.add(role);
            if (groups.contains(group)) wanted.add(role);
        });
        for (Role role : mapped) {
            boolean has = member.getRoles().contains(role);
            if (wanted.contains(role) == has) continue;
            String action = has ? "removed " + role.getName() + " from " : "gave " + role.getName() + " to ";
            try {
                (has ? member.getGuild().removeRoleFromMember(member, role) : member.getGuild().addRoleToMember(member, role))
                    .queue(success -> plugin.getLogger().info("Role sync: " + action + member.getUser().getName()),
                        error -> roleFailed(role, member, error));
            } catch (PermissionException e) { // One role above the bot must not stop the others
                roleFailed(role, member, e);
            }
        }
    }

    private void roleFailed(Role role, Member member, Throwable error) {
        plugin.getLogger().warning("Role sync: could not change " + role.getName() + " for " + member.getUser().getName()
            + ": " + error.getMessage() + ". The bot needs Manage Roles, and its own role has to be above this one.");
    }

    // ---- Discord to Minecraft ----

    private void applyGroups(UUID player, Set<String> affected, Set<String> wanted) {
        pending.merge(player, 1, Integer::sum);
        luckPerms.getUserManager().loadUser(player).thenCompose(user -> {
            List<CompletableFuture<Void>> changes = new ArrayList<>();
            Set<String> current = new HashSet<>();
            for (InheritanceNode node : user.getNodes(NodeType.INHERITANCE)) {
                if (node.getValue()) current.add(node.getGroupName().toLowerCase(Locale.ROOT));
            }
            for (String group : affected) {
                // Everyone is in the default group
                if (group.equals(DEFAULT_GROUP) || wanted.contains(group) == current.contains(group)) continue;
                boolean add = wanted.contains(group);
                changes.add((add ? LuckPermsBridge.addToGroup(luckPerms, player, group)
                    : LuckPermsBridge.removeFromGroup(luckPerms, player, group))
                    .whenComplete((done, failure) -> {
                        String action = add ? "add " + player + " to group " + group : "remove " + player + " from group " + group;
                        if (failure == null) plugin.getLogger().info("Role sync: " + action);
                        else plugin.getLogger().warning("Role sync: could not " + action + ": " + failure.getMessage());
                    }));
            }
            return CompletableFuture.allOf(changes.toArray(new CompletableFuture[0])).thenApply(done -> !changes.isEmpty());
        }).whenComplete((changed, failure) -> {
            boolean last = pending.compute(player, (key, count) -> count == null || count <= 1 ? null : count - 1) == null;
            if (failure != null) {
                plugin.getLogger().warning("Role sync: could not change the groups of " + player + ": " + failure.getMessage());
            } else if (last && changed && toDiscord) {
                // Changes made in Minecraft in the meantime were skipped
                luckPerms.getUserManager().loadUser(player).thenAccept(this::syncToDiscord);
            }
        });
    }

    private static Set<String> ids(Collection<Role> roles) {
        Set<String> ids = new HashSet<>();
        for (Role role : roles) ids.add(role.getId());
        return ids;
    }

    /** The groups with the ID of their role. Groups without a usable role are left out and never changed. */
    private Map<String, String> roleIds(Guild guild) {
        Map<String, String> ids = new HashMap<>();
        mappings.forEach((group, spec) -> {
            Role role = role(guild, spec);
            if (role != null) ids.put(group, role.getId());
        });
        return ids;
    }

    static Set<String> groupsFor(Map<String, String> roleIds, Set<String> memberRoleIds) {
        Set<String> groups = new HashSet<>();
        roleIds.forEach((group, role) -> {
            if (memberRoleIds.contains(role)) groups.add(group);
        });
        return groups;
    }

    // ---- Discord lookups ----

    private boolean isMainGuild(Guild guild) {
        return guild.equals(plugin.getDiscordManager().getMainGuild());
    }

    private Guild guild() {
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) return null;
        return plugin.getDiscordManager().getMainGuild();
    }

    private Member member(String discordId) {
        Guild guild = guild();
        return guild == null ? null : guild.getMemberById(discordId);
    }

    private Role role(Guild guild, String spec) {
        Role role = DiscordRoles.find(guild, spec);
        if (role == null && warned.add(spec)) {
            plugin.getLogger().warning("Role sync: " + (DiscordRoles.isAmbiguous(guild, spec)
                ? "several Discord roles are named '" + spec + "'. Use the ID of the right one."
                : "the Discord role '" + spec + "' does not exist.") + " Its group is not synced.");
        }
        return role;
    }
}
