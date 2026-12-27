# Streamora release rules (R8 minify + shrink, v1.2.30).
-keepattributes Signature,InnerClasses,EnclosingMethod
# Audit2 #46: release stack traces stay deobfuscatable with
# the R8 mapping uploaded by CI.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# kotlinx.serialization: keep @Serializable classes + generated serializers
-keep,includedescriptorclasses class com.neo.novastream.**$$serializer { *; }
-keepclassmembers class com.neo.novastream.** {
    *** Companion;
}
-keepclasseswithmembers class com.neo.novastream.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers @kotlinx.serialization.Serializable class com.neo.novastream.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
# Enums referenced by name in persisted settings/catalog JSON
-keepclassmembers enum com.neo.novastream.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Chromecast OptionsProvider is instantiated reflectively by class name (v1.2.63)
-keep class com.neo.novastream.player.CastOptionsProvider { *; }

# Media3 loads FfmpegAudioRenderer by Class.forName reflection.
# If R8 renamed/stripped it, FFmpeg would silently never load and
# unsupported-audio copies would stay silent in release only.
-keep class androidx.media3.decoder.ffmpeg.** { *; }
