package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.pojo.GamePlatform;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Version table: client 1.1.0, resource 1.1.0, review client 1.2.0. Server 1 is online, 2 is review, 3 is another online one.
 * Every case asks both /api/version and /api/login, which must agree.
 */
class LoginServiceTest {

    private static final int ONLINE = 1;
    private static final int REVIEW = 2;
    private static final int OTHER = 3;
    private static final String IP = "1.2.3.4";

    private final FakeLogin fake = new FakeLogin();

    @BeforeEach
    void setUp() {
        fake.versionService.saveGameVersion("douyin", "1.1.0", "1.1.0", "1.2.0");
        fake.addServer(ONLINE, GameServer.GROUP_ONLINE);
        fake.addServer(REVIEW, GameServer.GROUP_REVIEW);
        fake.addServer(OTHER, GameServer.GROUP_ONLINE);
    }

    private VersionService.VersionCheckResult check(String clientVersion, String resourceVersion) {
        return fake.loginService.checkVersion("douyin", "", FakeLogin.TOKEN, clientVersion, resourceVersion, IP);
    }

    private void login(String clientVersion, String resourceVersion) {
        fake.loginService.login(GamePlatform.DOUYIN, "", FakeLogin.TOKEN, clientVersion, resourceVersion, IP);
    }

    /** No update, and login enters this server. */
    private void assertEnters(int serverId, String clientVersion, String resourceVersion) {
        var result = check(clientVersion, resourceVersion);
        assertFalse(result.needClientUpdate());
        assertFalse(result.needResourceUpdate());
        assertEquals("", result.patchUrl());
        assertEquals("", result.patchSha256());
        assertEquals(0, result.patchSize());
        fake.redis.clear();
        login(clientVersion, resourceVersion);
        assertEquals(String.valueOf(serverId), fake.redis.get("room:server:100"));
    }

    /** Must install the patch first, login is refused. */
    private void assertNeedsPatch(String patchVersion, String clientVersion, String resourceVersion) {
        var result = check(clientVersion, resourceVersion);
        assertFalse(result.needClientUpdate());
        assertTrue(result.needResourceUpdate());
        assertEquals(patchVersion, result.serverResourceVersion());
        assertEquals(FakeLogin.url(patchVersion), result.patchUrl());
        assertEquals(64, result.patchSha256().length());
        assertEquals(100, result.patchSize());
        assertRefused(clientVersion, resourceVersion);
    }

    private void assertNeedsFullPackage(String clientVersion, String resourceVersion) {
        var result = check(clientVersion, resourceVersion);
        assertTrue(result.needClientUpdate());
        assertFalse(result.needResourceUpdate());
        assertEquals("", result.patchUrl());
        assertRefused(clientVersion, resourceVersion);
    }

    /** Refused before any push task is started or any user is written. */
    private void assertRefused(String clientVersion, String resourceVersion) {
        int tasks = fake.startedTasks;
        int writes = fake.userWrites;
        var exception = assertThrows(BusinessException.class, () -> login(clientVersion, resourceVersion));
        assertEquals(BusinessException.DEFAULT_CODE, exception.getCode());
        assertEquals(tasks, fake.startedTasks);
        assertEquals(writes, fake.userWrites);
    }

    @Test
    void ordinaryAnchor() {
        assertEnters(ONLINE, "1.1.0", "1.1.0");
        // Behind, but no patch exists.
        assertEnters(ONLINE, "1.1.0", "1.0.0");
        assertNeedsFullPackage("1.0.0", "1.0.0");
        long id = fake.addPatch("1.1.0", "1.1.1");
        assertEnters(ONLINE, "1.1.0", "1.1.0");
        fake.versionService.publishPatch(id);
        assertNeedsPatch("1.1.1", "1.1.0", "1.1.0");
        assertEnters(ONLINE, "1.1.0", "1.1.1");
        assertNeedsFullPackage("1.0.0", "1.0.0");
        // The patch is not for this package.
        assertEnters(ONLINE, "1.1.5", "1.0.0");
    }

    /** The three kinds of gray rows, each with a user it matches. */
    private void forEachGrayRow(Runnable test) {
        String[][] rows = {{"ip", IP}, {"user", "1"}, {"server", String.valueOf(OTHER)}};
        for (String[] row : rows) {
            fake.grays.clear();
            fake.patches.clear();
            fake.versionService.saveGameVersion("douyin", "1.1.0", "1.1.0", "1.2.0");
            fake.haveUser("server".equals(row[0]) ? OTHER : null);
            fake.patchGrayService.addGray(row[0], row[1], "");
            test.run();
        }
    }

    @Test
    void grayUserGetsHighestGrayPatchAndStaysOnTheSameServer() {
        forEachGrayRow(() -> {
            int server = fake.user.getServerId() == null ? ONLINE : OTHER;
            assertEnters(server, "1.1.0", "1.1.0");
            assertEnters(server, "1.1.0", "1.0.0");
            fake.addPatch("1.1.0", "1.1.1");
            long id = fake.addPatch("1.1.0", "1.1.10");
            fake.addPatch("1.1.0", "1.1.2");
            fake.addPatch("1.3.0", "1.3.1");
            assertNeedsPatch("1.1.10", "1.1.0", "1.1.0");
            assertNeedsPatch("1.1.10", "1.1.0", "1.1.2");
            assertEnters(server, "1.1.0", "1.1.10");
            assertNeedsFullPackage("1.0.0", "1.0.0");
            fake.versionService.publishPatch(id);
            // 1.1.1 and 1.1.2 are still gray, but below the released version.
            assertNeedsPatch("1.1.10", "1.1.0", "1.1.0");
            assertEnters(server, "1.1.0", "1.1.10");
        });
    }

    @Test
    void othersGetNoGrayPatch() {
        long id = fake.addPatch("1.1.0", "1.1.1");
        // Empty list: not even the user of the review server.
        fake.haveUser(REVIEW);
        assertEnters(REVIEW, "1.1.0", "1.1.0");
        fake.patchGrayService.addGray("ip", "1.2.3.5", "");
        fake.patchGrayService.addGray("user", "2", "");
        fake.patchGrayService.addGray("server", String.valueOf(OTHER), "");
        assertEnters(REVIEW, "1.1.0", "1.1.0");
        fake.haveUser(null);
        assertEnters(ONLINE, "1.1.0", "1.1.0");
        fake.versionService.publishPatch(id);
        assertNeedsPatch("1.1.1", "1.1.0", "1.1.0");
        assertEnters(ONLINE, "1.1.0", "1.1.1");
    }

    @Test
    void reviewBuild() {
        assertEnters(REVIEW, "1.2.0", "1.0.0");
        fake.addPatch("1.2.0", "1.2.1");
        assertEnters(REVIEW, "1.2.0", "1.0.0");
        long id = fake.addPatch("1.1.0", "1.1.1");
        fake.versionService.publishPatch(id);
        assertEnters(REVIEW, "1.2.0", "1.0.0");
        // Review build older than the released package.
        fake.versionService.saveGameVersion("douyin", "1.3.0", "1.2.0", "1.2.0");
        assertEnters(REVIEW, "1.2.0", "1.0.0");
    }

    @Test
    void grayReviewBuildGetsGrayPatchAndStaysOnReviewServer() {
        forEachGrayRow(() -> {
            assertEnters(REVIEW, "1.2.0", "1.0.0");
            fake.addPatch("1.2.0", "1.2.1");
            assertNeedsPatch("1.2.1", "1.2.0", "1.0.0");
            assertEnters(REVIEW, "1.2.0", "1.2.1");
            fake.versionService.saveGameVersion("douyin", "1.3.0", "1.2.0", "1.2.0");
            assertNeedsPatch("1.2.1", "1.2.0", "1.0.0");
        });
    }

    @Test
    void serverChoice() {
        // Review build, then the server set on the user, then online.
        fake.haveUser(OTHER);
        assertEnters(REVIEW, "1.2.0", "1.2.0");
        assertEnters(OTHER, "1.1.0", "1.1.0");
        fake.haveUser(null);
        assertEnters(ONLINE, "1.1.0", "1.1.0");
        assertNull(fake.user.getServerId());
    }

    @Test
    void missingServerOfUserFailsLogin() {
        fake.haveUser(9);
        var exception = assertThrows(BusinessException.class, () -> login("1.1.0", "1.1.0"));
        assertEquals(BusinessException.NO_AVAILABLE_SERVER, exception.getCode());
        assertEquals(0, fake.startedTasks);
        assertTrue(fake.redis.isEmpty());
        assertEnters(REVIEW, "1.2.0", "1.2.0");
    }

    @Test
    void versionCheckAsksDouyinOnlyWhenItMatters() {
        fake.haveUser(OTHER);
        fake.patchGrayService.addGray("server", String.valueOf(OTHER), "");
        check("1.1.0", "1.1.0");
        fake.addPatch("1.1.0", "1.1.1");
        check("1.0.0", "1.0.0");
        fake.patchGrayService.addGray("ip", IP, "");
        assertTrue(check("1.1.0", "1.1.0").needResourceUpdate());
        fake.grays.removeFirst();
        check("1.1.0", "1.1.0");
        fake.grays.clear();
        fake.patchGrayService.addGray("ip", "1.2.3.5", "");
        check("1.1.0", "1.1.0");
        assertEquals(0, fake.roomInfoCalls);
        fake.patchGrayService.addGray("user", "1", "");
        check("1.1.0", "1.1.0");
        check("1.1.0", "1.1.1");
        login("1.1.0", "1.1.1");
        // One launch with an update: two version checks and a login use the token once.
        assertEquals(1, fake.roomInfoCalls);
        login("1.1.0", "1.1.1");
        assertEquals(2, fake.roomInfoCalls);
    }

    @Test
    void douyinFailureDoesNotBlockVersionCheck() {
        fake.haveUser(null);
        fake.patchGrayService.addGray("user", "1", "");
        fake.addPatch("1.1.0", "1.1.1");
        fake.douyinDown = true;
        var result = check("1.1.0", "1.1.0");
        assertFalse(result.needResourceUpdate());
        assertEquals("1.1.0", result.serverResourceVersion());
        assertEquals(0, fake.userWrites);
    }

    @Test
    void localAccount() {
        fake.haveUser(OTHER);
        fake.patchGrayService.addGray("user", "1", "");
        fake.addPatch("1.1.0", "1.1.1");
        assertTrue(fake.loginService.checkVersion("", "tester", "", "1.1.0", "1.1.0", "").needResourceUpdate());
        assertFalse(fake.loginService.checkVersion("", "", "", "1.1.0", "1.1.0", "").needResourceUpdate());
        assertThrows(BusinessException.class, () -> fake.loginService.login(GamePlatform.LOCAL, "tester", "", "1.1.0", "1.1.0", ""));
        assertEquals("online", fake.loginService.login(GamePlatform.LOCAL, "tester", "", "1.1.0", "1.1.1", "").getHost());
        assertEquals(0, fake.roomInfoCalls);
    }
}
