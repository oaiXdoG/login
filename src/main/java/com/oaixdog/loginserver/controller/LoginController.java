package com.oaixdog.loginserver.controller;

import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.oaixdog.loginserver.protocol.ApiResponse;
import com.oaixdog.loginserver.protocol.LoginRequest;
import com.oaixdog.loginserver.protocol.LoginResponse;
import com.oaixdog.loginserver.service.DouyinLoginService;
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
    private final DouyinLoginService douyinLoginService;
    private final EventReportService eventReportService;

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
            String clientVersion = request.getClientVersion();
            String resourceVersion = request.getResourceVersion();

            // Local test login: an account and no platform login.
            if (StringUtils.isNotBlank(account)) {
                LoginResponse data = loginService.localLogin(platform, account.trim(), clientVersion, resourceVersion, loginIp);
                attachment.setHttpResponseStatus(HttpResponseStatus.OK);
                NetContext.getRouter().send(session, ApiResponse.success(data), attachment);
                return;
            }
            if (StringUtils.isBlank(platform)) {
                throw new BusinessException("login platform is required");
            }
            GamePlatform gamePlatform = GamePlatform.of(platform);
            if (gamePlatform == null) {
                throw new BusinessException("unsupported login platform " + platform.trim());
            }
            // Each platform has its own login service. A new GamePlatform will not compile until it has its case here.
            LoginResponse data = switch (gamePlatform) {
                case DOUYIN -> douyinLoginService.login(token, clientVersion, resourceVersion, loginIp);
            };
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
