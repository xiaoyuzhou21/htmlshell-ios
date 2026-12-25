# R8 keep rules (1.3). Entry points named in AndroidManifest and the
# JavaScript bridge surface must keep their names; everything else
# may shrink/obfuscate. The project uses no reflection.
-keep class com.mystar.htmlshell.MainActivity { *; }
-keep class com.mystar.htmlshell.RestartActivity { *; }
-keep class com.mystar.htmlshell.ShellApp { *; }
-keep class com.mystar.htmlshell.CaptureProvider { *; }
-keep class com.mystar.htmlshell.StarDockWidgetProvider { *; }
-keep class com.mystar.htmlshell.SyncJobService { *; }
-keepclassmembers class com.mystar.htmlshell.ShellBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes *Annotation*
-dontwarn **
