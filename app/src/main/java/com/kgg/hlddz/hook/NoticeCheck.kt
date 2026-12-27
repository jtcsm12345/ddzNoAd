package com.kgg.hlddz.hook

import android.os.Bundle
import android.util.Log
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.kgg.hlddz.HookEntry
import com.kgg.hlddz.ModuleState
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge

/**
 * 游戏主界面 onCreate 后：
 * - 版本检查已禁用（与 11-06 可用版一致，仅打印 version check skipped）
 * - 注册 TangramRewardAD 构造 Hook，捕获广告 listener，
 *   供关闭广告页时补发 onReward(RewardResult)
 */
internal fun PackageParam.installMainActivityHook() {
    val targetPackage = packageName
    val clazz = runCatching { "$targetPackage.MainActivity".toClass() }.getOrNull() ?: return

    clazz.hook {
        injectMember {
            method {
                name = "onCreate"
                param(Bundle::class.java)
            }
            afterHook {
                Log.i(HookEntry.TAG, "version check skipped")
                val classLoader = instanceOrNull<Any>()?.javaClass?.classLoader ?: return@afterHook
                registerTangramCtorHook(classLoader)
            }
        }
    }
}

private fun registerTangramCtorHook(classLoader: ClassLoader) {
    if (ModuleState.tangramCtorHooked) return
    ModuleState.tangramCtorHooked = true
    try {
        val clazz = Class.forName("com.qq.e.tg.rewardAD.TangramRewardAD", false, classLoader)
        XposedBridge.hookAllConstructors(clazz, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    val args = param.args ?: return
                    if (args.isEmpty()) return
                    val listener = args.lastOrNull() ?: return
                    ModuleState.capturedListener = listener
                    Log.i(HookEntry.TAG, "captured listener via ctor: ${listener.javaClass.name}")
                } catch (t: Throwable) {
                    Log.i(HookEntry.TAG, "capture listener error: $t")
                }
            }
        })
        Log.i(HookEntry.TAG, "hook TangramRewardAD ctor ok")
    } catch (t: Throwable) {
        Log.i(HookEntry.TAG, "hook TangramRewardAD ctor failed: $t")
    }
}
