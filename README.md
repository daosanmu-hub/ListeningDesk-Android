# 听力拾音 Android

> 给英语老师做的工具：把教材二维码里的听力音频提前下载下来，带到教室离线播放。

很多英语教材的听力音频都藏在书上的二维码背后，扫码只能在线听。但不少教室的多媒体没有网，或者上课时不方便现场联网、现找音频，只能临场打开网页等加载。

这个 App 就是为这个场景做的：上课前用手机扫一下教材上的二维码，它会在二维码打开的网页里找听力音轨，找到后下载下来；到了教室，不用联网，直接放已下载好的音频就行。

具体做法是：打开 App，点「相机扫码」，把教材二维码放进框里，或者从相册选一张带二维码的图片。App 会打开对应网页自动查找音轨，内置了书链（芝芝嘛）、天星教育、思而行、山西教育出版社这四条站点规则；有的网页要先点播放才会加载音频，这时 App 会提示你在网页里播放一次，它会继续监听，把播放时出现的音轨找出来。找到后点一下就能试听、复制链接，或者保存——保存时由系统文件选择器让你自己选位置。分段流（HLS / DASH）会转存为 M4A，整册的听力资源包（ZIP）会整包保存。

注意两点：微信小程序码和 DRM 加密的音频不在这个 App 的处理范围内，小程序码要用微信扫；有的教材要先登录或播放一次才能发现音频。

## 发行说明

源码在这个仓库里，安装包不在仓库里，直接发在 GitHub Release 里。1.2 版的安装包是调试签名版（包名 `cn.listeningdesk.enhanced`），可用于本机安装测试，正式发布请用固定签名密钥重新签名。

## 1.2 识别与下载规则

按入口和资源形态，本版将已实现逻辑分为八类。单个网站可能同时使用几类。

| 类别 | 识别方式与保存行为 |
| --- | --- |
| 1. 直链与下载入口 | 根据 URL、音频 MIME、下载文件名或页面标出的音频文件名判断。请求时处理 HTTP 跳转。思而行的下载地址没有音频扩展名。 |
| 2. 网页播放器 | 读取 HTML 音频和 source、预载、数据属性、Open Graph、JSON-LD 以及内嵌播放器，适用于书链和天星样本。 |
| 3. 播放时加载的接口 | 观察页面请求和响应，按站点规则或明确的音频地址字段读取曲目。无结果时提示点播放并继续监听。 |
| 4. 订阅与播放列表 | RSS enclosure、Atom enclosure、M3U 和 PLS 按条目展示。LibriVox 和 VOA 有订阅入口，各站能否返回实际订阅数据取决于地址及地区。 |
| 5. 公开资源目录 | Internet Archive 音频条目的 metadata 文件列表，以及智慧教育平台教材 ID 对应的 relation_audios.json。后者只使用接口原样返回的地址；具体文件可能需要平台授权。 |
| 6. 分段流 | HLS/DASH 按清单识别，沿用 Media3 导出公开可读取的音轨。 |
| 7. 听力资源包 | 根据公告链接、文件名和下载文字识别 ZIP，下载后核对包内确有音频，再交给系统文件选择器保存整个包。 |
| 8. 微信小程序入口 | 识别 wxaurl.cn、wxmpurl.cn、微信业务 Scheme 和小程序口令；可打开的入口需点确认。普通公众号网页仍走网页识别。微信内播放的音频不会进入本应用的 WebView；圆形小程序码需用微信扫描。 |

数据驱动的页面规则位于 `app/src/main/assets/site-rules.json`，包括书链、天星、思而行、山西教育出版社听力公告四条。其他通用规则和目录处理分别位于 Discovery.js、Observe.js、Catalog.js 和 AudioList.java。新版与增强版 1.1 使用相同的调试应用 ID。

### 参考项目和数据来源

- [youtube-dl 的通用提取器](https://github.com/ytdl-org/youtube-dl/blob/master/youtube_dl/extractor/generic.py)
- [AntennaPod](https://github.com/AntennaPod/AntennaPod)
- [智慧教育平台教材与配套音频的开源研究](https://github.com/maplexuci/pdf_book_download_from_zxxeducn)
- [Internet Archive Metadata API](https://archive.org/developers/md-read.html)
- [山西教育出版社听力公告](https://fuwu.wendao12.com/announcements/134)
- [VOA Learning English 播客](https://learningenglish.voanews.com/podcasts)

面向 Android 8.0 及以上手机。首次使用相机时按系统提示允许相机权限，对准包含 HTTP 或 HTTPS 链接的普通二维码。识别到一个链接时，扫码页自动关闭，主界面打开对应网页并查找音轨。可以再次点「相机扫码」换一本教材。图片二维码可从相册选择。

部分教材需要点击「显示网页」，登录或播放一次，才能发现音频。点选结果后可以播放、复制链接或保存。下载结束后由系统文件选择器指定位置。公开的 HLS 和 DASH 流使用 Media3 导出为 M4A，编码支持情况取决于设备。微信小程序码与 DRM 媒体超出当前实现范围。

「更多」里可以打开书链示例、粘贴链接、导入 JSON 站点规则，或刷新页面。保留桌面版的 DOM 选择器和 JSON 字段路径格式。Android WebView 的资源观察和设备媒体编码器与桌面版不同，站点兼容性需要在真机上核对。

## 本地构建

使用 Android Studio 打开包含 settings.gradle 的目录。构建环境需要 JDK 17 或 21、Android SDK Platform 35、Build Tools 35.0.0，首次构建需要访问 Google Maven、Maven Central 和 Gradle 分发服务。在 Windows 上运行：

```bat
gradlew.bat :app:assembleDebug
```

APK 位于 `app/build/outputs/apk/debug/app-debug.apk`，由 Android 工具链以调试密钥签名，可用于本机安装测试。

## 自动构建

工程根目录含 GitHub Actions 工作流。在自己的仓库中保留 .github 目录并启用 Actions 后，推送代码或手动运行 Build Android APK。成功后从该次运行的 Artifacts 下载 ListeningDesk-Android-APK，解压得到 APK。每个全新环境的临时调试密钥可能不同，正式发布或持续覆盖安装应使用固定的签名密钥。

## 真机验收

首次允许相机后扫描教材码，确认查找到的音轨可播放与保存。再测试拒绝相机权限、非网页二维码、相册导入、需手动播放的网页、下载取消，以及导出的文件是否可离线播放。
