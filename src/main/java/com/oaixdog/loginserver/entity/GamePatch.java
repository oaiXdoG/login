package com.oaixdog.loginserver.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

@Setter
@Getter
@TableName("game_patch")
public class GamePatch {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String platform;
    private String clientVersion;
    private String resourceVersion;
    private String url;
    private String sha256;
    private long size;
    private boolean published;
    private OffsetDateTime createdAt;
}
