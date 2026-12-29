package com.xreatlabs.xdiscordultimate.integrations;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.database.LinkCache;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.UserSnowflake;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRoleAddEvent;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.event.EventSubscription;
import net.luckperms.api.event.user.UserDataRecalculateEvent;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.InheritanceNode;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LuckPermsRoleSyncTest {

    @Test
    void groupsFollowTheIdsOfTheRoles() {
        Map<String, String> roleIds = Map.of("vip", "1", "mod", "2", "admin", "3");
        assertEquals(Set.of("vip", "mod"), LuckPermsRoleSync.groupsFor(roleIds, Set.of("1", "2", "9")));
        assertEquals(Set.of(), LuckPermsRoleSync.groupsFor(roleIds, Set.of()));
    }

    /** Loading a player tells the plugin about the groups from before the change. That must not undo the change. */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void aRoleGivenInDiscordIsNotTakenAwayAgain() throws Exception {
        UUID player = UUID.randomUUID();
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("integrations:\n  luckperms-role-sync:\n    direction: both\n    mappings:\n      vip: VIP\n");
        XDiscordUltimate plugin = mock(XDiscordUltimate.class, RETURNS_DEEP_STUBS);
        LuckPerms luckPerms = mock(LuckPerms.class, RETURNS_DEEP_STUBS);
        when(plugin.getLuckPerms()).thenReturn(luckPerms);
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        LinkCache links = mock(LinkCache.class);
        when(plugin.getDatabaseManager().links()).thenReturn(links);
        when(links.player("42")).thenReturn(player);
        when(links.discordId(player)).thenReturn("42");

        Guild guild = mock(Guild.class, RETURNS_DEEP_STUBS);
        Role role = mock(Role.class);
        when(role.getId()).thenReturn("1");
        when(role.getName()).thenReturn("VIP");
        when(guild.getRolesByName("VIP", true)).thenReturn(List.of(role));
        when(plugin.getDiscordManager().isReady()).thenReturn(true);
        when(plugin.getDiscordManager().getMainGuild()).thenReturn(guild);
        Member member = mock(Member.class, RETURNS_DEEP_STUBS);
        when(member.getId()).thenReturn("42");
        when(member.getGuild()).thenReturn(guild);
        when(member.getRoles()).thenReturn(List.of(role));
        when(guild.getMemberById("42")).thenReturn(member);

        // LuckPerms: the player has no groups until modifyUser is done
        AtomicBoolean vip = new AtomicBoolean();
        InheritanceNode node = mock(InheritanceNode.class);
        when(node.getValue()).thenReturn(true);
        when(node.getGroupName()).thenReturn("vip");
        User user = mock(User.class);
        when(user.getUniqueId()).thenReturn(player);
        when(user.getPrimaryGroup()).thenReturn("default");
        when(user.getNodes(NodeType.INHERITANCE)).thenAnswer(call -> vip.get() ? List.of(node) : List.of());
        UserDataRecalculateEvent recalculated = mock(UserDataRecalculateEvent.class);
        when(recalculated.getUser()).thenReturn(user);
        AtomicReference<Consumer<UserDataRecalculateEvent>> listener = new AtomicReference<>();
        when(luckPerms.getEventBus().subscribe(any(Object.class), eq(UserDataRecalculateEvent.class), any())).thenAnswer(call -> {
            listener.set(call.getArgument(2));
            return mock(EventSubscription.class);
        });
        when(luckPerms.getUserManager().loadUser(player)).thenAnswer(call -> {
            listener.get().accept(recalculated);
            return CompletableFuture.completedFuture(user);
        });
        AtomicInteger changes = new AtomicInteger();
        when(luckPerms.getUserManager().modifyUser(eq(player), any())).thenAnswer(call -> {
            changes.incrementAndGet();
            vip.set(true);
            listener.get().accept(recalculated);
            return CompletableFuture.completedFuture(null);
        });

        LuckPermsRoleSync sync = LuckPermsRoleSync.start(plugin);
        assertNotNull(sync);
        GuildMemberRoleAddEvent event = mock(GuildMemberRoleAddEvent.class);
        when(event.getMember()).thenReturn(member);
        when(event.getRoles()).thenReturn(List.of(role));
        sync.onGuildMemberRoleAdd(event);
        assertEquals(1, changes.get());
        verify(guild, never()).removeRoleFromMember(any(UserSnowflake.class), any());

        // Taking the group away in Minecraft afterwards still takes the role away
        vip.set(false);
        listener.get().accept(recalculated);
        verify(guild).removeRoleFromMember(member, role);
        sync.stop();
    }
}
