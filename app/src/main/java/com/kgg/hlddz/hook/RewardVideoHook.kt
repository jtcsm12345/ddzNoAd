package com.kgg.hlddz.hook

import android.app.Activity
import android.util.Log
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.kgg.hlddz.HookEntry
import com.kgg.hlddz.ModuleState
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val FAST_DELAY = 500L
private const val SLOW_DELAY = 1500L

/**
 * 奖励视频相关 Hook。
 *
 * 对 6 个腾讯广告 SDK 类分别 hook onResume / onDestroy：
 * - onResume 后按状态延迟 500ms 或 1500ms 执行关闭动作
 * - onDestroy 时重置奖励状态并取消协程
 */
internal fun PackageParam.installRewardVideoHooks() {
    val pkg = this
    hookLifecycle(
        className = "com.qq.e.comm.plugin.tangramrewardvideo.b",
        delayed = { obj -> closeRewardVideoPage(obj) },
        onResumeAfter = { obj -> pkg.ensureRewardBridge(obj) }
    )
    hookLifecycle(
        className = "com.qq.e.comm.plugin.tangramrewardvideo.c",
        delayed = { obj -> callMethod(obj, "b") }
    )
    hookLifecycle(
        className = "com.qq.e.comm.plugin.tangramrewardvideo.f",
        delayed = { obj -> callMethod(obj, "b") }
    )
    hookLifecycle(
        className = "com.qq.e.comm.plugin.tangramrewardvideo.a",
        immediate = { obj -> callMethod(obj, "s", 1) },
        delayed = { obj -> callMethod(obj, "n") }
    )
    hookLifecycle(
        className = "com.qq.e.comm.plugin.base.ad.c.b.d",
        delayed = { obj -> finishThroughMethod(obj, "a") }
    )
    hookLifecycle(
        className = "com.qq.e.comm.plugin.base.ad.c.a.a",
        delayed = { obj -> finishThroughMethod(obj, "a") }
    )

    hookVideoView()
    hookRewardEvent()
}

private fun PackageParam.hookLifecycle(
    className: String,
    immediate: (Any) -> Unit = {},
    delayed: (Any) -> Unit,
    onResumeAfter: ((Any) -> Unit)? = null
) {
    val clazz = runCatching { className.toClass() }.getOrNull() ?: return
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var job: Job? = null

    // 新版 SDK 部分类已没有 onResume / onDestroy，先探测再 hook，避免中断整批安装
    if (clazz.hasMethod("onResume", 0)) {
        runCatching {
            clazz.hook {
                injectMember {
                    method {
                        name = "onResume"
                        emptyParam()
                    }
                    afterHook {
                        val target = instanceOrNull<Any>() ?: return@afterHook
                        runCatching { onResumeAfter?.invoke(target) }
                        runCatching { immediate(target) }
                        job?.cancel()
                        job = scope.launch {
                            delay(if (ModuleState.rewardEventSeen) FAST_DELAY else SLOW_DELAY)
                            runCatching { delayed(target) }
                        }
                    }
                }
            }
        }.onFailure { Log.i(HookEntry.TAG, "hook $className.onResume failed: $it") }
    }

    if (clazz.hasMethod("onDestroy", 0)) {
        runCatching {
            clazz.hook {
                injectMember {
                    method {
                        name = "onDestroy"
                        emptyParam()
                    }
                    afterHook {
                        ModuleState.rewardEventSeen = false
                        job?.cancel()
                        job = null
                    }
                }
            }
        }.onFailure { Log.i(HookEntry.TAG, "hook $className.onDestroy failed: $it") }
    }
}

/** 类及其父类中是否存在指定名称与参数个数的方法 */
private fun Class<*>.hasMethod(name: String, paramCount: Int): Boolean {
    var c: Class<*>? = this
    while (c != null && c != Any::class.java) {
        if (c.declaredMethods.any { it.name == name && it.parameterCount == paramCount }) return true
        c = c.superclass
    }
    return false
}

/** GDTVideoView.i() 的返回值强制为 true（视频状态满足） */
private fun PackageParam.hookVideoView() {
    val clazz = runCatching {
        "com.qq.e.comm.plugin.base.media.video.GDTVideoView".toClass()
    }.getOrNull() ?: return
    if (!clazz.hasMethod("i", 0)) return

    runCatching {
        clazz.hook {
            injectMember {
                method {
                    name = "i"
                    emptyParam()
                }
                beforeHook {
                    result = true
                }
            }
        }
    }.onFailure { Log.i(HookEntry.TAG, "hook GDTVideoView.i failed: $it") }
}

/**
 * 监听广告事件：
 * - type = 5 记录奖励已送达
 * - type = 3 / 4 / 9 且尚未收到奖励时，同步伪造 16 -> 5 -> 8 事件链（与 11-06 可用版一致）
 */
private fun PackageParam.hookRewardEvent() {
    val adEventClass = runCatching {
        "com.qq.e.comm.adevent.ADEvent".toClass()
    }.getOrNull() ?: return
    val adapterClass = runCatching {
        "com.qq.e.tg.rewardAD.TangramRewardAD\$ADListenerAdapter".toClass()
    }.getOrNull() ?: return
    if (!adapterClass.hasMethod("onADEvent", 1)) return

    runCatching {
        adapterClass.hook {
            injectMember {
                method {
                    name = "onADEvent"
                    param(adEventClass)
                }
                beforeHook {
                    val event = args.getOrNull(0) ?: return@beforeHook
                    val type = runCatching {
                        event.javaClass.getMethod("getType").invoke(event) as? Int
                    }.getOrNull() ?: 0
                    Log.i(HookEntry.TAG, "ADEvent type=$type")

                    if (type == 5) ModuleState.rewardEventSeen = true

                    val shouldForge = (type == 3 || type == 4 || type == 9) &&
                        !ModuleState.rewardEventSeen
                    if (shouldForge) {
                        val listener = instanceOrNull<Any>() ?: return@beforeHook
                        forgeRewardEvents(listener, adEventClass)
                    }
                }
            }
        }
    }.onFailure { Log.i(HookEntry.TAG, "hook onADEvent failed: $it") }
}

private fun forgeRewardEvents(listener: Any, adEventClass: Class<*>) {
    runCatching {
        // ADEvent(int type, Object... args)
        val constructor = adEventClass.getConstructor(Integer.TYPE, Array<Any>::class.java)
        val onADEvent = listener.javaClass.getMethod("onADEvent", adEventClass)
        onADEvent.invoke(listener, constructor.newInstance(16, arrayOf<Any>(false, -1)))
        onADEvent.invoke(listener, constructor.newInstance(5, emptyArray<Any>()))
        onADEvent.invoke(listener, constructor.newInstance(8, emptyArray<Any>()))
    }
}

/**
 * tangramrewardvideo.b 延迟后的关闭动作（与 11-06 可用版一致）：
 * 先尝试 o() 取 Activity，不是 Activity 再尝试 a()，拿到才 finish。
 */
private fun closeRewardVideoPage(obj: Any) {
    Log.i(HookEntry.TAG, "g this=${obj.javaClass.name}")
    val o = callMethod(obj, "o")
    Log.i(HookEntry.TAG, "g o=$o")
    if (o is Activity) {
        runCatching { o.finish() }
        return
    }
    val a = callMethod(obj, "a")
    Log.i(HookEntry.TAG, "g fallback a=$a")
    if (a is Activity) {
        runCatching { a.finish() }
    }
}

private fun callMethod(target: Any, name: String, vararg args: Any?): Any? =
    ReflectUtils.invoke(target, name, *args)

/**
 * 依次尝试用指定方法取出 Activity 并关闭。
 * 方法返回的不是 Activity 时继续下一个候选方法，避免 Boolean -> Activity 强转崩溃。
 */
private fun finishThroughMethod(target: Any, vararg methodNames: String) {
    for (name in methodNames) {
        val result = callMethod(target, name)
        Log.i(HookEntry.TAG, "call $name -> $result")
        if (result is Activity) {
            runCatching { result.finish() }
            return
        }
    }
}

/** 是否已经用 SDK 回调实例的 ClassLoader 注册过 onAdClose 奖励补发 hook */
private var rewardBridgeInstalled = false

/**
 * 新版广告 SDK（游戏 8.058.018 起）改走 RewardPageRouter 动态页渲染，
 * TangramRewardAD$ADListenerAdapter.onADEvent 不再回调，旧的事件伪造链路失效。
 *
 * 这里改用 SDK 回调实例（tangramrewardvideo.b）的真实 ClassLoader 找到游戏自己的
 * 广告控制器 com.qqgame.hlddz.ad.DDZAdGDTController，hook 它的 onAdClose，
 * 在关闭逻辑执行前调用 onAdReward(loader, passThroughData) 补发奖励事件，
 * 保证送达顺序为 OnAdReward(3) -> OnAdClosed(5)，与 11-06 验证通过的版本一致。
 */
private fun PackageParam.ensureRewardBridge(source: Any) {
    if (rewardBridgeInstalled) return
    rewardBridgeInstalled = true
    try {
        val classLoader = source.javaClass.classLoader ?: return
        val ctrlClass = classLoader.loadClass("com.qqgame.hlddz.ad.DDZAdGDTController")
        XposedBridge.hookAllMethods(ctrlClass, "onAdClose", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val controller = param.thisObject ?: return
                    val loader = param.args?.getOrNull(0) ?: return
                    val extra = try {
                        loader.javaClass.getField("passThroughData").get(loader)?.toString() ?: ""
                    } catch (t: Throwable) {
                        ""
                    }
                    val onAdReward = controller.javaClass.getMethod(
                        "onAdReward", loader.javaClass, String::class.java
                    )
                    onAdReward.invoke(controller, loader, extra)
                    Log.i(HookEntry.TAG, "forge onAdReward via onAdClose")
                } catch (t: Throwable) {
                    Log.i(HookEntry.TAG, "forge onAdClose hook error: $t")
                }
            }
        })
        Log.i(HookEntry.TAG, "hook onAdClose ok, loader=${classLoader.javaClass.name}")
    } catch (t: Throwable) {
        Log.i(HookEntry.TAG, "hook onAdClose(inst loader) failed: $t")
    }
}

