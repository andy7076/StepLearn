<p align="center"><img src="docs/assets/icon.svg" width="92" alt="先学一下的小鸭子"></p>

<h1 align="center">先学一下 · StepLearn</h1>

<p align="center">把打开应用前的几秒钟，留给一个新单词。</p>

<p align="center">
  <a href="https://andy7076.github.io/StepLearn/">项目主页</a>　·　
  <a href="https://andy7076.github.io/StepLearn/#practice">在线试学</a>　·　
  <a href="https://github.com/andy7076/StepLearn/releases/download/v1.3.0/StepLearn-1.3.0.apk">下载安卓版 v1.3.0</a>　·　
  <a href="https://andy7076.github.io/StepLearn/downloads/StepLearn-1.3.0.apk">备用下载</a>
</p>

选好容易刷个不停的应用。下次打开时，先看几张学习卡，再答一轮小测验。答错的题会排到队尾，全部答对后点「继续使用」即可回到刚才的应用。临时改变主意，也可以随时返回桌面。

| 看一张学习卡 | 选出正确释义 | 通过后继续使用 |
| :---: | :---: | :---: |
| <img src="docs/assets/study.png" width="234" alt="单词和双语例句"> | <img src="docs/assets/quiz.png" width="234" alt="单词选择题"> | <img src="docs/assets/passed.png" width="234" alt="本轮完成"> |

## 从第一轮开始

1. 在 Android 8.0 及以上手机上安装 [最新版 APK](https://github.com/andy7076/StepLearn/releases/latest)。想先体验，直接点「开始练习」即可，无需授权。
2. 点击「选择应用」，勾选想限制的应用并保存。桌面、拨号、系统设置和先学一下本身不参与选择。
3. 阅读授权说明。如同意，在系统无障碍设置的「已下载的应用」或「已安装的服务」里开启「先学一下」。回到首页确认显示「守护中」。
4. 回桌面打开刚选的应用，完成第一轮。想休息时，在首页或常驻通知上暂停守护。

系统可能会限制通过安装包安装的应用开启无障碍服务。请先确认来源并阅读[安卓的受限制设置说明](https://support.google.com/android/answer/12623953?hl=zh-Hans)，再决定是否授权。

## 自己决定学什么、学多久

- **四个主题**　日常英语、旅行英语、职场英语，共 120 个单词，另有 30 个常用成语。例句随题库内置，英文发音依赖设备上的离线语音包。
- **每次 1、3、5 或 10 个**　默认每次 3 个，各主题独立循环。错题会收入错题本。复习时首答正确，完成本轮后就会移除。
- **按应用单独计时**　默认离开后再进入需重新学习。也可设置 5、15、30 或 60 分钟免测。到期不会中断当前使用，同一次开机内服务重连保留未到期时间。
- **本机记录**　查看今日已学、完成轮次和连续天数。自由练习也计入学习量，但不会解锁其他应用。

## 升级与下载

**正在用 1.0 或 1.2？** 首次请直接覆盖安装新版，保留原有名单、规则和记录。卸载或清除应用数据会丢失记录。

从 1.3 起，在首页下方点「检查更新」。有新版本时可查看说明、下载或取消。安装前先核对文件大小、SHA-256、包名、版本和签名，最后由安卓系统显示安装确认页。如果系统要求允许此来源安装应用，可在更新后撤销。也可以始终手动下载 APK。

应用并行查询 GitHub Pages、jsDelivr、GitHub Raw 和 GitHub Releases，选取可用来源中版本号最高的一份。下载失败自动切换地址。公共节点可能受网络环境或缓存影响，无法保证各地始终可用。手动下载时可比对 [SHA-256 校验文件](https://github.com/andy7076/StepLearn/releases/download/v1.3.0/StepLearn-1.3.0.apk.sha256)。

## 一加与 ColorOS 的后台设置

| 遇到的情况 | 可以这样做 |
| --- | --- |
| 关闭首页后仍想继续守护 | 点「关闭页面，继续守护」或按返回键。保留常驻通知，方便查看状态和暂停。 |
| 清理后台时容易误停 | 一加、OPPO 和 realme 默认打开「防误清理」。守护时从首页离开会移除最近任务卡，仍可从图标或通知进入。点首页说明条可关闭此选项。 |
| 系统经常限制后台运行 | 在应用详情的耗电管理里查看「完全允许后台行为」。放宽限制可能增加耗电。 |
| 显示「等待连接」或「守护已中断」 | 先等系统重新绑定。如仍未连接，检查系统无障碍开关，必要时关闭再开启。名单和规则会保留。 |

系统强行停止或厂商清理可能中断守护。应用不会擅自恢复授权，也不阻止用户停用和卸载。

## 权限与隐私

- 无障碍服务接收窗口状态变化，在匹配应用上显示学习层。服务不读取屏幕文字，也不截图。点「返回桌面」时才执行系统 Home 操作。
- 前台服务和通知用于显示守护状态和暂停入口。可在设置中分别关闭通知或整个守护。
- 学习、守护、错题本均可离线使用。仅在手动检查和下载更新时由应用联网，不上传应用名单、题目作答、学习记录或设备标识。项目主页链接交给外部浏览器打开。
- 这是自律工具。安卓会先启动目标应用，画面可能短暂可见，音视频可能继续播放。分屏、小窗和锁屏恢复等场景可能影响拦截。

## 构建与测试

需要 JDK 17、Android SDK 36 和 Build Tools 36.0.0。设置 `ANDROID_HOME` 后，在项目根目录运行以下命令。也可以直接用 Android Studio 打开。

```sh
./checks/run.sh
./gradlew :app:assembleDebug
```

第一条只需要 JDK，覆盖测验重试、守护连接状态、免测计时、更新元数据和下载策略。第二条会生成 `app/build/outputs/apk/debug/app-debug.apk`。

| 位置 | 内容 |
| --- | --- |
| [app/src/main/assets/content.json](app/src/main/assets/content.json) | 四组离线题库。每组至少 10 项，词条全局唯一。 |
| [app/src/main/java/cn/step/learn](app/src/main/java/cn/step/learn) | 原生 Java 实现。GateService 处理守护，Round 负责测验，UpdateClient 处理更新。 |
| [docs](docs) | GitHub Pages 静态主页、试学、截图、更新清单与安装包。 |
| [checks](checks) | 本地测试、离线构建、发布校验脚本。 |

### 维护者发布流程

当前个人试用包关闭了调试，沿用初版的本地 Android 调试证书，以支持覆盖升级。私钥不在仓库中。请妥善备份原密钥，其他机器生成的调试签名不能覆盖官方安装包。正式商店分发前应另行规划发行签名和迁移。

1. 在 `app/build.gradle` 递增 `versionCode` 并更新三段式 `versionName`。
2. 在具有原始签名的 macOS 或 Linux 上运行 `./checks/run.sh` 和 `./checks/build-offline.sh`，最后一行会给出 APK 路径。
3. 运行 `python3 checks/package-release.py /path/to/step.apk --notes '本次更新说明'`。脚本核对签名和版本，生成 APK、校验文件和 `docs/update.json`。检查页面链接后提交并推送到 main。
4. 推送与版本匹配的 `vX.Y.Z` 标签。[发布工作流](.github/workflows/release.yml) 会重新校验并上传三份文件到 Releases。Pages 从 main 的 `/docs` 部署，无需网页构建工具。

遇到问题可[提交反馈](https://github.com/andy7076/StepLearn/issues)。请附上应用版本、安卓版本、手机系统和复现步骤，截图前请遮盖个人信息。
