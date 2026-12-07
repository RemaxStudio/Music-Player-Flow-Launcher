# Music Player Flow Launcher 自定义引导

## 接入范围

- 引导插件和 AAR：`com.remax.launcher-guide` / `com.remax:launcher-guide:0.1.1-debug01`。
- LocalDebug 的 Glass SDK、BOM 和 integration ZIP 使用 `com.leafmotivation.quizguessoncolor-MusicPlayerFlowLauncher:1.0.2`，宿主插件仍为 `1.0.13`。通过 LocalDebug 配置覆盖插件的全局默认版本；生成的 facade 同步使用 `1.0.2`。
- GoogleRelease 使用独立交付 `com.online.music.audio.stream.songs.player-MusicPlayerFlowLauncherRelease:1.0.0` 及同名 `-bom:1.0.0`，并同步覆盖生成 facade 的目标包名与坐标。插件的 AAR / integration ZIP artifact selector 保留，Local BOM 不进入 GoogleRelease。GoogleRelease 通过显式 `-PenableGoogleRelease=true` 启用，与 LocalDebug 共用 `com.remax:launcher-guide:0.1.1-debug01`、资源、Host 实现和出口规则。
- 参考 LiveWallpaperGlowLauncher，关闭自动 Novi 桥接，使用 `src/main` 中的 `GlassLauncherGuideHost`。
- 默认只启用 `localDebug`；CI 显式传入 `-PenableGoogleRelease=true` 时只启用 `googleRelease`。业务广告初始化代码及布局共用 `src/main`。
- Application 在 Glass `onCreate` 后、`initialize` 前安装引导；宿主显式 Adjust 初始化由引导请求且等待 Glass 初始化完成。

## 流程与默认配置

桌面应用图标 → Glass 启动页 → 自定义欢迎页 → GET STARTED → 加载归因/配置 → 新版或旧版引导。

`app/launcher-guide/launcher_onboarding_config_default.json` 与参考项目一致：paid 的五个开关全开，organic 全关。`enabled=false` 表示旧版引导。SDK 在远端配置缺失或无效时使用本地 organic 配置，即使归因为付费也回退旧版。

读取 Glass 缓存及更新通知，不额外启动第二套引导配置请求：

- `launcher_onboarding_config`：paid / organic 分支开关。
- `Paidlauncher_guide_content`：可选的多语言引导文案；缺失使用随包文案。
- `loading_max_wait_time`：加载等待上限；缺失使用 SDK 默认 10 秒。

设为默认桌面成功后，买量用户进入 `HostActivity` 音乐内容，自然用户进入 Glass 桌面。旧版仍先展示 GOT IT 提示，再按归因进入对应目的地；买量用户因配置缺失回退旧版时，确认提示后也进入音乐内容。宿主在引导的 `finishSplash(false)` 完成后分流，SDK 拒绝或回调失败时的引导兜底使用同一目的地。跳过或取消按各分支配置展示挽留弹窗或返回内容。

该分流仅作用于引导结束回调。设为默认后正常按 Home 仍打开 Glass 桌面，桌面应用图标返回音乐内容。

本产品的 Glass 桌面首次进入时还会显示 Home App 提示层，需先点击关闭提示，再操作桌面图标；模拟器测试包含该提示层的处理。

音乐内容首页按系统返回时，`HostActivity` 显式调用 `GlassSdk.openMainActivity()`，与 Glow 的 `HomeLauncherBackHandler` 一致。跳过或取消默认桌面设置后也能打开本应用的 Launcher 桌面，不依赖系统 HOME 角色；该行为同时适用于买量和自然量用户。子页面先返回上一级，首页退出不清空导航栈、不结束内容 Activity，也不主动打开默认桌面设置。SDK 跳转抛异常时保留当前内容并记录日志。

隐私政策、条款使用本项目 BuildConfig 中的 URL。保留现有音乐业务的 Core 及广告接入方式。

## 资源

`app/launcher-guide` 包含 17 张图片、36 个颜色和 9 种语言的 29 项文案，构建插件校验并生成 Android 资源。

- 新版 8 张图片来自 Figma 节点 `188:2650`，导出节点与原图信息见 `figma-export-manifest.json`。
- 旧版 9 张图片来自提供的 `mipmap-xxhdpi`。
- 来源、原图 SHA-256、尺寸与适配方式见 `asset-manifest.json`。原始下载文件未改动。
- 透明插图等比缩放并补透明边；背景等比裁切；非透明背景合成至黑色；图片按 SDK 体积上限压缩为 WebP。
- 旧版按钮去掉原有 1px 九宫格边框，插件重新生成拉伸标记。
- 提供的扁平颜色 JSON 包装为 SDK 要求的 `colors` 对象；文案保留原始翻译，未使用 Figma 的占位文字。
- 产品名称统一为 `Music Player Flow Launcher`，系统标签与业务首页共用 `app_name`；10 种语言的音乐权限提示使用同一完整名称。`src/main/res/layout` 为两个渠道共同覆盖引导 SDK 的加载页和旧版引导选项布局，允许名称换行，避免被单行省略。

## 验证方式

构建前检查 `:app:assembleLocalDebug :app:assembleLocalDebugAndroidTest --dry-run` 的任务图，只执行这两个明确的 LocalDebug 任务。`processLocalDebugGoogleServices` 是 LocalDebug 的 Firebase 资源处理任务。

`LauncherGuideFlowTest` 仅允许模拟器运行，在 androidTest 内注入归因和远端配置以稳定覆盖两分支；实际系统桌面设置、Glass 桌面和音乐页面跳转均走真实代码。测试完成后还原原有 HOME 角色和真实引导 Host，截图及页面结构写入应用外部文件目录的 `launcher-guide-flow`。

测试覆盖配置缺失回退、旧版跳过/取消、新版跳过挽留/拒绝、新版取消重试后再取消、买量新版设桌面后直接进入音乐页并按 Home 返回桌面、买量回退旧版后进入音乐页、自然旧版设桌面与图标返回音乐页。

2026-12-07 的完成跳转修正已更新上述回归用例，尚未在模拟器执行；下方 2026-12-04 的结果为修改前历史记录。

`HomeLauncherBackTest` 补充首页返回回归：未设默认时进入本应用桌面并重复返回、设置页的系统返回和工具栏返回、Activity 重建、已设默认时返回。仅允许模拟器运行，结束后恢复原 HOME 角色。本次修改的 Gradle 任务图检查受环境权限阻止（默认缓存锁文件不可写；独立缓存下锁服务无法创建 socket），因此新增测试尚未编译或执行。

## 本次验证结果（2026-12-04）

- Android 10 / API 29 模拟器 `emulator-5554`：6 项流程测试全部通过；HOME 角色恢复为测试前状态（未指定默认桌面）。
- LocalDebug 应用和测试包构建成功，任务日志确认未执行 Google 或 Release 变体。
- 截图、测试日志和构建任务图位于 `build/verification/launcher-guide/`，APK 位于 `app/build/outputs/apk/local/debug/app-local-debug.apk`。
- 正常冷启动也已验证进入自定义欢迎页并完成真实归因/远端配置读取，没有保留测试注入。
- 名称修正验证：LocalDebug 构建通过，APK 的 141 个语言标签均为完整名称；Android 16 / API 36 临时数据模拟器的新旧引导两项流程测试通过。已核对加载页、引导页、首页和系统权限提示截图，证据位于 `build/verification/app-name/`。

### 共用测试 Firebase 的待调整项

Music 与 LiveWallpaperGlowLauncher 的 local `google-services.json` 当前使用同一个 Firebase 项目 `aga2c8f7287b-1245a-gp` 和应用包名。正常冷启动中 Glass 拉取配置成功后，实际读取到：自然量 `enabled=true`，加载上限 15 秒，`Paidlauncher_guide_content` 包含 live wallpapers / wallpapers 文案。因此当前在线效果会覆盖本地默认的自然量旧版流程和音乐文案；这不是随包资源缺失。

已准备 `docs/implementation/remote-config/Paidlauncher_guide_content.music.json`，包含提供文案中的 9 种语言，可作为 `Paidlauncher_guide_content` 的 JSON 字符串值。流程参数可采用 `app/launcher-guide/launcher_onboarding_config_default.json`。

需要在 Music 专用 Firebase 配置或可区分产品的条件中下发这些值；不要直接覆盖共用默认值而影响 Glow。此次未修改远端共用配置，也未在宿主中屏蔽真实远端配置。

## GoogleRelease CI 产物

用户明确授权 GoogleRelease 打包后，`.github/workflows/android-google-aab.yml` 运行 `:app:bundleGoogleRelease -PenableGoogleRelease=true`。Glass 和引导插件的仓库凭据通过 GitHub Secrets 注入，不提交到源码。

上传前执行 `scripts/prepare-aab-artifact.py`：移除 AAB 内的 R8/ProGuard mapping 及旧签名，使用同一上传密钥重新签名，再严格验证签名、ZIP 完整性、无 mapping 和所有应用文件内容保持一致。任一检查失败即停止上传。Actions artifact 只包含最终 AAB，不上传 outputs/mapping 目录。

## 两渠道引导一致性修复（2026-12-07）

移除 GoogleRelease 的空 Host，实现和 `lguide_loading.xml`、`lguide_legacy_set_default.xml` 统一放到 `src/main`；引导插件的公共 AAR 依赖不再移除。两个渠道都将 `LauncherGuideActivity` 纳入 Glass 宿主 Activity 声明名单，Application 沿用相同初始化顺序。SDK 交付仍按产品身份分开：LocalDebug Glass 1.0.2，GoogleRelease Glass 1.0.0。

CI 在上传前运行 `scripts/verify-launcher-guide.py`，检查 AAB 中存在引导 Activity、DEX 实现、布局、全部项目引导图片以及一致的默认流程配置；缺项即阻止上传。该检查可识别并拒绝之前不含自定义引导的 AAB。原有无 mapping 检查及签名验证保持执行。

两个渠道使用各自 Firebase 身份。共用代码、素材、默认值和同等归因/云控下的行为；后台实际下发值仍可能造成新旧分支或文案差异，不通过屏蔽云控来伪造一致性。
