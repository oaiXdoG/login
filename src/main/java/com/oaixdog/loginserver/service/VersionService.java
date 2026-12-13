package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.GamePatch;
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

    @Override
    public void afterPropertiesSet() {
        try {
            List<GameVersion> gameVersions = gameVersionMapper.selectList(null);
            for (GameVersion gameVersion : gameVersions) {
                gameVersionCache.put(gameVersion.getPlatformId(), gameVersion);
            }
            log.info("preloaded game_version, count={}", gameVersionCache.size());
        } catch (RuntimeException exception) {
            log.warn("failed to preload game_version, will load on demand", exception);
        }
    }

    public GameVersion getGameVersion(int platformId) {
        return gameVersionCache.get(platformId);
    }



    public int compareVersions(String clientVersion, String serverVersion) {
        // A blank version is lower than any version; two blank versions are equal.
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
        if (StringUtils.isBlank(version)) {
            return false;
        }
        return !VERSION_PATTERN.matcher(version.trim()).matches();
    }

    /**
     * @param platform normalized platform
     * @param patchUrl patch fields are set only when needResourceUpdate is true, otherwise empty / 0
     * @param review   the platform's review build
     */
    public record VersionCheckResult(String platform, String serverClientVersion, String serverResourceVersion,
                                     boolean needClientUpdate, boolean needResourceUpdate,
                                     String patchUrl, String patchSha256, long patchSize, boolean review) {
    }
}
