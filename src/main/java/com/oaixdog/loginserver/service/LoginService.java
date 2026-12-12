package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.GamePatchGray;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.oaixdog.loginserver.pojo.LoginTicketData;
import com.oaixdog.loginserver.protocol.LoginResponse;
import com.zfoo.protocol.util.JsonUtils;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoginService {

    private static final int VERSION_USER_TIMEOUT_SECONDS = 3;

    // room id -> server_id of the game server this login chose. The callback server reads the same key (ForwardService.ROOM_SERVER_KEY) to send Douyin callbacks to that server; change both together.
    private static final String ROOM_SERVER_KEY = "room:server:";

    private final ApplicationProperties properties;
    private final DouyinOpenApiService douyinOpenApiService;
    private final LoginTicketService loginTicketService;
    private final VersionService versionService;
    private final EventReportService eventReportService;
    private final GameServerService gameServerService;
    private final RedisService redisService;
    private final PatchGrayService patchGrayService;
    private final LocalLoginService localLoginService;
    private final DouyinLoginService douyinLoginService;

    /**
     * Login of one platform. The controller has checked the platform. Each platform service does what is its own (who the user is, push tasks, writing the user);
     * version check, server choice and ticket are done here. Nothing is written before the version is accepted.
     */
    public LoginResponse login(GamePlatform gamePlatform, String account, String token, String clientVersion, String resourceVersion, String loginIp) {
        // A new GamePlatform will not compile until it has its case here.
        return switch (gamePlatform) {
            case LOCAL -> {
                if (StringUtils.isBlank(account)) {
                    throw new BusinessException("local login account is required");
                }
                LoginUser existing = localLoginService.findUser(account);
                // A local test build is the default platform's build: its version and its servers.
                GameServer gameServer = chooseServer(VersionService.DEFAULT_PLATFORM, clientVersion, resourceVersion, loginIp, existing);
                LoginUser user = localLoginService.saveUser(account, loginIp);
                // Empty room id: a local login has no room and writes no room route.
                yield finishLogin(user, gamePlatform.getCode(), "", gameServer, clientVersion, resourceVersion, loginIp);
            }
            case DOUYIN -> {
                DouyinOpenApiService.LiveRoomInfo liveRoomInfo = douyinLoginService.getLiveRoomInfo(token);
                LoginUser existing = douyinLoginService.findUser(liveRoomInfo);
                GameServer gameServer = chooseServer(gamePlatform.getCode(), clientVersion, resourceVersion, loginIp, existing);
                douyinLoginService.startLiveDataTasks(liveRoomInfo.roomId());
                LoginUser user = douyinLoginService.saveUser(liveRoomInfo, loginIp);
                // Room id is always reported as a string, matching x-roomid on the callback server.
                yield finishLogin(user, gamePlatform.getCode(), String.valueOf(liveRoomInfo.roomId()), gameServer, clientVersion, resourceVersion, loginIp);
            }
        };
    }

    /**
     * Version check, then the game server for this login. Writes nothing.
     * existing is the user found before login (null for a new one): the gray list and the bound server depend on it.
     */
    private GameServer chooseServer(String platform, String clientVersion, String resourceVersion, String loginIp, LoginUser existing) {
        VersionService.VersionCheckResult versionResult = versionService.checkVersion(platform, clientVersion, resourceVersion,
                patchGrayService.matches(patchGrayService.listGrays(), loginIp, existing));
        if (versionResult.needClientUpdate()) {
            throw new BusinessException("client version is too old, update to " + versionResult.serverClientVersion());
        }
        if (versionResult.needResourceUpdate()) {
            throw new BusinessException("client resource version is too old, update to " + versionResult.serverResourceVersion());
        }

        GameServer gameServer = findGameServer(versionResult, existing);
        if (gameServer == null) {
            throw new BusinessException(BusinessException.NO_AVAILABLE_SERVER, "server is under maintenance");
        }
        return gameServer;
    }

    /**
     * Review build to the review servers, then the server set on the user even if it is gone (then null), everyone else to the online servers.
     * The gray list plays no part. Null when there is no server.
     */
    private GameServer findGameServer(VersionService.VersionCheckResult versionResult, LoginUser existing) {
        if (!versionResult.review() && existing != null && existing.getServerId() != null) {
            GameServer gameServer = gameServerService.getGameServer(existing.getServerId());
            if (gameServer == null) {
                log.warn("game server of the user not found, userId={}, serverId={}", existing.getId(), existing.getServerId());
            }
            return gameServer;
        }
        String serverGroup = versionResult.review() ? GameServer.GROUP_REVIEW : GameServer.GROUP_ONLINE;
        GameServer gameServer = gameServerService.findServer(versionResult.platform(), serverGroup);
        if (gameServer == null) {
            log.warn("no game server, platform={}, group={}", versionResult.platform(), serverGroup);
        }
        return gameServer;
    }

    /**
     * Ticket, room route and login event once the user is written. roomId is empty when there is no room.
     */
    private LoginResponse finishLogin(LoginUser user, String loginPlatform, String roomId, GameServer gameServer, String clientVersion, String resourceVersion, String loginIp) {
        // The ticket carries an expiry. The game server rejects it after expireAt, and the client must log in again.
        long expireAt = System.currentTimeMillis() + properties.getTicketExpireSeconds() * 1000L;
        LoginTicketData ticketData = LoginTicketData.valueOf(user.getId(), user.getAnchorOpenId(), roomId, expireAt);
        String loginTicket = loginTicketService.encrypt(JsonUtils.object2String(ticketData));

        // A failed write fails the login: without it every callback of this room would be lost.
        if (StringUtils.isNotBlank(roomId)) {
            redisService.set(ROOM_SERVER_KEY + roomId, String.valueOf(gameServer.getServerId()), Duration.ofSeconds(properties.getTicketExpireSeconds()));
        }

        // userId is the login-server account id (login_user.id). Game-server events join on userId.
        eventReportService.report("login",
                "userId", user.getId(),
                "platform", loginPlatform,
                "roomId", roomId,
                "ip", loginIp,
                "clientVersion", clientVersion,
                "resourceVersion", resourceVersion);

        return LoginResponse.valueOf(loginTicket, gameServer.getHost(), gameServer.getPort());
    }

    /**
     * Version check when the game opens. Finds out who the client is only when that can change the answer, to spare Douyin calls.
     * Any failure to do so means an ordinary user: it must never keep an anchor out. Writes no user and starts no push task.
     */
    public VersionService.VersionCheckResult checkVersion(String platform, String account, String token, String clientVersion, String resourceVersion, String ip) {
        VersionService.VersionCheckResult result = versionService.checkVersion(platform, clientVersion, resourceVersion, false);
        try {
            // A full package comes first whoever it is.
            if (result.needClientUpdate() || !versionService.hasGrayPatch(platform, clientVersion)) {
                return result;
            }
            List<GamePatchGray> grays = patchGrayService.listGrays();
            boolean gray = patchGrayService.matches(grays, ip, null);
            if (!gray && grays.stream().anyMatch(item -> !GamePatchGray.TYPE_IP.equals(item.getType()))) {
                gray = patchGrayService.matches(grays, ip, findVersionUser(platform, account, token));
            }
            return gray ? versionService.checkVersion(platform, clientVersion, resourceVersion, true) : result;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return result;
        } catch (Exception exception) {
            log.warn("version check could not identify the user, treated as an ordinary user: {}", exception.toString());
            return result;
        }
    }

    private LoginUser findVersionUser(String platform, String account, String token) throws Exception {
        if (StringUtils.isNotBlank(account)) {
            return localLoginService.findUser(account);
        }
        if (StringUtils.isBlank(token) || GamePlatform.of(VersionService.normalizePlatform(platform)) != GamePlatform.DOUYIN) {
            return null;
        }
        // The client gives up after 10 seconds, so do not wait for a slow Douyin. A late answer is still cached for the login.
        FutureTask<DouyinOpenApiService.LiveRoomInfo> task = new FutureTask<>(() -> douyinOpenApiService.getLiveRoomInfoAndCache(token));
        Thread.startVirtualThread(task);
        return douyinLoginService.findUser(task.get(VERSION_USER_TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }
}
