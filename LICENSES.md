# 第三方材料

- [Cascadia Code ExtraLight v2407.24](https://github.com/microsoft/cascadia-code/releases/tag/v2407.24) 用于底部时钟，按设计稿增加字重。SIL OFL 1.1，[许可原文](app/src/main/assets/Cascadia-OFL.txt)。
- [Open Sans](https://github.com/google/fonts/tree/main/ofl/opensans) 用于车次、数字和拉丁字母，启用等宽数字。SIL OFL 1.1，[许可原文](app/src/main/assets/OpenSans-OFL.txt)。两种字体的许可均随 APK 分发。
- 设计稿中 Lucida Sans 与等线未嵌入，未获得应用再分发许可，默认以 Open Sans 和 Android 系统中文字体替代。可在具有应用嵌入许可的私有构建中放置 app/src/main/assets/licensed/ 下的 LucidaSans.ttf、LucidaSansBold.ttf、Deng.ttf 和 DengBold.ttf。目录已被 Git 忽略。参阅[微软字体分发说明](https://learn.microsoft.com/en-us/typography/fonts/font-faq)。
- Kotlin、AndroidX、Compose、DataStore、Gson、Commons CSV 和 Gradle Wrapper 主要按 Apache License 2.0 分发。JUnit 4 测试依赖采用 EPL 1.0。依赖版本见 app/build.gradle.kts。提示音由 Chime.kt 原创合成，不依赖外部音频。
- [调研清单](docs/open_source_review.md)中的外部代码未打包。0.2 起内置 [wensimehrp (Jeremy Gao) 中国铁路 GTFS](https://github.com/wensimehrp/chinese-railway-gtfs/releases/tag/gtfs-20261220-065539) 的站间轨迹和[12 月 21 日时刻表](https://github.com/wensimehrp/chinese-railway-gtfs/releases/tag/gtfs-20261221-054817)派生索引，按 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 使用，见[来源与处理说明](docs/data_sources.md)。项目自有代码未另行指定开源许可。


音效素材来自 [Qvantor 的 Chisper UI Sounds](https://chisper.qvantor.org)，按 CC0 1.0 使用。选取八段并转换为单声道 24 kHz PCM。许可见 app/src/main/assets/chimes/LICENSE.txt。
