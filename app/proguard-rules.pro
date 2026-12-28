-keep class okhttp3.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class com.mergebox.app.data.** { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}