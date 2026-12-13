package com.oaixdog.loginserver.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * 客户端资源补丁，规则见 docs/client-patch.md。
 */
@Setter
@Getter
@TableName("client_patch")
public class ClientPatch {

    /** 已上传，谁都不下发 */
    public static final int STATUS_UPLOADED = 0;
    /** 灰度，只下发给灰度用户 */
    public static final int STATUS_GRAY = 1;
    /** 全量，下发给所有人 */
    public static final int STATUS_FULL = 2;

    @TableId(type = IdType.AUTO)
    private Integer id;
    private Integer platformId;
    private String clientVersion;
    private String resourceVersion;
    private String url;
    private String sha256;
    private Long size;
    /** true：生效；false：废弃 */
    private Boolean active;
    /** 0：上传，1：灰度，2：全量 */
    private Integer status;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
