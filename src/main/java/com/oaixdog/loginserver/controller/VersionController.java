package com.oaixdog.loginserver.controller;

import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.protocol.ApiResponse;
import com.oaixdog.loginserver.protocol.VersionRequest;
import com.oaixdog.loginserver.protocol.VersionResponse;
import com.oaixdog.loginserver.service.LoginService;
import com.oaixdog.loginserver.service.VersionService;
import com.zfoo.net.NetContext;
import com.zfoo.net.anno.PacketReceiver;
import com.zfoo.net.router.attachment.HttpAttachment;
import com.zfoo.net.session.Session;
import com.zfoo.net.util.SessionUtils;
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

    @PacketReceiver
    public void atVersionRequest(Session session, VersionRequest request, HttpAttachment attachment) {
        try {
            if (request == null) {
                throw new BusinessException("version request is required");
            }
            VersionService.VersionCheckResult result = loginService.checkVersion(request.getPlatform(), request.getAccount(), request.getToken(),
                    request.getClientVersion(), request.getResourceVersion(), SessionUtils.toIp(session));
            VersionResponse data = VersionResponse.valueOf(result.serverClientVersion(), result.serverResourceVersion(), result.needClientUpdate(), result.needResourceUpdate(),
                    result.patchUrl(), result.patchSha256(), result.patchSize());
            attachment.setHttpResponseStatus(HttpResponseStatus.OK);
            NetContext.getRouter().send(session, ApiResponse.success(data), attachment);
        } catch (BusinessException exception) {
            log.warn("version rejected: {}", exception.getMessage());
            attachment.setHttpResponseStatus(HttpResponseStatus.OK);
            NetContext.getRouter().send(session, ApiResponse.businessError(exception.getCode(), exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("version request failed", exception);
            attachment.setHttpResponseStatus(HttpResponseStatus.INTERNAL_SERVER_ERROR);
            NetContext.getRouter().send(session, ApiResponse.systemError(HttpResponseStatus.INTERNAL_SERVER_ERROR.code(), "internal server error"), attachment);
        }
    }
}
