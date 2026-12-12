# 鸽子下载 Android

夸克 / UC / 阿里云盘 / 迅雷云盘 四网盘下载器，由 Windows 版鸽子下载（WPF）移植重写。
界面使用 Jetpack Compose，支持浅色 / 深色主题，侧边栏导航（平板常驻、手机抽屉）。

- 当前版本：**v2.4.5**
- 包名：`com.gezi.downloader`
- 最低系统：Android 7.0（API 24），目标 API 35

## 功能

- **分享链接解析**：粘贴夸克 / UC / 阿里 / 迅雷分享链接，支持带提取码的整段分享文案；也可识别剪贴板与二维码图片。
- **我的网盘**：登录后浏览网盘目录，勾选文件直接下载，支持导出直链。
- **四网盘登录**：夸克、UC 支持内嵌网页 / 扫码登录；阿里云盘、迅雷云盘为电脑端网页登录；也支持粘贴 Cookie / token 导入。
- **分享文件自动转存**：夸克分享文件未转存时会被 CDN 拒绝，应用会自动转存到自己的网盘再取链（同一 stoken 内复用文件 token，避免 41020）。
- **三档速度档位**：标准（128 连接 / 128 分片 / 3 任务）、输出（512 / 512 / 5）、超载（1024 / 1024 / 8）；切档时同时调整单文件并发连接数与分片并发上限，也支持手动输入数值。
- **分片下载与续传**：1–2MB 分片、文件通道随机写入、CRC / 哈希校验；每 5 秒落盘断点，杀进程或重启后自动恢复任务与已下载分片。
- **掉速自愈**：复刻 Windows 版的看门狗逻辑——2 秒采样、连续 3 次低速才动作、按网盘阈值换链、链池单向消费、换链时全断重连，另有 30 秒零进展强制抢救。
- **默认保存到公共目录**：Android 10+ 通过 MediaStore 写入 `Download/GeZi`，无需「所有文件访问」权限。
- **单文件日志**：登录、取链、下载、用户操作都记录在 `files/gezi.log`，可在设置页一键导出。

## 构建

需要 JDK 17 与 Android SDK（platform 35）。`local.properties` 中配置 `sdk.dir`。

```bash
# Windows
gradlew.bat assembleDebug
gradlew.bat assembleRelease
```

产物位于 `app/build/outputs/apk/`。release 复用 debug 签名，便于本地安装测试。

## 目录结构

```
app/src/main/java/com/gezi/downloader/
├── core/        分享链接解析、请求头复刻、网盘客户端画像
├── pan/         夸克 / UC / 阿里 / 迅雷 各自的 API 客户端与适配器
├── download/    分片调度、断点续传、任务持久化
├── store/       设置、账号、历史记录
├── ui/          Compose 界面（下载 / 任务 / 登录 / 设置 / 关于）
└── util/        日志、公共目录保存、格式化
```

## 说明

- 所有请求头（UA / Referer / Origin / Cookie）与取链时保持一致，避免 CDN 返回 412；下载强制 `Accept-Encoding: identity` 并手动处理 3xx，防止分片被 gzip 截断。
- 下载强制使用 HTTP/1.1：HTTP/2 会把大量 Range 请求复用到少数 TCP 连接，遇到单连接限速时速度会塌陷。
- 凭证仅加密保存在本机（`AccountStore` + `CredentialCipher`），不上传到任何服务器。

## 免责声明

本项目仅用于学习 Android 网络编程与自用备份，请勿用于任何商业用途或侵犯他人权益的场景。使用第三方网盘服务时请遵守对应平台的服务条款，下载内容请确保你有合法权限。
