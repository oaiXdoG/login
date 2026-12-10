package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.GameVersionMapper;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class VersionService implements InitializingBean {

    public static final String DEFAULT_PLATFORM = GamePlatform.DOUYIN.getCode();

    private static final Logger log = LoggerFactory.getLogger(VersionService.class);
    private static final Pattern VERSION_PATTERN = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+");
    private static final Pattern SHA256_PATTERN = Pattern.compile("[0-9a-f]{64}");
    private static final int PATCH_URL_MAX_LENGTH = 512;

    private final GameVersionMapper gameVersionMapper;

    // In-memory copy of game_version, keyed by platform. Read memory first, write memory before DB.
    private final Map<String, GameVersion> gameVersionCache = new ConcurrentHashMap<>();

    /**
     * Platform key used by game_version and game_server: trimmed, lower case. Blank means douyin, the only platform the client ships today.
     */
    public static String normalizePlatform(String platform) {
        if (StringUtils.isBlank(platform)) {
            return DEFAULT_PLATFORM;
        }
        return platform.trim().toLowerCase(Locale.ROOT);
    }

    @Override
    public void afterPropertiesSet() {
        try {
            List<GameVersion> gameVersions = gameVersionMapper.selectList(null);
            for (GameVersion gameVersion : gameVersions) {
                if (StringUtils.isNotBlank(gameVersion.getPlatform())) {
                    gameVersionCache.put(gameVersion.getPlatform(), gameVersion);
                }
            }
            log.info("preloaded game_version, count={}", gameVersionCache.size());
        } catch (RuntimeException exception) {
            // Do not block startup; entries are loaded lazily on first read.
            log.warn("failed to preload game_version, will load on demand", exception);
        }
    }

    public GameVersion getGameVersion(String platform) {
        GameVersion gameVersion = gameVersionCache.get(platform);
        if (gameVersion != null) {
            return gameVersion;
        }
        gameVersion = gameVersionMapper.selectOne(Wrappers.<GameVersion>lambdaQuery().eq(GameVersion::getPlatform, platform));
        if (gameVersion == null) {
            return null;
        }
        // A concurrent write may have filled the cache meanwhile; keep that newer value.
        GameVersion existing = gameVersionCache.putIfAbsent(platform, gameVersion);
        return existing != null ? existing : gameVersion;
    }

    /**
     * All platforms in memory. Rows added to the DB by hand show up here after their first read or after restart.
     */
    public List<GameVersion> listGameVersions() {
        List<GameVersion> versions = new ArrayList<>(gameVersionCache.values());
        versions.sort(Comparator.comparing(GameVersion::getPlatform));
        return versions;
    }

    /**
     * Insert or replace the version row of a platform. Blank reviewClientVersion clears it (NULL). Blank patchUrl means no patch.
     * Changing clientVersion (a new full package) drops the previous patch.
     */
    public void saveGameVersion(String platform, String clientVersion, String resourceVersion, String reviewClientVersion,
                                String patchUrl, String patchSha256, long patchSize) {
        if (StringUtils.isBlank(platform)) {
            throw new IllegalArgumentException("platform is required");
        }
        platform = normalizePlatform(platform);
        if (GamePlatform.of(platform) == null) {
            throw new IllegalArgumentException("unsupported platform " + platform);
        }
        if (StringUtils.isBlank(clientVersion) || !VERSION_PATTERN.matcher(clientVersion.trim()).matches()) {
            throw new IllegalArgumentException("client version format is invalid");
        }
        if (StringUtils.isBlank(resourceVersion) || !VERSION_PATTERN.matcher(resourceVersion.trim()).matches()) {
            throw new IllegalArgumentException("client resource version format is invalid");
        }
        String review = StringUtils.isBlank(reviewClientVersion) ? null : reviewClientVersion.trim();
        if (review != null && !VERSION_PATTERN.matcher(review).matches()) {
            throw new IllegalArgumentException("review client version format is invalid");
        }
        patchUrl = patchUrl == null ? "" : patchUrl.trim();
        patchSha256 = patchSha256 == null ? "" : patchSha256.trim();
        if (patchUrl.isEmpty()) {
            if (!patchSha256.isEmpty() || patchSize != 0) {
                throw new IllegalArgumentException("patch url is required");
            }
        } else if (patchUrl.length() > PATCH_URL_MAX_LENGTH || !patchUrl.startsWith("https://") && !patchUrl.startsWith("http://")) {
            throw new IllegalArgumentException("patch url is invalid");
        } else if (!SHA256_PATTERN.matcher(patchSha256).matches()) {
            throw new IllegalArgumentException("patch sha256 must be 64 lower case hex characters");
        } else if (patchSize <= 0) {
            throw new IllegalArgumentException("patch size is invalid");
        }
        synchronized (gameVersionCache) {
            GameVersion previous = getGameVersion(platform);
            if (previous != null) {
                if (compareVersions(clientVersion.trim(), previous.getClientVersion().trim()) == 0) {
                    checkPatchChange(previous, resourceVersion.trim(), patchSha256);
                } else if (patchSha256.isEmpty() || patchSha256.equals(previous.getPatchSha256())) {
                    patchUrl = "";
                    patchSha256 = "";
                    patchSize = 0;
                } else {
                    throw new IllegalArgumentException("a new client version cannot be saved together with a patch");
                }
            }
            OffsetDateTime now = OffsetDateTime.now();
            GameVersion gameVersion = new GameVersion();
            gameVersion.setId(previous == null ? null : previous.getId());
            gameVersion.setPlatform(platform);
            gameVersion.setClientVersion(clientVersion.trim());
            gameVersion.setResourceVersion(resourceVersion.trim());
            gameVersion.setPatchUrl(patchUrl);
            gameVersion.setPatchSha256(patchSha256);
            gameVersion.setPatchSize(patchSize);
            gameVersion.setReviewClientVersion(review);
            gameVersion.setCreatedAt(previous == null ? now : previous.getCreatedAt());
            gameVersion.setUpdatedAt(now);

            // Memory first, then DB.
            gameVersionCache.put(platform, gameVersion);
            try {
                int updated = gameVersionMapper.update(gameVersion, Wrappers.<GameVersion>lambdaUpdate().eq(GameVersion::getPlatform, platform));
                if (updated == 0) {
                    gameVersionMapper.insert(gameVersion);
                }
            } catch (RuntimeException exception) {
                // Roll memory back so it does not diverge from DB.
                if (previous == null) {
                    gameVersionCache.remove(platform, gameVersion);
                } else {
                    gameVersionCache.put(platform, previous);
                }
                throw exception;
            }
        }
    }

    /**
     * Same client version: a patch carries its resource version inside, so a new patch needs another resource version and the same patch keeps it.
     * Without this a client would download a patch that never brings it to resource_version. No patch: the resource version cannot be raised,
     * and withdrawing the current patch must lower it.
     */
    private void checkPatchChange(GameVersion previous, String resourceVersion, String patchSha256) {
        int change = compareVersions(resourceVersion, previous.getResourceVersion().trim());
        if (patchSha256.isEmpty()) {
            if (change > 0) {
                throw new IllegalArgumentException("a higher resource version requires a patch");
            }
            if (change == 0 && previous.hasPatch()) {
                throw new IllegalArgumentException("removing the patch requires a lower resource version");
            }
        } else if (patchSha256.equals(previous.getPatchSha256())) {
            if (change != 0) {
                throw new IllegalArgumentException("changing the resource version requires a new patch");
            }
        } else if (change == 0) {
            throw new IllegalArgumentException("a new patch requires a new resource version");
        }
    }

    /**
     * A client whose version equals the platform's review_client_version is a review build: it needs no update and goes to review servers.
     * An older client needs a full package. A client on exactly client_version with an older resource version needs the patch, if there is one.
     */
    public VersionCheckResult checkVersion(String platform, String clientVersion, String resourceVersion) {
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
        platform = normalizePlatform(platform);
        GameVersion gameVersion = getGameVersion(platform);
        if (gameVersion == null) {
            throw new IllegalStateException("server version is not configured, platform=" + platform);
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
        String reviewClientVersion = gameVersion.getReviewClientVersion();
        if (StringUtils.isNotBlank(reviewClientVersion) && compareVersions(clientVersion, reviewClientVersion.trim()) == 0) {
            return new VersionCheckResult(platform, serverClientVersion, serverResourceVersion, false, false, "", "", 0, true);
        }
        boolean needClientUpdate = compareVersions(clientVersion, serverClientVersion) < 0;
        boolean needResourceUpdate = gameVersion.hasPatch()
                && compareVersions(clientVersion, serverClientVersion) == 0
                && compareVersions(resourceVersion, serverResourceVersion) < 0;
        if (!needResourceUpdate) {
            return new VersionCheckResult(platform, serverClientVersion, serverResourceVersion, needClientUpdate, false, "", "", 0, false);
        }
        return new VersionCheckResult(platform, serverClientVersion, serverResourceVersion, false, true,
                gameVersion.getPatchUrl(), gameVersion.getPatchSha256(), gameVersion.getPatchSize(), false);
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

    /**
     * @param platform normalized platform
     * @param review the client is the platform's review build
     */
    public record VersionCheckResult(String platform, String serverClientVersion, String serverResourceVersion,
                                     boolean needClientUpdate, boolean needResourceUpdate,
                                     String patchUrl, String patchSha256, long patchSize, boolean review) {}
}
