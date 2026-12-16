# 韩小圈广告助手 (HXQ Ad Helper)

一个轻量级、开源、免 Root 的 Android 辅助工具，用于减少「韩小圈（`com.babycloud.hanju`）」中的开屏、片前、暂停及信息流广告干扰。

- **纯 Java 实现，无第三方闭源依赖，APK 仅 ~106 KB**
- **不修改原版安装包，无需 Root，不影响账号与更新**
- **零遥测、零远程代理服务器**：所有规则匹配与界面识别均在手机本地完成

---

## 核心功能（v2.7）

1. **单应用本地 DNS 过滤（`VpnService` · 适配真机与 MuMu 等模拟器）**
   - 仅通过 `addAllowedApplication("com.babycloud.hanju")` 接管韩小圈的虚拟主备 DNS（`192.0.2.2/32`、`192.0.2.3/32`）及模拟器系统层注入的公共 DNS 单主机路由（`119.29.29.29`、`223.5.5.5`、`114.114.114.114`、`8.8.8.8`、`10.0.2.3` 等 `/32`），**普通网络与视频流直连当前 Wi-Fi / 5G，其他所有 App 完全不受影响**。
   - 内置 **147 条**纯广告域名规则（穿山甲/GroMore、优量汇、快手、百度、vivo、荣耀、枫岚、多盟 UGdesk、纵量、泛连、阿里汇川、章鱼、倍孜、Menta、LeadmoAd、Buluken、1RTB、Sigmob、京媒、酷盈、聚推、云动、旺脉、趣盟等）。
   - 采用规范保留问题区的毫秒级 `NXDOMAIN` + 1 秒短负缓存与 128 并发查询，兼顾防重试风暴、零假超时与快速切换。
2. **一键临时放行 30 秒（解锁 1080P / 激励剧集）**
   - 在**通知栏**与**助手首页**提供「放行 30 秒（解锁 1080P）」按钮，不退出视频、不断开 VPN 即可临时放行激励广告（同时自动暂停页面辅助），30 秒后自动恢复全广告拦截，也可随时点「立即恢复拦截」。
3. **页面辅助（`AccessibilityService`，可选）**
   - 仅在韩小圈前台运行，严格按白名单自动点击明确广告跳过/关闭按钮、剧集页广告占位关闭（`unified_ad_close`）及右下角悬浮红包关闭按钮（`iv_float_close`），主动避让下载、支付、开通会员与激励奖励提示。
   - **Android 14–16（含 Android 15 MuMu 模拟器）启动遮挡**：使用 `createWindowContext(TYPE_ACCESSIBILITY_OVERLAY)` + `SurfaceControlViewHost` + `attachAccessibilityOverlayToWindow` 仅遮挡开屏启动页（最多 12 秒，进首页自动移除，轻触可显示原内容），不在播放页显示广告遮挡界面。
4. **应用内检查更新 & 系统代理检测**
   - 启动时自动静默检查新版本（30 分钟节流），也支持在首页底部点击 **「检查更新」**；发现新版后顶部弹出更新卡片，一键直连下载覆盖升级（同签名无需卸载）。
   - 仅读取官方下载站 `version.json` / GitHub Releases 公开版本信息，严格校验跳转域名，不上传设备信息、不增加权限。
   - 若系统设置了全局 HTTP 代理（如模拟器残留代理导致广告绕过或视频限速），首页会自动提示。

---

## 安装与使用

### 1. 下载安装
- **在线下载站（推荐，打开即选版本下载）**：https://guangaosu5-gif.github.io/hxq-ad-helper/
- 也可前往本仓库的 [Releases](../../releases) 页面下载最新版 `hxq-ad-helper-x.x.apk`（支持 **Android 10 及以上**；页面遮挡需 **Android 14+**）。

### 2. 启用步骤
1. 打开助手，点击 **「开启本地过滤」** 并允许系统 VPN 连接请求。
2. （可选）开启 **页面辅助**：
   - **Android 13–16 侧载必做**：点击助手内的 **「打开应用信息（允许受限设置）」** → 右上角 **「⋮」** → **允许受限设置**（按系统提示验证指纹或密码）。
   - 返回助手点击 **「打开无障碍设置」** → 开启 **韩小圈广告跳过服务** → 回到助手确认显示 **已连接**。
3. **防止摇一摇/扭一扭自动跳转其他 App（强烈建议）**：
   - 在手机 **设置 → 应用管理 → 韩小圈 → 权限管理** 中，将 **「获取设备动作与方向 / 传感器」** 设为拒绝，并将 **「打开其他应用 / 关联启动」** 设为拒绝或每次询问。
4. **注意事项**：
   - 若手机开启了自定义「私人 DNS」，请改为 **关闭** 或 **自动**。
   - 国产系统（澎湃 OS / OriginOS / ColorOS / MagicOS 等）建议给本助手开启 **省电无限制 / 允许后台运行**。
   - 与其他 VPN 二选一（系统限制）；使用其他 VPN 时可仅开启页面辅助。

### 3. 解锁「蓝光 1080P（免费）」或「观看 30s 广告后播放剧集」
这两类权限由韩小圈**服务端**校验激励广告完播后下发，无法绕过。需要解锁时：
- 下拉通知栏点 **「放行30秒解锁1080P」** → 收起通知栏立即点解锁 → 静音等激励广告播完即可，30 秒到期自动恢复全部拦截。

---

## 本地构建与测试

本项目无需 Gradle 下载，直接调用 Android SDK 命令行工具构建。

### 环境要求
- Python 3.9+
- JDK 17+（默认读取环境变量 `HXQ_JDK`）
- Android SDK `platforms/android-36` 与 `build-tools/36.0.0`（默认读取环境变量 `HXQ_SDK`）

### 命令

```bash
# 运行全部本地单元测试（4,309+ 项 DNS 断言、5,000 次随机扰动、47+ 项 UI 规则断言）并执行未签名编译
python -B build_v2.py --unsigned

# 正式签名构建（使用你自己的 keystore）
export HXQ_KEYSTORE=/path/to/your.keystore
export HXQ_STORE_PASS=your_password
python -B build_v2.py

# 发布前校验（校验签名/对比度/权限/包体与源码归档）
python -B check_release.py
```

---

## 同步更新到 GitHub（维护者）

```bash
# 1. 提交并推送源码更新
git add -A
git commit -m "feat: 更新说明"
git push

# 2. 编译新版本并发布 GitHub Release（以 v2.5 为例）
python -B build_v2.py
python -B check_release.py
gh release create v2.5 release/2.5/韩小圈广告助手-2.5.apk release/2.5/SHA256.txt --title "v2.5" --notes "更新说明"
```

---

## 隐私与安全声明

- 本工具仅申请 4 项最小权限：`INTERNET`、`ACCESS_NETWORK_STATE`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`。
- 不包含任何网络统计、上报或远程服务器；调试日志仅记录本地动作状态，不记录访问域名与页面内容。
- 本项目仅供个人学习交流与改善本地浏览体验使用，不破解付费会员，不绕过服务端鉴权；所有内容与权益以目标应用官方实际提供为准。

## License

[MIT](./LICENSE)
