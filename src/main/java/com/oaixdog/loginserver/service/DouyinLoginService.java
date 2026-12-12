package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.oaixdog.loginserver.protocol.LoginResponse;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Douyin login. Version check, server choice, ticket and room route are shared and live in LoginService.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DouyinLoginService {

    private static final int LIVE_DATA_TASK_RETRY_TIMES = 3;
    private static final List<String> LIVE_DATA_MESSAGE_TYPES = List.of("live_comment", "live_gift", "live_like", "live_fansclub");

    private final ApplicationProperties properties;
    private final DouyinOpenApiService douyinOpenApiService;
    private final LoginUserMapper loginUserMapper;
    private final LoginService loginService;

    public LoginResponse login(String token, String clientVersion, String resourceVersion, String loginIp) {
        if (StringUtils.isBlank(token)) {
            throw new BusinessException("douyin startup token is required");
        }
        DouyinOpenApiService.LiveRoomInfo liveRoomInfo = douyinOpenApiService.takeLiveRoomInfo(token);
        if (liveRoomInfo.roomId() <= 0) {
            throw new IllegalStateException("douyin room info has no room id");
        }
        if (StringUtils.isBlank(liveRoomInfo.anchorOpenId())) {
            throw new IllegalStateException("douyin room info has no anchor id");
        }

        String platform = GamePlatform.DOUYIN.getCode();
        LoginUser existing = loginService.findDouyinUser(liveRoomInfo);
        GameServer gameServer = loginService.chooseServer(platform, clientVersion, resourceVersion, loginIp, existing);

        // Only after the version is accepted: start the push tasks, then write the user.
        startLiveDataTasks(liveRoomInfo.roomId());
        String nickname = liveRoomInfo.nickName() == null ? "" : liveRoomInfo.nickName();
        String avatarUrl = liveRoomInfo.avatarUrl() == null ? "" : liveRoomInfo.avatarUrl();
        LoginUser user = loginUserMapper.upsert(platform, properties.getDouyinAppId(), liveRoomInfo.anchorOpenId(), nickname, avatarUrl, loginIp);
        // Room id is always reported as a string, matching x-roomid on the callback server.
        return loginService.finishLogin(user, platform, String.valueOf(liveRoomInfo.roomId()), gameServer, clientVersion, resourceVersion, loginIp);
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
}
