# OkHttp loads this database by resource name. R8 otherwise removes it and the
# first network call, which Home makes during startup, kills the process.
-keep class okhttp3.internal.publicsuffix.PublicSuffixDatabase { *; }
-keep class okhttp3.internal.publicsuffix.PublicSuffixDatabaseKt { *; }
-keeppackagenames okhttp3.internal.publicsuffix
-dontwarn okhttp3.**
-dontwarn okio.**

-keep class com.kyant.backdrop.** { *; }

-keep class com.example.muify.MainActivity { *; }
-keep class com.example.muify.PlaybackService { *; }

-keepclassmembers class * implements androidx.media3.datasource.cache.CacheEvictor {
    public <methods>;
}

# viewModel() creates these by reflection. R8 had renamed them.
-keep class com.example.muify.HomeViewModel { <init>(); }
-keep class com.example.muify.PlaybackViewModel { <init>(android.app.Application); }
-keep class com.example.muify.AccountViewModel { <init>(); }
-keep class com.example.muify.SearchViewModel { <init>(...); }
-keep class com.example.muify.LibraryViewModel { <init>(...); }

-keep class androidx.media3.session.DefaultMediaNotificationProvider { *; }
-keep class androidx.media3.session.MediaNotificationManager { *; }

-keep class kotlinx.serialization.json.** { *; }
-dontwarn kotlinx.serialization.**

# Required by NewPipe Extractor's JavaScript runtime.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
# Rhino also references optional desktop Java APIs that Android does not provide.
-dontwarn org.mozilla.javascript.JavaToJSONConverters
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
