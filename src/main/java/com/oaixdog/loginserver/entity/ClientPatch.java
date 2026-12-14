package com.oaixdog.loginserver.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

@Setter
@Getter
@TableName("client_patch")
public class ClientPatch {

    @TableId(type = IdType.AUTO)
    private Integer id;
    private Integer platformId;
    private String clientVersion;
    private String resourceVersion;
    private String url;
    private String sha256;
    private Long size;
    private Boolean active;
    private Integer status;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
