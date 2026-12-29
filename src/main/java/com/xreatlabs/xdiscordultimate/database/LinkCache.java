package com.xreatlabs.xdiscordultimate.database;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * All linked accounts in memory, so that checks on the server thread never wait for the database.
 */
public final class LinkCache {

    private Map<UUID, String> discordByPlayer = new HashMap<>();
    private Map<String, UUID> playerByDiscord = new HashMap<>();
    private long changes;

    /** Pass this to {@link #replace} to notice changes made while the links were being loaded. */
    public synchronized long version() {
        return changes;
    }

    /** Replace everything with freshly loaded links, unless a link changed in the meantime. */
    synchronized boolean replace(Map<UUID, String> links, long loadedFrom) {
        if (loadedFrom != changes) return false;
        Map<UUID, String> byPlayer = new HashMap<>(links);
        Map<String, UUID> byDiscord = new HashMap<>();
        byPlayer.forEach((player, discord) -> byDiscord.put(discord, player));
        discordByPlayer = byPlayer;
        playerByDiscord = byDiscord;
        return true;
    }

    /** Both accounts can only have one link, so older links of either are dropped. */
    synchronized void link(UUID player, String discordId) {
        changes++;
        String oldDiscord = discordByPlayer.put(player, discordId);
        if (oldDiscord != null) playerByDiscord.remove(oldDiscord);
        UUID oldPlayer = playerByDiscord.put(discordId, player);
        if (oldPlayer != null && !oldPlayer.equals(player)) discordByPlayer.remove(oldPlayer);
    }

    /** Update one player with what the database says, unless a link changed in the meantime. */
    synchronized void refresh(UUID player, String discordId, long loadedFrom) {
        if (loadedFrom != changes) return;
        if (discordId == null) {
            unlink(player);
        } else if (!discordId.equals(discordByPlayer.get(player))) {
            link(player, discordId);
        }
    }

    synchronized void unlink(UUID player) {
        changes++;
        String discordId = discordByPlayer.remove(player);
        if (discordId != null) playerByDiscord.remove(discordId);
    }

    public synchronized String discordId(UUID player) {
        return discordByPlayer.get(player);
    }

    public synchronized UUID player(String discordId) {
        return playerByDiscord.get(discordId);
    }

    public synchronized int size() {
        return discordByPlayer.size();
    }
}
