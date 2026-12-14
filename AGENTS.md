# 登录服开发约定

本文件记录主人的编码风格和处理问题的思路。后续在本仓库开发、评审、回答问题都按这里来。

## 一、协作方式

- 代码由主人自己写。没被要求就不改代码，只分析、指出问题；被要求时才动手。
- 只做被要求的范围，不顺手加东西：不加没要的索引、约束、初始化数据、文档改动、配置开关、"保险"代码。
- 主人说"提交"才提交，提交前先编译（`mvn -q -o compile`）；只提交到本地，不推送。
- 提交说明用中文，一段话写清楚改了什么、为什么；没完成就在开头写"（未完成，当前编译不过）"。
- 回答用中文，简短、直白。先说结论，再举具体代码；主人说没看懂就换更简单的说法，不要堆列表和术语。

## 二、分析问题的思路

- 先按业务理解代码，再判断是不是问题。例如：审核包只有官方审核员和内部人员拿得到，审核用户就该进审核服；新增平台一定会同时改代码。
- 只报能在代码里指出来的问题：编译错误、空指针、逻辑分支走错等，并给出具体行号和触发条件。
- 不要拿普通用户去假设不会发生的场景，不要为了"更健壮"制造问题。拿不准业务前提时，先问主人。
- 主人已经定下的设计不要反复提。主人反驳且理由成立时，直接承认，撤回这一条。
- 问题按严重程度排：先说影响登录、编译的，再说可以顺手改的，可以不管的就说可以不管。
- 结构上偏向"删掉重来"：多余的结构、旧逻辑直接删除，需要时再重写，不保留兼容代码。

## 三、编码风格

### 常量

- 放在 `constants` 包，用普通类加 `public static final int`，常量名首字母大写，注释写在行尾：

```java
public class ServerType {

    public static final int Online = 1;
    public static final int Review = 2;
}
```

- 不用枚举（不写 code、displayName、of() 这一套），不把常量写进 entity。
- 平台、类型、状态一律用 int，不用字符串。代码分支用常量 switch，数据层面（合法性校验、显示名）用表。

### entity

- 只有字段：`@Getter @Setter @TableName`，主键 `@TableId(type = IdType.AUTO)`。
- 不写注释、不放常量、不加 `@TableField` 之类的额外注解。

### 数据库访问

- Mapper 只继承 `BaseMapper<T>`，不写 XML。
- 查询用 `Wrappers.lambdaQuery(X.class).eq(X::getField, value)`，不用写死列名的 `QueryWrapper`。
- `schema.sql` 只写建表，不写初始化数据和业务约束。

### Service

- 配置类的数据（版本、平台、服务器、补丁）在 `afterPropertiesSet` 里加载进 `ConcurrentHashMap`，读的时候直接读内存。
- 不写只用一次的小工具方法（如 `trimToEmpty`、`normalizePlatform`），也不包一层返回值结构（如 `VersionCheckResult`）。

### Controller

- `@Component @RequiredArgsConstructor`，入口方法用 `@PacketReceiver`。
- 整体是 `try { ... } catch (BusinessException) { warn，返回业务码 } catch (Exception) { error，返回 500 }`。
- 校验直接在方法里一条条写：`if (...) { throw new BusinessException(...); }`，前面用中文 `//` 注释说明这一步做什么。
- 逻辑直接写在接收方法里，不拆成 helper 方法；需要提前结束就 `ApiResponse.send(...)` 然后 `return`。
- 返回统一用 `ApiResponse.send(session, attachment, status, code, message, data)`，响应对象用 Lombok `@Builder`。
- 输入不做 `trim`，版本号严格按格式校验，不合格直接拒绝。

### 分支写法

- 用直白的 if / else 把业务分支写明白，宁可多一次查询，也不要写绕的技巧代码。例如选服：

```java
if (review) {
    server = gameServerService.findServer(platform, ServerType.Review);
} else {
    server = loginUser.getServerId() == null ? null : gameServerService.getGameServer(loginUser.getServerId());
    if (server == null || server.getServerType() == ServerType.Review) {
        server = gameServerService.findServer(platform, ServerType.Online);
    }
}
```

### 注释

- 只写中文短注释，说明这一步业务上做什么。不写英文 Javadoc，不写解释显而易见的代码的注释。

## 四、不要再出现的旧写法

以下是之前 AI 生成、已经被主人删掉的写法，不要再写：

- 枚举加 `of()` 解析字符串；常量写在 entity 里。
- 大段英文注释、`@TableField(updateStrategy = ...)`。
- 只有 `resultMap` 的 Mapper XML。
- 到处 `trim`、`normalize`；空值当成合法。
- 为了"健壮"多包一层 helper、record、校验。
