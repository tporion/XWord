# Keep Xposed module entry point and status hook class untouched by R8
-keep class com.xword.app.xposed.** { *; }
-dontwarn de.robv.android.xposed.**
