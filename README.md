# QChannelBridge

基于项目现有的 Java 25、Javalin 和统一 `Response`，把腾讯频道 CLI 的业务操作暴露为 REST API。
每个请求直接启动一个 CLI 进程，通过 UTF-8 stdin JSON 传参，读取 JSON 结果；不经过 PowerShell/cmd，不维护第二套登录凭证。

## 安装和启动

需要 Java 25、Maven 和 Windows x64。先安装用户指定的平台包：

```powershell
npm install -g tencent-channel-cli-win32-x64
tencent-channel-cli.cmd version
```

请自行在终端完成授权，服务不会执行登录、退出或更换账号：

```powershell
tencent-channel-cli.cmd login --json
# 扫码或打开返回的 verification_uri 完成授权，然后执行：
tencent-channel-cli.cmd login poll-token --json
```

QChannelBridge 应使用与终端登录相同的系统账号和用户目录，继承 CLI 的本地授权状态。

```powershell
mvn package
java -jar target/QChannelBridge-1.0-SNAPSHOT-jar-with-dependencies.jar
```

首次启动会生成 `config.yml` 并退出。修改配置后再次启动：

```yaml
qcb:
  token: replace-with-your-api-token
  debugMode: false

cli:
  executable: tencent-channel-cli
  timeoutSeconds: 60
  maxOutputBytes: 8388608
  maxConcurrentProcesses: 4

webserver:
  port: 8728
  maxThreads: 10
  minThreads: 2
  idleTimeout: 60000
```

`qcb.token` 是桥接 API 的 Bearer Token，与腾讯登录凭证无关；留空沿用原框架行为，不启用 API 鉴权。
`cli.executable` 可填写原生 EXE 的绝对路径，例如 `C:/Users/your-user/AppData/Roaming/npm/node_modules/tencent-channel-cli-win32-x64/bin/tencent-channel-cli.exe`。
默认按 PATH 查找原生程序和 npm 全局包目录；遇到 npm 的 `.cmd` / `.ps1` 包装器时，定位对应原生 EXE，不启动脚本。服务不安装、不升级全局 CLI。

## 调用方式

基础路径：`http://localhost:8728/api`。配置 Token 后，每个接口都需要 `Authorization: Bearer <token>`。

```powershell
$headers = @{ Authorization = 'Bearer replace-with-your-api-token' }
$base = 'http://localhost:8728/api'

# 完整路由列表，含 HTTP 方法、CLI 命令、路由固定参数及确认要求
Invoke-RestMethod "$base/operations" -Headers $headers

# 查询频道、成员、最新帖子
Invoke-RestMethod "$base/guilds" -Headers $headers
Invoke-RestMethod "$base/guilds/123/members" -Headers $headers
Invoke-RestMethod "$base/guilds/123/feeds?get_type=2&count=20" -Headers $headers

# 先预演发帖，去掉 ?dryRun=true 后实际发送
$body = @{
  content = '你好，频道！'
  file_paths = @(@{ file_path = 'C:/images/photo.png' })
} | ConvertTo-Json -Depth 8 -Compress
Invoke-RestMethod "$base/guilds/123/channels/456/feeds?dryRun=true" `
  -Method Post -Headers $headers -ContentType 'application/json; charset=utf-8' `
  -Body ([System.Text.Encoding]::UTF8.GetBytes($body))
```

参数采用 CLI **stdin JSON** 的 `snake_case` 字段，不接收任意 CLI 参数或命令字符串。GET 参数放查询字符串，写操作通常用 JSON 请求体；两者同时存在时请求体优先，路径中的资源 ID 和路由固定参数优先级最高。ID 推荐传字符串，避免大整数丢失精度。查询参数的普通值保留为字符串，复杂对象/数组可使用 URL 编码后的 JSON；同名查询参数不允许重复。

两个桥接控制项只能放查询字符串，不会写入业务 JSON：

| 参数           | 含义                                               |
|----------------|----------------------------------------------------|
| `dryRun=true`  | 增加 CLI `--dry-run`，预览参数，不实际提交业务操作 |
| `confirm=true` | 为高风险操作增加 CLI `--yes`                       |

删帖、踢人、禁言/解禁、删除版块、移除管理员/身份组成员、退出频道、删除评论/回复，以及未指定目标频道/版块的全局发帖，实际执行时需要 `confirm=true`。预演不需要确认。全局发帖还要求账号具有作者身份，由 CLI 判断权限。

```powershell
# 删除帖子还需传原帖频道、版块和创建时间，不能只凭帖子 ID
$body = @{ guild_id = '123'; channel_id = '456'; create_time = '1700000000' } | ConvertTo-Json
Invoke-RestMethod "$base/feeds/B_example?confirm=true" -Method Delete `
  -Headers $headers -ContentType 'application/json' -Body $body
```

## 接口范围

准确的全部接口以 `GET /api/operations` 返回值为准。下列路径均以 `/api` 开头。

| 功能                                 | 方法与路径                                                                                               |
|--------------------------------------|----------------------------------------------------------------------------------------------------------|
| 我的频道、创建频道、全局搜索         | `GET /guilds`、`POST /guilds`、`GET /guilds/search`                                                      |
| 频道资料                             | `GET /guilds/{guild_id}`、`PATCH /guilds/{guild_id}`                                                     |
| 头像、频道号                         | `PUT /guilds/{guild_id}/avatar`、`PUT /guilds/{guild_id}/number`                                         |
| 分享链接、解析分享链接               | `GET /guilds/{guild_id}/share-url`、`GET /shares/resolve?url=...`                                        |
| 加入设置                             | `GET` / `PUT /guilds/{guild_id}/join-settings`                                                           |
| 加入、退出                           | `POST` / `DELETE /guilds/{guild_id}/membership`                                                          |
| 成员列表、按昵称搜索                 | `GET /guilds/{guild_id}/members`、`GET /guilds/{guild_id}/members/search?keyword=...`                    |
| 用户资料                             | `GET /users/{tiny_id}`、`GET /guilds/{guild_id}/members/{tiny_id}`                                       |
| 禁言/解禁、踢人                      | `PUT /guilds/{guild_id}/members/{tiny_id}/mute`、`DELETE /guilds/{guild_id}/members/{tiny_id}`           |
| 管理员（请求体 `tiny_ids` 数组）     | `POST` / `DELETE /guilds/{guild_id}/admins`                                                              |
| 版块列表、创建、修改、删除           | `GET` / `POST /guilds/{guild_id}/channels`、`PATCH` / `DELETE /guilds/{guild_id}/channels/{channel_id}`  |
| 身份组创建、修改                     | `POST /guilds/{guild_id}/roles`、`PATCH /guilds/{guild_id}/roles/{role_id}`                              |
| 身份组成员（请求体 `tiny_ids` 数组） | `POST` / `DELETE /guilds/{guild_id}/roles/{role_id}/members`                                             |
| 频道私信                             | `POST /direct-messages`                                                                                  |
| 频道首页帖子、频道内搜索             | `GET /guilds/{guild_id}/feeds`、`GET /guilds/{guild_id}/feeds/search`                                    |
| 版块帖子列表、发帖                   | `GET` / `POST /guilds/{guild_id}/channels/{channel_id}/feeds`                                            |
| 发帖（也支持作者全局发帖）           | `POST /feeds`                                                                                            |
| 帖子详情、编辑、删除                 | `GET` / `PATCH` / `DELETE /feeds/{feed_id}`                                                              |
| 帖子分享链接、移动帖子               | `GET /feeds/{feed_id}/share-url`、`POST /feeds/{feed_id}/move`                                           |
| 评论列表、发表评论                   | `GET` / `POST /feeds/{feed_id}/comments`                                                                 |
| 删除自己的评论                       | `DELETE /feeds/{feed_id}/comments/{comment_id}`                                                          |
| 回复列表、发表回复                   | `GET` / `POST /feeds/{feed_id}/comments/{comment_id}/replies`                                            |
| 删除自己的回复                       | `DELETE /feeds/{feed_id}/comments/{comment_id}/replies/{reply_id}`                                       |
| 帖子点赞/取消                        | `PUT /feeds/{feed_id}/like`，`action=1/3`                                                                |
| 评论/回复点赞/取消                   | `PUT /feeds/{feed_id}/comments/{comment_id}/like`，`like_type=3/4/5/6`                                   |
| 精华、置顶、精华推送                 | `PUT /feeds/{feed_id}/essence`、`PUT /feeds/{feed_id}/pin`、`POST /feeds/{feed_id}/essence-notification` |
| 互动通知、订阅状态、本地最近通知     | `GET /notices/interactions`、`GET /notices/status`、`GET /notices/recent`                                |
| 增量通知检查、处理申请               | `POST /notices/check`、`POST /notices/decisions`                                                         |
| CLI 版本                             | `GET /cli/version`                                                                                       |

频道首页 `get_type` 缺省为 `2`（最新），传 `1` 为热门；翻页时保持排序不变。禁言接口传 `time_stamp`（到期 Unix 秒，`0` 表示解禁）。成员分页传 `next_page_token`。申请处理传 `notice_id` 或 `ref`，以及 `action_id=agree/refuse`。加入频道若返回验证问题，将用户填写的 `join_guild_comment` / `join_guild_answers` 原样提交到同一接口；服务不会替用户回答。

### 完整业务参数和原子命令接口

```text
GET  /api/commands/{domain}/{action}/schema
POST /api/commands/{domain}/{action}
```

`domain` 为 `manage` 或 `feed`，`action` 必须是 `/api/operations` 中出现的命令。例如：

```powershell
Invoke-RestMethod "$base/commands/feed/publish-feed/schema" -Headers $headers

# 用通知编号回复评论；请求体采用原生 stdin JSON
$body = @{ ref = 1; content = '谢谢你的反馈！' } | ConvertTo-Json
Invoke-RestMethod "$base/commands/feed/do-reply" -Method Post -Headers $headers `
  -ContentType 'application/json; charset=utf-8' -Body ([System.Text.Encoding]::UTF8.GetBytes($body))
```

该接口让复杂参数、批量操作和 `ref` 引用直接透传，不必为每种组合新增路由。权限、必填业务字段和业务约束由 CLI 检查；参数定义从本机已安装 CLI 实时查询。删除他人评论/回复使用此接口，设置 `comment_type=2` / `reply_type=2` 并加 `confirm=true`。普通 REST 评论/回复的 POST 固定为发表、DELETE 固定为自删。

**stdin JSON 与 schema 中 flag 名称的已知差异：**

| 场景                   | JSON 字段                                                                                                          |
|------------------------|--------------------------------------------------------------------------------------------------------------------|
| 图片上传               | `file_paths: [{"file_path":"C:/images/photo.png","width":800,"height":600}]`                                       |
| 视频上传               | `video_paths`，结构参照官方文档；不要混入 `file_paths`                                                             |
| 已有图片 URL           | `images: [{"url":"https://..."}]`                                                                                  |
| @成员、链接、话题      | `at_users: [{"id":"tiny_id","nick":"昵称"}]`、`urls: [{"url":"...","displayText":"..."}]`、`topic_names: ["话题"]` |
| 频道首页翻页           | `feed_attach_info`                                                                                                 |
| 版块帖子翻页           | `feed_attch_info`（官方 JSON 拼写少一个 `a`）                                                                      |
| 帖子搜索翻页           | `cookie`（flag 名为 `next-page-cookie`）                                                                           |
| 评论/回复/互动消息翻页 | `attach_info`                                                                                                      |

图片、视频和正文文件路径都是**服务所在机器**的文件路径，不是客户端文件上传。Markdown 正文传 `markdown_content`，长帖同时传 `title`；与 `content` 互斥。@成员先查询真实 `tiny_id`。复杂加入设置可直接传嵌套 `setting` 对象。

### 暂不暴露的命令

- 登录/退出、日志、补全、守护进程及允许执行推送命令的内部接口。
- OpenClaw 专用的 `notices-on` / `notices-off`；现有订阅的增量通知检查仍依赖 CLI 已有订阅状态，普通互动通知可用 `GET /notices/interactions`。
- `quick-publish` 等多轮交互快捷命令。REST 调用方可用现有查询与写入接口明确指定目标，保持单次请求对应单个业务操作。
- 官方文档列出的独立 `verify`、`upload-image`、`preview-theme-private-guild` 在核对的 Windows CLI 1.0.10 中不存在。版本检测用 `/cli/version`，连通性自行在终端执行 `doctor`，媒体随发帖上传，创建预览用 `dryRun=true`。

## 响应与错误

保留原有外层响应，`data` 内保留完整 CLI JSON，分页游标、验证问题、提示和返回字段不会丢失：

```json
{"success":true,"message":"OK","data":{"success":true,"data":{}}}
```

失败时外层 `success=false`。CLI 原始 JSON 错误（若有）放在 `data.cli`：

| HTTP 状态 | 含义                                                           |
|-----------|----------------------------------------------------------------|
| 400       | 非对象/非法 JSON、参数格式错误、CLI 参数校验失败或缺少操作确认 |
| 401       | 桥接 API Token 错误                                            |
| 404       | 不存在的路由或未开放的命令                                     |
| 502       | CLI 失败、上游非零 retCode、非 JSON 输出、输出超限             |
| 503       | 找不到/无法启动 CLI、并发已满或服务正在关闭                    |
| 504       | CLI 超时，进程被终止                                           |

沿用 `X-Error-Mode: body`：业务异常可返回 HTTP 200，调用方需检查 `success`；鉴权失败始终保留 401。CLI 的授权过期属于 CLI 失败，请在终端重新登录。服务不自动重试写入或限流请求，避免重复发帖/评论；超时和中断后先核实远端结果，再决定是否重试。

## 扩展与验证

- `ChannelRoutes` 中每个条目明确列出 HTTP 方法、路径和 CLI 命令；新增原子操作只需新增条目，自动进入命令白名单和接口目录。需要确认的操作同时加入 `HIGH_RISK`。
- `CliClient` 只负责原生进程、stdin/stdout、并发、超时和结果检查。
- `WebServer` 沿用现有鉴权和错误响应，关闭时终止仍在执行的 CLI 进程。

```powershell
mvn test
mvn package
git diff --check

# 可选：指定真实 Windows CLI，执行额外预演契约测试，无需登录
mvn test '-Dqcb.test.cli=C:/path/to/tencent-channel-cli.exe'
```

普通测试使用真实 Java 子进程模拟 CLI，覆盖全部登记路由、鉴权、参数合并、中文/复杂 JSON、错误返回、输出超限、超时、并发限制和关闭时终止进程。原生预演测试验证 12 类真实 CLI 调用。需要账号授权的远端业务操作由用户登录后验证。

参考：[官方 Skill 与业务文档](https://github.com/tencent-connect/tencent-channel-community)、[Windows x64 平台包](https://www.npmjs.com/package/tencent-channel-cli-win32-x64)。
