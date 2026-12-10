package com.oaixdog.loginserver.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.oaixdog.loginserver.config.ApplicationProperties;
import com.zfoo.protocol.util.JsonUtils;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

@Service
@RequiredArgsConstructor
public class DouyinOpenApiService {

    private static final URI ACCESS_TOKEN_URI = URI.create("https://developer.toutiao.com/api/apps/v2/token");
    private static final URI LIVE_ROOM_INFO_URI = URI.create("https://webcast.bytedance.com/api/webcastmate/info");
    private static final URI START_LIVE_DATA_TASK_URI = URI.create("https://webcast.bytedance.com/api/live_data/task/start");
    private static final URI STOP_LIVE_DATA_TASK_URI = URI.create("https://webcast.bytedance.com/api/live_data/task/stop");
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(10);
    private static final String CONTENT_TYPE_HEADER = "Content-Type";
    private static final String JSON_CONTENT_TYPE = "application/json";
    private static final String ACCESS_TOKEN_HEADER = "x-token";
    private static final String LIVE_DATA_ACCESS_TOKEN_HEADER = "access-token";
    private static final String CLIENT_CREDENTIAL_GRANT_TYPE = "client_credential";
    private static final String TOKEN_KEY_PREFIX = "douyin:access_token:";
    private static final long TOKEN_EXPIRE_OFFSET_SECONDS = 60;
    // Douyin documents that a startup token is valid for 30 minutes, but not whether it can be used more than once.
    private static final long ROOM_INFO_CACHE_MILLIS = Duration.ofMinutes(30).toMillis();
    private static final int HTTP_SUCCESS_MIN = 200;
    private static final int HTTP_SUCCESS_MAX = 300;

    private final ApplicationProperties properties;
    private final RedisService redisService;
    private final ReentrantReadWriteLock tokenLock = new ReentrantReadWriteLock();
    // Startup token -> room info already fetched by a version check.
    private final Map<String, CachedRoomInfo> roomInfoCache = new ConcurrentHashMap<>();

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(HTTP_TIMEOUT)
            .build();

    /**
     * Same as getLiveRoomInfo, but keeps the result for later calls with the same token: one launch with an update checks the version twice and then logs in.
     */
    public LiveRoomInfo getLiveRoomInfoAndCache(String startToken) {
        long now = System.currentTimeMillis();
        roomInfoCache.values().removeIf(cached -> cached.expireAt() <= now);
        CachedRoomInfo cached = roomInfoCache.get(startToken);
        if (cached != null) {
            return cached.roomInfo();
        }
        LiveRoomInfo roomInfo = getLiveRoomInfo(startToken);
        roomInfoCache.put(startToken, new CachedRoomInfo(roomInfo, now + ROOM_INFO_CACHE_MILLIS));
        return roomInfo;
    }

    /**
     * For login: use the room info a version check left and drop it, so that a later reconnect asks Douyin again as before.
     */
    public LiveRoomInfo takeLiveRoomInfo(String startToken) {
        CachedRoomInfo cached = roomInfoCache.remove(startToken);
        return cached != null && cached.expireAt() > System.currentTimeMillis() ? cached.roomInfo() : getLiveRoomInfo(startToken);
    }

    public LiveRoomInfo getLiveRoomInfo(String startToken) {
        if (StringUtils.isBlank(startToken)) {
            throw new IllegalArgumentException("douyin startup token is required");
        }

        AccessToken accessToken = getAccessTokenWithCache();
        String body = JsonUtils.object2String(new LiveRoomInfoRequest(startToken));
        HttpRequest request = HttpRequest.newBuilder(LIVE_ROOM_INFO_URI)
                .timeout(HTTP_TIMEOUT)
                .header(CONTENT_TYPE_HEADER, JSON_CONTENT_TYPE)
                .header(ACCESS_TOKEN_HEADER, accessToken.value())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (!isSuccessfulStatus(response.statusCode())) {
                throw new IllegalStateException("douyin room info failed, HTTP " + response.statusCode());
            }

            LiveRoomInfoResponse result = JsonUtils.string2Object(response.body(), LiveRoomInfoResponse.class);
            if (result == null || result.data() == null || result.data().info() == null) {
                throw new IllegalStateException("douyin room info failed, response has no room");
            }
            return result.data().info();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("douyin room info interrupted", exception);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("douyin room info request failed", exception);
        }
    }

    public void startLiveDataTask(long roomId, String messageType) {
        AccessToken accessToken = getAccessTokenWithCache();
        String body = JsonUtils.object2String(new LiveDataTaskRequest(String.valueOf(roomId), properties.getDouyinAppId(), messageType));
        HttpRequest request = HttpRequest.newBuilder(START_LIVE_DATA_TASK_URI)
                .timeout(HTTP_TIMEOUT)
                .header(CONTENT_TYPE_HEADER, JSON_CONTENT_TYPE)
                .header(LIVE_DATA_ACCESS_TOKEN_HEADER, accessToken.value())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (!isSuccessfulStatus(response.statusCode())) {
                throw new IllegalStateException("start douyin push task failed, HTTP " + response.statusCode());
            }
            LiveDataTaskResponse result = JsonUtils.string2Object(response.body(), LiveDataTaskResponse.class);
            if (result == null || result.errNo() != 0 || result.data() == null || StringUtils.isBlank(result.data().taskId())) {
                long errNo = result == null ? -1 : result.errNo();
                String errMsg = result == null ? "empty response" : result.errMsg();
                throw new IllegalStateException("start douyin push task failed, err_no=" + errNo + ", err_msg=" + errMsg);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("start douyin push task interrupted", exception);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("start douyin push task request failed", exception);
        }
    }

    public void stopLiveDataTask(long roomId, String messageType) {
        AccessToken accessToken = getAccessTokenWithCache();
        String body = JsonUtils.object2String(new LiveDataTaskRequest(String.valueOf(roomId), properties.getDouyinAppId(), messageType));
        HttpRequest request = HttpRequest.newBuilder(STOP_LIVE_DATA_TASK_URI)
                .timeout(HTTP_TIMEOUT)
                .header(CONTENT_TYPE_HEADER, JSON_CONTENT_TYPE)
                .header(LIVE_DATA_ACCESS_TOKEN_HEADER, accessToken.value())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (!isSuccessfulStatus(response.statusCode())) {
                throw new IllegalStateException("stop douyin push task failed, HTTP " + response.statusCode());
            }
            LiveDataTaskResponse result = JsonUtils.string2Object(response.body(), LiveDataTaskResponse.class);
            if (result == null || result.errNo() != 0) {
                long errNo = result == null ? -1 : result.errNo();
                String errMsg = result == null ? "empty response" : result.errMsg();
                throw new IllegalStateException("stop douyin push task failed, err_no=" + errNo + ", err_msg=" + errMsg);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("stop douyin push task interrupted", exception);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("stop douyin push task request failed", exception);
        }
    }

    public AccessToken getAccessTokenWithCache() {
        if (StringUtils.isBlank(properties.getDouyinAppId()) || StringUtils.isBlank(properties.getDouyinAppSecret())) {
            throw new IllegalStateException("DOUYIN_APP_ID or DOUYIN_APP_SECRET is not set");
        }

        String tokenKey = TOKEN_KEY_PREFIX + properties.getDouyinAppId();
        Lock readLock = tokenLock.readLock();
        readLock.lock();
        try {
            AccessToken cachedToken = getCachedToken(tokenKey);
            if (cachedToken != null) {
                return cachedToken;
            }
        } finally {
            readLock.unlock();
        }

        Lock writeLock = tokenLock.writeLock();
        writeLock.lock();
        try {
            AccessToken cachedToken = getCachedToken(tokenKey);
            if (cachedToken != null) {
                return cachedToken;
            }

            AccessToken accessToken = getAccessToken();
            long redisExpireSeconds = accessToken.expiresIn() - TOKEN_EXPIRE_OFFSET_SECONDS;
            redisService.set(tokenKey, accessToken.value(), Duration.ofSeconds(redisExpireSeconds));
            return accessToken;
        } finally {
            writeLock.unlock();
        }
    }

    private AccessToken getCachedToken(String tokenKey) {
        String value = redisService.get(tokenKey);
        if (StringUtils.isBlank(value)) {
            return null;
        }

        long expiresIn = redisService.getExpireSeconds(tokenKey);
        return expiresIn > 0 ? new AccessToken(value, expiresIn) : null;
    }

    public AccessToken getAccessToken() {
        if (StringUtils.isBlank(properties.getDouyinAppId()) || StringUtils.isBlank(properties.getDouyinAppSecret())) {
            throw new IllegalStateException("DOUYIN_APP_ID or DOUYIN_APP_SECRET is not set");
        }

        String body = JsonUtils.object2String(new AccessTokenRequest(
                properties.getDouyinAppId(),
                properties.getDouyinAppSecret(),
                CLIENT_CREDENTIAL_GRANT_TYPE));
        HttpRequest request = HttpRequest.newBuilder(ACCESS_TOKEN_URI)
                .timeout(HTTP_TIMEOUT)
                .header(CONTENT_TYPE_HEADER, JSON_CONTENT_TYPE)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (!isSuccessfulStatus(response.statusCode())) {
                throw new IllegalStateException("douyin access_token failed, HTTP " + response.statusCode());
            }

            AccessTokenResponse result = JsonUtils.string2Object(response.body(), AccessTokenResponse.class);
            if (result == null || result.errNo() != 0) {
                long errNo = result == null ? -1 : result.errNo();
                String errTips = result == null ? "empty response" : result.errTips();
                throw new IllegalStateException(
                        "douyin access_token failed, err_no=" + errNo + ", err_tips=" + errTips);
            }
            if (result.data() == null || StringUtils.isBlank(result.data().accessToken())) {
                throw new IllegalStateException("douyin access_token failed, response has no access_token");
            }

            return new AccessToken(result.data().accessToken(), result.data().expiresIn());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("douyin access_token interrupted", exception);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("douyin getAccessToken request failed", exception);
        }
    }

    private boolean isSuccessfulStatus(int statusCode) {
        return statusCode >= HTTP_SUCCESS_MIN && statusCode < HTTP_SUCCESS_MAX;
    }

    public record AccessToken(String value, long expiresIn) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LiveRoomInfo(
            @JsonProperty("room_id") long roomId,
            @JsonProperty("anchor_open_id") String anchorOpenId,
            @JsonProperty("avatar_url") String avatarUrl,
            @JsonProperty("nick_name") String nickName) {
    }

    private record CachedRoomInfo(LiveRoomInfo roomInfo, long expireAt) {
    }

    private record LiveRoomInfoRequest(String token) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LiveRoomInfoResponse(LiveRoomData data) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LiveRoomData(LiveRoomInfo info) {
    }

    private record LiveDataTaskRequest(String roomid, String appid, @JsonProperty("msg_type") String messageType) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LiveDataTaskResponse(@JsonProperty("err_no") long errNo, @JsonProperty("err_msg") String errMsg, LiveDataTaskData data) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LiveDataTaskData(@JsonProperty("task_id") String taskId) {
    }

    private record AccessTokenRequest(
            @JsonProperty("appid") String appId,
            @JsonProperty("secret") String secret,
            @JsonProperty("grant_type") String grantType) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AccessTokenResponse(
            @JsonProperty("err_no") long errNo,
            @JsonProperty("err_tips") String errTips,
            AccessTokenData data) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AccessTokenData(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("expires_in") long expiresIn) {
    }
}
