# Xposed / YukiHookAPI 入口由 KSP 生成，保留入口类与 Hook 入口方法
-keep class com.kgg.hlddz.HookEntry_YukiHookXposedInit { *; }
-keepclassmembers class * {
    @com.highcapable.yukihookapi.annotation.xposed.InjectYukiHookWithXposed *;
}
