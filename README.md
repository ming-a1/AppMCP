# AppMCP · Android 应用清单 MCP 服务器

一个跑在 Android 手机上的小应用：
1. **展示**本机所有已安装应用（应用名 / 包名 / 版本 / **完整大小**）并带搜索、过滤、排序、大小占比条；
2. 内置一个 **MCP(Model Context Protocol) 服务器**，启动后通过局域网 URL 接入任何支持 MCP 的 AI 软件（Claude Desktop / Claude Code / Cursor / Cline / Cherry Studio 等），让 AI 查询你手机里的应用和存储情况。

> 大小口径：**完整大小 = APK 本体 + 应用数据 + 应用缓存**（用户应用可精确遍历数据目录；系统应用位于只读分区，一般只能统计 APK 本体；具体见「大小口径说明」）。

---

## 一、项目结构

```
android-app-mcp/
├── settings.gradle.kts / build.gradle.kts / gradle.properties
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── res/…                       # 主题、图标、字符串
│       │   └── java/com/miao/appmcp/
│       │       ├── MainActivity.kt          # 入口 + 底部两页导航
│       │       ├── data/
│       │       │   ├── AppInfo.kt           # 应用信息 / 存储概览模型
│       │       │   ├── AppRepository.kt     # 扫描应用 + 统计完整大小
│       │       │   └── Format.kt            # 字节格式化
│       │       ├── mcp/
│       │       │   ├── JsonRpc.kt           # JSON-RPC 2.0 请求/错误/工具函数
│       │       │   ├── McpProtocol.kt       # initialize / tools/list / tools/call…
│       │       │   ├── McpTools.kt          # 4 个工具的定义与实现
│       │       │   └── McpServer.kt         # Ktor CIO 服务器（/mcp、/sse、/messages）
│       │       ├── service/McpService.kt    # 前台服务 + ServerBus 状态
│       │       ├── ui/                      # Compose 界面（应用列表 / MCP 控制页）
│       │       └── util/Net.kt              # 取局域网 IP
│       └── test/…/McpProtocolTest.kt        # 协议层纯 JVM 单元测试
└── README.md
```

---

## 二、构建与安装

### 方式 A：Android Studio（推荐）
1. 用 Android Studio（Koala 或更新，AGP 8.6 / JDK 17）打开 `android-app-mcp` 目录；
2. 等待 Gradle Sync 完成后，直接 Run 到手机（或 `Build > Build APK(s)` 产出 `app/build/outputs/apk/debug/app-debug.apk`）。

### 方式 B：命令行
需要：JDK 17、Android SDK（platform-35、build-tools 35.0.0）、Gradle 8.7+（或先生成 wrapper）。

```bash
cd android-app-mcp
# 若目录下没有 gradlew，生成 wrapper（需本机已装 gradle 8.7+）
gradle wrapper --gradle-version 8.7

export ANDROID_HOME=$HOME/android-sdk
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> 首次构建需要联网下载 AGP、Kotlin、Compose、Ktor 等依赖（约数百 MB）。

### 可选：发布签名（release）

默认 `assembleRelease` 会产出未签名 APK。若项目根目录存在 `keystore/signing.properties`（该目录只保存在私有仓库，不进公开仓库）：

```properties
storeFile=keystore/release.jks
storePassword=你的密码
keyAlias=appmcp
keyPassword=你的密码
```

并放好 `keystore/release.jks` 后执行：

```bash
./gradlew :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk（已签名）
```

公开仓库中已验证的签名 release APK 见 `releases/AppMCP-release.apk`。

安装后首次启动请允许「通知」权限（Android 13+，前台服务需要）。

---

## 三、使用

1. 打开 App，第一个标签页 **「应用」**：展示全部应用列表与完整大小，支持搜索、全部/用户/系统过滤、按大小条可视化；点右上角刷新重新扫描。页面顶部会提示开启「使用情况访问」权限（开启后应用数据/缓存大小才精确，见第六节）。
   - 权限申请是自动的：首次启动会申请「通知」权限；部分国产 ROM（MIUI/HyperOS、ColorOS、OriginOS、vivo 等）还会自动弹出「获取应用列表」（`com.android.permission.GET_INSTALLED_APPS`）权限申请；没有「使用情况访问」权限时会自动跳转到系统授权页。授权返回后会自动重新扫描。
2. 切到 **「MCP 服务」** 标签页：直接点 **启动服务器**（默认端口 `8765`；可改端口；可填一个令牌做鉴权）。
   - 底部新增 **「日志」** 标签页：记录 MCP 初始化 / 工具调用（参数、结果、耗时）/ SSE 连接与断开 / 服务器启停 / 应用扫描，最多保留 300 条并持久化到本地，右上角可一键清空。
3. 启动成功后页面会显示可复制的连接地址：
   - **Streamable HTTP（推荐）**：`http://手机局域网IP:8765/mcp`
   - **带令牌 URL**：`http://手机局域网IP:8765/mcp?token=你的令牌`
   - **传统 SSE**：`http://手机局域网IP:8765/sse`
   - **健康检查**：`http://手机局域网IP:8765/health`（浏览器可直接打开确认连通）
4. 保持手机与电脑在**同一 Wi-Fi 局域网**，把上面的 URL 填进 AI 客户端即可（下节）。
5. 可用 `adb reverse` 在 USB 调试下把手机端口映射到电脑：
   ```bash
   adb reverse tcp:8765 tcp:8765
   # 之后电脑端使用 http://127.0.0.1:8765/mcp 或 /sse 即可
   ```

> 端口若被占用，启动会失败——换一个端口（如 8766）。服务器停止/重启由页面按钮控制；应用退到后台仍由前台服务保持运行。

---

## 四、接入 AI 软件

### 通用配置（多数客户端支持这种 JSON）
```json
{
  "mcpServers": {
    "android-apps": {
      "url": "http://192.168.1.100:8765/mcp"
    }
  }
}
```
老式 SSE 客户端把 `url` 换成 `http://192.168.1.100:8765/sse`。
若设置了令牌，可在支持 headers 的客户端里加：
```json
{
  "mcpServers": {
    "android-apps": {
      "url": "http://192.168.1.100:8765/mcp",
      "headers": { "Authorization": "Bearer 你的令牌" }
    }
  }
}
```
或直接使用 `?token=你的令牌` 的 URL。

### Claude Code（命令行）
```bash
# Streamable HTTP
claude mcp add --transport http android-apps http://192.168.1.100:8765/mcp

# 或传统 SSE
claude mcp add --transport sse android-apps http://192.168.1.100:8765/sse

# 带令牌
claude mcp add --transport http android-apps http://192.168.1.100:8765/mcp \
  --header "Authorization: Bearer 你的令牌"
```

### Claude Desktop
- 设置 → Connectors → 添加自定义连接器，URL 填 `http://192.168.1.100:8765/mcp`（需要 Claude Desktop 较新版本支持远程 MCP）。
- 或者用 `mcp-remote` 桥接（任意旧版通用）：
```json
{
  "mcpServers": {
    "android-apps": {
      "command": "npx",
      "args": ["-y", "mcp-remote", "http://192.168.1.100:8765/mcp"]
    }
  }
}
```
配置文件位于 macOS `~/Library/Application Support/Claude/claude_desktop_config.json`、Windows `%APPDATA%\Claude\claude_desktop_config.json`。

### Cursor
`~/.cursor/mcp.json`（或项目内 `.cursor/mcp.json`）：
```json
{
  "mcpServers": {
    "android-apps": {
      "url": "http://192.168.1.100:8765/mcp"
    }
  }
}
```

### Cline / Roo Code（VS Code 插件）
设置 → MCP Servers → Remote Servers → 添加：类型选 `Streamable HTTP`（或 `SSE`），URL 填 `http://192.168.1.100:8765/mcp`（或 `/sse`）。

### Cherry Studio
设置 → MCP 服务器 → 添加 → 类型选 `SSE`，URL 填 `http://192.168.1.100:8765/sse`；或类型 `Streamable HTTP` 用 `/mcp`。

### 其它支持 MCP 的客户端
只要支持远程 MCP（Streamable HTTP 或 SSE），按上面任一形式的 URL 填写即可。不支持远程的客户端可用 `mcp-remote` 桥接。

---

## 五、提供的 MCP 工具

| 工具 | 说明 | 参数 |
|---|---|---|
| `app_list` | 列出已安装应用（应用名/包名/版本/完整大小） | `filter`: all/user/system；`sort`: size/name/install_time；`limit`（默认 50）、`offset` |
| `app_detail` | 按包名查单个应用详情（版本、大小构成、安装时间、SDK、分类等） | `package_name`（必填） |
| `app_search` | 按名称或包名模糊搜索（最多 20 条） | `query`（必填） |
| `storage_overview` | 存储概览：应用数、总占用、Top N 最大应用 | `top_n`（默认 10） |

返回内容为 `content: [{type:"text", text:"<JSON字符串>"}]`，JSON 字段同时包含 `*Bytes` 原始值和 `*Human` 可读值。

### 用 curl 快速自测
```bash
# 健康检查
curl http://192.168.1.100:8765/health

# initialize
curl -s -X POST http://192.168.1.100:8765/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"curl","version":"0"}}}'

# 列出工具
curl -s -X POST http://192.168.1.100:8765/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list"}'

# 调用 app_list（仅用户应用，按大小排序，前 10 个）
curl -s -X POST http://192.168.1.100:8765/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"app_list","arguments":{"filter":"user","sort":"size","limit":10}}}'
```
设置了令牌时给每个请求加 `-H 'Authorization: Bearer 你的令牌'`，或在 URL 上加 `?token=你的令牌`。

### 协议端点说明
- `POST /mcp`：**Streamable HTTP**（MCP 2024-11-05 / 2025-03-26 兼容，单条或批量 JSON-RPC，请求-响应式返回 JSON；通知类请求返回 202）。
- `GET /mcp`：不支持服务器主动推送，返回 405（规范允许）。`DELETE /mcp` 返回 200。
- `GET /sse` + `POST /messages?sessionId=…`：**传统 HTTP+SSE 传输**（先 GET 建立流，服务器发 `endpoint` 事件；客户端把 JSON-RPC POST 到 `/messages?sessionId=…`，应答通过 SSE 的 `message` 事件返回）。
- `GET /health`：纯文本健康检查，不需要令牌。
- 鉴权：未设置令牌时局域网开放；设置后 `/mcp`、`/sse`、`/messages` 需 `Authorization: Bearer 令牌` 或 `?token=令牌`。

---

## 六、大小口径说明（重要）

- **完整大小 = APK 本体 + 应用数据 + 应用缓存**。
- **精确模式（推荐）**：在应用列表页顶部点击「去开启」，授予本应用 **使用情况访问（PACKAGE_USAGE_STATS）** 权限（系统设置 → 特殊应用权限 → 使用情况访问 → 允许 AppMCP）。开启后，使用系统 `StorageStatsManager` 读取每个应用的 `appBytes / dataBytes / cacheBytes`，得到与系统「应用信息」页一致的精确数值（含 split APK）。
- **回退模式（未授权时）**：`appBytes` 取 APK 文件（`sourceDir` + split）大小；数据/缓存只能遍历本应用自己的数据目录，其它应用受 Android 沙箱限制读不到数据目录（计 0）。因此未授权时**大多数应用只显示 APK 体积**，系统应用通常也仅统计 APK 本体。
- 列表页顶部汇总的“共 X”是**用户应用**的完整大小合计（系统应用占系统分区，不计入）。
- `app_list` / `app_detail` 的 JSON 中同时给出 `apkSizeBytes / dataSizeBytes / cacheSizeBytes / totalSizeBytes` 与 `totalSizeHuman`，方便 AI 直接引用。

---

## 七、常见问题

- **电脑连不上手机？**
  1. 确认手机和电脑在同一 Wi-Fi（不是访客隔离网络）；
  2. 手机页面「MCP 服务」里检查显示的 IP 是否是当前 Wi-Fi 的 IP；
  3. 路由器/电脑防火墙可能拦截 8765 端口；
  4. 部分手机开启「隐私空间 / 双 Wi-Fi / VPN」会影响 IP 获取，可临时关掉 VPN；
  5. USB 调试时用 `adb reverse tcp:8765 tcp:8765` 改用 `http://127.0.0.1:8765/...` 最稳。
- **应用列表是空的 / 看不到其他应用？**
  Android 11+ 必须声明 `QUERY_ALL_PACKAGES` 权限——本项目已在 `AndroidManifest.xml` 中声明；若你是从应用商店上架，需按商店政策处理该权限，但自用安装 APK 没有限制。
- **为什么有的应用大小只显示 APK 大小？**
  Android 沙箱限制（未授权时无法读取其它应用的数据目录）。到应用列表页顶部点「去开启」授予「使用情况访问」权限后刷新，即可得到 APK+数据+缓存的精确大小。
- **应用退到后台会被杀？**
  已使用前台服务（带常驻通知）。若厂商 ROM 仍清理，请在系统设置里把本应用加入电池优化白名单。
- **端口被占用？**
  在启动前把端口改成其它值（如 8766），客户端 URL 同步改端口。
- **安全提示**
  默认无令牌时，同一局域网内能访问本机 IP 的设备都能调用这些工具（只读查询，无修改操作）。建议在共享/公共 Wi-Fi 下设置令牌；不要把端口暴露到公网。

---

## 八、开发/测试

```bash
# 协议层纯 JVM 单元测试
./gradlew :app:testDebugUnitTest
```

MCP 协议实现遵循 JSON-RPC 2.0 + MCP 2024-11-05：`initialize` / `notifications/initialized` / `ping` / `tools/list` / `tools/call` / `prompts/list` / `resources/list` 等；不支持的返回 JSON-RPC 错误码。
