package com.oaixdog.loginserver.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.zfoo.net.NetContext;
import com.zfoo.net.router.attachment.HttpAttachment;
import com.zfoo.net.session.Session;
import io.netty.handler.codec.http.HttpResponseStatus;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ApiResponse {

    private int code;
    private String message;
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private Object data;


    private static ApiResponse valueOf(int code, String message, Object data) {
        ApiResponse response = new ApiResponse();
        response.code = code;
        response.message = message;
        response.data = data;
        return response;
    }

    public static void send(Session session, HttpAttachment attachment, HttpResponseStatus status, int errorCode, String message, Object data) {
        attachment.setHttpResponseStatus(status);
        NetContext.getRouter().send(session, ApiResponse.valueOf(errorCode, message, data), attachment);
    }
}
