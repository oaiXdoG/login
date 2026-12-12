package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * What is Douyin login's own: the live room of the startup token, its user and its push tasks. LoginService.login drives the login.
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

    /**
     * The live room of the startup token, taken from the cache /api/version filled when there is one.
     */
    public DouyinOpenApiService.LiveRoomInfo getLiveRoomInfo(String token) {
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
        return liveRoomInfo;
    }

    public LoginUser findUser(DouyinOpenApiService.LiveRoomInfo liveRoomInfo) {
        return loginUserMapper.selectOne(Wrappers.<LoginUser>lambdaQuery()
                .eq(LoginUser::getPlatform, GamePlatform.DOUYIN.getCode())
                .eq(LoginUser::getAppId, properties.getDouyinAppId())
                .eq(LoginUser::getAnchorOpenId, liveRoomInfo.anchorOpenId()));
    }

    public LoginUser saveUser(DouyinOpenApiService.LiveRoomInfo liveRoomInfo, String loginIp) {
        String nickname = liveRoomInfo.nickName() == null ? "" : liveRoomInfo.nickName();
        String avatarUrl = liveRoomInfo.avatarUrl() == null ? "" : liveRoomInfo.avatarUrl();
        return loginUserMapper.upsert(GamePlatform.DOUYIN.getCode(), properties.getDouyinAppId(), liveRoomInfo.anchorOpenId(), nickname, avatarUrl, loginIp);
    }

    /**
     * Starts the comment, gift, like and fans club push tasks of the room. If one cannot be started, stops them all and fails.
     */
    public void startLiveDataTasks(long roomId) {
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
