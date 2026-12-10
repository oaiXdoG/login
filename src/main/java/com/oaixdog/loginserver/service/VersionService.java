package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.GamePatch;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.GamePatchMapper;
import com.oaixdog.loginserver.mapper.GameVersionMapper;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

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
    private final GamePatchMapper gamePatchMapper;
    private final GameServerService gameServerService;
    private final TransactionTemplate transactionTemplate;

    // In-memory copy of game_version, keyed by platform. Read memory first, write memory before DB.
    // Every write of game_version and game_patch holds its monitor.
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
     * Insert or replace the version row of a platform. Blank reviewClientVersion clears it (NULL).
     * For the same client version, the resource version can only be raised to a published patch; otherwise clients would be told to update with nothing to download.
     */
    public void saveGameVersion(String platform, String clientVersion, String resourceVersion, String reviewClientVersion) {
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
        synchronized (gameVersionCache) {
            GameVersion previous = getGameVersion(platform);
            if (previous != null && compareVersions(clientVersion.trim(), previous.getClientVersion().trim()) == 0
                    && compareVersions(resourceVersion.trim(), previous.getResourceVersion().trim()) > 0
                    && findPublishedPatch(listPatches(platform, previous.getClientVersion()), resourceVersion.trim()) == null) {
                throw new IllegalArgumentException("resource version " + resourceVersion.trim() + " has no published patch, publish a patch to raise it");
            }
            OffsetDateTime now = OffsetDateTime.now();
            GameVersion gameVersion = new GameVersion();
            gameVersion.setId(previous == null ? null : previous.getId());
            gameVersion.setPlatform(platform);
            gameVersion.setClientVersion(clientVersion.trim());
            gameVersion.setResourceVersion(resourceVersion.trim());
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
     * The only version rule, used by /api/version and /api/login.
     * <ul>
     * <li>Not bound to a server and the version equals review_client_version: a review build, no update, review servers.</li>
     * <li>Older than client_version: needs a full package.</li>
     * <li>Otherwise the resource version must reach serverResourceVersion: resource_version of game_version, or for a user bound to a review server
     * the highest unpublished patch of this client version when it is higher. Without a patch row for it there is nothing to install, so no update.</li>
     * </ul>
     *
     * @param user the user of this client, null when unknown or new
     */
    public VersionCheckResult checkVersion(String platform, String clientVersion, String resourceVersion, LoginUser user) {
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

        Integer boundServerId = user == null ? null : user.getServerId();
        if (boundServerId == null && isReviewBuild(gameVersion, clientVersion)) {
            return new VersionCheckResult(platform, serverClientVersion, serverResourceVersion, false, false, "", "", 0, true);
        }
        List<GamePatch> patches = listPatches(platform, clientVersion);
        GamePatch patch = findPublishedPatch(patches, serverResourceVersion);
        if (boundServerId != null) {
            GameServer boundServer = gameServerService.getGameServer(boundServerId);
            GamePatch unpublished = findUnpublishedPatch(patches, serverResourceVersion);
            if (unpublished != null && boundServer != null && GameServer.GROUP_REVIEW.equals(boundServer.getServerGroup())) {
                patch = unpublished;
                serverResourceVersion = unpublished.getResourceVersion();
            }
        }
        if (compareVersions(clientVersion, serverClientVersion) < 0) {
            return new VersionCheckResult(platform, serverClientVersion, serverResourceVersion, true, false, "", "", 0, false);
        }
        if (patch == null || compareVersions(resourceVersion, serverResourceVersion) >= 0) {
            return new VersionCheckResult(platform, serverClientVersion, serverResourceVersion, false, false, "", "", 0, false);
        }
        return new VersionCheckResult(platform, serverClientVersion, serverResourceVersion, false, true,
                patch.getUrl(), patch.getSha256(), patch.getSize(), false);
    }

    /**
     * Whether checkVersion can answer differently for a bound user, so it is worth finding out who the client is.
     * That is the case with an unpublished patch, and for a review build that only stays exempt from an update while the user is not bound.
     */
    public boolean dependsOnUser(String platform, String clientVersion) {
        GameVersion gameVersion = getGameVersion(normalizePlatform(platform));
        String version = clientVersion.trim();
        List<GamePatch> patches = listPatches(gameVersion.getPlatform(), version);
        if (findUnpublishedPatch(patches, gameVersion.getResourceVersion().trim()) != null) {
            return true;
        }
        return isReviewBuild(gameVersion, version)
                && (compareVersions(version, gameVersion.getClientVersion().trim()) < 0
                || findPublishedPatch(patches, gameVersion.getResourceVersion().trim()) != null);
    }

    private boolean isReviewBuild(GameVersion gameVersion, String clientVersion) {
        String reviewClientVersion = gameVersion.getReviewClientVersion();
        return StringUtils.isNotBlank(reviewClientVersion) && compareVersions(clientVersion, reviewClientVersion.trim()) == 0;
    }

    /**
     * All patches, newest first.
     */
    public List<GamePatch> listPatches() {
        List<GamePatch> patches = new ArrayList<>(gamePatchMapper.selectList(null));
        patches.sort(Comparator.comparing(GamePatch::getId).reversed());
        return patches;
    }

    // Versions are compared as numbers (1.0.1 equals 1.0.01), so filter here. The table only has a handful of rows.
    private List<GamePatch> listPatches(String platform, String clientVersion) {
        return listPatches().stream()
                .filter(patch -> platform.equals(patch.getPlatform()) && compareVersions(patch.getClientVersion(), clientVersion) == 0)
                .toList();
    }

    private GamePatch findPublishedPatch(List<GamePatch> patches, String resourceVersion) {
        return patches.stream()
                .filter(patch -> patch.isPublished() && compareVersions(patch.getResourceVersion(), resourceVersion) == 0)
                .findFirst().orElse(null);
    }

    /** The highest unpublished patch above resourceVersion, or null. */
    private GamePatch findUnpublishedPatch(List<GamePatch> patches, String resourceVersion) {
        return patches.stream()
                .filter(patch -> !patch.isPublished() && compareVersions(patch.getResourceVersion(), resourceVersion) > 0)
                .max((left, right) -> compareVersions(left.getResourceVersion(), right.getResourceVersion()))
                .orElse(null);
    }

    /**
     * Add an unpublished patch (from admin).
     */
    public void addPatch(String platform, String clientVersion, String resourceVersion, String url, String sha256, long size) {
        platform = normalizePlatform(platform);
        if (GamePlatform.of(platform) == null) {
            throw new IllegalArgumentException("unsupported platform " + platform);
        }
        if (StringUtils.isBlank(clientVersion) || !VERSION_PATTERN.matcher(clientVersion).matches()) {
            throw new IllegalArgumentException("client version format is invalid");
        }
        if (StringUtils.isBlank(resourceVersion) || !VERSION_PATTERN.matcher(resourceVersion).matches()) {
            throw new IllegalArgumentException("client resource version format is invalid");
        }
        if (url == null || url.length() > PATCH_URL_MAX_LENGTH || !url.startsWith("https://") && !url.startsWith("http://")) {
            throw new IllegalArgumentException("patch url is invalid");
        }
        if (sha256 == null || !SHA256_PATTERN.matcher(sha256).matches()) {
            throw new IllegalArgumentException("patch sha256 must be 64 lower case hex characters");
        }
        if (size <= 0) {
            throw new IllegalArgumentException("patch size is invalid");
        }
        synchronized (gameVersionCache) {
            for (GamePatch patch : listPatches(platform, clientVersion)) {
                if (compareVersions(patch.getResourceVersion(), resourceVersion) == 0) {
                    throw new IllegalArgumentException("patch " + resourceVersion + " of client " + clientVersion + " already exists");
                }
            }
            GamePatch patch = new GamePatch();
            patch.setPlatform(platform);
            patch.setClientVersion(clientVersion);
            patch.setResourceVersion(resourceVersion);
            patch.setUrl(url);
            patch.setSha256(sha256);
            patch.setSize(size);
            patch.setCreatedAt(OffsetDateTime.now());
            gamePatchMapper.insert(patch);
        }
    }

    /**
     * Delete a patch that is not published (from admin).
     */
    public void removePatch(long id) {
        synchronized (gameVersionCache) {
            requireUnpublishedPatch(id);
            gamePatchMapper.deleteById(id);
        }
    }

    /**
     * Release a patch to everyone (from admin): resource_version becomes the patch's version and the patch is marked published, in one transaction.
     */
    public void publishPatch(long id) {
        synchronized (gameVersionCache) {
            GamePatch patch = requireUnpublishedPatch(id);
            GameVersion previous = getGameVersion(patch.getPlatform());
            if (previous == null || compareVersions(patch.getClientVersion(), previous.getClientVersion().trim()) != 0) {
                throw new IllegalArgumentException("patch is for client " + patch.getClientVersion() + ", current client version is "
                        + (previous == null ? "not configured" : previous.getClientVersion()));
            }
            if (compareVersions(patch.getResourceVersion(), previous.getResourceVersion().trim()) <= 0) {
                throw new IllegalArgumentException("patch " + patch.getResourceVersion() + " must be higher than current resource version " + previous.getResourceVersion());
            }
            GameVersion gameVersion = new GameVersion();
            gameVersion.setId(previous.getId());
            gameVersion.setPlatform(previous.getPlatform());
            gameVersion.setClientVersion(previous.getClientVersion());
            gameVersion.setResourceVersion(patch.getResourceVersion());
            gameVersion.setReviewClientVersion(previous.getReviewClientVersion());
            gameVersion.setCreatedAt(previous.getCreatedAt());
            gameVersion.setUpdatedAt(OffsetDateTime.now());
            patch.setPublished(true);
            transactionTemplate.executeWithoutResult(status -> {
                if (gameVersionMapper.update(gameVersion, Wrappers.<GameVersion>lambdaUpdate().eq(GameVersion::getPlatform, gameVersion.getPlatform())) != 1
                        || gamePatchMapper.updateById(patch) != 1) {
                    throw new IllegalStateException("game_version or game_patch row is gone");
                }
            });
            // DB first here: clients must not see the new version before the patch row is committed.
            gameVersionCache.put(gameVersion.getPlatform(), gameVersion);
        }
    }

    private GamePatch requireUnpublishedPatch(long id) {
        GamePatch patch = gamePatchMapper.selectById(id);
        if (patch == null) {
            throw new IllegalArgumentException("patch not found");
        }
        if (patch.isPublished()) {
            throw new IllegalArgumentException("patch is already published");
        }
        return patch;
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
     * @param patchUrl patch fields are set only when needResourceUpdate is true, otherwise empty / 0
     * @param review an unbound user with the platform's review build
     */
    public record VersionCheckResult(String platform, String serverClientVersion, String serverResourceVersion,
                                     boolean needClientUpdate, boolean needResourceUpdate,
                                     String patchUrl, String patchSha256, long patchSize, boolean review) {}
}
