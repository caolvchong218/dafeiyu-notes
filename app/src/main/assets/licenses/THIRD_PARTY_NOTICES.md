# 第三方声明

仓库根目录的 [MIT 许可](LICENSE)适用于本项目的原创代码。以下组件保留各自的版权和许可。重新分发时请一并保留适用的声明。

## 随源码提供的组件

| 组件 | 用途 | 许可与来源 |
| --- | --- | --- |
| [KaTeX](https://github.com/KaTeX/KaTeX) 0.19.1 | 公式排版 | [MIT](app/src/main/assets/vendor/katex-LICENSE.txt) |
| KaTeX 字体 | 公式字形 | [SIL Open Font License 1.1](app/src/main/assets/vendor/KaTeX-fonts-OFL.txt)，字体文件保留上游元数据 |
| [Marked](https://github.com/markedjs/marked) 15.0.12 | Markdown 解析 | [MIT](app/src/main/assets/vendor/marked-LICENSE.txt) |
| [DOMPurify](https://github.com/cure53/DOMPurify) 3.5.0 | 渲染前清理 HTML | 随附 [Apache License 2.0](app/src/main/assets/vendor/dompurify-LICENSE.txt) |
| [Lucide](https://github.com/lucide-icons/lucide) | [界面图标路径](app/src/main/assets/lucide-paths.json) | [ISC 许可](app/src/main/assets/lucide-license.txt)与[上游完整声明](app/src/main/assets/lucide-upstream-LICENSE.txt)，含 Feather 的 MIT 声明 |
| [JMComic-Crawler-Python](https://github.com/hect0x7/JMComic-Crawler-Python) 2.7.15 | 适配的页面解析和图片布局代码 | © 2023 hect0x7，MIT。声明见 [JmSource.java](app/src/main/java/io/github/dafeiyu/noteask/JmSource.java)，适用于 JmSource 和 JmImage |
| [Gradle Wrapper](https://github.com/gradle/gradle) 8.7 | 下载并启动 Gradle | [Apache License 2.0](gradle/wrapper/LICENSE) · [发布校验值](https://gradle.org/release-checksums/) |

前端依赖的版本和软件包来源记录在 [versions.json](app/src/main/assets/vendor/versions.json)。

## 构建时获取的依赖

具体版本和适用版本分支见 [app/build.gradle](app/build.gradle)。直接依赖包括 [AndroidX AppCompat](https://developer.android.com/jetpack/androidx/releases/appcompat)、[Material Components](https://github.com/material-components/material-components-android)、[PdfBox-Android](https://github.com/TomRoush/PdfBox-Android)、[Apache POI](https://poi.apache.org/)、[ML Kit 中文文字识别](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) 以及测试使用的 [JUnit 4](https://github.com/junit-team/junit4) 和 [JSON-java](https://github.com/stleary/JSON-java)。构建和分发相关组件时，请查阅各上游项目的许可及 [ML Kit 条款](https://developers.google.com/ml-kit/terms)。

## 美术和品牌

- 笔记本鲸鱼和伴读角色是为本项目生成的应用插画，伴读角色基于参考图重绘。仓库保留运行应用所需的成品图标，项目代码许可不替第三方素材授予额外权利。
- [DeepSeek 鲸鱼标识](app/src/main/res/drawable/ic_deepseek_whale.xml)用于标识服务集成，参阅[上游图形](https://github.com/deepseek-ai/awesome-deepseek-integration/blob/main/docs/_logo%20svg/ICON.svg)与[使用说明](https://github.com/deepseek-ai/awesome-deepseek-integration/blob/main/docs/_logo%20svg/guidelines.md)。
- 文中提到的第三方产品名和商标属于各自持有人。本项目由社区独立维护。
