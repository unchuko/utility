# Unchuko R8 rules

# youtubedl-android (yt-dlp wrapper, FFmpeg, aria2c)
-keep class com.yausername.** { *; }
-keep class io.github.junkfood02.** { *; }
-dontwarn com.yausername.**
-dontwarn io.github.junkfood02.**

# commons-compress (used by youtubedl-android's ZipUtils to unpack Python/yt-dlp): ExtraFieldUtils
# instantiates every ZipExtraField implementation reflectively in its static init. Without this R8 strips
# the no-arg constructors -> "class AsiExtraField is not a concrete class" -> engine init crash (v1.0.0 bug).
-keep class * implements org.apache.commons.compress.archivers.zip.ZipExtraField { <init>(); }
-dontwarn org.apache.commons.compress.**

# Room (entities, DAOs — Room ships consumer rules, adding what's needed)
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }

# kotlinx-serialization models (@Serializable classes in app.unchuko.engine and app)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keep,includedescriptorclasses class app.unchuko.engine.**$$serializer { *; }
-keepclassmembers class app.unchuko.engine.** {
    *** Companion;
}
-keepclasseswithmembers class app.unchuko.engine.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.unchuko.app.**$$serializer { *; }
-keepclassmembers class app.unchuko.app.** {
    *** Companion;
}
-keepclasseswithmembers class app.unchuko.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Media3 session service (background audio player)
-keep class androidx.media3.session.** { *; }
-keep class * extends androidx.media3.session.MediaSessionService { *; }

# WebView (JS-free — no addJavascriptInterface, so no JS bridge rules needed)
-keepclassmembers class * extends android.webkit.WebView {
    <methods>;
}

# Strip Log.v/d/i calls in release
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
