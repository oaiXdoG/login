package com.oaixdog.loginserver.controller.admin;

import com.oaixdog.loginserver.constants.PatchStatus;
import com.oaixdog.loginserver.entity.ClientPatch;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.service.ClientPatchService;
import com.oaixdog.loginserver.service.GamePlatformService;
import com.oaixdog.loginserver.service.VersionService;
import com.oaixdog.protocol.login.ClientPatchAdd;
import com.oaixdog.protocol.login.ClientPatchDiscard;
import com.oaixdog.protocol.login.ClientPatchInfo;
import com.oaixdog.protocol.login.ClientPatchList;
import com.oaixdog.protocol.login.ClientPatchListResult;
import com.oaixdog.protocol.login.ClientPatchUpdateStatus;
import com.zfoo.net.NetContext;
import com.zfoo.net.anno.PacketReceiver;
import com.zfoo.net.packet.common.Message;
import com.zfoo.net.router.attachment.SignalAttachment;
import com.zfoo.net.session.Session;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
public class AdminPatchController {

    private static final Logger log = LoggerFactory.getLogger(AdminPatchController.class);

    private final ClientPatchService clientPatchService;

    private final GamePlatformService gamePlatformService;

    private final VersionService versionService;

    @PacketReceiver
    public void atClientPatchList(Session session, ClientPatchList request, SignalAttachment attachment) {
        long total = clientPatchService.countPatches(
                request.getPlatformId(), request.getClientVersion(), request.getStatus(), request.getActive());
        List<ClientPatch> pageList = clientPatchService.listPatches(
                request.getPage(), request.getPageSize(),
                request.getPlatformId(), request.getClientVersion(), request.getStatus(), request.getActive());

        List<ClientPatchInfo> patches = new ArrayList<>();
        for (ClientPatch patch : pageList) {
            ClientPatchInfo info = new ClientPatchInfo();
            info.setId(patch.getId());
            info.setPlatformId(patch.getPlatformId());
            info.setClientVersion(patch.getClientVersion());
            info.setResourceVersion(patch.getResourceVersion());
            info.setUrl(patch.getUrl());
            info.setSha256(patch.getSha256());
            info.setSize(patch.getSize() == null ? 0L : patch.getSize());
            info.setActive(Boolean.TRUE.equals(patch.getActive()));
            info.setStatus(patch.getStatus() == null ? 0 : patch.getStatus());
            info.setCreatedAt(patch.getCreatedAt() == null ? 0L : patch.getCreatedAt().toInstant().toEpochMilli());
            info.setUpdatedAt(patch.getUpdatedAt() == null ? 0L : patch.getUpdatedAt().toInstant().toEpochMilli());
            patches.add(info);
        }
        ClientPatchListResult result = new ClientPatchListResult();
        result.setCode(1);
        result.setTotal(total);
        result.setPatches(patches);
        NetContext.getRouter().send(session, result, attachment);
    }

    @PacketReceiver
    public void atClientPatchAdd(Session session, ClientPatchAdd request, SignalAttachment attachment) {
        try {
            ClientPatchInfo patch = request.getPatch();
            // 校验请求参数
            if (patch == null) {
                throw new BusinessException("patch is required");
            }
            if (gamePlatformService.invalidPlatformId(patch.getPlatformId())) {
                throw new BusinessException("unsupported platform " + patch.getPlatformId());
            }
            if (versionService.versionInvalid(patch.getClientVersion())) {
                throw new BusinessException("clientVersion format is invalid");
            }
            if (versionService.versionInvalid(patch.getResourceVersion())) {
                throw new BusinessException("resourceVersion format is invalid");
            }
            // 校验补丁的 clientVersion 是否匹配当前平台版本
            GameVersion gameVersion = versionService.getGameVersion(patch.getPlatformId());
            if (gameVersion == null) {
                throw new BusinessException("platform version is missing, platformId=" + patch.getPlatformId());
            }
            if (!patch.getClientVersion().equals(gameVersion.getClientVersion())) {
                throw new BusinessException("clientVersion does not match platform clientVersion " + gameVersion.getClientVersion());
            }
            // 资源版本必须高于平台当前的资源版本，否则老玩家收不到
            if (versionService.compareVersions(patch.getResourceVersion(), gameVersion.getResourceVersion()) <= 0) {
                throw new BusinessException("resourceVersion must be higher than current " + gameVersion.getResourceVersion());
            }
            if (StringUtils.isBlank(patch.getUrl())) {
                throw new BusinessException("url is required");
            }
            if (StringUtils.isBlank(patch.getSha256())) {
                throw new BusinessException("sha256 is required");
            }
            if (patch.getSize() <= 0) {
                throw new BusinessException("size must be positive");
            }

            // 上传补丁
            ClientPatch clientPatch = new ClientPatch();
            clientPatch.setPlatformId(patch.getPlatformId());
            clientPatch.setClientVersion(patch.getClientVersion());
            clientPatch.setResourceVersion(patch.getResourceVersion());
            clientPatch.setUrl(patch.getUrl());
            clientPatch.setSha256(patch.getSha256());
            clientPatch.setSize(patch.getSize());
            clientPatchService.addPatch(clientPatch);

            log.info("client patch added, id={}, platformId={}, clientVersion={}, resourceVersion={}",
                    clientPatch.getId(), clientPatch.getPlatformId(), clientPatch.getClientVersion(), clientPatch.getResourceVersion());
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("client patch add rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to add client patch", exception);
            NetContext.getRouter().send(session, Message.valueError("add failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atClientPatchUpdateStatus(Session session, ClientPatchUpdateStatus request, SignalAttachment attachment) {
        try {
            int id = request.getId();
            int status = request.getStatus();
            if (id <= 0) {
                throw new BusinessException("id is required");
            }
            if (status != PatchStatus.Gray && status != PatchStatus.Full) {
                throw new BusinessException("status is invalid: " + status);
            }
            clientPatchService.updatePatchStatus(id, status);
            log.info("client patch status updated, id={}, status={}", id, status);
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("client patch update status rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to update client patch status", exception);
            NetContext.getRouter().send(session, Message.valueError("update status failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atClientPatchDiscard(Session session, ClientPatchDiscard request, SignalAttachment attachment) {
        try {
            int id = request.getId();
            if (id <= 0) {
                throw new BusinessException("id is required");
            }
            clientPatchService.discardPatch(id);
            log.info("client patch discarded, id={}", id);
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("client patch discard rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to discard client patch", exception);
            NetContext.getRouter().send(session, Message.valueError("discard failed: " + exception.getMessage()), attachment);
        }
    }

}
