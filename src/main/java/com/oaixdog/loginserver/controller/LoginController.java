package com.oaixdog.loginserver.controller;

import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.oaixdog.loginserver.protocol.ApiResponse;
import com.oaixdog.loginserver.protocol.LoginRequest;
import com.oaixdog.loginserver.protocol.LoginResponse;
import com.oaixdog.loginserver.service.EventReportService;
import com.oaixdog.loginserver.service.LoginService;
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
    private final EventReportService eventReportService;

    @PacketReceiver
    public void atLoginRequest(Session session, LoginRequest request, HttpAttachment attachment) {
        try {
            if (request == null) {
                throw new BusinessException("login request is required");
            }
            LoginService.LoginResult result = login(request, SessionUtils.toIp(session));
            LoginResponse data = LoginResponse.valueOf(result.loginTicket(), result.host(), result.port());
            attachment.setHttpResponseStatus(HttpResponseStatus.OK);
            NetContext.getRouter().send(session, ApiResponse.success(data), attachment);
        } catch (BusinessException exception) {
            log.warn("login rejected: {}", exception.getMessage());
            reportLoginFail(session, request, "business", exception.getMessage());
            attachment.setHttpResponseStatus(HttpResponseStatus.OK);
            NetContext.getRouter().send(session, ApiResponse.businessError(exception.getCode(), exception.getMessage()), attachment);
        } catch (Exception e) {
            log.error("login request failed", e);
            reportLoginFail(session, request, "system", e.getMessage());
            attachment.setHttpResponseStatus(HttpResponseStatus.INTERNAL_SERVER_ERROR);
            NetContext.getRouter().send(session, ApiResponse.systemError(HttpResponseStatus.INTERNAL_SERVER_ERROR.code(), "internal server error"), attachment);
        }
    }

    /**
     * Picks the login by what the request carries: an account is a local test login, otherwise the platform decides.
     */
    private LoginService.LoginResult login(LoginRequest request, String loginIp) {
        String account = request.getAccount();
        if (StringUtils.isNotBlank(account)) {
            return loginService.localLogin(request.getPlatform(), account.trim(), request.getClientVersion(), request.getResourceVersion(), loginIp);
        }
        String platform = request.getPlatform();
        if (StringUtils.isBlank(platform)) {
            throw new BusinessException("login platform is required");
        }
        GamePlatform gamePlatform = GamePlatform.of(platform);
        if (gamePlatform == null) {
            throw new BusinessException("unsupported login platform " + platform.trim());
        }
        // One branch per platform. A new GamePlatform will not compile until it has its branch here.
        return switch (gamePlatform) {
            case DOUYIN -> douyinLogin(request, loginIp);
        };
    }

    private LoginService.LoginResult douyinLogin(LoginRequest request, String loginIp) {
        if (StringUtils.isBlank(request.getToken())) {
            throw new BusinessException("douyin startup token is required");
        }
        return loginService.douyinLogin(request.getToken(), request.getClientVersion(), request.getResourceVersion(), loginIp);
    }

    /**
     * Login failure. type is business (client too old, maintenance, and so on) or system (platform call failed, and so on).
     */
    private void reportLoginFail(Session session, LoginRequest request, String type, String reason) {
        eventReportService.report("login_fail",
                "type", type,
                "reason", reason,
                "ip", SessionUtils.toIp(session),
                "platform", request == null ? null : request.getPlatform(),
                "account", request == null ? null : request.getAccount(),
                "clientVersion", request == null ? null : request.getClientVersion(),
                "resourceVersion", request == null ? null : request.getResourceVersion());
    }
}
