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
            String loginIp = SessionUtils.toIp(session);
            String platform = request.getPlatform();
            String account = request.getAccount();
            String token = request.getToken();
            String clientVersion = request.getClientVersion();
            String resourceVersion = request.getResourceVersion();

            LoginService.LoginResult result;
            if (StringUtils.isNotBlank(account)) {
                // Local test login: an account and no platform login.
                result = loginService.localLogin(platform, account.trim(), clientVersion, resourceVersion, loginIp);
            } else {
                if (StringUtils.isBlank(platform)) {
                    throw new BusinessException("login platform is required");
                }
                GamePlatform gamePlatform = GamePlatform.of(platform);
                if (gamePlatform == null) {
                    throw new BusinessException("unsupported login platform " + platform.trim());
                }
                // One branch per platform. A new GamePlatform will not compile until it has its branch here.
                result = switch (gamePlatform) {
                    case DOUYIN -> {
                        if (StringUtils.isBlank(token)) {
                            throw new BusinessException("douyin startup token is required");
                        }
                        yield loginService.douyinLogin(token, clientVersion, resourceVersion, loginIp);
                    }
                };
            }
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
