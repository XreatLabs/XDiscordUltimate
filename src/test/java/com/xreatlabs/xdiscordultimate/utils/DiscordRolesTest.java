package com.xreatlabs.xdiscordultimate.utils;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DiscordRolesTest {

    private static final String ID = "123456789012345678";
    private final Guild guild = mock(Guild.class);

    private Role role(String id, String name) {
        Role role = mock(Role.class);
        when(role.getId()).thenReturn(id);
        when(role.getName()).thenReturn(name);
        return role;
    }

    private Member member(Role... roles) {
        Member member = mock(Member.class);
        when(member.getGuild()).thenReturn(guild);
        when(member.getRoles()).thenReturn(List.of(roles));
        return member;
    }

    @Test
    void anIdNeverMatchesTheNameOfAnotherRole() {
        Role real = role(ID, "Admin");
        Role fake = role("2", ID);
        when(guild.getRoleById(ID)).thenReturn(real);
        when(guild.getRolesByName(ID, true)).thenReturn(List.of(fake));
        assertTrue(DiscordRoles.has(member(real), ID));
        assertFalse(DiscordRoles.has(member(fake), ID));
        assertFalse(DiscordRoles.hasAny(member(fake), ID));
    }

    @Test
    void aSecondRoleWithTheSameNameGivesNothing() {
        Role real = role("1", "Admin");
        Role copy = role("2", "admin");
        when(guild.getRolesByName("Admin", true)).thenReturn(List.of(real));
        assertTrue(DiscordRoles.has(member(real), "Admin"));
        when(guild.getRolesByName("Admin", true)).thenReturn(List.of(real, copy));
        assertFalse(DiscordRoles.has(member(copy), "Admin"));
        assertTrue(DiscordRoles.isAmbiguous(guild, "Admin"));
        assertNull(DiscordRoles.find(guild, ""));
    }
}
