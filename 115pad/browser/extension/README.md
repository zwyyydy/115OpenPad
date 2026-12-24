# 115Pad 网页投屏扩展（MV3）

浏览器里抓视频地址 → 显示分辨率/体积/时长 → 一键投到 115pad 记住的那台电视。
和油猴脚本是同一套后端（115pad 的 `127.0.0.1:47891` 接口），差别：

- 原生扩展，**不需要 Tampermonkey**；
- `chrome.cookies` 能读 **httpOnly Cookie**（脚本读不到），强鉴权 CDN 更容易过；
- 后台 service worker 负责跨域 HEAD / Cookie / POST，不受页面 CORS、混合内容限制。

## 安装

打包好的扩展 zip / crx 与油猴脚本也可直接从 GitHub Releases 对应版本附件下载。

**桌面 Edge / Chrome**：打开 `edge://extensions` 或 `chrome://extensions` → 开「开发者模式」→
「加载已解压的扩展程序」→ 选这个 `extension/` 文件夹。

**Edge Canary 安卓**：看当前版本的扩展页支持哪种方式——

1. 有「从文件安装 / 加载解压缩」之类入口：用同目录的 `115pad-cast-extension.zip`（或把本文件夹传进平板后选它）；
2. 只能从商店装：这个自建扩展装不进去，改用同目录的油猴脚本
   `../115pad-cast.user.js`（内核能力一样，只是读不到 httpOnly Cookie）。

## 权限说明

- `cookies`：按**视频地址**读取浏览器会发给它的那份 Cookie（含 httpOnly）；
- `<all_urls>`：在所有网页注入浮动按钮；同时用于跨域 HEAD 读体积、读 HLS 播放列表、访问本机 115pad 接口；
- `storage`：记住「经平板中转」开关与面板位置。

## 使用

1. 115pad 打开着（后台也行），并且至少成功投过一次屏（记住电视）；
2. 网页开始播放 → 右侧「投屏 · N」→ 打开面板；
3. 每条候选第二行是分辨率/体积/时长（读不到就只显示地址）；面板可拖动，列表可滑动；
4. 点「投屏」。默认电视直拉；电视打不开或需要平板代理时勾「经平板中转」（HLS 也可以）。

## 限制

- DRM（Widevine）内容投不了；
- HLS 走中转时，中转会把播放列表里的分片/密钥/嵌套列表地址全部改写成本机地址（直播列表刷新也支持）；
- 站点/CDN 拒绝 HEAD 时不显示体积；跨域 HLS 播放列表读不到时只显示地址。

## 打包成 CRX

`../115pad-cast-extension.crx` 是用自签名密钥打的 CRX3。签名私钥不入库：
本地放到 `../115pad-cast-extension.pem`（已在 .gitignore 忽略）；更新同一个扩展必须沿用该密钥，
否则扩展 ID 会变。

自签名 CRX 在 Chrome/Edge 正式版里通常会被拒（只认商店签名）；桌面开发模式请用「加载已解压」，
安卓 Edge Canary 若能导入本地 CRX 就直接用它。
