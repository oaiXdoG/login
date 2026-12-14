package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class VersionService implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(VersionService.class);
    private static final Pattern VERSION_PATTERN = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+");
    private static final Pattern SHA256_PATTERN = Pattern.compile("[0-9a-f]{64}");
    private static final int PATCH_URL_MAX_LENGTH = 512;

    private final GameVersionMapper gameVersionMapper;

    //启动就加载到内存,并且所有的操作都是 先操作内存 在db ，所以直接去db ，如果是多实例，内存就替换成redis ，这样单节点和多节点的都可以处理
    private final Map<Integer, GameVersion> gameVersionCache = new ConcurrentHashMap<>();

    private final Map<Integer, GameVersion> gameVersionIdCache = new ConcurrentHashMap<>();

    @Override
    public void afterPropertiesSet() {
        try {
            List<GameVersion> gameVersions = gameVersionMapper.selectList(null);
            for (GameVersion gameVersion : gameVersions) {
                gameVersionCache.put(gameVersion.getPlatformId(), gameVersion);
                gameVersionIdCache.put(gameVersion.getId(), gameVersion);
            }
            log.info("preloaded game_version, count={}", gameVersionCache.size());
        } catch (RuntimeException exception) {
            log.warn("failed to preload game_version, will load on demand", exception);
        }
    }

    public GameVersion getGameVersion(int platformId) {
        return gameVersionCache.get(platformId);
    }

    // 按条件筛选平台版本并按 id 升序排列（-1 表示不筛选）
    public List<GameVersion> listGameVersions(int platformId) {
        List<GameVersion> versions = new ArrayList<>();
        for (GameVersion version : gameVersionCache.values()) {
            if (platformId != -1 && version.getPlatformId() != platformId) {
                continue;
            }
            versions.add(version);
        }
        versions.sort(Comparator.comparing(GameVersion::getId));
        return versions;
    }

    // 新增平台版本，同平台已存在则报错
    public synchronized void addGameVersion(GameVersion gameVersion) {
        if (gameVersionCache.containsKey(gameVersion.getPlatformId())) {
            throw new BusinessException("platform version already exists: " + gameVersion.getPlatformId());
        }
        OffsetDateTime now = OffsetDateTime.now();
        gameVersion.setId(null);
        gameVersion.setCreatedAt(now);
        gameVersion.setUpdatedAt(now);
        gameVersionMapper.insert(gameVersion);
        gameVersionCache.put(gameVersion.getPlatformId(), gameVersion);
        gameVersionIdCache.put(gameVersion.getId(), gameVersion);
    }

    // 按主键 id 修改平台版本并同步缓存（不允许修改 platformId）
    public synchronized void updateGameVersion(GameVersion gameVersion) {
        GameVersion exist = gameVersionIdCache.get(gameVersion.getId());
        if (exist == null) {
            throw new BusinessException("game version not found, id=" + gameVersion.getId());
        }
        OffsetDateTime now = OffsetDateTime.now();
        gameVersion.setPlatformId(exist.getPlatformId());
        gameVersion.setCreatedAt(exist.getCreatedAt());
        gameVersion.setUpdatedAt(now);
        gameVersionMapper.update(null, Wrappers.lambdaUpdate(GameVersion.class)
                .eq(GameVersion::getId, gameVersion.getId())
                .set(GameVersion::getClientVersion, gameVersion.getClientVersion())
                .set(GameVersion::getResourceVersion, gameVersion.getResourceVersion())
                .set(GameVersion::getReviewClientVersion, gameVersion.getReviewClientVersion())
                .set(GameVersion::getUpdatedAt, now));
        gameVersionCache.put(exist.getPlatformId(), gameVersion);
        gameVersionIdCache.put(gameVersion.getId(), gameVersion);
    }

    // 补丁全量时同步更新平台资源版本
    public synchronized void updateResourceVersion(int platformId, String resourceVersion) {
        GameVersion exist = gameVersionCache.get(platformId);
        if (exist == null) {
            throw new BusinessException("platform version is missing, platformId=" + platformId);
        }
        OffsetDateTime now = OffsetDateTime.now();
        exist.setResourceVersion(resourceVersion);
        exist.setUpdatedAt(now);
        gameVersionMapper.update(null, Wrappers.lambdaUpdate(GameVersion.class)
                .eq(GameVersion::getId, exist.getId())
                .set(GameVersion::getResourceVersion, resourceVersion)
                .set(GameVersion::getUpdatedAt, now));
    }



    public int compareVersions(String clientVersion, String serverVersion) {
        if (StringUtils.isBlank(clientVersion) || StringUtils.isBlank(serverVersion)) {
            return Boolean.compare(StringUtils.isNotBlank(clientVersion), StringUtils.isNotBlank(serverVersion));
        }
        String[] clientParts = clientVersion.trim().split("\\.");
        String[] serverParts = serverVersion.trim().split("\\.");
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

    public boolean versionInvalid(String version) {
        return StringUtils.isBlank(version) || !VERSION_PATTERN.matcher(version).matches();
    }

}
