# 音乐广告与业务埋点（LocalDebug）

## 接入

- 与 LiveWallpaperGlowLauncher 保持一致：Remax core `1.0.15`、bill `1.0.60`。仅 LocalDebug 启用这些依赖；Google / Release 变体仍禁用。
- Glass 保留 Launcher、自定义引导、归因及已有统计平台初始化。音乐广告只使用 bill，不调用 Glass 的广告展示接口。
- Application.attachBaseContext 在 Core ContentProvider 初始化前设置默认自然渠道；Glass 确认的归因回调同步 Core 的 PAID / NATURAL，不额外启动 Adjust。
- bill 初始化器、AdMob/GAM/Pangle/TopOn 渲染器参考 Glow，沿用参考项目的 Local 测试配置。bill 的运行时广告源参数仍可覆盖随包参数。
- 排除 bill 的旧 SDM SDK/适配器及旧 Kotlin 扩展运行时，与参考项目相同，避免与 Glass 重复类。

## 广告规则

需求文档中的 8 个原生广告位、7 个插屏入口均保留完整 PositionName，作为 Core 开关查询和 bill 展示参数，不再使用 Fragment 类名。

`BusinessAds.available` 同时要求有效广告位、Core 远程开关开启，以及买量限定条件满足。归因未知默认自然；未知广告位和未配置开关均关闭。

仅买量可用的 6 个位置：

- settings_bottom_native
- home_local_playlists_entry_interstitial
- home_favorites_entry_interstitial
- artist_list_name_entry_interstitial
- player_artist_name_entry_interstitial
- song_info_artist_entry_interstitial

其他 9 个位置允许两个渠道分别由 `paid` / `organic` 开关控制。即便错误地开启自然量分组的上述 6 个开关，自然用户也不会请求。

原生广告保留各页面的数据/权限条件，容器初始 GONE。bill 成功且页面仍可见时才展示；失败、异常、取消或条件变化时隐藏并移除内容。BottomAdSlot 同一实例只请求一次，按 60dp 协调 Mini Player 和列表，歌单多选临时隐藏后恢复原有广告而不重新请求。

当前项目为单 Activity + Fragment 导航，插屏以目标 Fragment 为页面边界：导航参数记录入口；onViewCreated 消费标记；目标 RESUMED、首帧后延迟 350ms 再检查资格。离开页面取消等待，旋转、恢复和重建视图不重放已消费标记。业务层不再设置启动等待和全局冷却；广告位开关、人群限制、全屏展示互斥及 SDK 自身限制仍然生效。

没有缓存时仅启动 bill 插屏预加载，不挡住目标页面；下一次符合广告位和人群条件的导航可使用缓存，无需等待业务冷却。展示使用 bill `showInterstitialAd(ignoreFullNative=true, position=...)`，展示前调用 Glass `appShowAd(activity, position, 2)` 通知 Launcher 处理任务栈。关闭、失败和取消只结束回调，不再次导航。

## 音乐埋点

现有 EventTracker 的 9 类业务事件统一调用 Remax `ReportDataManager.reportData`，注册的 GlassBusinessReporter 转交已经初始化的 Glass 统计链路。没有增加第二套 Firebase/ThinkingData/Adjust 初始化。Debug 中 MusicEvents 日志用于核对事件及安全字段。

事件保留既有枚举、统计值、页面恢复防重和业务触发时机；不增加播放进度轮询事件，不发送搜索原文、歌名、歌手名、歌单名、播放 URL 或平台密钥。播放错误只传数字错误码；上报异常隔离，不影响业务。广告事件仍由 bill 自身产生，音乐页面不重复发送广告曝光/点击事件。

## 远端配置

`music_home_mode` 的配置及读取逻辑均未修改。正常启动仍尊重当前远端自然/买量在线模式。

目前共用测试 Firebase 的 `ad_slot_switch` 下发的是参考产品的 7 个广告位，音乐 15 个广告位均缺失，因此正常启动音乐业务广告保持关闭。需要为 Music 下发 [ad_slot_switch.music.json](remote-config/ad_slot_switch.music.json)：paid 15 个开启，organic 9 个开启、6 个关闭。该文件与需求 JSON 一致，仅提供配置，未发布到共用后台。若继续共用 Firebase，需保留参考产品配置或按产品区分条件。

## 验证

构建命令限定 `:app:assembleLocalDebug`、`:app:assembleLocalDebugAndroidTest`、`:app:testLocalDebugUnitTest`，先检查 dry-run；没有 Google / Release 构建。

MusicMonetizationTest 包含真实 Core 开关解析、人群限制、原生无填充/异常/填充布局、Mini Player 避让、插屏首帧延迟/连续导航无业务冷却/失败与预加载后再次尝试/恢复/离开取消、数字错误码、9 类事件分发及异常隔离用例。时间/生命周期测试使用 androidTest 中的模拟广告后端，单独测试真实 Core 解析，避免线上刷新改变固定的时序条件；测试结束恢复真实后端、开关、渠道和统计接收器。

另有真实 bill 原生请求测试，实际加载并绑定 TopOn 原生广告；不点击广告。真实音乐页面事件已到达 Glass/ThinkingData SDK 日志；这不等同于后台报表入库验收。真实插屏各广告源的最终填充/关闭仍受库存及服务端配置影响。

日志和结果保存在 `build/verification/music-monetization/`。APK：`app/build/outputs/apk/local/debug/app-local-debug.apk`。

历史验证结果（删除业务频控之前）：65 项 LocalDebug 单元测试通过；13 项模拟器测试通过（7 项广告/埋点专项 + 6 项新旧引导回归）。真实 bill 原生请求返回成功，当时配置下音乐广告位保持关闭，默认桌面已恢复。这些结果不代表删除频控后的回归结果。
正常业务页面补充验证：首页/搜索页面曝光和搜索 started → success 均进入 MusicEvents/Glass 日志，搜索字段仅含 query_length 与 result_count。
