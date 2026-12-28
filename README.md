# 欢乐斗地主 去广告模块（ddzNoAd）

基于 LSPosed 的 Xposed 模块，用于跳过《欢乐斗地主》(`com.qqgame.hlddz`) 中的激励视频广告并正常领取奖励。

本仓库是用 **Kotlin + YukiHookAPI** 还原重写的工程（原模块为 smali 补丁版）。

## 功能

- 拦截腾讯广告页 `com.qq.e.tg.ADActivity` / `com.qq.e.tg.RewardvideoLandscapeADActivity`，`onCreate` 后延迟 1.2 秒关闭
- 关闭前用捕获到的 `TangramRewardAD` listener 补发 `onReward(RewardResult)`
- Hook `DDZAdGDTController.onAdClose`，在 `onAdClose` 前补发 `onAdReward(loader, passThroughData)`
- Hook `ADListenerAdapter.onADEvent`：收到 type=3/4/9 且尚未收到奖励时，同步伪造 `16 → 5 → 8` 事件链
- `GDTVideoView.i()` 强制返回 `true`
- 广告页存活期间拦截跳转微信 / 外部 App 的 Intent（防止误触广告 deeplink）
- 已禁用原模块的版本检查（原检查在版本不匹配时会 Toast 并关闭游戏）

## 适配

- 游戏版本：8.059.016（arm64-v8a）
- 测试环境：Xiaomi 14 / Android 16 / HyperOS 3 + LSPosed（Zygisk）
- 其他游戏版本未验证

## 构建

- Gradle 8.13 / AGP 8.13.2 / Kotlin 2.2.10 / KSP 2.2.10-2.0.2 / YukiHookAPI 1.3.1
- compileSdk 36 / minSdk 21 / targetSdk 34 / JDK 17

```bash
gradle assembleDebug
# 或
./gradlew assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`（debug 签名，正式安装请自行签名）。

## 安装与启用

1. 安装 APK
2. 在 LSPosed 中启用模块，作用域勾选 **欢乐斗地主**（`com.qqgame.hlddz`）
3. 重启手机（或重启 zygote / Android 框架）后生效。仅重启 lspd 会导致 LSPosed 报 `system service is not ready, skip scope request`，无法注入
4. 游戏需以普通进程启动；HyperOS 的 USAP 预加载进程（`usap64`）不会被 LSPosed 注入

## 目录结构

```
app/src/main/java/com/kgg/hlddz/
├── HookEntry.kt                # 模块入口（YukiHookAPI），Application.attach 桥接
├── MainActivity.kt             # 模块界面
└── hook/
    ├── AdActivityHook.kt       # 广告 Activity 拦截、延迟关闭、补发 onReward(RewardResult)
    ├── RewardVideoHook.kt      # 奖励视频 hook、onAdClose 补发 onAdReward、ADEvent 伪造
    ├── NoticeCheck.kt          # MainActivity hook（版本检查已禁用 + TangramRewardAD 构造 hook）
    └── ReflectUtils.kt         # 反射工具
```

## 说明与已知问题

- 腾讯广告 SDK 侧的混淆类名 / 方法名以字符串形式保留
- 游戏自身在 Android 16 上偶发 native `SIGBUS` 闪退（Scudo 堆损坏），与模块无关（禁用模块时也会出现）
- 调试日志 tag 为 `DDZDBG`
- 仅供学习交流，请勿用于商业用途；使用造成的一切后果由使用者自行承担
