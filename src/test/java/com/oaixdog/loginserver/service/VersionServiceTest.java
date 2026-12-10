package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.entity.GameVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Saving versions, and adding, removing and publishing patches. What clients get is in LoginServiceTest. */
class VersionServiceTest {

    private final FakeLogin fake = new FakeLogin();
    private final VersionService service = fake.versionService;

    @BeforeEach
    void setUp() {
        service.saveGameVersion("douyin", "1.1.0", "1.1.0", "1.2.0");
    }

    private GameVersion version() {
        return service.getGameVersion("douyin");
    }

    @Test
    void publishRaisesResourceVersionAndMarksPatch() {
        long id = fake.addPatch("1.1.0", "1.1.1");
        assertEquals("1.1.0", version().getResourceVersion());
        service.publishPatch(id);
        assertEquals("1.1.1", version().getResourceVersion());
        assertEquals("1.1.0", version().getClientVersion());
        assertEquals("1.2.0", version().getReviewClientVersion());
        assertTrue(fake.patches.getFirst().isPublished());
        assertThrows(IllegalArgumentException.class, () -> service.publishPatch(id));
        assertThrows(IllegalArgumentException.class, () -> service.removePatch(id));
    }

    @Test
    void publishRequiresCurrentClientAndHigherResource() {
        long otherClient = fake.addPatch("1.3.0", "1.3.1");
        long sameResource = fake.addPatch("1.1.0", "1.1.0");
        assertThrows(IllegalArgumentException.class, () -> service.publishPatch(otherClient));
        assertThrows(IllegalArgumentException.class, () -> service.publishPatch(sameResource));
        assertThrows(IllegalArgumentException.class, () -> service.publishPatch(99));
        assertEquals("1.1.0", version().getResourceVersion());
    }

    @Test
    void failedPublishKeepsOldVersion() {
        long id = fake.addPatch("1.1.0", "1.1.1");
        fake.databaseDown = true;
        assertThrows(IllegalStateException.class, () -> service.publishPatch(id));
        assertEquals("1.1.0", version().getResourceVersion());
        assertFalse(fake.patches.getFirst().isPublished());
    }

    @Test
    void addChecksFieldsAndDuplicates() {
        fake.addPatch("1.1.0", "1.1.1");
        assertThrows(IllegalArgumentException.class, () -> fake.addPatch("1.1.0", "1.1.1"));
        assertThrows(IllegalArgumentException.class, () -> fake.addPatch("1.1.0", "1.1"));
        assertThrows(IllegalArgumentException.class, () -> service.addPatch("douyin", "1.1.0", "1.1.2", "ftp://x/a.pck", "a".repeat(64), 1));
        assertThrows(IllegalArgumentException.class, () -> service.addPatch("douyin", "1.1.0", "1.1.2", "https://x/a.pck", "A".repeat(64), 1));
        assertThrows(IllegalArgumentException.class, () -> service.addPatch("douyin", "1.1.0", "1.1.2", "https://x/a.pck", "a".repeat(64), 0));
        service.removePatch(1);
        assertTrue(fake.patches.isEmpty());
    }

    @Test
    void resourceVersionCannotBeRaisedByHandWithoutPublishedPatch() {
        assertThrows(IllegalArgumentException.class, () -> service.saveGameVersion("douyin", "1.1.0", "1.1.1", ""));
        long id = fake.addPatch("1.1.0", "1.1.1");
        assertThrows(IllegalArgumentException.class, () -> service.saveGameVersion("douyin", "1.1.0", "1.1.1", ""));
        service.publishPatch(id);
        service.saveGameVersion("douyin", "1.1.0", "1.1.0", "");
        service.saveGameVersion("douyin", "1.1.0", "1.1.1", "");
        // A new full package may come with any resource version.
        service.saveGameVersion("douyin", "1.3.0", "1.3.5", "");
        assertEquals("1.3.5", version().getResourceVersion());
    }
}
