package com.oaixdog.loginserver.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

@Setter
@Getter
@TableName("game_patch_gray")
public class GamePatchGray {

    public static final String TYPE_IP = "ip";
    public static final String TYPE_USER = "user";
    public static final String TYPE_SERVER = "server";

    @TableId(type = IdType.AUTO)
    private Long id;
    private String type;
    private String value;
    private String remark;
}
