package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.entity.LoginUser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatchGrayServiceTest {

    private final PatchGrayService service = new FakeLogin().patchGrayService;

    private boolean matches(String ip, long userId, Integer serverId) {
        LoginUser user = new LoginUser();
        user.setId(userId);
        user.setServerId(serverId);
        return service.matches(service.listGrays(), ip, user);
    }

    @Test
    void anyRowIsEnoughAndValuesAreNotMixedUp() {
        assertFalse(matches("1.2.3.4", 5, 6));
        service.addGray("ip", " 1.2.3.4 ", null);
        service.addGray("user", "5", "");
        service.addGray("server", "6", "");
        assertTrue(matches("1.2.3.4", 1, null));
        assertTrue(matches("", 5, null));
        assertTrue(matches("", 1, 6));
        assertFalse(matches("1.2.3.5", 6, 5));
        assertFalse(matches("", 1, null));
        assertFalse(service.matches(service.listGrays(), "", null));
        assertTrue(service.matches(service.listGrays(), "1.2.3.4", null));
    }

    @Test
    void addChecksValues() {
        service.addGray("ip", "1.2.3.4", "office");
        assertEquals("office", service.listGrays().getFirst().getRemark());
        assertThrows(IllegalArgumentException.class, () -> service.addGray("ip", "1.2.3.4", ""));
        String[][] invalid = {{"ip", "1.2.3.0/24"}, {"ip", ""}, {"ip", "::1"}, {"user", "0"}, {"user", "tester"}, {"server", "-1"}, {"server", null}, {"room", "1"}, {null, "1"}};
        for (String[] row : invalid) {
            assertThrows(IllegalArgumentException.class, () -> service.addGray(row[0], row[1], ""));
        }
        assertThrows(IllegalArgumentException.class, () -> service.addGray("user", "1", "x".repeat(101)));
        service.removeGray(1);
        assertTrue(service.listGrays().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.removeGray(1));
    }
}
