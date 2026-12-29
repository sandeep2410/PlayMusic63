# Keep rules for PLAY (R8 / ProGuard)

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Palette & Material Components
-keep class androidx.palette.** { *; }
-keep class com.google.android.material.** { *; }

# Keep app data models (SQLite / JSON / Intent serialization)
-keep class com.playmusic63.offline.data.** { *; }

# Keep custom Views inflated from XML
-keep class com.playmusic63.offline.ui.views.** {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Preserve line numbers for readable stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Suppress harmless optional warnings
-dontwarn java.lang.management.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
