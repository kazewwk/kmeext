# libxposed module entry points are listed in META-INF/xposed/java_init.list and must keep their names.
-keep class io.github.kazewwk.velum.xposed.** { *; }
-keep class * extends io.github.libxposed.api.XposedModule { <init>(...); }
-dontwarn io.github.libxposed.**
