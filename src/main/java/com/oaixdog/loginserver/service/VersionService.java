package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.GameVersionMapper;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class VersionService implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(VersionService.class);
    private static final Pattern VERSION_PATTERN = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+");

    private final ApplicationProperties properties;
    private final GameVersionMapper gameVersionMapper;

    // In-memory copy of game_version, keyed by app_id. Read memory first, write memory before DB.
    private final Map<String, GameVersion> gameVersionCache = new ConcurrentHashMap<>();

    @Override
    public void afterPropertiesSet() {
        try {
            List<GameVersion> gameVersions = gameVersionMapper.selectList(null);
            for (GameVersion gameVersion : gameVersions) {
                if (StringUtils.isNotBlank(gameVersion.getAppId())) {
                    gameVersionCache.put(gameVersion.getAppId(), gameVersion);
                }
            }
            log.info("preloaded game_version, count={}", gameVersionCache.size());
        } catch (RuntimeException exception) {
            // Do not block startup; entries are loaded lazily on first read.
            log.warn("failed to preload game_version, will load on demand", exception);
        }
    }

    public GameVersion getGameVersion(String appId) {
        GameVersion gameVersion = gameVersionCache.get(appId);
        if (gameVersion != null) {
            return gameVersion;
        }
        gameVersion = gameVersionMapper.selectOne(Wrappers.<GameVersion>lambdaQuery().eq(GameVersion::getAppId, appId));
        if (gameVersion == null) {
            return null;
        }
        // A concurrent write may have filled the cache meanwhile; keep that newer value.
        GameVersion existing = gameVersionCache.putIfAbsent(appId, gameVersion);
        return existing != null ? existing : gameVersion;
    }

    public void saveGameVersion(String appId, String clientVersion, String resourceVersion) {
        if (StringUtils.isBlank(appId)) {
            throw new IllegalArgumentException("app id is required");
        }
        if (StringUtils.isBlank(clientVersion) || !VERSION_PATTERN.matcher(clientVersion.trim()).matches()) {
            throw new IllegalArgumentException("client version format is invalid");
        }
        if (StringUtils.isBlank(resourceVersion) || !VERSION_PATTERN.matcher(resourceVersion.trim()).matches()) {
            throw new IllegalArgumentException("client resource version format is invalid");
        }
        synchronized (gameVersionCache) {
            GameVersion previous = gameVersionCache.get(appId);
            OffsetDateTime now = OffsetDateTime.now();
            GameVersion gameVersion = new GameVersion();
            gameVersion.setId(previous == null ? null : previous.getId());
            gameVersion.setAppId(appId);
            gameVersion.setClientVersion(clientVersion.trim());
            gameVersion.setResourceVersion(resourceVersion.trim());
            gameVersion.setCreatedAt(previous == null ? now : previous.getCreatedAt());
            gameVersion.setUpdatedAt(now);

            // Memory first, then DB.
            gameVersionCache.put(appId, gameVersion);
            try {
                int updated = gameVersionMapper.update(gameVersion, Wrappers.<GameVersion>lambdaUpdate().eq(GameVersion::getAppId, appId));
                if (updated == 0) {
                    gameVersionMapper.insert(gameVersion);
                }
            } catch (RuntimeException exception) {
                // Roll memory back so it does not diverge from DB.
                if (previous == null) {
                    gameVersionCache.remove(appId, gameVersion);
                } else {
                    gameVersionCache.put(appId, previous);
                }
                throw exception;
            }
        }
    }

    public VersionCheckResult checkVersion(String clientVersion, String resourceVersion) {
        if (StringUtils.isBlank(clientVersion)) {
            throw new BusinessException("client version is required");
        }
        if (!VERSION_PATTERN.matcher(clientVersion.trim()).matches()) {
            throw new BusinessException("client version format is invalid");
        }

        if (StringUtils.isBlank(resourceVersion)) {
            throw new BusinessException("client resource version is required");
        }
        if (!VERSION_PATTERN.matcher(resourceVersion.trim()).matches()) {
            throw new BusinessException("client resource version format is invalid");
        }
        String appId = properties.getDouyinAppId();
        GameVersion gameVersion = getGameVersion(appId);
        if (gameVersion == null) {
            throw new IllegalStateException("server version is not configured");
        }
        String serverClientVersion = gameVersion.getClientVersion();
        String serverResourceVersion = gameVersion.getResourceVersion();
        if (StringUtils.isBlank(serverClientVersion)) {
            throw new IllegalStateException("server client version is not configured");
        }
        if (!VERSION_PATTERN.matcher(serverClientVersion.trim()).matches()) {
            throw new IllegalStateException("server client version format is invalid");
        }
        if (StringUtils.isBlank(serverResourceVersion)) {
            throw new IllegalStateException("server client resource version is not configured");
        }
        if (!VERSION_PATTERN.matcher(serverResourceVersion.trim()).matches()) {
            throw new IllegalStateException("server client resource version format is invalid");
        }
        clientVersion = clientVersion.trim();
        resourceVersion = resourceVersion.trim();
        serverClientVersion = serverClientVersion.trim();
        serverResourceVersion = serverResourceVersion.trim();
        boolean needClientUpdate = compareVersions(clientVersion, serverClientVersion) < 0;
        boolean needResourceUpdate = compareVersions(resourceVersion, serverResourceVersion) < 0;
        return new VersionCheckResult(serverClientVersion, serverResourceVersion, needClientUpdate, needResourceUpdate);
    }

    private int compareVersions(String clientVersion, String serverVersion) {
        String[] clientParts = clientVersion.split("\\.");
        String[] serverParts = serverVersion.split("\\.");
        int maxLength = Math.max(clientParts.length, serverParts.length);

        for (int index = 0; index < maxLength; index++) {
            BigInteger clientPart = index < clientParts.length ? new BigInteger(clientParts[index]) : BigInteger.ZERO;
            BigInteger serverPart = index < serverParts.length ? new BigInteger(serverParts[index]) : BigInteger.ZERO;
            int result = clientPart.compareTo(serverPart);
            if (result != 0) {
                return result;
            }
        }
        return 0;
    }

    public record VersionCheckResult(String serverClientVersion, String serverResourceVersion, boolean needClientUpdate, boolean needResourceUpdate) {}
}
