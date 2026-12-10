package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.mapper.GameVersionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionServiceTest {

    private static final String URL_A = "https://cdn.example.com/patch/a.pck";
    private static final String URL_B = "https://cdn.example.com/patch/b.pck";
    private static final String SHA_A = "a".repeat(64);
    private static final String SHA_B = "b".repeat(64);

    /** Set to make every DB write fail. */
    private boolean databaseDown;

    private VersionService service;

    @BeforeEach
    void setUp() {
        // An empty table that accepts every write; the service answers from memory.
        GameVersionMapper mapper = (GameVersionMapper) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{GameVersionMapper.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "update", "insert" -> {
                        if (databaseDown) {
                            throw new IllegalStateException("database is down");
                        }
                        yield 1;
                    }
                    default -> null;
                });
        service = new VersionService(mapper);
        save("1.1.0", "1.1.0", "", "", 0);
    }

    private void save(String clientVersion, String resourceVersion, String patchUrl, String patchSha256, long patchSize) {
        service.saveGameVersion("douyin", clientVersion, resourceVersion, "1.2.0", patchUrl, patchSha256, patchSize);
    }

    private void publishPatchA() {
        save("1.1.0", "1.1.1", URL_A, SHA_A, 100);
    }

    private VersionService.VersionCheckResult check(String clientVersion, String resourceVersion) {
        return service.checkVersion("douyin", clientVersion, resourceVersion);
    }

    private static void assertNoUpdate(VersionService.VersionCheckResult result) {
        assertFalse(result.needClientUpdate());
        assertNoPatch(result);
    }

    private static void assertNoPatch(VersionService.VersionCheckResult result) {
        assertFalse(result.needResourceUpdate());
        assertEquals("", result.patchUrl());
        assertEquals("", result.patchSha256());
        assertEquals(0, result.patchSize());
    }

    @Test
    void currentClientNeedsNothing() {
        assertNoUpdate(check("1.1.0", "1.1.0"));
        publishPatchA();
        assertNoUpdate(check("1.1.0", "1.1.1"));
    }

    @Test
    void oldResourceGetsPatch() {
        publishPatchA();
        var result = check("1.1.0", "1.1.0");
        assertFalse(result.needClientUpdate());
        assertTrue(result.needResourceUpdate());
        assertEquals("1.1.1", result.serverResourceVersion());
        assertEquals(URL_A, result.patchUrl());
        assertEquals(SHA_A, result.patchSha256());
        assertEquals(100, result.patchSize());
    }

    @Test
    void oldResourceWithoutPatchNeedsNothing() {
        assertNoUpdate(check("1.1.0", "1.0.0"));
    }

    @Test
    void oldClientNeedsFullPackageOnly() {
        publishPatchA();
        var result = check("1.0.9", "1.0.0");
        assertTrue(result.needClientUpdate());
        assertNoPatch(result);
    }

    @Test
    void reviewBuildNeedsNothing() {
        publishPatchA();
        var result = check("1.2.0", "1.0.0");
        assertTrue(result.review());
        assertNoUpdate(result);
    }

    @Test
    void newerClientGetsNoPatch() {
        publishPatchA();
        var result = check("1.1.5", "1.0.0");
        assertFalse(result.review());
        assertNoUpdate(result);
    }

    @Test
    void higherResourceVersionRequiresNewPatch() {
        assertThrows(IllegalArgumentException.class, () -> save("1.1.0", "1.1.1", "", "", 0));
        publishPatchA();
        assertThrows(IllegalArgumentException.class, () -> save("1.1.0", "1.1.2", "", "", 0));
        assertThrows(IllegalArgumentException.class, () -> save("1.1.0", "1.1.2", URL_A, SHA_A, 100));
        assertThrows(IllegalArgumentException.class, () -> save("1.1.0", "1.1.1", URL_B, SHA_B, 200));
        assertEquals("1.1.1", service.getGameVersion("douyin").getResourceVersion());
        save("1.1.0", "1.1.2", URL_B, SHA_B, 200);
        assertEquals(URL_B, check("1.1.0", "1.1.1").patchUrl());
    }

    @Test
    void savingAgainKeepsPatch() {
        publishPatchA();
        publishPatchA();
        assertTrue(check("1.1.0", "1.1.0").needResourceUpdate());
    }

    @Test
    void withdrawingPatchRequiresLowerResourceVersion() {
        publishPatchA();
        assertThrows(IllegalArgumentException.class, () -> save("1.1.0", "1.1.1", "", "", 0));
        save("1.1.0", "1.1.0", "", "", 0);
        assertNoUpdate(check("1.1.0", "1.0.0"));
    }

    @Test
    void newClientVersionClearsPatch() {
        publishPatchA();
        assertThrows(IllegalArgumentException.class, () -> save("1.3.0", "1.3.1", URL_B, SHA_B, 200));
        save("1.3.0", "1.3.0", URL_A, SHA_A, 100);
        GameVersion saved = service.getGameVersion("douyin");
        assertFalse(saved.hasPatch());
        assertEquals("", saved.getPatchSha256());
        assertEquals(0, saved.getPatchSize());
        assertTrue(check("1.1.0", "1.1.0").needClientUpdate());
        assertNoUpdate(check("1.3.0", "1.0.0"));
    }

    @Test
    void invalidPatchFieldsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> save("1.1.0", "1.1.1", "ftp://x/a.pck", SHA_A, 100));
        assertThrows(IllegalArgumentException.class, () -> save("1.1.0", "1.1.1", URL_A, "A".repeat(64), 100));
        assertThrows(IllegalArgumentException.class, () -> save("1.1.0", "1.1.1", URL_A, SHA_A, 0));
        assertThrows(IllegalArgumentException.class, () -> save("1.1.0", "1.1.1", "", SHA_A, 100));
    }

    @Test
    void failedWriteKeepsOldVersionInMemory() {
        databaseDown = true;
        assertThrows(IllegalStateException.class, this::publishPatchA);
        assertNoUpdate(check("1.1.0", "1.0.0"));
    }

    @Test
    void firstVersionOfPlatform() {
        GameVersionMapper empty = (GameVersionMapper) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{GameVersionMapper.class},
                (proxy, method, args) -> method.getReturnType() == int.class ? 1 : null);
        VersionService fresh = new VersionService(empty);
        assertNull(fresh.getGameVersion("douyin"));
        fresh.saveGameVersion("douyin", "1.0.0", "1.0.0", null, null, null, 0);
        assertFalse(fresh.getGameVersion("douyin").hasPatch());
    }
}
