<p align="center">
  <img src="docs/showcase/island.svg" alt="听屿 Tingyu · 海上的日落与唱片纹路" width="100%">
</p>

<h1 align="center">听屿 · 装在手机里的私人唱片架</h1>

<p align="center">
  Android 11+　·　离线播放　·　粤语跟唱　·　无广告　·　无需注册
</p>

<p align="center">
  <a href="https://github.com/yyokino/Tingyu/releases/download/v1.0/tingyu-1.0.apk"><strong>下载听屿 1.0 APK</strong></a>　·　
  <a href="https://github.com/yyokino/Tingyu/releases/tag/v1.0">版本说明与校验值</a>　·　
  <a href="https://github.com/yyokino/Tingyu/issues">反馈问题</a>
</p>

有些歌，你只想听自己存下来的那一版。也许是现场多出的那段前奏，也许是很多年前亲手整理好封面和歌词的那张专辑。

**听屿是一款 Android 本地音乐播放器。** 放好音乐，打开听屿，点一首就能听。坐进没信号的地铁，照样能翻歌单、看歌词，跟着粤拼把那句总唱不准的词再唱一遍。

<p align="center">
  <img src="docs/showcase/home.png" width="31%" alt="首页，最近听过的三首歌和自建歌单">
  <img src="docs/showcase/player.png" width="31%" alt="播放页，山景封面、同步歌词和播放控制">
  <img src="docs/showcase/lyrics.png" width="31%" alt="完整歌词页，粤拼和原文同步高亮">
  <br>
  <sub>听屿 1.0 调试版实拍 · Android 13 模拟器 · 曲目信息和文字为演示内容</sub>
</p>

## 先试试这几件事

- **练一句粤语。** 打开完整歌词，点「音译」。原文下方会出现不带声调数字的粤拼。点有时间轴的那一行，就能回去重听。漏识别时可在「语种」里为这首歌指定粤语。词表随应用安装，多音字和演唱变读仅供参考。
- **留住喜欢的版本。** 同一首歌的录音室版和现场版，可以分别选封面、导入 LRC、校准时间。改动保存在听屿里，原音频保持原样。
- **让一张专辑连着播。** 在「设置 → 播放与音质」里选择无缝播放，或给两首歌留几秒交叠。睡前还能设定时停止，或听完这一首再停。
- **找回前几天听过的歌。** 首页的最近播放只摆三张封面，点进去后还能沿着完整历史继续切歌。也可以翻播放排行，或用「定位」找回当前曲目。
- **读完评论再走。** 播放页点气泡，选网易云音乐、酷狗音乐或 B 站。歌切到下一首，正在读的评论还留在原曲。

## 第一次打开

1. 从上方下载 `tingyu-1.0.apk`，在 Android 11 或更高版本的手机安装。已有同签名的 0.4.10 可以直接覆盖升级。
2. 把自己的 FLAC、MP3 等音频放入手机的音乐目录，打开听屿并授权读取音频。安装包不含歌曲。
3. 进入「全部音乐」查看最近添加。找不到某首歌时，先检查系统能否识别该文件，再查看「设置 → 音乐扫描」中的过滤条件。

> **换手机前**，在「设置 → 备份与恢复」导出 JSON。文件含收藏、歌单、听歌历史和部分设置，请妥善保管。音乐需另行复制，在新手机扫描后再选择备份并预览。单曲手选资料、歌词偏移、登录和缓存留在原设备。

## 哪些操作会联网？

本地播放、曲库管理、歌词导入和粤拼转换都可以离线使用。两项自动联网功能初始关闭，能在设置里分别开关。

| 你选择的操作 | 数据与去向 |
| --- | --- |
| 联网查找缺失资料 | 向 MusicBrainz 查询歌名、歌手或输入的关键词，文字候选由你确认。 |
| 自动匹配歌词和封面，或主动在线查找 | 使用歌名、歌手、搜索词或平台曲目标识查询网易云音乐和酷狗音乐，读取对应歌词、封面。歌名和歌手可来自标签、手动选择或从文件名解析出的字段。 |
| 打开在线评论、选视频 | 向所选平台查询歌曲或视频、评论及相关图片。结果受平台限流、登录状态和接口变化影响。 |
| 在听屿内登录 B 站 | 登录在 B 站网页完成，Cookie 保留在本机。可在 B 站评论页点「清除登录」，同时移除相关评论缓存。 |

听屿不会上传你的音乐文件、曲库路径或播放历史。桌面歌词需要单独允许悬浮显示。锁屏歌词可单独关闭，打开时蓝牙设备也可能显示当前歌词。系统媒体卡片和音效表现因机型而异。

## 从源码运行

项目使用 Kotlin、Jetpack Compose、Media3、Room 和 WorkManager。准备 JDK 17、Android SDK Platform 37.1、Build Tools 37.0.0，在本机配置 `ANDROID_HOME` 或 `local.properties` 中的 `sdk.dir`。首次构建需要联网获取依赖。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintRelease :app:assembleDebug
```

macOS 和 Linux 使用 `./gradlew`。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，可以和正式版共存。仓库不包含正式签名材料。部分设备测试依赖专用模拟器与本地音频样本，真实联网用例需要单独启用。

## 致谢与反馈

离线粤拼使用 CanCLID 维护的 Rime Cantonese 词库及 OpenCC 简繁字形映射。可查看[词表来源与处理方式](app/src/main/assets/licenses/jyutping.txt)、[CC BY 4.0](app/src/main/assets/licenses/RIME-LICENSE.txt) 和 [Apache 2.0](app/src/main/assets/licenses/OPENCC-LICENSE.txt)。听屿是独立项目，与上述音乐和视频平台无隶属关系。

如果某个现场版总是对不齐，或者某台手机锁屏后会停播，欢迎[告诉我们如何复现](https://github.com/yyokino/Tingyu/issues/new)。请附机型、系统版本、听屿版本和操作步骤，并隐去个人路径、账号与登录信息。请勿上传原始歌曲或私人备份。
