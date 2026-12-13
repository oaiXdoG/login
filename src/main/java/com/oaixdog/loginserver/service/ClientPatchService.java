package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.ClientPatch;
import com.oaixdog.loginserver.mapper.ClientPatchMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class ClientPatchService implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(ClientPatchService.class);

    private final ClientPatchMapper clientPatchMapper;

    private final ConcurrentHashMap<Integer, ClientPatch> clientPatchMap = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<Integer, ConcurrentHashMap<Integer, ClientPatch>> platform2IdClientPatchMap = new ConcurrentHashMap<>();

    @Override
    public void afterPropertiesSet() {
        List<ClientPatch> clientPatches = clientPatchMapper.selectList(Wrappers.<ClientPatch>lambdaQuery().eq(ClientPatch::getActive, true));
        for (ClientPatch clientPatch : clientPatches) {
            clientPatchMap.put(clientPatch.getId(), clientPatch);
            platform2IdClientPatchMap.computeIfAbsent(clientPatch.getPlatformId(), key -> new ConcurrentHashMap<>()).put(clientPatch.getId(), clientPatch);
        }
        log.info("preloaded client_patch, count={}", clientPatchMap.size());
    }

    public ClientPatch getClientPatch(int platform, String clientVersion) {
        return getClientPatch(platform, clientVersion, false);
    }

    public ClientPatch getClientPatch(int platform, String clientVersion, boolean whiteIp) {
        ConcurrentHashMap<Integer, ClientPatch> clientPatchMap = platform2IdClientPatchMap.get(platform);
        if (clientPatchMap == null) {
            return null;
        }

    }
}
