package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.GamePatch;
import com.oaixdog.loginserver.entity.GamePatchGray;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.mapper.GamePatchGrayMapper;
import com.oaixdog.loginserver.mapper.GamePatchMapper;
import com.oaixdog.loginserver.mapper.GameServerMapper;
import com.oaixdog.loginserver.mapper.GameVersionMapper;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The login services on in-memory tables, without Douyin, Redis or a database. There is at most one login user, so user queries ignore their conditions.
 */
class FakeLogin {

    static final String TOKEN = "startup-token";

    final List<GamePatch> patches = new ArrayList<>();
    final List<GamePatchGray> grays = new ArrayList<>();
    final List<GameServer> servers = new ArrayList<>();
    final Map<String, String> redis = new HashMap<>();
    /** The only row of login_user, null when empty. */
    LoginUser user;
    boolean databaseDown;
    boolean douyinDown;
    int roomInfoCalls;
    int startedTasks;
    int userWrites;

    final ApplicationProperties properties = new ApplicationProperties() {
        @Override
        public String getDouyinAppId() {
            return "app";
        }

        @Override
        public long getTicketExpireSeconds() {
            return 60;
        }
    };

    final GameServerService gameServerService = new GameServerService(mapper(GameServerMapper.class, (method, args) -> switch (method) {
        case "selectList" -> servers;
        case "selectOne" -> null;
        default -> throw new UnsupportedOperationException(method);
    }));

    final VersionService versionService = new VersionService(
            mapper(GameVersionMapper.class, (method, args) -> switch (method) {
                case "update", "insert" -> write();
                case "selectOne" -> null;
                default -> throw new UnsupportedOperationException(method);
            }),
            mapper(GamePatchMapper.class, (method, args) -> switch (method) {
                case "selectList" -> patches.stream().map(FakeLogin::copy).toList();
                case "selectById" -> patches.stream().filter(patch -> patch.getId().equals(args[0])).map(FakeLogin::copy).findFirst().orElse(null);
                case "insert" -> {
                    GamePatch patch = (GamePatch) args[0];
                    patch.setId(patches.size() + 1L);
                    patches.add(patch);
                    yield write();
                }
                case "updateById" -> {
                    int written = write();
                    patches.replaceAll(patch -> patch.getId().equals(((GamePatch) args[0]).getId()) ? (GamePatch) args[0] : patch);
                    yield written;
                }
                case "deleteById" -> patches.removeIf(patch -> patch.getId().equals(args[0])) ? 1 : 0;
                default -> throw new UnsupportedOperationException(method);
            }),
            new TransactionTemplate(new PlatformTransactionManager() {
                @Override
                public TransactionStatus getTransaction(TransactionDefinition definition) {
                    return new SimpleTransactionStatus();
                }

                @Override
                public void commit(TransactionStatus status) {
                }

                @Override
                public void rollback(TransactionStatus status) {
                }
            }));

    final PatchGrayService patchGrayService = new PatchGrayService(mapper(GamePatchGrayMapper.class, (method, args) -> switch (method) {
        case "selectList" -> grays;
        case "insert" -> {
            GamePatchGray gray = (GamePatchGray) args[0];
            gray.setId(grays.size() + 1L);
            grays.add(gray);
            yield 1;
        }
        case "deleteById" -> grays.removeIf(gray -> gray.getId().equals(args[0])) ? 1 : 0;
        default -> throw new UnsupportedOperationException(method);
    }));

    private final LoginUserMapper loginUserMapper = mapper(LoginUserMapper.class, (method, args) -> switch (method) {
        case "selectOne" -> user;
        case "upsert", "upsertLocal" -> {
            userWrites++;
            if (user == null) {
                user = new LoginUser();
                user.setId(1L);
                user.setAnchorOpenId("anchor");
            }
            yield user;
        }
        default -> throw new UnsupportedOperationException(method);
    });

    final DouyinOpenApiService douyin = new DouyinOpenApiService(properties, null) {
        @Override
        public LiveRoomInfo getLiveRoomInfo(String startToken) {
            roomInfoCalls++;
            if (douyinDown) {
                throw new IllegalStateException("douyin is down");
            }
            return new LiveRoomInfo(100, "anchor", "", "name");
        }

        @Override
        public void startLiveDataTask(long roomId, String messageType) {
            startedTasks++;
        }
    };

    final LoginService loginService = new LoginService(properties, douyin, loginUserMapper, new LoginTicketService(properties) {
        @Override
        public String encrypt(String json) {
            return "ticket";
        }
    }, versionService, new EventReportService() {
        @Override
        public void report(String event, Object... fields) {
        }
    }, gameServerService, new RedisService(null) {
        @Override
        public void set(String key, String value, Duration timeout) {
            redis.put(key, value);
        }
    }, patchGrayService);

    final LocalLoginService localLoginService = new LocalLoginService(properties, loginUserMapper, loginService);
    final DouyinLoginService douyinLoginService = new DouyinLoginService(properties, douyin, loginUserMapper, loginService);

    void addServer(int serverId, String group) {
        GameServer server = new GameServer();
        server.setServerId(serverId);
        server.setServerGroup(group);
        server.setPlatform("douyin");
        server.setHost(group);
        server.setPort(1);
        servers.add(server);
        gameServerService.afterPropertiesSet();
    }

    /** The client belongs to user 1, whose server_id is this. */
    void haveUser(Integer serverId) {
        user = new LoginUser();
        user.setId(1L);
        user.setAnchorOpenId("anchor");
        user.setServerId(serverId);
    }

    long addPatch(String clientVersion, String resourceVersion) {
        versionService.addPatch("douyin", clientVersion, resourceVersion, url(resourceVersion), "a".repeat(64), 100);
        return patches.getLast().getId();
    }

    static String url(String resourceVersion) {
        return "https://cdn.example.com/patch/" + resourceVersion + ".pck";
    }

    private int write() {
        if (databaseDown) {
            throw new IllegalStateException("database is down");
        }
        return 1;
    }

    private static GamePatch copy(GamePatch source) {
        GamePatch patch = new GamePatch();
        patch.setId(source.getId());
        patch.setPlatform(source.getPlatform());
        patch.setClientVersion(source.getClientVersion());
        patch.setResourceVersion(source.getResourceVersion());
        patch.setUrl(source.getUrl());
        patch.setSha256(source.getSha256());
        patch.setSize(source.getSize());
        patch.setPublished(source.isPublished());
        patch.setCreatedAt(source.getCreatedAt());
        return patch;
    }

    private interface Table {
        Object call(String method, Object[] args);
    }

    private static <T> T mapper(Class<T> type, Table table) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> table.call(method.getName(), args)));
    }
}
