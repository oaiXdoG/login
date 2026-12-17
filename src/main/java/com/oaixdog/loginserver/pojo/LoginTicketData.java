package com.oaixdog.loginserver.pojo;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class LoginTicketData {

    private Long userId;
    private String anchorOpenId;
    /** Room id: the Douyin room id, or the generated room id for a local login. The game server uses it to match callbacks to this client. */
    private String roomId;
    /** Expiry time (epoch millis). The ticket is invalid after this, and the client must log in again. */
    private Long expireAt;

    public LoginTicketData(Long userId, String anchorOpenId, String roomId, Long expireAt) {
        this.userId = userId;
        this.anchorOpenId = anchorOpenId;
        this.roomId = roomId;
        this.expireAt = expireAt;
    }

    public static LoginTicketData valueOf(Long userId, String anchorOpenId, String roomId, Long expireAt) {
        return new LoginTicketData(userId, anchorOpenId, roomId, expireAt);
    }

}
