package com.oaixdog.loginserver.util;

import com.zfoo.net.router.attachment.HttpAttachment;
import com.zfoo.net.session.Session;
import com.zfoo.net.util.SessionUtils;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpHeaders;

import java.util.List;

public final class ClientIpUtils {

    private static final String HEADER_X_FORWARDED_FOR = "X-Forwarded-For";
    private static final String HEADER_X_REAL_IP = "X-Real-IP";

    private ClientIpUtils() {
    }

    // 优先取 X-Forwarded-For 第一个非空 IP，其次 X-Real-IP，最后回退直连地址
    public static String getClientIp(Session session, Object attachment) {
        if (attachment instanceof HttpAttachment httpAttachment) {
            return getClientIp(session, httpAttachment);
        }
        return SessionUtils.toIp(session);
    }

    public static String getClientIp(Session session, HttpAttachment attachment) {
        FullHttpRequest request = attachment == null ? null : attachment.getFullHttpRequest();
        HttpHeaders headers = request == null ? null : request.headers();
        return getClientIp(session, headers);
    }

    public static String getClientIp(Session session, HttpHeaders headers) {
        if (headers != null) {
            String xffIp = firstForwardedIp(headers.getAll(HEADER_X_FORWARDED_FOR));
            if (xffIp != null) {
                return xffIp;
            }
            String realIp = firstNonBlank(headers.getAll(HEADER_X_REAL_IP));
            if (realIp != null) {
                return realIp;
            }
        }
        return SessionUtils.toIp(session);
    }

    private static String firstForwardedIp(List<String> headerValues) {
        if (headerValues == null) {
            return null;
        }
        for (String value : headerValues) {
            if (value == null) {
                continue;
            }
            for (String part : value.split(",")) {
                String ip = part.trim();
                if (!ip.isEmpty()) {
                    return ip;
                }
            }
        }
        return null;
    }

    private static String firstNonBlank(List<String> headerValues) {
        if (headerValues == null) {
            return null;
        }
        for (String value : headerValues) {
            if (value == null) {
                continue;
            }
            String ip = value.trim();
            if (!ip.isEmpty()) {
                return ip;
            }
        }
        return null;
    }
}
