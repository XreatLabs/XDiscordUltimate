package com.xreatlabs.xdiscordultimate.utils;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;

import java.util.List;

/** Finds the role that an ID or name in the config means, where the role decides about permissions. */
public final class DiscordRoles {

    private DiscordRoles() {
    }

    /** Whether the text is a Discord ID. Names can also be numbers, but not this long. */
    public static boolean isId(String spec) {
        return spec.matches("\\d{15,19}");
    }

    /**
     * The role with this ID, or the only role with this name. Null when several roles share the name:
     * everybody with Manage Roles could otherwise create one and get what belongs to the real role.
     */
    public static Role find(Guild guild, String spec) {
        String value = spec == null ? "" : spec.trim();
        if (value.isEmpty()) return null;
        if (isId(value)) return guild.getRoleById(value);
        List<Role> roles = guild.getRolesByName(value, true);
        return roles.size() == 1 ? roles.get(0) : null;
    }

    /** Whether several roles have this name, so that {@link #find} cannot choose one. */
    public static boolean isAmbiguous(Guild guild, String spec) {
        return spec != null && !isId(spec.trim()) && guild.getRolesByName(spec.trim(), true).size() > 1;
    }

    /** Whether the member has a role with this ID or name. For names several roles can count, so use it for minor things. */
    public static boolean hasAny(Member member, String spec) {
        String value = spec == null ? "" : spec.trim();
        boolean id = isId(value);
        return member.getRoles().stream()
            .anyMatch(role -> id ? role.getId().equals(value) : role.getName().equalsIgnoreCase(value));
    }

    public static boolean has(Member member, String spec) {
        Role role = find(member.getGuild(), spec);
        return role != null && member.getRoles().contains(role);
    }
}
