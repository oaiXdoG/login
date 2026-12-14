package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.constants.PatchStatus;
import com.oaixdog.loginserver.entity.ClientPatch;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.ClientPatchMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class ClientPatchService implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(ClientPatchService.class);

    private final ClientPatchMapper clientPatchMapper;

    private final VersionService versionService;

    private final ConcurrentHashMap<Integer, ClientPatch> clientPatchMap = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<Integer, ConcurrentHashMap<Integer, ClientPatch>> platform2IdClientPatchMap = new ConcurrentHashMap<>();

    @Override
    public void afterPropertiesSet() {
        List<ClientPatch> clientPatches = clientPatchMapper.selectList(Wrappers.<ClientPatch>lambdaQuery().eq(ClientPatch::getActive, true));
        for (ClientPatch clientPatch : clientPatches) {
            clientPatchMap.put(clientPatch.getId(), clientPatch);
            platform2IdClientPatchMap.computeIfAbsent(clientPatch.getPlatformId(), key -> new ConcurrentHashMap<>()).put(clientPatch.getId(), clientPatch);
        }
        log.info("preloaded client_patch, count={}", clientPatchMap.size());
    }

    public ClientPatch getClientPatch(int platformId, String clientVersion, boolean whiteIp) {
        ConcurrentHashMap<Integer, ClientPatch> patches = platform2IdClientPatchMap.get(platformId);
        if (patches == null) {
            return null;
        }
        ClientPatch fullPatch = null;
        for (ClientPatch patch : patches.values()) {
            if (!patch.getActive()) {
                continue;
            }
            if (!patch.getClientVersion().equals(clientVersion)) {
                continue;
            }
            if (whiteIp && patch.getStatus() == PatchStatus.Gray) {
                return patch;
            }
            if (patch.getStatus() == PatchStatus.Full) {
                fullPatch = patch;
            }
        }
        return fullPatch;
    }

    // 列出全部补丁（含历史废弃记录），最新的在前
    public List<ClientPatch> listPatches() {
        return clientPatchMapper.selectList(Wrappers.lambdaQuery(ClientPatch.class).orderByDesc(ClientPatch::getId));
    }

    // 上传补丁：active=true，status=0；自动废弃同平台同客户端版本旧的上传补丁
    public synchronized void addPatch(ClientPatch patch) {
        OffsetDateTime now = OffsetDateTime.now();
        discardSameStatus(patch.getPlatformId(), patch.getClientVersion(), PatchStatus.Upload, now);
        patch.setId(null);
        patch.setActive(true);
        patch.setStatus(PatchStatus.Upload);
        patch.setCreatedAt(now);
        patch.setUpdatedAt(now);
        clientPatchMapper.insert(patch);
        clientPatchMap.put(patch.getId(), patch);
        platform2IdClientPatchMap.computeIfAbsent(patch.getPlatformId(), key -> new ConcurrentHashMap<>()).put(patch.getId(), patch);
    }

    // 修改补丁状态：1 灰度（0 -> 1），2 全量（1 -> 2，并同步更新 game_version.resource_version）
    public synchronized void updatePatchStatus(int id, int status) {
        ClientPatch patch = clientPatchMap.get(id);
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
            if (versionService.getGameVersion(patch.getPlatformId()) == null) {
                throw new BusinessException("platform version is missing, platformId=" + patch.getPlatformId());
            }
        } else {
            throw new BusinessException("status is invalid: " + status);
        }

        OffsetDateTime now = OffsetDateTime.now();
        discardSameStatus(patch.getPlatformId(), patch.getClientVersion(), status, now);
        patch.setStatus(status);
        patch.setUpdatedAt(now);
        clientPatchMapper.updateById(patch);
        if (status == PatchStatus.Full) {
            versionService.updateResourceVersion(patch.getPlatformId(), patch.getResourceVersion());
        }
    }

    // 废弃：active 改成 false，从生效缓存移除
    public synchronized void discardPatch(int id) {
        ClientPatch patch = clientPatchMap.get(id);
        if (patch == null || !patch.getActive()) {
            throw new BusinessException("patch not found or inactive, id=" + id);
        }
        OffsetDateTime now = OffsetDateTime.now();
        patch.setActive(false);
        patch.setUpdatedAt(now);
        clientPatchMapper.updateById(patch);
        clientPatchMap.remove(id);
        ConcurrentHashMap<Integer, ClientPatch> platformPatches = platform2IdClientPatchMap.get(patch.getPlatformId());
        if (platformPatches != null) {
            platformPatches.remove(id);
        }
    }

    private void discardSameStatus(int platformId, String clientVersion, int status, OffsetDateTime now) {
        ConcurrentHashMap<Integer, ClientPatch> platformPatches = platform2IdClientPatchMap.get(platformId);
        if (platformPatches == null) {
            return;
        }
        for (ClientPatch old : platformPatches.values()) {
            if (old.getActive() && old.getClientVersion().equals(clientVersion) && old.getStatus() == status) {
                old.setActive(false);
                old.setUpdatedAt(now);
                clientPatchMapper.updateById(old);
                clientPatchMap.remove(old.getId());
                platformPatches.remove(old.getId());
            }
        }
    }
}
