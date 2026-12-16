package com.oaixdog.loginserver.config;

import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Getter
@Component
public class ApplicationProperties {

    @Value("${server.host}")
    private String host;

    @Value("${server.port}")
    private int port;

    @Value("${ticket-key}")
    private String loginTicketKey;

    @Value("${ticket-expire-seconds}")
    private long ticketExpireSeconds;

    @Value("${douyin.app-id}")
    private String douyinAppId;

    @Value("${douyin.app-secret}")
    private String douyinAppSecret;
}
