package com.oaixdog.loginserver.constants;

public class Platform {

    public static final int Local = 0;
    public static final int Douyin = 1;

    /** 本地账号 roomId 的基数：1 开头 17 个 0，加上账号 id 得到 18 位的 roomId。 */
    public static final long LocalRoomIdBase = 100000000000000000L;
}
