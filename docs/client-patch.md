# 客户端资源补丁（client_patch）

一张表记录所有补丁，状态和是否生效两个字段控制整个流程。

## 一、表结构

| 列 | 说明 |
|---|---|
| id | 自增主键 |
| platform_id | 平台编号 |
| client_version | 补丁适用的客户端版本（整包版本） |
| resource_version | 装上补丁后的资源版本 |
| url | 下载地址 |
| sha256 | 文件 sha256，小写十六进制 |
| size | 文件字节数 |
| active | true：生效；false：废弃 |
| status | 0：上传；1：灰度；2：全量 |
| created_at | 上传时间 |
| updated_at | 最后修改时间 |

```sql
CREATE TABLE client_patch (
    id BIGSERIAL PRIMARY KEY,
    platform_id INTEGER NOT NULL,
    client_version VARCHAR(64) NOT NULL,
    resource_version VARCHAR(64) NOT NULL,
    url VARCHAR(512) NOT NULL,
    sha256 VARCHAR(64) NOT NULL,
    size BIGINT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    status INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_client_patch_status CHECK (status IN (0, 1, 2))
);
```

## 二、规则

1. 同一个平台、同一个客户端版本下，每个状态最多只有一个生效（active = true）的补丁。
2. 所以同一时间最多同时存在：一个上传、一个灰度、一个全量。
3. active = false 的补丁是历史记录，查询时一律忽略。

## 三、后台操作

1. **上传**：新增一行，active = true，status = 0。如果同平台、同客户端版本已有生效的 status = 0 补丁，先把它改成 active = false。
2. **灰度**：把补丁的 status 从 0 改成 1。如果同平台、同客户端版本已有生效的 status = 1 补丁，先把它改成 active = false。
3. **全量**：把补丁的 status 从 1 改成 2。如果同平台、同客户端版本已有生效的 status = 2 补丁，先把它改成 active = false。
4. **废弃**：把补丁改成 active = false，不影响其他补丁。

第 1～3 步的共同规则：改状态时，自动把同平台、同客户端版本、同状态的旧补丁废弃。

## 四、查版本时找补丁

客户端版本已经通过校验（等于线上客户端版本）之后：

1. 如果是灰度用户，查同平台、同客户端版本、active = true、status = 1 的补丁。查到就用它，跳到第 3 步。
2. 查同平台、同客户端版本、active = true、status = 2 的补丁。
3. 没查到补丁：不需要更新，返回空的 VersionResponse。
4. 客户端资源版本不低于补丁的 resource_version：不需要更新，返回空的 VersionResponse。
5. 否则返回补丁的 url、sha256、size。

status = 0 的补丁不会被任何人查到。

## 五、示例：A 已全量，发布 B

| 阶段 | A | B | 非灰度用户 | 灰度用户 |
|---|---|---|---|---|
| A 全量 | 生效，2 | — | 拿 A | 拿 A |
| B 上传 | 生效，2 | 生效，0 | 拿 A | 拿 A |
| B 灰度 | 生效，2 | 生效，1 | 拿 A | 拿 B |
| B 全量 | 废弃 | 生效，2 | 拿 B | 拿 B |
| 或 B 废弃 | 生效，2 | 废弃 | 拿 A | 拿 A（已装 B 的不会退回，见待定 2） |

## 六、待定

1. 灰度用户怎么判断（查版本时只知道客户端 IP）。
2. 已经装了被废弃的灰度补丁的用户，资源版本比全量补丁高，按"低于才下发"不会退回全量补丁。
