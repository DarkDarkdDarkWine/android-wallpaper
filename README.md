# 壁纸

每天早上换一张风景照，或者只轮换自己挑过的照片。桌面和锁屏可以分开设置，换之前能预览图标和时钟会挡住哪里。

**[下载 APK · v0.1.3](https://github.com/DarkDarkdDarkWine/android-wallpaper/releases/download/v0.1.3/wallpaper-0.1.3.apk)** · **Android 7.0 及以上** · [发行说明](https://github.com/DarkDarkdDarkWine/android-wallpaper/releases/tag/v0.1.3) · [SHA-256](https://github.com/DarkDarkdDarkWine/android-wallpaper/releases/download/v0.1.3/SHA256SUMS.txt)

[开始使用](#开始使用) · [换图排查](#换图排查) · [从源码构建](#从源码构建) · [许可](#许可)

<p align="center">
  <img src="docs/screenshots/home.png" width="31%" alt="今日页展示内置壁纸《海风与日落》和换图按钮">
  <img src="docs/screenshots/preview.png" width="31%" alt="月下轻舟的桌面预览，可调整裁切和设置位置">
  <img src="docs/screenshots/settings.png" width="31%" alt="自动更换设置，包含在线主题、仅自选、位置和频率">
</p>

**安装与更新**　用安卓手机打开下载的 `.apk` 文件。同一签名的旧版可以直接覆盖安装。如果安装时提示签名冲突，请先保留旧版，卸载会清除应用内的收藏和导入记录。

## 开始使用

**先试一张。** 打开「今日」，点「预览并设置」。拖动画面调整取景，或选「模糊填边」保留完整图片。选好「桌面」「锁屏」或「两者」后再确认。建议先保存原壁纸，应用无法备份首次设置前的系统壁纸。

**想每天自动换。** 打开「自动更换 → 在线主题 → 主题偏好」，选好题材，再选更换位置和频率。点「开启」会先预览，确认后**立即换上第一张**。自动更换默认关闭，预设时间是每天早上 8 点。

**只想用自己的图。** 在「选图」里导入至少两张不同的照片，或把喜欢的壁纸加入收藏。回到「自动更换」，选「仅自选 → 开启」。想离线试用，可以在「选图 → 本地」里依次点开两张内置壁纸，分别点爱心。

## 「换一张」会做什么

| 当前状态 | 点击后的结果 |
| --- | --- |
| 还没有通过本应用设置过壁纸 | 只切换首页推荐。满意后再点「预览并设置」。 |
| 已经设置过壁纸 | 直接按当前选择的位置换图。即使关闭了自动更换，手动按钮仍然可用。 |
| 在线模式，暂时无法下载 | 先用预存图。没有预存时，尝试符合已选主题、未屏蔽且与当前不同的内置图。 |
| 仅自选模式 | 只从导入和收藏中挑选。没有其他可用图片时保留当前壁纸。 |

「今日」展示上次通过本应用设置的图。点左箭头可以预览上一张，也可以从「选图 → 历史」找回最近用过的图片。图片菜单里的「不再自动显示」可以屏蔽一张图，解除屏蔽请到「自动更换 → 已屏蔽」。

## 轮换规则

- **主题**　共 22 个主题，包括 10 个人像主题。在「主题偏好」点「只选人像」可一次选中这 10 项。想混搭风光、动漫和人像，可以用「自定义」调整各主题的出现频率。
- **时间**　支持每天指定整点、每 6 小时或每 12 小时。间隔模式从最近一次换图重新计时。若刚换过图，距当天计划时间不足半小时，会跳过这次日程。
- **在线选图**　从 [Wallhaven](https://wallhaven.cc/help/api) 取 SFW 分级、至少 1080 × 2400 的竖图。开启在线轮换后最多预存 5 张，新候选避开最近 30 张。手动换人像时，裁切不合适会改用模糊填边。后台自动选图时则跳过这类候选。
- **自选图库**　小图库用完一轮后，会优先使用较久没显示的图。取消收藏、移出自选或屏蔽后，如果可用图片不足两张，自动轮换会暂停。

## 换图排查

| 遇到的情况 | 可以先检查 |
| --- | --- |
| 缩略图看得见，原图换不了 | 「自动更换 → 仅 Wi-Fi 下载原图」默认开启。缩略图可以走移动网络，原图需要连接 Wi-Fi 或关闭这个选项。 |
| 到点没换 | 看「今日」里的状态和「自动更换」里的预存张数。定时任务缺图时保留现状，联网后再补图。系统省电和休眠也会推迟执行。 |
| 离线时手动也换不了 | 内置的两张图分别对应「女性人像」和「山川自然」。如果没有符合偏好的另一张可用图，可以先收藏两张不同的图，再切到「仅自选」。 |
| 自动更换自己停了 | 切换图源或在设置里改位置后需要重新开启。检测到系统壁纸被其他方式改动时，应用也会暂停，以免覆盖新图。 |
| 图里的脸被时钟挡住 | 打开「调整」，切到锁屏预览，拖动图片或选「模糊填边」。模拟时钟与实际桌面布局可能有差异。 |

## 图片与隐私

- 无需账号。导入只读取主动选中的文件，每张最多 40 MB。应用保存独立副本，不修改相册原图。清理缓存会保留导入、收藏和历史。卸载会删除应用内记录。
- 人脸检测通过随应用打包的 ML Kit 在设备上完成。ML Kit 可能发送使用情况和性能指标，详见 [ML Kit 条款](https://developers.google.com/ml-kit/terms)。
- 在线图片的分级由站点提供，无法保证每张都适合所有人。需要逐张把关时，请使用「仅自选」。在线作品可从图片菜单回到原站，请遵守 [Wallhaven 条款](https://wallhaven.cc/terms)。
- 截图使用两张 AI 生成的内置壁纸，[海风与日落](app/src/main/assets/dawn.png)和[月下轻舟](app/src/main/assets/lake.png)。仓库另附[图源导航](壁纸图源导航.html)，下载后可用浏览器打开。

## 从源码构建

仓库不包含发布签名私钥。准备 JDK 17、Android SDK Platform 35、Build Tools 35.0.0，设置 `JAVA_HOME` 和 `ANDROID_HOME`。可用 Android Studio 打开项目，也可以在终端执行以下命令。

```sh
git clone https://github.com/DarkDarkdDarkWine/android-wallpaper.git
cd android-wallpaper
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Windows 使用 `gradlew.bat`。调试包生成在 `app/build/outputs/apk/debug/app-debug.apk`。运行 `./gradlew :app:assembleRelease` 可构建发布包，未配置签名时产物未签名。应用 ID 为 `app.riying.wallpaper`，覆盖安装需要沿用原签名。

<details>
<summary>代码入口与设备测试</summary>

项目使用 Kotlin、Jetpack Compose 和 WorkManager。

| 想了解 | 从这里开始 |
| --- | --- |
| 图源检索、原图下载 | [Gallery.kt](app/src/main/java/app/riying/wallpaper/Gallery.kt) |
| 人像取景与画面渲染 | [PictureFrame.kt](app/src/main/java/app/riying/wallpaper/PictureFrame.kt)、[Pictures.kt](app/src/main/java/app/riying/wallpaper/Pictures.kt) |
| 定时调度、去重、预存 | [Rotation.kt](app/src/main/java/app/riying/wallpaper/Rotation.kt)、[RotationPolicy.kt](app/src/main/java/app/riying/wallpaper/RotationPolicy.kt)、[RotationQueue.kt](app/src/main/java/app/riying/wallpaper/RotationQueue.kt) |

[设备测试](app/src/androidTest/java/app/riying/wallpaper/DeviceTest.kt)里的换图用例会重置测试应用数据并实际写入壁纸。请只在一次性模拟器上使用 `temporaryDevice=yes`。离线用例需要关闭 Wi-Fi。联网用例还需 `liveGallery=yes`，会下载原图并更改桌面和锁屏。

[重启测试](app/src/androidTest/java/app/riying/wallpaper/BootScheduleTest.kt)使用 `temporaryDevice=reboot`。先运行 `arm`，重启模拟器并等待首次调度，再运行 `verifyAfterBoot`。约 55 秒的首次触发时间仅用于该测试。

</details>

## 许可

项目作者拥有版权的代码、文档和素材采用 [MIT + NO CLAUDE 1.0](LICENSE)（`LicenseRef-MITNC-1.0`）。APK 内附完整许可文本，位于 `assets/LICENSE`。

- **使用与分发**　符合许可条件的用户可以使用、修改和分发本项目。分发副本或实质性部分时须保留版权声明、许可声明及第 2 条。衍生作品也须遵守第 2 条。
- **排除范围**　第 2 条不向 Anthropic、其关联方、代表它们行事的人员及为其利益运行的 Claude 等系统授权。独立用户为自己使用项目时仍可自行选择工具，但不能借此授权 Anthropic 留存或训练，详见第 2(c) 条。

由于限制了授权对象，[MITNC-1.0](https://github.com/the-shop/mitnc/blob/main/versions/MITNC-1.0/LICENSE)属于源码可用许可，不符合 [OSI 的开源定义](https://opensource.org/osd)。

[第三方组件声明](THIRD_PARTY_NOTICES.txt)列出了随 APK 分发的库及其条款。Gradle Wrapper 和第三方组件保留各自的许可。两张内置图由 AI 生成。Wallhaven 上的图片和用户导入的照片归各自权利人所有，不在本许可范围内。

---

同系列 Android 应用 · [天气](https://github.com/DarkDarkdDarkWine/android-weather) · [倒数日](https://github.com/DarkDarkdDarkWine/android-countdown)
