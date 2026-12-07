# libxposed module entry points are listed in META-INF/xposed/java_init.list and must keep their names.
-keep class io.github.kazewwk.kmeext.xposed.** { *; }
-keep class * extends io.github.libxposed.api.XposedModule { <init>(...); }
-dontwarn io.github.libxposed.**

# The adapters load their color tables as packaged Java resources.
# Reflective host members belong to QQ, WeChat, or Android and are outside this APK.
-keep,allowoptimization class io.github.kazewwk.kmeext.adapter.qq.QqColors
-keep,allowoptimization class io.github.kazewwk.kmeext.adapter.wechat.WechatColors

# The DexKit native library resolves bridge classes and signatures by name.
-keepclasseswithmembers,includedescriptorclasses class org.luckypray.dexkit.** {
    native <methods>;
}
