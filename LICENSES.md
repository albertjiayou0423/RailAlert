# 第三方材料

- [Cascadia Code ExtraLight v2407.24](https://github.com/microsoft/cascadia-code/releases/tag/v2407.24) 用于底部时钟，按设计稿增加字重。SIL OFL 1.1，[许可原文](app/src/main/assets/Cascadia-OFL.txt)。
- [Open Sans](https://github.com/google/fonts/tree/main/ofl/opensans) 用于车次、数字和拉丁字母，启用等宽数字。SIL OFL 1.1，[许可原文](app/src/main/assets/OpenSans-OFL.txt)。两种字体的许可均随 APK 分发。
- 设计稿中 Lucida Sans 与等线未嵌入，未获得应用再分发许可，默认以 Open Sans 和 Android 系统中文字体替代。可在具有应用嵌入许可的私有构建中放置 app/src/main/assets/licensed/ 下的 LucidaSans.ttf、LucidaSansBold.ttf、Deng.ttf 和 DengBold.ttf。目录已被 Git 忽略。参阅[微软字体分发说明](https://learn.microsoft.com/en-us/typography/fonts/font-faq)。
- Kotlin、AndroidX、Compose、DataStore、Gson、Commons CSV 和 Gradle Wrapper 主要按 Apache License 2.0 分发。JUnit 4 测试依赖采用 EPL 1.0。依赖版本见 app/build.gradle.kts。提示音由应用生成 880 Hz 正弦短音。
- [调研清单](docs/open_source_review.md)中的代码和外部列车数据未打包。项目自有代码未另行指定开源许可。

