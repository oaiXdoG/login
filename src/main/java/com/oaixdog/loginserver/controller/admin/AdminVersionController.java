package com.oaixdog.loginserver.controller.admin;

import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.service.GamePlatformService;
import com.oaixdog.loginserver.service.VersionService;
import com.oaixdog.protocol.login.GameVersionAdd;
import com.oaixdog.protocol.login.GameVersionInfo;
import com.oaixdog.protocol.login.GameVersionList;
import com.oaixdog.protocol.login.GameVersionListResult;
import com.oaixdog.protocol.login.GameVersionPublish;
import com.oaixdog.protocol.login.GameVersionUpdate;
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
public class AdminVersionController {

    private static final Logger log = LoggerFactory.getLogger(AdminVersionController.class);

    private final GamePlatformService gamePlatformService;

    private final VersionService versionService;

    @PacketReceiver
    public void atGameVersionList(Session session, GameVersionList request, SignalAttachment attachment) {
        List<GameVersion> matched = versionService.listGameVersions(request.getPlatformId());
        long total = matched.size();
        int page = Math.max(1, request.getPage());
        int pageSize = request.getPageSize();
        List<GameVersion> pageList = matched;
        if (pageSize > 0) {
            int from = Math.min((page - 1) * pageSize, matched.size());
            int to = Math.min(from + pageSize, matched.size());
            pageList = matched.subList(from, to);
        }

        List<GameVersionInfo> versions = new ArrayList<>();
        for (GameVersion gameVersion : pageList) {
            GameVersionInfo info = new GameVersionInfo();
            info.setId(gameVersion.getId());
            info.setPlatformId(gameVersion.getPlatformId());
            info.setClientVersion(gameVersion.getClientVersion());
            info.setResourceVersion(gameVersion.getResourceVersion());
            info.setReviewClientVersion(gameVersion.getReviewClientVersion() == null ? "" : gameVersion.getReviewClientVersion());
            versions.add(info);
        }
        GameVersionListResult result = new GameVersionListResult();
        result.setCode(1);
        result.setTotal(total);
        result.setVersions(versions);
        NetContext.getRouter().send(session, result, attachment);
    }

    @PacketReceiver
    public void atGameVersionAdd(Session session, GameVersionAdd request, SignalAttachment attachment) {
        try {
            GameVersionInfo version = request.getVersion();
            // 校验请求参数
            if (version == null) {
                throw new BusinessException("version is required");
            }
            if (gamePlatformService.invalidPlatformId(version.getPlatformId())) {
                throw new BusinessException("unsupported platform " + version.getPlatformId());
            }
            if (versionService.versionInvalid(version.getClientVersion())) {
                throw new BusinessException("clientVersion format is invalid");
            }
            if (versionService.versionInvalid(version.getResourceVersion())) {
                throw new BusinessException("resourceVersion format is invalid");
            }
            String reviewClientVersion = StringUtils.isBlank(version.getReviewClientVersion()) ? null : version.getReviewClientVersion();
            if (reviewClientVersion != null && versionService.versionInvalid(reviewClientVersion)) {
                throw new BusinessException("reviewClientVersion format is invalid");
            }
            if (reviewClientVersion != null && versionService.compareVersions(reviewClientVersion, version.getClientVersion()) <= 0) {
                throw new BusinessException("reviewClientVersion must be higher than clientVersion " + version.getClientVersion());
            }

            // 新增平台版本
            GameVersion gameVersion = new GameVersion();
            gameVersion.setPlatformId(version.getPlatformId());
            gameVersion.setClientVersion(version.getClientVersion());
            gameVersion.setResourceVersion(version.getResourceVersion());
            gameVersion.setReviewClientVersion(reviewClientVersion);
            versionService.addGameVersion(gameVersion);

            log.info("game version added, id={}, platformId={}, clientVersion={}, resourceVersion={}, reviewClientVersion={}",
                    gameVersion.getId(), gameVersion.getPlatformId(), gameVersion.getClientVersion(), gameVersion.getResourceVersion(), gameVersion.getReviewClientVersion());
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("game version add rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to add game version", exception);
            NetContext.getRouter().send(session, Message.valueError("add failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGameVersionUpdate(Session session, GameVersionUpdate request, SignalAttachment attachment) {
        try {
            GameVersionInfo version = request.getVersion();
            // 校验请求参数
            if (version == null) {
                throw new BusinessException("version is required");
            }
            if (version.getId() <= 0) {
                throw new BusinessException("id is required");
            }
            if (versionService.versionInvalid(version.getClientVersion())) {
                throw new BusinessException("clientVersion format is invalid");
            }
            if (versionService.versionInvalid(version.getResourceVersion())) {
                throw new BusinessException("resourceVersion format is invalid");
            }
            String reviewClientVersion = StringUtils.isBlank(version.getReviewClientVersion()) ? null : version.getReviewClientVersion();
            if (reviewClientVersion != null && versionService.versionInvalid(reviewClientVersion)) {
                throw new BusinessException("reviewClientVersion format is invalid");
            }
            if (reviewClientVersion != null && versionService.compareVersions(reviewClientVersion, version.getClientVersion()) <= 0) {
                throw new BusinessException("reviewClientVersion must be higher than clientVersion " + version.getClientVersion());
            }

            // 按主键 id 修改资源版本和审核版本
            GameVersion gameVersion = new GameVersion();
            gameVersion.setId(version.getId());
            gameVersion.setClientVersion(version.getClientVersion());
            gameVersion.setResourceVersion(version.getResourceVersion());
            gameVersion.setReviewClientVersion(reviewClientVersion);
            versionService.updateGameVersion(gameVersion);

            log.info("game version updated, id={}, platformId={}, clientVersion={}, resourceVersion={}, reviewClientVersion={}",
                    gameVersion.getId(), gameVersion.getPlatformId(), gameVersion.getClientVersion(), gameVersion.getResourceVersion(), gameVersion.getReviewClientVersion());
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("game version update rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to update game version", exception);
            NetContext.getRouter().send(session, Message.valueError("update failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGameVersionPublish(Session session, GameVersionPublish request, SignalAttachment attachment) {
        try {
            // 校验请求参数
            if (request.getId() <= 0) {
                throw new BusinessException("id is required");
            }
            if (versionService.versionInvalid(request.getClientVersion())) {
                throw new BusinessException("clientVersion format is invalid");
            }
            if (versionService.versionInvalid(request.getResourceVersion())) {
                throw new BusinessException("resourceVersion format is invalid");
            }

            // 发布新版本
            versionService.publishGameVersion(request.getId(), request.getClientVersion(), request.getResourceVersion());
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("game version publish rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to publish game version", exception);
            NetContext.getRouter().send(session, Message.valueError("publish failed: " + exception.getMessage()), attachment);
        }
    }

}
