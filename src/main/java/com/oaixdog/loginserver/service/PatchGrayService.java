package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.entity.GamePatchGray;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.mapper.GamePatchGrayMapper;
import io.netty.util.NetUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The gray list (managed from admin): who gets the gray patches. One list for all of them. The table only has a handful of rows, so it is read every time.
 */
@Service
@RequiredArgsConstructor
public class PatchGrayService {

    private static final int REMARK_MAX_LENGTH = 100;

    private final GamePatchGrayMapper gamePatchGrayMapper;

    /**
     * Newest first.
     */
    public List<GamePatchGray> listGrays() {
        List<GamePatchGray> grays = new ArrayList<>(gamePatchGrayMapper.selectList(null));
        grays.sort(Comparator.comparing(GamePatchGray::getId).reversed());
        return grays;
    }

    /**
     * Whether any row matches: the client IP, the user id, or the server the user is assigned to. An empty list matches nobody.
     *
     * @param user null when unknown or new, then only the IP can match
     */
    public boolean matches(List<GamePatchGray> grays, String ip, LoginUser user) {
        String userId = user == null ? null : String.valueOf(user.getId());
        String serverId = user == null || user.getServerId() == null ? null : String.valueOf(user.getServerId());
        return grays.stream().anyMatch(gray -> gray.getValue().equals(switch (gray.getType()) {
            case GamePatchGray.TYPE_IP -> ip;
            case GamePatchGray.TYPE_USER -> userId;
            case GamePatchGray.TYPE_SERVER -> serverId;
            default -> null;
        }));
    }

    public void addGray(String type, String value, String remark) {
        value = value == null ? "" : value.trim();
        remark = remark == null ? "" : remark.trim();
        boolean valid = switch (type == null ? "" : type) {
            // SessionUtils.toIp cannot read IPv6 addresses.
            case GamePatchGray.TYPE_IP -> NetUtil.isValidIpV4Address(value);
            case GamePatchGray.TYPE_USER -> value.matches("[1-9][0-9]{0,17}");
            case GamePatchGray.TYPE_SERVER -> value.matches("[1-9][0-9]{0,8}");
            default -> throw new IllegalArgumentException("gray type must be ip, user or server");
        };
        if (!valid) {
            throw new IllegalArgumentException("gray " + type + " is invalid");
        }
        if (remark.length() > REMARK_MAX_LENGTH) {
            throw new IllegalArgumentException("remark is longer than " + REMARK_MAX_LENGTH);
        }
        for (GamePatchGray gray : listGrays()) {
            if (gray.getType().equals(type) && gray.getValue().equals(value)) {
                throw new IllegalArgumentException("gray " + type + " " + value + " already exists");
            }
        }
        GamePatchGray gray = new GamePatchGray();
        gray.setType(type);
        gray.setValue(value);
        gray.setRemark(remark);
        gamePatchGrayMapper.insert(gray);
    }

    public void removeGray(long id) {
        if (gamePatchGrayMapper.deleteById(id) == 0) {
            throw new IllegalArgumentException("gray not found");
        }
    }
}
