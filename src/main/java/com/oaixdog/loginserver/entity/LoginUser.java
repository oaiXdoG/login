package com.oaixdog.loginserver.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

@Setter
@Getter
@TableName("login_user")
public class LoginUser {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String platform;
    private String account;
    private String anchorOpenId;
    private String nickname;
    private String avatarUrl;
    private String loginIp;
    private String clientVersion;
    private String resourceVersion;
    // The server this user logs in to, set by hand; null: the online server. A review build goes to the review server regardless.
    private Integer serverId;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
