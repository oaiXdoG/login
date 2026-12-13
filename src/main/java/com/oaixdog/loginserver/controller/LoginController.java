package com.oaixdog.loginserver.controller;

import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.oaixdog.loginserver.protocol.ApiResponse;
import com.oaixdog.loginserver.protocol.LoginRequest;
import com.oaixdog.loginserver.protocol.LoginResponse;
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
public class LoginController {

    private static final Logger log = LoggerFactory.getLogger(LoginController.class);

    private final LoginService loginService;

    private final VersionService versionService;


    @PacketReceiver
    public void atLoginRequest(Session session, LoginRequest request, HttpAttachment attachment) {
        try {
            if (request == null) {
                throw new BusinessException("login request is required");
            }
            String loginIp = SessionUtils.toIp(session);
            String account = request.getAccount();
            String platform = request.getPlatform();
            String token = request.getToken();
            String clientVersion = request.getClientVersion().trim();
            String resourceVersion = request.getResourceVersion().trim();

            if (StringUtils.isBlank(platform)) {
                throw new BusinessException("login platform is required");
            }

            GamePlatform gamePlatform = GamePlatform.of(platform);
            if (gamePlatform == null) {
                throw new BusinessException("unsupported login platform " + platform.trim());
            }

            if (StringUtils.isBlank(clientVersion) || versionService.versionInvalid(clientVersion)) {
                throw new BusinessException("client version format is invalid");
            }

            if (StringUtils.isBlank(resourceVersion) || versionService.versionInvalid(resourceVersion)) {
                throw new BusinessException("client resource version format is invalid");
            }

            boolean review = false;
            if (gamePlatform != GamePlatform.LOCAL) {
                GameVersion gameVersion = versionService.getGameVersion(gamePlatform.getCode());
                if (gameVersion == null) {
                    throw new IllegalStateException("server version is not configured, platform=" + gamePlatform.getCode());
                }

                String serverClientVersion = gameVersion.getClientVersion();
                if (versionService.compareVersions(clientVersion, serverClientVersion) < 0) {
                    throw new BusinessException("client version is too old, update to " + serverClientVersion);
                }

                String serverResourceVersion = gameVersion.getResourceVersion();
                if (versionService.compareVersions(resourceVersion, serverResourceVersion) < 0) {
                    throw new BusinessException("client resource version is too old, update to " + serverResourceVersion);
                }

                review = versionService.compareVersions(clientVersion, gameVersion.getReviewClientVersion()) == 0;
            }
            //白名单模块
            //ip是否在白名单
            //账号是否在白名单
            LoginResponse data = loginService.login(gamePlatform, account, token, clientVersion, resourceVersion, loginIp, review);
            attachment.setHttpResponseStatus(HttpResponseStatus.OK);
            NetContext.getRouter().send(session, ApiResponse.success(data), attachment);
        } catch (BusinessException exception) {
            log.warn("login rejected: {}", exception.getMessage());
            attachment.setHttpResponseStatus(HttpResponseStatus.OK);
            NetContext.getRouter().send(session, ApiResponse.businessError(exception.getCode(), exception.getMessage()), attachment);
        } catch (Exception e) {
            log.error("login request failed", e);
            attachment.setHttpResponseStatus(HttpResponseStatus.INTERNAL_SERVER_ERROR);
            NetContext.getRouter().send(session, ApiResponse.systemError(HttpResponseStatus.INTERNAL_SERVER_ERROR.code(), "internal server error"), attachment);
        }
    }
}
