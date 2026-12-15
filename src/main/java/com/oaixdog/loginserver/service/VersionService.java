package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.constants.PatchStatus;
import com.oaixdog.loginserver.entity.ClientPatch;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.ClientPatchMapper;
import com.oaixdog.loginserver.mapper.GameVersionMapper;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class VersionService {

    private static final Pattern VERSION_PATTERN = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+");

    private final GameVersionMapper gameVersionMapper;

    private final ClientPatchMapper clientPatchMapper;

    public GameVersion getGameVersion(int platformId) {
        return gameVersionMapper.selectOne(Wrappers.lambdaQuery(GameVersion.class)
                .eq(GameVersion::getPlatformId, platformId));
    }

    // 按条件筛选平台版本并按 id 升序排列（-1 表示不筛选）
    public List<GameVersion> listGameVersions(int platformId) {
        LambdaQueryWrapper<GameVersion> query = Wrappers.lambdaQuery(GameVersion.class);
        if (platformId != -1) {
            query.eq(GameVersion::getPlatformId, platformId);
        }
        query.orderByAsc(GameVersion::getId);
        return gameVersionMapper.selectList(query);
    }

    // 新增平台版本，同平台已存在则报错
    public void addGameVersion(GameVersion gameVersion) {
        if (getGameVersion(gameVersion.getPlatformId()) != null) {
            throw new BusinessException("platform version already exists: " + gameVersion.getPlatformId());
        }
        OffsetDateTime now = OffsetDateTime.now();
        gameVersion.setId(null);
        gameVersion.setCreatedAt(now);
        gameVersion.setUpdatedAt(now);
        gameVersionMapper.insert(gameVersion);
    }

    // 按主键 id 修改平台版本（不允许修改 platformId）
    public void updateGameVersion(GameVersion gameVersion) {
        GameVersion exist = gameVersionMapper.selectById(gameVersion.getId());
        if (exist == null) {
            throw new BusinessException("game version not found, id=" + gameVersion.getId());
        }
        // 资源版本不能低于这个客户端版本最近一次全量的补丁
        ClientPatch lastFull = clientPatchMapper.selectOne(Wrappers.lambdaQuery(ClientPatch.class)
                .eq(ClientPatch::getPlatformId, exist.getPlatformId())
                .eq(ClientPatch::getClientVersion, gameVersion.getClientVersion())
                .eq(ClientPatch::getStatus, PatchStatus.Full)
                .orderByDesc(ClientPatch::getCreatedAt)
                .last("LIMIT 1"));
        if (lastFull != null && compareVersions(gameVersion.getResourceVersion(), lastFull.getResourceVersion()) < 0) {
            throw new BusinessException("resourceVersion can not be lower than published patch " + lastFull.getResourceVersion());
        }
        gameVersion.setPlatformId(exist.getPlatformId());
        gameVersionMapper.update(null, Wrappers.lambdaUpdate(GameVersion.class)
                .eq(GameVersion::getId, gameVersion.getId())
                .set(GameVersion::getClientVersion, gameVersion.getClientVersion())
                .set(GameVersion::getResourceVersion, gameVersion.getResourceVersion())
                .set(GameVersion::getReviewClientVersion, gameVersion.getReviewClientVersion())
                .set(GameVersion::getUpdatedAt, OffsetDateTime.now()));
    }

    // 补丁全量时同步更新平台资源版本
    public void updateResourceVersion(int platformId, String resourceVersion) {
        int rows = gameVersionMapper.update(null, Wrappers.lambdaUpdate(GameVersion.class)
                .eq(GameVersion::getPlatformId, platformId)
                .set(GameVersion::getResourceVersion, resourceVersion)
                .set(GameVersion::getUpdatedAt, OffsetDateTime.now()));
        if (rows == 0) {
            throw new BusinessException("platform version is missing, platformId=" + platformId);
        }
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
