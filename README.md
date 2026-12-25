# AppMCP

跑在 Android 手机上的 **应用清单 + MCP 服务器**：展示本机应用及其完整大小，并内置 MCP 服务，让 Claude、Cursor 等 AI 客户端通过局域网 URL 查询你手机里的应用。

## 功能

- **应用列表**：应用名 / 包名 / 版本 / 完整大小（APK + 数据 + 缓存），支持搜索、用户/系统过滤、大小占比条，默认展示用户应用
- **内置 MCP 服务器**（前台服务保活），同一端口同时支持：
  - Streamable HTTP：`http://手机IP:8765/mcp`
  - 传统 SSE：`http://手机IP:8765/sse`
  - 可选令牌鉴权（`?token=` 或 `Authorization: Bearer`）
- **操作日志**：记录 MCP 初始化、工具调用（参数/结果/耗时）、连接、服务启停、扫描；点击查看完整日志，可一键清空
- **关于 / 应用内更新**：应用信息与功能说明；检查 GitHub Release 最新版本，下载到公共下载文件夹（带进度）并安装
- **关于与设置**：应用信息、应用内更新（检查 / 下载到公共下载文件夹 / 进度 / 安装）、深色模式 / 动态取色（Material You）、语言（跟随系统 / 简体中文 / English）、自动检查更新、静默下载更新
- **公网隧道**：一键开关；支持固定域名隧道（粘贴 Cloudflare 命名隧道 token，地址稳定防限流），未配置时依次尝试 Cloudflare Quick Tunnel（内置 cloudflared，arm64）→ localhost.run → serveo，不在同一网络也能接入（关闭即失效）
- **应用详情 + 图标 + 二维码**：列表显示应用图标；点开应用可看权限 / 签名，并导出 APK、卸载、跳系统设置；MCP 运行中可显示接入二维码

## 构建产物

仓库不存放构建出来的 APK，请自行构建：

- 调试包：`./gradlew :app:assembleDebug`
- 已签名发布包：按下方「发布签名」配置 keystore 后 `./gradlew :app:assembleRelease`

## 构建

环境：JDK 17、Android SDK（platform 35、build-tools 35.0.0）、Gradle 8.7（wrapper 已带）。

```bash
./gradlew :app:assembleDebug      # 调试 APK
./gradlew :app:testDebugUnitTest  # 单元测试（协议 + 端到端 HTTP/SSE）
./gradlew :app:assembleRelease    # 未签名 release（无 keystore 时）
```

用 Android Studio（Koala+）直接打开项目也可以。

### 发布签名（可选）

仓库**不包含**签名材料。自行签署时在项目根目录创建 `keystore/signing.properties` 并放入 `keystore/release.jks`：

```properties
storeFile=keystore/release.jks
storePassword=你的密码
keyAlias=appmcp
keyPassword=你的密码
```

之后 `./gradlew :app:assembleRelease` 即产出已签名 APK。

## 使用

1. 安装 APK，按提示授予「通知」权限；在应用列表页授予「使用情况访问」（系统设置 → 特殊应用权限）可获得 APK + 数据 + 缓存的精确大小（未授权时仅统计 APK 本体）
2. 部分国产 ROM（MIUI/HyperOS、ColorOS、vivo 等）会另外申请「获取应用列表」权限，允许后可见全部应用
3. 打开「MCP 服务」页 → 启动服务器（默认端口 8765）
4. 电脑与手机连同一 Wi-Fi，把 `http://手机IP:8765/mcp` 填进 AI 客户端：

```json
{
  "mcpServers": {
    "android-apps": {
      "url": "http://192.168.1.100:8765/mcp"
    }
  }
}
```

Claude Code：`claude mcp add --transport http android-apps http://192.168.1.100:8765/mcp`
老式 SSE 客户端把 URL 换成 `http://手机IP:8765/sse`。USB 调试可用 `adb reverse tcp:8765 tcp:8765` 后连接 `127.0.0.1`。

## MCP 工具

| 工具 | 说明 | 参数 |
|---|---|---|
| `app_list` | 列出已安装应用（应用名/包名/版本/完整大小） | `filter`(all/user/system)、`sort`(size/name/install_time)、`limit`(默认 50)、`offset` |
| `app_detail` | 按包名查单个应用详情（大小构成、安装时间、SDK、分类等） | `package_name`（必填） |
| `app_search` | 按名称或包名模糊搜索（最多 20 条） | `query`（必填） |
| `storage_overview` | 存储概览：应用数、总占用、Top N 最大应用 | `top_n`（默认 10） |
| `app_launch` | 启动指定应用 | `package_name`（必填） |
| `apk_export` | 导出 APK 到公共下载文件夹（Download/） | `package_name`（必填） |
| `app_permissions` | 查询应用申请的权限（标注敏感权限） | `package_name`（必填） |
| `device_info` | 设备信息：机型、系统、屏幕、内存、存储、电池、网络、IP | 无 |

工具返回 `content: [{type:"text", text:"<JSON>"}]`。

## 大小口径

- **完整大小** = APK 本体 + 应用数据 + 应用缓存
- 授予「使用情况访问」后使用 `StorageStatsManager` 读取系统口径的 `appBytes / dataBytes / cacheBytes`（含 split APK）
- 未授权时回退为 APK 文件大小；其它应用的数据目录受沙箱限制无法读取
- 列表页顶部汇总为用户应用完整大小合计

## 常见问题

- **电脑连不上**：确认同一 Wi-Fi（非访客隔离网络）；检查手机页面显示的 IP；防火墙放行 8765；USB 调试可用 `adb reverse`
- **应用列表不全**：Android 11+ 需要 `QUERY_ALL_PACKAGES`（已声明）；国产 ROM 还需「获取应用列表」权限
- **后台被杀**：已用前台服务常驻通知；可在系统设置里把本应用加入电池优化白名单
- **端口被占**：启动前把端口改成其它值
- **安全提示**：默认局域网无鉴权，建议设置令牌；不要把端口暴露到公网；工具均为只读查询

## 协议端点

- `POST /mcp`：Streamable HTTP（MCP 2024-11-05 兼容，单条/批量 JSON-RPC；通知返回 202）
- `GET /mcp`：405（不提供服务器主动推送）；`DELETE /mcp`：200
- `GET /sse` + `POST /messages?sessionId=…`：传统 HTTP+SSE
- `GET /health`：纯文本健康检查，免鉴权
- 鉴权：未设令牌时开放；设令牌后需 `Authorization: Bearer 令牌` 或 `?token=令牌`

## 项目结构

```
app/src/main/java/com/miao/appmcp/   # MainActivity / data / mcp / service / ui / util
app/src/test/java/...                # 协议单测 + 真实 Ktor HTTP/SSE 端到端测试
tools/                               # 图标生成脚本与界面预览模板
```
