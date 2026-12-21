<p align="center">
  <img src="app/src/notes/res/drawable-nodpi/whale_notebook.png" width="104" alt="大肥鱼笔记">
  &nbsp;&nbsp;&nbsp;
  <img src="app/src/main/res/drawable-nodpi/whale_girl_icon.png" width="104" alt="大肥鱼伴读">
</p>

<h1 align="center">大肥鱼笔记 · 大肥鱼伴读</h1>

<p align="center">在 PDF 旁边写下问题。切换书本，对话也跟着切换。</p>

<p align="center">
  <strong><a href="https://caolvchong218.github.io/dafeiyu-notes/">打开下载页</a></strong> ·
  <a href="https://github.com/caolvchong218/dafeiyu-notes/releases/latest/download/dafeiyu-notes.apk">笔记 APK（内置伴读）</a> ·
  <a href="https://github.com/caolvchong218/dafeiyu-notes/releases/latest/download/dafeiyu-companion.apk">伴读 APK（独立版）</a>
</p>

<p align="center">
  <a href="#选哪个版本">选择版本</a> ·
  <a href="#开始使用">开始使用</a> ·
  <a href="#从源码构建">构建 APK</a> ·
  <a href="#权限和数据">权限和数据</a> ·
  <a href="LICENSE">MIT</a>
</p>

读到证明里一句「交换求和顺序」，长按选中，问一句「这里为什么可以换序？」。也可以先收集前页的假设和本页的推导，一起交给模型。回到上一本书时，接着看那本书的对话。

**Android 11 及以上。** 只阅读、手写和导出笔记，可以直接使用笔记版。开启 AI 问答需要自行配置模型服务和 API 密钥，相关选文或附件会按设置发送给服务商。

## 选哪个版本

| 应用 | 适合的场景 | 版本 |
| --- | --- | --- |
| **大肥鱼笔记** | 书库、阅读、手写、批注、文档问答、独立聊天和可选的悬浮伴读。推荐只装这一个 | 1.2.0 |
| **大肥鱼伴读** | 继续用 Notein 阅读，只需要悬浮窗、独立对话和文件接收 | 1.0.3 |
| **大肥鱼伴读 · 手机** | 小屏对话、选文和图片问答。沿用轻量版的功能范围 | 0.8.3-phone |

## 从书库到批注

- 从文件管理器或 QQ 的「其他应用打开」导入文档。支持批量导入、文件夹整理、拖动归类和按最近阅读排序。
- 阅读 PDF 和图片，导入 Word、演示文稿、表格、EPUB、Markdown 和纯文本。复杂的 Office 排版建议先转成 PDF。
- 支持双指缩放、自由拖动、缩放锁定、专注模式、夜间模式和拖动页码快速跳转。可用手写笔书写、长按擦除、撤销、高亮和添加文字批注。压感和笔身按键取决于设备提供的事件。
- 可导出带批注的 PDF、指定页码、当前页 PNG、原件或可编辑的 `.whale` 笔记包。多份笔记可批量分享或打包。

## 伴读和文档问答

- 选中一段文字直接提问、翻译，或先收集多处选文再问。对话随文档保存，也可单独聊天。
- 支持本地文字提取和扫描页 OCR。自动模式会依据文档内容和阅读位置选取上下文，也可指定当前页、选文或关闭文档上下文。
- 支持 DeepSeek、OpenAI 和自定义 HTTPS 接口。可选择模型、调整支持的思考强度、添加附件和测试连接。图片理解能力取决于所选服务和模型。
- 平板伴读支持文件接收、Notein 联动与 QQ 导入。群聊和资源模块受第三方服务与版本影响，部分旧自动化入口默认关闭。

## 开始使用

从[下载页](https://caolvchong218.github.io/dafeiyu-notes/)选择一个 APK 安装。两款均为正式签名的公开版，校验值见 [GitHub Releases](https://github.com/caolvchong218/dafeiyu-notes/releases/latest)。手机轻量版另提供[源码构建](#从源码构建)。

1. 安装后打开书库，导入一份 PDF。只做阅读和手写批注，可以跳过下方的模型设置。
2. 在笔记的「设置 → AI 伴读 → 模型与连接」中选择服务商和模型，填入自己的 API 密钥，点「测试连接」和「保存并使用」。也可以在平板伴读中配置后，在笔记设置里选择「从大肥鱼伴读同步模型」。
3. 在书库打开文档，长按文字提问。阅读扫描件时，可在「AI 伴读」中调整默认阅读范围和邻近扫描页预识别。
4. 在书库侧栏点「AI 伴读」即可独立聊天。点「＋ → 从书库添加 PDF」给这次对话附上材料。阅读过程中也能从本篇对话菜单进入「独立对话」，返回时继续读原文。
5. 需要在 Notein 里用悬浮窗时，到笔记的「设置 → AI 伴读 → 悬浮伴读与文件接收」开启。书库内的聊天无需悬浮权限。「设置 → 导入与本地资料」可切换默认导入目标。两款同时安装时，只在其中一款启用悬浮窗即可。

**两款平板应用联动**需要安装在同一设备的主用户下，并用同一证书签名。在同一开发环境构建的两个 Debug 包通常会使用同一把调试密钥。公开版使用独立包名，可以和原个人版共存。需要迁移时，先在旧版导出可编辑笔记包，再在新版导入，确认内容完整后保留一份备份。

## 从源码构建

[`app/build.gradle`](app/build.gradle) 根据构建参数选择入口。默认构建平板伴读，笔记版加 `-PnotesEdition=true`，手机版加 `-PphoneEdition=true`。

准备 **JDK 17**、**Android SDK Platform 35** 和 Android SDK Build Tools。用 Android Studio 打开仓库根目录，或设置 `ANDROID_HOME` 指向 SDK 后在终端执行。项目提供 Gradle 8.7 Wrapper，首次构建需要联网获取依赖。

在 Windows PowerShell 中按需执行一组命令。三个版本共用 APK 输出路径，示例在每次构建后另存一份。

```powershell
# 大肥鱼笔记
.\gradlew.bat -PnotesEdition=true :app:assembleDebug :app:testDebugUnitTest
if ($LASTEXITCODE -eq 0) { Copy-Item app/build/outputs/apk/debug/app-debug.apk ./dafeiyu-notes.apk }

# 平板伴读（默认）
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
if ($LASTEXITCODE -eq 0) { Copy-Item app/build/outputs/apk/debug/app-debug.apk ./dafeiyu-companion.apk }

# 手机伴读
.\gradlew.bat -PphoneEdition=true :app:assembleDebug :app:testDebugUnitTest
if ($LASTEXITCODE -eq 0) { Copy-Item app/build/outputs/apk/debug/app-debug.apk ./dafeiyu-mobile.apk }
```

macOS 和 Linux 使用 `./gradlew` 替换 `.\gradlew.bat`，构建后用 `cp` 另存 APK。一次只启用一个版本参数。正式分发时请自行配置签名，保管好密钥。

| 源码目录 | 内容 | 应用 ID |
| --- | --- | --- |
| [app/src/main](app/src/main) | 共用对话、设置、附件、服务与平板伴读入口 | `io.github.dafeiyu.noteask` |
| [app/src/notes](app/src/notes) | 书库、阅读器、笔迹、导出与侧栏 | `io.github.dafeiyu.whalenotes` |
| [app/src/phone](app/src/phone) | 手机版差异和权限覆盖 | `io.github.dafeiyu.noteask.mobile` |
| [app/src/paper](app/src/paper) | 平板文档处理和文字识别 | 两款平板应用共用 |
| [app/src/test](app/src/test) · [app/src/notesTest](app/src/notesTest) | 通用单元测试、笔记专用单元测试 | — |

## 权限和数据

- 书库和对话保存在设备上。调用模型时，问题、有关的对话、选文、文档片段或附件可能发送给配置的服务商。短文档可能完整进入上下文。使用敏感材料前可关闭自动取文。测试连接也会访问所选服务。
- 悬浮窗用于跨应用提问。使用情况访问权限和无障碍服务用于识别前台阅读状态、关联文档和辅助导入。录音、图片和文件访问按功能需要授权。无需使用这些功能时可保持关闭。
- QQ 分身、跨应用文件访问和 Notein 联动受设备系统、用户空间和第三方版本影响。使用资源模块时会访问相应外部服务。请仅处理有权访问和使用的内容。
- 仓库不提供 API 密钥、个人笔记、聊天备份或签名文件。提交问题时请遮盖个人信息，并优先使用可公开的最小复现文件。

## 许可

项目原创代码采用 [MIT License](LICENSE)。第三方库、字体、图标和品牌标识的来源与许可见[第三方声明](THIRD_PARTY_NOTICES.md)。
