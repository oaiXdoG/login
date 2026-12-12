package com.oaixdog.loginserver.pojo;

import java.util.Locale;

/**
 * Platforms login supports. code is the platform key used by game_server, game_version and client login (lower case).
 * Adding a platform means writing its login integration in LoginService and adding it here; admin reads this list
 * (GamePlatformList) for its platform dropdowns, and saving a game server or version only accepts these codes.
 */
public enum GamePlatform {

    DOUYIN("douyin", "抖音"),
    // Local test login with an account, no platform login. The client sends an account instead of a platform.
    LOCAL("local", "本地测试");

    private final String code;
    private final String displayName;

    GamePlatform(String code, String displayName) {
        this.code = code;
        this.displayName = displayName;
    }

    public String getCode() {
        return code;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** The platform with this code (trimmed, case-insensitive), or null. */
    public static GamePlatform of(String code) {
        if (code == null) {
            return null;
        }
        String key = code.trim().toLowerCase(Locale.ROOT);
        for (GamePlatform platform : values()) {
            if (platform.code.equals(key)) {
                return platform;
            }
        }
        return null;
    }
}
