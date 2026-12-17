package com.oaixdog.loginserver.service;

import com.aliyun.tea.TeaException;
import com.douyin.openapi.client.Client;
import com.douyin.openapi.client.models.TaskStartRequest;
import com.douyin.openapi.client.models.TaskStartResponse;
import com.douyin.openapi.client.models.V2TokenRequest;
import com.douyin.openapi.client.models.V2TokenResponse;
import com.douyin.openapi.client.models.WebcastmateInfoRequest;
import com.douyin.openapi.client.models.WebcastmateInfoResponse;
import com.douyin.openapi.client.models.WebcastmateInfoResponseDataInfo;
import com.douyin.openapi.credential.models.Config;
import com.oaixdog.common.redis.RedisService;
import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.pojo.douyin.DouyinLiveDataTaskRequest;
import com.oaixdog.loginserver.pojo.douyin.DouyinLiveDataTaskResponse;
import com.oaixdog.loginserver.pojo.douyin.DouyinLiveRoomInfo;
import com.zfoo.protocol.util.JsonUtils;
import com.zfoo.protocol.util.StringUtils;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DouyinService {

    private static final Logger log = LoggerFactory.getLogger(DouyinService.class);

    private static final String ACCESS_TOKEN_KEY = "douyin:access_token:";
    // 抖音错误码：access token 不合法
    private static final String ACCESS_TOKEN_INVALID = "40004";
    private static final URI STOP_LIVE_DATA_TASK_URI = URI.create("https://webcast.bytedance.com/api/live_data/task/stop");
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(10);
    private static final int LIVE_DATA_TASK_RETRY_TIMES = 3;
    private static final List<String> LIVE_DATA_MESSAGE_TYPES = List.of("live_comment", "live_gift", "live_like");

    private final ApplicationProperties properties;

    private final RedisService redisService;

    private Client client;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(HTTP_TIMEOUT).build();

    @PostConstruct
    private void initializeSdk() {
        try {
            Config config = new Config();
            config.setClientKey(properties.getDouyinAppId());
            config.setClientSecret(properties.getDouyinAppSecret());

            client = new Client(config);
        } catch (Exception exception) {
            throw new IllegalStateException("failed to initialize douyin sdk", exception);
        }
    }


    public DouyinLiveRoomInfo getLiveRoomInfo(String token) throws Exception {
        if (StringUtils.isBlank(token)) {
            throw new BusinessException("token is missing");
        }

        WebcastmateInfoRequest request = new WebcastmateInfoRequest();
        request.setToken(token);
        request.setAccessToken(getAccessToken());

        WebcastmateInfoResponse response;
        try {
            response = client.WebcastmateInfo(request);
        } catch (TeaException exception) {
            if (!ACCESS_TOKEN_INVALID.equals(exception.getCode())) {
                throw new BusinessException("douyin room info failed, code=" + exception.getCode() + ", message=" + exception.getMessage());
            }
            log.warn("douyin access token is invalid, refresh it");
            redisService.delete(ACCESS_TOKEN_KEY + properties.getDouyinAppId());
            request.setAccessToken(getAccessToken());
            // 只处理重试请求的抖音错误，刷新 access token 失败仍按系统错误抛出
            try {
                response = client.WebcastmateInfo(request);
            } catch (TeaException retryException) {
                throw new BusinessException("douyin room info failed, code=" + retryException.getCode() + ", message=" + retryException.getMessage());
            }
        }
        log.info("douyin room info response {}", JsonUtils.object2String(response));
        if (response == null || response.getData() == null || response.getData().getInfo() == null) {
            throw new BusinessException("room info response has no room");
        }

        WebcastmateInfoResponseDataInfo info = response.getData().getInfo();
        if (info.getRoomId() == null || info.getRoomId() <= 0) {
            throw new BusinessException("room info has no room id");
        }
        if (StringUtils.isBlank(info.getAnchorOpenId())) {
            throw new BusinessException("room info has no anchor id");
        }

        return new DouyinLiveRoomInfo(info.getRoomId(), info.getAnchorOpenId(), info.getAvatarUrl(), info.getNickName());
    }

    /**
     * Starts the room's push tasks; on failure, attempts to stop all four before failing login.
     */
    public void startLiveDataTasks(String roomId) {
        for (String messageType : LIVE_DATA_MESSAGE_TYPES) {
            Exception startException = null;
            for (int retry = 0; retry <= LIVE_DATA_TASK_RETRY_TIMES; retry++) {
                try {
                    startLiveDataTask(roomId, messageType);
                    startException = null;
                    break;
                } catch (Exception exception) {
                    startException = exception;
                }
            }
            if (startException == null) {
                continue;
            }

            for (String taskMessageType : LIVE_DATA_MESSAGE_TYPES) {
                try {
                    stopLiveDataTask(roomId, taskMessageType);
                } catch (Exception stopException) {
                    log.error("failed to stop douyin push task, roomId={}, messageType={}", roomId, taskMessageType, stopException);
                }
            }
            throw new IllegalStateException("failed to start douyin push task, messageType=" + messageType, startException);
        }
    }

    private void startLiveDataTask(String roomId, String messageType) throws Exception {
        TaskStartRequest request = new TaskStartRequest();
        request.setRoomid(roomId);
        request.setAppid(properties.getDouyinAppId());
        request.setMsgType(messageType);
        request.setAccessToken(getAccessToken());

        TaskStartResponse response = client.TaskStart(request);
        log.info("douyin push task start response, roomId={}, messageType={}, {}", roomId, messageType, JsonUtils.object2String(response));
        // 错误码不是 0 时 SDK 已经抛异常，这里只检查任务 id
        if (response.getData() == null || StringUtils.isBlank(response.getData().getTaskId())) {
            throw new IllegalStateException("start douyin push task returned no task id");
        }
    }

    private void stopLiveDataTask(String roomId, String messageType) throws Exception {
        DouyinLiveDataTaskRequest body = new DouyinLiveDataTaskRequest(roomId, properties.getDouyinAppId(), messageType);
        HttpRequest request = HttpRequest.newBuilder(STOP_LIVE_DATA_TASK_URI)
                .timeout(HTTP_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("access-token", getAccessToken())
                .POST(HttpRequest.BodyPublishers.ofString(JsonUtils.object2String(body), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        log.info("douyin push task stop response, roomId={}, messageType={}, HTTP {}, {}", roomId, messageType, response.statusCode(), response.body());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("stop douyin push task failed, HTTP " + response.statusCode());
        }

        DouyinLiveDataTaskResponse result = JsonUtils.string2Object(response.body(), DouyinLiveDataTaskResponse.class);
        if (result == null || result.errNo != 0) {
            long errorNo = result == null ? -1 : result.errNo;
            String errorMessage = result == null || result.errMsg == null ? "empty response" : result.errMsg;
            throw new IllegalStateException("stop douyin push task failed, err_no=" + errorNo + ", err_msg=" + errorMessage);
        }
    }

    // token 存 redis，多个登录服节点共用
    private String getAccessToken() throws Exception {
        String tokenKey = ACCESS_TOKEN_KEY + properties.getDouyinAppId();
        String token = redisService.get(tokenKey);
        if (StringUtils.isNotBlank(token)) {
            return token;
        }

        V2TokenRequest request = new V2TokenRequest();
        request.setAppid(properties.getDouyinAppId());
        request.setSecret(properties.getDouyinAppSecret());
        request.setGrantType("client_credential");

        V2TokenResponse response = client.V2Token(request);
        if (response.getData() == null || StringUtils.isBlank(response.getData().getAccessToken())) {
            throw new IllegalStateException("douyin sdk returned no access token");
        }
        log.info("douyin access token refreshed, expiresIn={}", response.getData().getExpiresIn());

        // 比抖音提前 5 分钟失效
        redisService.set(tokenKey, response.getData().getAccessToken(), Duration.ofSeconds(response.getData().getExpiresIn() - 300));
        return response.getData().getAccessToken();
    }
}
