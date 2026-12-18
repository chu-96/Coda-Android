# Coda for Android

好的音乐，没有“围墙”。

这是 [Wow-CaiCai/Coda](https://github.com/Wow-CaiCai/Coda)（Mac / iPhone / iPad 原生 SwiftUI 音乐客户端）的安卓重写版，用 Kotlin + Jetpack Compose 从零实现，参考其功能与视觉（封面取色流动背景、同步歌词、插件音源），未复制其 Swift 源码。

## 功能（v0.1.0 核心版）

- 搜索：网易云 / QQ音乐 / 酷我 / 酷狗（App 内置平台接口）
- 音源：兼容 LX Music 自定义音源脚本协议，可从链接/文件导入 `.js` 音源，一键导入 Dialen；网易云无音源也可直接听（外链）
- 播放：Media3 / ExoPlayer，后台播放 + 媒体通知，播放队列、随机、单曲/列表循环、迷你播放条
- 正在播放页：封面取色（Palette）流动渐变背景
- 歌词：逐行同步滚动，当前行按进度高亮；音源支持时优先用音源歌词
- 资料库：收藏、最近播放本地存储
- 音质：128k / 320k / flac / flac24bit（取决于音源）

未实现（后续迭代）：歌单/专辑/歌手页、逐字歌词（AMLL TTML）、Cover Flow、听歌报告、离线下载、AutoMix、账号登录与云同步、Coda 自有 `.codaplugin` 插件协议。

## 构建

```bash
./gradlew assembleRelease
```

固定签名：设置环境变量 `ANDROID_KEYSTORE_PATH` / `ANDROID_KEYSTORE_PASSWORD`（key alias `coda`）后 release 包使用该签名；未设置时回退 debug 签名。GitHub Actions 工作流从仓库 Secrets `ANDROID_KEYSTORE_BASE64` / `ANDROID_KEYSTORE_PASSWORD` 解码签名并发布 APK 到 Releases。

## 许可证

AGPL-3.0-or-later，与上游 Coda 一致。音源脚本为第三方作品，版权归其作者；播放权益取决于音源与你的账号。
