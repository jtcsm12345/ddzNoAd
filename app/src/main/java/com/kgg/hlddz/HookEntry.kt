package com.kgg.hlddz

import android.app.Application
import android.content.Context
import android.util.Log
import com.highcapable.yukihookapi.annotation.xposed.InjectYukiHookWithXposed
import com.highcapable.yukihookapi.hook.factory.configs
import com.highcapable.yukihookapi.hook.factory.encase
import com.highcapable.yukihookapi.hook.xposed.proxy.IYukiHookXposedInit
import com.kgg.hlddz.hook.installAdActivityHooks
import com.kgg.hlddz.hook.installMainActivityHook
import com.kgg.hlddz.hook.installRewardVideoHooks

/**
 * 模块入口。
 *
 * KSP 会根据该注解生成 assets/xposed_init 与 com.kgg.hlddz.HookEntry_YukiHookXposedInit，
 * 与原 APK 的入口完全一致。
 */
@InjectYukiHookWithXposed(modulePackageName = "com.kgg.hlddz")
object HookEntry : IYukiHookXposedInit {

    internal const val TAG = "DDZDBG"
    internal const val TARGET_PACKAGE = "com.qqgame.hlddz"

    override fun onInit() = configs {
        debugTag = "hlddz_no_ad"
        isDebug = false
    }

    override fun onHook() = encase {
        loadApp(name = TARGET_PACKAGE) {
            val packageParam = this
            Application::class.java.hook {
                injectMember {
                    method {
                        name = "attach"
                        param(Context::class.java)
                    }
                    afterHook {
                        if (ModuleState.hooksInstalled) return@afterHook
                        ModuleState.hooksInstalled = true
                        runCatching {
                            packageParam.appClassLoader = (args[0] as Context).classLoader
                            packageParam.installAdActivityHooks()
                            packageParam.installMainActivityHook()
                            packageParam.installRewardVideoHooks()
                        }.onFailure {
                            Log.e(TAG, "install hooks failed", it)
                        }
                    }
                }
            }
        }
    }
}

internal object ModuleState {
    /** 目标进程内只安装一次 Hook */
    var hooksInstalled = false

    /** 是否已经收到 type = 5 的奖励事件，用于选择关闭延迟 */
    var rewardEventSeen = false

    /** 是否已注册 TangramRewardAD 构造 Hook */
    var tangramCtorHooked = false

    /** 从 TangramRewardAD 构造参数捕获到的广告 listener，用于补发 onReward(RewardResult) */
    var capturedListener: Any? = null

    /** 广告页当前是否存活（存活期间拦截跳转微信/外部 App） */
    @Volatile
    var adActivityActive = false

    /** 是否已安装外部跳转拦截 Hook */
    var jumpBlockerInstalled = false
}
