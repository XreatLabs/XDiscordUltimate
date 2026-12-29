package com.xreatlabs.xdiscordultimate.modules.moderation;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MuteListTest {

    private final UUID timed = UUID.randomUUID();
    private final UUID permanent = UUID.randomUUID();

    @Test
    void timedMutesEndAndPermanentOnesStay() {
        MuteList mutes = new MuteList();
        mutes.mute(timed, 1000);
        mutes.mute(permanent, MuteList.PERMANENT);

        assertTrue(mutes.isMuted(timed, 999));
        assertFalse(mutes.isMuted(timed, 1000));
        assertEquals(List.of(timed), mutes.removeExpired(1000));
        assertEquals(List.of(), mutes.removeExpired(1000));
        assertTrue(mutes.isMuted(permanent, Long.MAX_VALUE));
    }

    @Test
    void survivesSaveAndLoad() throws Exception {
        MuteList mutes = new MuteList();
        mutes.mute(timed, 1000);
        mutes.mute(permanent, MuteList.PERMANENT);

        YamlConfiguration data = new YamlConfiguration();
        data.loadFromString(mutes.save().saveToString());
        MuteList loaded = new MuteList();
        loaded.load(data);

        assertTrue(loaded.isMuted(timed, 999));
        assertFalse(loaded.isMuted(timed, 1001));
        assertTrue(loaded.isMuted(permanent, 1001));
    }

    @Test
    void loadsTheListFormatOfOlderVersions() {
        YamlConfiguration data = new YamlConfiguration();
        data.set("muted", List.of(permanent.toString(), "not-a-uuid"));
        MuteList mutes = new MuteList();
        mutes.load(data);
        assertTrue(mutes.isMuted(permanent, 5));
        assertTrue(mutes.unmute(permanent));
    }

    @Test
    void damagedEntriesDoNotMuteForever() {
        YamlConfiguration data = new YamlConfiguration();
        data.set("mutes." + timed, "soon");
        data.set("mutes." + permanent, -5);
        MuteList mutes = new MuteList();
        mutes.load(data);
        assertFalse(mutes.isMuted(timed, 1));
        assertFalse(mutes.isMuted(permanent, 1));
    }
}
