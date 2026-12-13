package com.oaixdog.loginserver.controller;

import com.oaixdog.loginserver.entity.ClientPatch;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.protocol.ApiResponse;
import com.oaixdog.loginserver.protocol.VersionRequest;
import com.oaixdog.loginserver.protocol.VersionResponse;
import com.oaixdog.loginserver.service.ClientPatchService;
import com.oaixdog.loginserver.service.GamePlatformService;
import com.oaixdog.loginserver.service.LoginService;
import com.oaixdog.loginserver.service.VersionService;
import com.zfoo.net.NetContext;
import com.zfoo.net.anno.PacketReceiver;
import com.zfoo.net.router.attachment.HttpAttachment;
import com.zfoo.net.session.Session;
import com.zfoo.net.util.SessionUtils;
import com.zfoo.protocol.util.StringUtils;
import io.netty.handler.codec.http.HttpResponseStatus;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class VersionController {

    private static final Logger log = LoggerFactory.getLogger(VersionController.class);

    private final LoginService loginService;

    private final VersionService versionService;

    private final ClientPatchService clientPatchService;

    private final GamePlatformService gamePlatformService;


    @PacketReceiver
    public void atVersionRequest(Session session, VersionRequest request, HttpAttachment attachment) {
        try {
            //获取参数变量
            int platform = request.getPlatform();
            String clientVersion = request.getClientVersion();
            String resourceVersion = request.getResourceVersion();
            //判断平台id是否有效
            if (gamePlatformService.invalidPlatformId(platform)) {
                throw new BusinessException("invalid platform " + platform);
            }
            if (versionService.versionInvalid(clientVersion)) {
                throw new BusinessException("invalid request parms");
            }
            if (versionService.versionInvalid(resourceVersion)) {
                throw new BusinessException("invalid request parms");
            }
            GameVersion gameVersion = versionService.getGameVersion(platform);
            if (gameVersion == null) {
                throw new BusinessException("platform version is missing");
            }
            //客户端版本等于审核版本直接放行
            boolean reviewClient = gameVersion.getReviewClientVersion() != null && gameVersion.getResourceVersion().equals(clientVersion);
            if (reviewClient) {
                if (!resourceVersion.equals(gameVersion.getResourceVersion())) {
                    throw new BusinessException("version error");
                }
                ApiResponse.send(session, attachment, HttpResponseStatus.OK, 0, "success", VersionResponse.builder().build());
                return;
            }

            //校验客户端版本，客户端版本超前直接异常报错，小于就是需要更新，客户端版本是需要去平台重新下包
            boolean clientUpdate = false;
            int clientCheckResult = getVersionCheckResult(clientVersion, gameVersion.getClientVersion());
            clientUpdate = clientCheckResult < 0;
            if (clientUpdate) {
                ApiResponse.send(session, attachment, HttpResponseStatus.OK, 0, "success", VersionResponse.builder().needClientUpdate(true).build());
                return;
            }

            //校验资源版本
            int resourceCheckResult = getVersionCheckResult(resourceVersion, gameVersion.getResourceVersion());
            if (resourceCheckResult == 0) {
                ApiResponse.send(session, attachment, HttpResponseStatus.OK, 0, "success", VersionResponse.builder().build());
                return;
            }

            //获取对平台的应客户端版本的补丁信息,对比
            String serverResourceVersion = gameVersion.getResourceVersion();
            String patchUrl = null;
            String patchSha256 = null;
            long patchSize = 0;
            //如果ip在白名单，那就去补丁包里找一找当前是否最新的补丁，判断补丁是否出于未发布状态
            ClientPatch patch = null;
            //如果在白名单 ,暂时用true作为白名单的判断暂停
            patch = clientPatchService.getClientPatch(platform, clientVersion, true);
            if (patch != null) {
                int result = versionService.compareVersions(serverResourceVersion, patch.getResourceVersion());
                //有更新
                if (result < 0) {
                    serverResourceVersion = patch.getResourceVersion();
                    patchUrl = patch.getUrl();
                    patchSha256 = patch.getSha256();
                    patchSize = patch.getSize();
                }
            }

            if (getVersionCheckResult(resourceVersion, serverResourceVersion) < 0) {
                VersionResponse versionResponse = VersionResponse.builder()
                        .patchUrl(patchUrl)
                        .patchSha256(patchSha256)
                        .patchSize(patchSize).build();
                attachment.setHttpResponseStatus(HttpResponseStatus.OK);
                ApiResponse.send(session, attachment, HttpResponseStatus.OK, 0, "success", versionResponse);
                return;
            }
            ApiResponse.send(session, attachment, HttpResponseStatus.OK, 0, "success", VersionResponse.builder().build());
        } catch (BusinessException exception) {
            log.warn("version rejected: {}", exception.getMessage());
            attachment.setHttpResponseStatus(HttpResponseStatus.OK);
            ApiResponse.send(session, attachment, HttpResponseStatus.OK, exception.getCode(), exception.getMessage(), null);
        } catch (Exception exception) {
            log.error("version request failed", exception);
            ApiResponse.send(session, attachment, HttpResponseStatus.INTERNAL_SERVER_ERROR, HttpResponseStatus.INTERNAL_SERVER_ERROR.code(), "internal server error", null);
        }
    }

    private int getVersionCheckResult(String clientVersion, String serverVersion) {
        int checkResult = versionService.compareVersions(clientVersion, serverVersion);
        if (checkResult > 0) {
            //TODO如果出现这个情况，需要考虑下如何处理 ，客户端版本高于服务器记录，要么是服务器没有发布更新，要么是非正常请求，当前当做异常处理
            throw new BusinessException("invalid request parms");
        }
        return checkResult;
    }

}
