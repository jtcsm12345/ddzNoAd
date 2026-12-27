package com.kgg.hlddz.hook

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.kgg.hlddz.HookEntry
import com.kgg.hlddz.ModuleState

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
 */
internal fun PackageParam.installAdActivityHooks() {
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
                    Handler(Looper.getMainLooper()).postDelayed({
                        forgeRewardResult()
                        try {
                            activity.finish()
                        } catch (t: Throwable) {
                            Log.i(HookEntry.TAG, "delayed finish skipped")
                        }
                    }, 1200L)
                }
            }
        }
    }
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
