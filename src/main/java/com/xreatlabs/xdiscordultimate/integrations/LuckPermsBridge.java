package com.xreatlabs.xdiscordultimate.integrations;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.cacheddata.CachedMetaData;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The only class, besides {@link LuckPermsRoleSync}, that may use LuckPerms types.
 *
 * LuckPerms is optional. When a module uses its classes directly, Java looks for them as soon as
 * the module is created, and without LuckPerms the whole plugin fails to start. Callers must check
 * {@code plugin.isLuckPermsEnabled()} first and pass {@code plugin.getLuckPerms()}.
 */
public final class LuckPermsBridge {

    private LuckPermsBridge() {
    }

    /** Add a player to a group. Works for offline players. */
    public static CompletableFuture<Void> addToGroup(Object luckPerms, UUID player, String group) {
        return ((LuckPerms) luckPerms).getUserManager().modifyUser(player, user -> user.data().add(groupNode(group)));
    }

    /** Remove a player from a group. Works for offline players. */
    public static CompletableFuture<Void> removeFromGroup(Object luckPerms, UUID player, String group) {
        return ((LuckPerms) luckPerms).getUserManager().modifyUser(player, user -> user.data().remove(groupNode(group)));
    }

    /** The prefix and suffix of an online player. Either can be null. */
    public static String[] prefixAndSuffix(Object luckPerms, UUID player) {
        User user = ((LuckPerms) luckPerms).getUserManager().getUser(player);
        if (user == null) {
            return new String[]{null, null};
        }
        CachedMetaData meta = user.getCachedData().getMetaData();
        return new String[]{meta.getPrefix(), meta.getSuffix()};
    }

    private static Node groupNode(String group) {
        return Node.builder("group." + group).build();
    }
}
