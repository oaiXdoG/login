package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.oaixdog.loginserver.pojo.LoginTicketData;
import com.zfoo.protocol.util.JsonUtils;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoginService {

    private static final int LIVE_DATA_TASK_RETRY_TIMES = 3;
    private static final String LOCAL_PLATFORM = "local";
    private static final List<String> LIVE_DATA_MESSAGE_TYPES = List.of("live_comment", "live_gift", "live_like", "live_fansclub");

    // room id -> server_id of the game server this login chose. The callback server reads the same key (ForwardService.ROOM_SERVER_KEY) to send Douyin callbacks to that server; change both together.
    private static final String ROOM_SERVER_KEY = "room:server:";

    private final ApplicationProperties properties;
    private final DouyinOpenApiService douyinOpenApiService;
    private final LoginUserMapper loginUserMapper;
    private final LoginTicketService loginTicketService;
    private final VersionService versionService;
    private final EventReportService eventReportService;
    private final GameServerService gameServerService;
    private final RedisService redisService;

    public LoginResult login(String platform, String account, String token, String clientVersion, String resourceVersion, String loginIp) {
        // Review build (version == review_client_version) goes to review servers; everyone else passes the version check and goes to online servers.
        VersionService.VersionCheckResult versionResult = versionService.checkVersion(platform, clientVersion, resourceVersion);
        if (versionResult.needClientUpdate()) {
            throw new BusinessException("client version is too old, update to " + versionResult.serverClientVersion());
        }
        if (versionResult.needResourceUpdate()) {
            throw new BusinessException("client resource version is too old, update to " + versionResult.serverResourceVersion());
        }

        String serverGroup = versionResult.review() ? GameServer.GROUP_REVIEW : GameServer.GROUP_ONLINE;
        GameServer gameServer = gameServerService.findServer(versionResult.platform(), serverGroup);
        if (gameServer == null) {
            log.warn("no game server, platform={}, group={}", versionResult.platform(), serverGroup);
            throw new BusinessException(BusinessException.NO_AVAILABLE_SERVER, "server is under maintenance");
        }

        LoginUser user;
        String loginPlatform;
        // Room id is always reported as a string, matching x-roomid on the callback server. Empty for a local test login.
        String roomId = "";
        if (StringUtils.isNotBlank(account)) {
            loginPlatform = LOCAL_PLATFORM;
            user = loginUserMapper.upsertLocal(LOCAL_PLATFORM, properties.getDouyinAppId(), account.trim(), loginIp);
        } else {
            if (StringUtils.isBlank(platform)) {
                throw new BusinessException("login platform is required");
            }
            if (GamePlatform.of(platform) != GamePlatform.DOUYIN) {
                throw new BusinessException("unsupported login platform " + platform.trim());
            }
            if (StringUtils.isBlank(token)) {
                throw new BusinessException("douyin startup token is required");
            }
            DouyinOpenApiService.LiveRoomInfo liveRoomInfo = douyinOpenApiService.getLiveRoomInfo(token);
            if (liveRoomInfo.roomId() <= 0) {
                throw new IllegalStateException("douyin room info has no room id");
            }
            if (StringUtils.isBlank(liveRoomInfo.anchorOpenId())) {
                throw new IllegalStateException("douyin room info has no anchor id");
            }
            loginPlatform = GamePlatform.DOUYIN.getCode();
            roomId = String.valueOf(liveRoomInfo.roomId());
            startLiveDataTasks(liveRoomInfo.roomId());
            String nickname = liveRoomInfo.nickName() == null ? "" : liveRoomInfo.nickName();
            String avatarUrl = liveRoomInfo.avatarUrl() == null ? "" : liveRoomInfo.avatarUrl();
            user = loginUserMapper.upsert(GamePlatform.DOUYIN.getCode(), properties.getDouyinAppId(), liveRoomInfo.anchorOpenId(), nickname, avatarUrl, loginIp);
        }

        // The ticket carries an expiry. The game server rejects it after expireAt, and the client must log in again.
        long expireAt = System.currentTimeMillis() + properties.getTicketExpireSeconds() * 1000L;
        LoginTicketData ticketData = LoginTicketData.valueOf(user.getId(), user.getAnchorOpenId(), roomId, expireAt);
        String loginJson = JsonUtils.object2String(ticketData);
        String loginTicket = loginTicketService.encrypt(loginJson);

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

        return new LoginResult(loginTicket, gameServer.getHost(), gameServer.getPort());
    }

    private void startLiveDataTasks(long roomId) {
        for (String messageType : LIVE_DATA_MESSAGE_TYPES) {
            RuntimeException startException = null;
            for (int retry = 0; retry <= LIVE_DATA_TASK_RETRY_TIMES; retry++) {
                try {
                    douyinOpenApiService.startLiveDataTask(roomId, messageType);
                    startException = null;
                    break;
                } catch (RuntimeException exception) {
                    startException = exception;
                }
            }
            if (startException == null) {
                continue;
            }
            for (String taskMessageType : LIVE_DATA_MESSAGE_TYPES) {
                try {
                    douyinOpenApiService.stopLiveDataTask(roomId, taskMessageType);
                } catch (RuntimeException stopException) {
                    log.error("failed to stop douyin push task, roomId={}, messageType={}", roomId, taskMessageType, stopException);
                }
            }
            throw new IllegalStateException("failed to start douyin push task, messageType=" + messageType, startException);
        }
    }

    public record LoginResult(String loginTicket, String host, int port) {}
}
