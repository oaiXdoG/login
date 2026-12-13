package com.oaixdog.loginserver.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

@Setter
@Getter
@TableName("game_platform")
public class GamePlatform {

    @TableId(type = IdType.AUTO)
    private Integer id;
    private Integer platformId;
    private String platform;

}
