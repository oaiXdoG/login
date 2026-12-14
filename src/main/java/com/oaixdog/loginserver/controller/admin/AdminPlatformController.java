package com.oaixdog.loginserver.controller.admin;

import com.oaixdog.loginserver.entity.GamePlatform;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.service.GamePlatformService;
import com.oaixdog.protocol.login.GamePlatformAdd;
import com.oaixdog.protocol.login.GamePlatformInfo;
import com.oaixdog.protocol.login.GamePlatformList;
import com.oaixdog.protocol.login.GamePlatformListResult;
import com.oaixdog.protocol.login.GamePlatformRemove;
import com.oaixdog.protocol.login.GamePlatformUpdate;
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
public class AdminPlatformController {

    private static final Logger log = LoggerFactory.getLogger(AdminPlatformController.class);

    private final GamePlatformService gamePlatformService;

    @PacketReceiver
    public void atGamePlatformList(Session session, GamePlatformList request, SignalAttachment attachment) {
        List<GamePlatformInfo> platforms = new ArrayList<>();
        for (GamePlatform gamePlatform : gamePlatformService.listGamePlatforms()) {
            GamePlatformInfo info = new GamePlatformInfo();
            info.setId(gamePlatform.getId());
            info.setPlatformId(gamePlatform.getPlatformId());
            info.setPlatform(gamePlatform.getPlatform());
            platforms.add(info);
        }
        GamePlatformListResult result = new GamePlatformListResult();
        result.setCode(1);
        result.setPlatforms(platforms);
        NetContext.getRouter().send(session, result, attachment);
    }

    @PacketReceiver
    public void atGamePlatformAdd(Session session, GamePlatformAdd request, SignalAttachment attachment) {
        try {
            GamePlatformInfo platform = request.getPlatform();
            if (platform == null) {
                throw new BusinessException("platform is required");
            }
            if (platform.getPlatformId() < 0) {
                throw new BusinessException("platformId must be >= 0");
            }
            if (StringUtils.isBlank(platform.getPlatform())) {
                throw new BusinessException("platform name is required");
            }

            GamePlatform gamePlatform = new GamePlatform();
            gamePlatform.setPlatformId(platform.getPlatformId());
            gamePlatform.setPlatform(platform.getPlatform());
            gamePlatformService.addGamePlatform(gamePlatform);

            log.info("game platform added, id={}, platformId={}, platform={}",
                    gamePlatform.getId(), gamePlatform.getPlatformId(), gamePlatform.getPlatform());
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("game platform add rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to add game platform", exception);
            NetContext.getRouter().send(session, Message.valueError("add failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGamePlatformUpdate(Session session, GamePlatformUpdate request, SignalAttachment attachment) {
        try {
            GamePlatformInfo platform = request.getPlatform();
            if (platform == null) {
                throw new BusinessException("platform is required");
            }
            if (platform.getId() <= 0) {
                throw new BusinessException("id is required");
            }
            if (platform.getPlatformId() < 0) {
                throw new BusinessException("platformId must be >= 0");
            }
            if (StringUtils.isBlank(platform.getPlatform())) {
                throw new BusinessException("platform name is required");
            }

            GamePlatform gamePlatform = new GamePlatform();
            gamePlatform.setId(platform.getId());
            gamePlatform.setPlatformId(platform.getPlatformId());
            gamePlatform.setPlatform(platform.getPlatform());
            gamePlatformService.updateGamePlatform(gamePlatform);

            log.info("game platform updated, id={}, platformId={}, platform={}",
                    gamePlatform.getId(), gamePlatform.getPlatformId(), gamePlatform.getPlatform());
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("game platform update rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to update game platform", exception);
            NetContext.getRouter().send(session, Message.valueError("update failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGamePlatformRemove(Session session, GamePlatformRemove request, SignalAttachment attachment) {
        try {
            int id = request.getId();
            if (id <= 0) {
                throw new BusinessException("id is required");
            }
            gamePlatformService.removeGamePlatform(id);
            log.info("game platform removed, id={}", id);
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("game platform remove rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to remove game platform", exception);
            NetContext.getRouter().send(session, Message.valueError("remove failed: " + exception.getMessage()), attachment);
        }
    }

}
