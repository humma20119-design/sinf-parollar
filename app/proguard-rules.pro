# JavaScript ko'prigi metodlari nomi saqlanishi shart
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
-keep class uz.sinf.parollar.** { *; }
