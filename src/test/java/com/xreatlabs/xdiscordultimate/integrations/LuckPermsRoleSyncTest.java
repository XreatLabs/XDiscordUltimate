package com.xreatlabs.xdiscordultimate.integrations;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LuckPermsRoleSyncTest {

    @Test
    void rolesMatchByIdOrName() {
        Map<String, String> mappings = Map.of("vip", "VIP", "mod", "123456789012345678", "admin", "Admin");
        assertEquals(Set.of("vip", "mod"), LuckPermsRoleSync.groupsFor(mappings, Set.of("vip", "123456789012345678", "moderator")));
        assertEquals(Set.of(), LuckPermsRoleSync.groupsFor(mappings, Set.of()));
    }
}
