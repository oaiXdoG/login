package com.oaixdog.loginserver.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

@Setter
@Getter
@TableName("game_version")
public class GameVersion {

    @TableId(type = IdType.AUTO)
    private Integer id;
    private String platform;
    private String clientVersion;
    private String resourceVersion;
    // Patch for clientVersion that contains resourceVersion. Empty / 0 means no patch.
    private String patchUrl;
    private String patchSha256;
    private long patchSize;
    // Nullable; clearing it must write NULL, so update it even when null.
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String reviewClientVersion;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public boolean hasPatch() {
        return patchUrl != null && !patchUrl.isEmpty();
    }
}
