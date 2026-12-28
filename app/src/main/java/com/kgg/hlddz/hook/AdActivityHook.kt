package com.kgg.hlddz.hook

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.kgg.hlddz.HookEntry
import com.kgg.hlddz.ModuleState
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge

/** 腾讯广告 SDK 中实际出现的广告页 */
private val AD_ACTIVITY_CLASS_NAMES = setOf(
    "com.qq.e.tg.ADActivity",
    "com.qq.e.tg.RewardvideoLandscapeADActivity"
)

/**
 * Hook 所有 Activity 的 onCreate，只对腾讯广告 Activity 执行延迟关闭。
 *
 * 与 11-06 可用版一致：
 * 1. onCreate 后延迟 1200ms；
 * 2. 先用捕获到的 listener 补发 onReward(RewardResult)；
 * 3. 再 finish() 关闭广告页。
 *
 * 另外在广告页存活期间拦截跳转微信/外部 App 的 Intent（广告误触 deeplink）。
 */
internal fun PackageParam.installAdActivityHooks() {
    installExternalJumpBlocker()

    Activity::class.java.hook {
        injectMember {
            method {
                name = "onCreate"
                param(Bundle::class.java)
            }
            afterHook {
                val activity = instanceOrNull<Activity>() ?: return@afterHook
                val className = activity.javaClass.name
                if (className in AD_ACTIVITY_CLASS_NAMES) {
                    Log.i(HookEntry.TAG, className)
                    ModuleState.adActivityActive = true
                    Handler(Looper.getMainLooper()).postDelayed({
                        forgeRewardResult()
                        try {
                            activity.finish()
                        } catch (t: Throwable) {
                            Log.i(HookEntry.TAG, "delayed finish skipped")
                        }
                        ModuleState.adActivityActive = false
                    }, 1200L)
                }
            }
        }

        injectMember {
            method {
                name = "onDestroy"
            }
            afterHook {
                val activity = instanceOrNull<Activity>() ?: return@afterHook
                if (activity.javaClass.name in AD_ACTIVITY_CLASS_NAMES) {
                    ModuleState.adActivityActive = false
                }
            }
        }
    }
}

/**
 * 广告页存活期间，拦截游戏进程发起的外部 App 跳转（微信、浏览器、应用商店等）。
 *
 * 所有 Activity / Context 发起的 startActivity 最终都会走到
 * Instrumentation.execStartActivity，在这里统一判断即可。
 * 游戏自身包名内的 Activity（如 SDK 内置落地页）不拦截。
 */
private fun installExternalJumpBlocker() {
    if (ModuleState.jumpBlockerInstalled) return
    ModuleState.jumpBlockerInstalled = true
    try {
        XposedBridge.hookAllMethods(
            Instrumentation::class.java,
            "execStartActivity",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        if (!ModuleState.adActivityActive) return
                        val intent = param.args.firstOrNull { it is Intent } as? Intent ?: return
                        if (!shouldBlockJump(intent)) return
                        Log.i(HookEntry.TAG, "blocked external jump: $intent")
                        param.setResult(null)
                    } catch (t: Throwable) {
                        Log.i(HookEntry.TAG, "block jump error: $t")
                    }
                }
            }
        )
    } catch (t: Throwable) {
        Log.i(HookEntry.TAG, "hook execStartActivity failed: $t")
    }
}

private fun shouldBlockJump(intent: Intent): Boolean {
    // 显式指定了目标包名：不是本游戏包名的一律拦截（微信/淘宝/浏览器/应用商店…）
    val explicitPkg = intent.component?.packageName ?: intent.`package`
    if (explicitPkg != null) return explicitPkg != HookEntry.TARGET_PACKAGE
    // 隐式 Intent：weixin:// 协议或 ACTION_VIEW（http/https/market 等落地页）
    val scheme = intent.data?.scheme?.lowercase() ?: ""
    if (scheme.startsWith("weixin")) return true
    return intent.action == Intent.ACTION_VIEW
}

/** 用捕获到的 TangramRewardAD listener 补发 onReward(RewardResult) */
private fun forgeRewardResult() {
    val listener = ModuleState.capturedListener ?: return
    try {
        val rewardResultClass = Class.forName(
            "com.qq.e.tg.rewardAD.RewardResult", false, listener.javaClass.classLoader
        )
        val result = rewardResultClass.newInstance()
        val onReward = listener.javaClass.getMethod("onReward", rewardResultClass)
        onReward.invoke(listener, result)
        Log.i(HookEntry.TAG, "forge onReward(RewardResult) sent")
    } catch (t: Throwable) {
        Log.i(HookEntry.TAG, "forge reward error: $t")
    }
}
