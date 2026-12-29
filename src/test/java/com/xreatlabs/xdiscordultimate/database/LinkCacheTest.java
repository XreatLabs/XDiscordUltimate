package com.xreatlabs.xdiscordultimate.database;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LinkCacheTest {

    private final UUID alex = UUID.randomUUID();
    private final UUID steve = UUID.randomUUID();

    @Test
    void anAccountHasOnlyOneLink() {
        LinkCache links = new LinkCache();
        links.link(alex, "1");
        links.link(steve, "1");
        assertNull(links.discordId(alex));
        assertEquals(steve, links.player("1"));
        links.link(steve, "2");
        assertNull(links.player("1"));
        assertEquals("2", links.discordId(steve));
        links.unlink(steve);
        assertEquals(0, links.size());
    }

    @Test
    void oldDataDoesNotOverwriteANewLink() {
        LinkCache links = new LinkCache();
        long before = links.version();
        links.link(alex, "1");
        assertFalse(links.replace(Map.of(), before));
        links.refresh(alex, null, before);
        assertEquals("1", links.discordId(alex));
        links.refresh(alex, "9", links.version());
        assertEquals(alex, links.player("9"));
        assertTrue(links.replace(Map.of(steve, "5"), links.version()));
        assertNull(links.discordId(alex));
    }
}
