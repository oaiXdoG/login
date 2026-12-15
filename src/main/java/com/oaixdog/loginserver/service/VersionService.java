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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class VersionService {

    private static final Logger log = LoggerFactory.getLogger(VersionService.class);

    private static final Pattern VERSION_PATTERN = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+");

    private final GameVersionMapper gameVersionMapper;

    private final ClientPatchMapper clientPatchMapper;

    private final TransactionTemplate transactionTemplate;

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

    // 按主键 id 修改资源版本和审核版本，客户端版本只能通过发布新版本修改
    public void updateGameVersion(GameVersion gameVersion) {
        GameVersion exist = gameVersionMapper.selectById(gameVersion.getId());
        if (exist == null) {
            throw new BusinessException("game version not found, id=" + gameVersion.getId());
        }
        if (!exist.getClientVersion().equals(gameVersion.getClientVersion())) {
            throw new BusinessException("clientVersion can only be changed by publish, current " + exist.getClientVersion());
        }
        checkResourceVersion(exist.getPlatformId(), exist.getClientVersion(), gameVersion.getResourceVersion());

        gameVersion.setPlatformId(exist.getPlatformId());
        gameVersionMapper.update(null, Wrappers.lambdaUpdate(GameVersion.class)
                .eq(GameVersion::getId, gameVersion.getId())
                .set(GameVersion::getResourceVersion, gameVersion.getResourceVersion())
                .set(GameVersion::getReviewClientVersion, gameVersion.getReviewClientVersion())
                .set(GameVersion::getUpdatedAt, OffsetDateTime.now()));
    }

    // 发布新版本：换客户端版本和资源版本，清空审核版本，废弃这个平台所有生效的补丁
    public void publishGameVersion(int id, String clientVersion, String resourceVersion) {
        GameVersion exist = gameVersionMapper.selectById(id);
        if (exist == null) {
            throw new BusinessException("game version not found, id=" + id);
        }
        if (compareVersions(clientVersion, exist.getClientVersion()) == 0) {
            throw new BusinessException("clientVersion is the same as current " + exist.getClientVersion());
        }
        checkResourceVersion(exist.getPlatformId(), clientVersion, resourceVersion);

        OffsetDateTime now = OffsetDateTime.now();
        transactionTemplate.executeWithoutResult(transaction -> {
            gameVersionMapper.update(null, Wrappers.lambdaUpdate(GameVersion.class)
                    .eq(GameVersion::getId, id)
                    .set(GameVersion::getClientVersion, clientVersion)
                    .set(GameVersion::getResourceVersion, resourceVersion)
                    .set(GameVersion::getReviewClientVersion, null)
                    .set(GameVersion::getUpdatedAt, now));
            clientPatchMapper.update(null, Wrappers.lambdaUpdate(ClientPatch.class)
                    .eq(ClientPatch::getPlatformId, exist.getPlatformId())
                    .eq(ClientPatch::getActive, true)
                    .set(ClientPatch::getActive, false)
                    .set(ClientPatch::getUpdatedAt, now));
        });
        log.info("game version published, id={}, platformId={}, clientVersion={} -> {}, resourceVersion={} -> {}",
                id, exist.getPlatformId(), exist.getClientVersion(), clientVersion, exist.getResourceVersion(), resourceVersion);
    }

    // 资源版本不能低于这个客户端版本最近一次全量的补丁
    private void checkResourceVersion(int platformId, String clientVersion, String resourceVersion) {
        ClientPatch lastFull = clientPatchMapper.selectOne(Wrappers.lambdaQuery(ClientPatch.class)
                .eq(ClientPatch::getPlatformId, platformId)
                .eq(ClientPatch::getClientVersion, clientVersion)
                .eq(ClientPatch::getStatus, PatchStatus.Full)
                .orderByDesc(ClientPatch::getCreatedAt)
                .last("LIMIT 1"));
        if (lastFull != null && compareVersions(resourceVersion, lastFull.getResourceVersion()) < 0) {
            throw new BusinessException("resourceVersion can not be lower than published patch " + lastFull.getResourceVersion());
        }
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
