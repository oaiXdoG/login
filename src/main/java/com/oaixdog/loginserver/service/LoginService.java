package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import com.oaixdog.loginserver.pojo.LoginTicketData;
import com.oaixdog.protocol.daoshinvgui.ServerInfo;
import com.oaixdog.protocol.daoshinvgui.ServerInfoReply;
import com.zfoo.net.NetContext;
import com.zfoo.protocol.util.JsonUtils;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoginService {

    private static final int LIVE_DATA_TASK_RETRY_TIMES = 3;
    private static final String DOUYIN_PLATFORM = "douyin";
    private static final String LOCAL_PLATFORM = "local";
    private static final List<String> LIVE_DATA_MESSAGE_TYPES = List.of("live_comment", "live_gift", "live_like", "live_fansclub");

    private final ApplicationProperties properties;
    private final DouyinOpenApiService douyinOpenApiService;
    private final LoginUserMapper loginUserMapper;
    private final LoginTicketService loginTicketService;
    private final VersionService versionService;
    private final EventReportService eventReportService;

    public LoginResult login(String platform, String account, String token, String clientVersion, String resourceVersion, String loginIp) {
        VersionService.VersionCheckResult versionResult = versionService.checkVersion(clientVersion, resourceVersion);
        if (versionResult.needClientUpdate()) {
            throw new BusinessException("client version is too old, update to " + versionResult.serverClientVersion());
        }
        if (versionResult.needResourceUpdate()) {
            throw new BusinessException("client resource version is too old, update to " + versionResult.serverResourceVersion());
        }

        ServerInfoReply logic = gameServer();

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
            if (!DOUYIN_PLATFORM.equalsIgnoreCase(platform.trim())) {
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
            loginPlatform = DOUYIN_PLATFORM;
            roomId = String.valueOf(liveRoomInfo.roomId());
            startLiveDataTasks(liveRoomInfo.roomId());
            String nickname = liveRoomInfo.nickName() == null ? "" : liveRoomInfo.nickName();
            String avatarUrl = liveRoomInfo.avatarUrl() == null ? "" : liveRoomInfo.avatarUrl();
            user = loginUserMapper.upsert(DOUYIN_PLATFORM, properties.getDouyinAppId(), liveRoomInfo.anchorOpenId(), nickname, avatarUrl, loginIp);
        }

        // The ticket carries an expiry. The game server rejects it after expireAt, and the client must log in again.
        long expireAt = System.currentTimeMillis() + properties.getTicketExpireSeconds() * 1000L;
        LoginTicketData ticketData = LoginTicketData.valueOf(user.getId(), user.getAnchorOpenId(), roomId, expireAt);
        String loginJson = JsonUtils.object2String(ticketData);
        String loginTicket = loginTicketService.encrypt(loginJson);

        // userId is the login-server account id (login_user.id). Game-server events join on userId.
        eventReportService.report("login",
                "userId", user.getId(),
                "platform", loginPlatform,
                "roomId", roomId,
                "ip", loginIp,
                "clientVersion", clientVersion,
                "resourceVersion", resourceVersion);

        return new LoginResult(loginTicket, logic.getHost(), logic.getPort());
    }

    /**
     * Ask one game server for the address the client should connect to. Login returns maintenance when no game server is available or the call fails.
     */
    private ServerInfoReply gameServer() {
        try {
            ServerInfoReply reply = NetContext.getConsumer().syncAsk(new ServerInfo(), ServerInfoReply.class, null).packet();
            if (reply == null || StringUtils.isBlank(reply.getHost()) || reply.getPort() <= 0) {
                throw new BusinessException("server is under maintenance");
            }
            return reply;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            log.warn("failed to get game server address", exception);
            throw new BusinessException("server is under maintenance");
        }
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
