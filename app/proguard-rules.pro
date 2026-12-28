# Preserve annotations, generics, and inner classes needed by GeckoView JNI & Compose/DataStore
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep GeckoView native JNI & delegates (libxul.so invokes @WrapForJNI methods via reflection/JNI)
-keep class org.mozilla.** { *; }
-dontwarn org.mozilla.**

# GeckoView transitive SnakeYAML desktop java.beans references (unused on Android)
-dontwarn java.beans.**
-dontwarn org.yaml.snakeyaml.**

# Keep app classes used by WorkManager, Services, and reflection
-keep class com.example.nbanbe.** { *; }

# Keep MediaSessionCompat & WorkManager constructors
-keep class android.support.v4.media.** { *; }
-keep class androidx.media.** { *; }
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# OkHttp optional platform integrations
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
