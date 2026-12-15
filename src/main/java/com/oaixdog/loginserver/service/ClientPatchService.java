package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.constants.PatchStatus;
import com.oaixdog.loginserver.entity.ClientPatch;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.ClientPatchMapper;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ClientPatchService {

    private final ClientPatchMapper clientPatchMapper;

    private final VersionService versionService;

    private final TransactionTemplate transactionTemplate;

    // 白名单有灰度补丁就拿灰度补丁，否则拿全量补丁
    public ClientPatch getClientPatch(int platformId, String clientVersion, boolean whiteIp) {
        if (whiteIp) {
            ClientPatch grayPatch = findActivePatch(platformId, clientVersion, PatchStatus.Gray);
            if (grayPatch != null) {
                return grayPatch;
            }
        }
        return findActivePatch(platformId, clientVersion, PatchStatus.Full);
    }

    private ClientPatch findActivePatch(int platformId, String clientVersion, int status) {
        return clientPatchMapper.selectOne(Wrappers.lambdaQuery(ClientPatch.class)
                .eq(ClientPatch::getPlatformId, platformId)
                .eq(ClientPatch::getClientVersion, clientVersion)
                .eq(ClientPatch::getStatus, status)
                .eq(ClientPatch::getActive, true)
                .orderByDesc(ClientPatch::getCreatedAt)
                .last("LIMIT 1"));
    }

    // 按条件统计补丁总数（int 条件 -1 不筛选，clientVersion 为空不筛选）
    public long countPatches(int platformId, String clientVersion, int status, int active) {
        LambdaQueryWrapper<ClientPatch> query = Wrappers.lambdaQuery(ClientPatch.class);
        if (platformId != -1) {
            query.eq(ClientPatch::getPlatformId, platformId);
        }
        if (StringUtils.isNotBlank(clientVersion)) {
            query.eq(ClientPatch::getClientVersion, clientVersion);
        }
        if (status != -1) {
            query.eq(ClientPatch::getStatus, status);
        }
        if (active != -1) {
            query.eq(ClientPatch::getActive, active == 1);
        }
        return clientPatchMapper.selectCount(query);
    }

    // 按条件分页查询补丁，按创建时间降序（id 降序）
    public List<ClientPatch> listPatches(int page, int pageSize, int platformId, String clientVersion, int status, int active) {
        LambdaQueryWrapper<ClientPatch> query = Wrappers.lambdaQuery(ClientPatch.class);
        if (platformId != -1) {
            query.eq(ClientPatch::getPlatformId, platformId);
        }
        if (StringUtils.isNotBlank(clientVersion)) {
            query.eq(ClientPatch::getClientVersion, clientVersion);
        }
        if (status != -1) {
            query.eq(ClientPatch::getStatus, status);
        }
        if (active != -1) {
            query.eq(ClientPatch::getActive, active == 1);
        }
        query.orderByDesc(ClientPatch::getId);
        if (pageSize > 0) {
            int offset = (Math.max(1, page) - 1) * pageSize;
            query.last("LIMIT " + pageSize + " OFFSET " + offset);
        }
        return clientPatchMapper.selectList(query);
    }

    // 上传补丁：active=true，status=0
    public void addPatch(ClientPatch patch) {
        // 同平台还有上传或灰度中的补丁，不能再上传
        ClientPatch unfinished = clientPatchMapper.selectOne(Wrappers.lambdaQuery(ClientPatch.class)
                .eq(ClientPatch::getPlatformId, patch.getPlatformId())
                .eq(ClientPatch::getActive, true)
                .in(ClientPatch::getStatus, PatchStatus.Upload, PatchStatus.Gray)
                .last("LIMIT 1"));
        if (unfinished != null) {
            throw new BusinessException("platform has an unfinished patch, id=" + unfinished.getId() + ", resourceVersion=" + unfinished.getResourceVersion());
        }

        OffsetDateTime now = OffsetDateTime.now();
        patch.setId(null);
        patch.setActive(true);
        patch.setStatus(PatchStatus.Upload);
        patch.setCreatedAt(now);
        patch.setUpdatedAt(now);
        clientPatchMapper.insert(patch);
    }

    // 修改补丁状态：1 灰度（0 -> 1），2 全量（1 -> 2，并同步更新 game_version.resource_version）
    public void updatePatchStatus(int id, int status) {
        ClientPatch patch = clientPatchMapper.selectById(id);
        if (patch == null || !patch.getActive()) {
            throw new BusinessException("patch not found or inactive, id=" + id);
        }
        if (status == PatchStatus.Gray) {
            if (patch.getStatus() != PatchStatus.Upload) {
                throw new BusinessException("only uploaded patch can move to gray");
            }
        } else if (status == PatchStatus.Full) {
            if (patch.getStatus() != PatchStatus.Gray) {
                throw new BusinessException("only gray patch can move to full");
            }
        } else {
            throw new BusinessException("status is invalid: " + status);
        }
        GameVersion gameVersion = versionService.getGameVersion(patch.getPlatformId());
        if (gameVersion == null) {
            throw new BusinessException("platform version is missing, platformId=" + patch.getPlatformId());
        }
        // 补丁的客户端版本必须是当前线上版本
        if (!patch.getClientVersion().equals(gameVersion.getClientVersion())) {
            throw new BusinessException("clientVersion does not match platform clientVersion " + gameVersion.getClientVersion());
        }

        OffsetDateTime now = OffsetDateTime.now();
        transactionTemplate.executeWithoutResult(transaction -> {
            // 带上原来的状态做条件，两个人同时操作只有一个成功
            int rows = clientPatchMapper.update(null, Wrappers.lambdaUpdate(ClientPatch.class)
                    .eq(ClientPatch::getId, id)
                    .eq(ClientPatch::getStatus, patch.getStatus())
                    .eq(ClientPatch::getActive, true)
                    .set(ClientPatch::getStatus, status)
                    .set(ClientPatch::getUpdatedAt, now));
            if (rows == 0) {
                throw new BusinessException("patch has been changed, id=" + id);
            }
            if (status == PatchStatus.Full) {
                // 全量后这个平台只留当前补丁，其他生效的全部废弃
                clientPatchMapper.update(null, Wrappers.lambdaUpdate(ClientPatch.class)
                        .eq(ClientPatch::getPlatformId, patch.getPlatformId())
                        .ne(ClientPatch::getId, id)
                        .eq(ClientPatch::getActive, true)
                        .set(ClientPatch::getActive, false)
                        .set(ClientPatch::getUpdatedAt, now));
                versionService.updateResourceVersion(patch.getPlatformId(), patch.getResourceVersion());
            }
        });
    }

    // 废弃：active 改成 false
    public void discardPatch(int id) {
        int rows = clientPatchMapper.update(null, Wrappers.lambdaUpdate(ClientPatch.class)
                .eq(ClientPatch::getId, id)
                .eq(ClientPatch::getActive, true)
                .set(ClientPatch::getActive, false)
                .set(ClientPatch::getUpdatedAt, OffsetDateTime.now()));
        if (rows == 0) {
            throw new BusinessException("patch not found or inactive, id=" + id);
        }
    }
}
