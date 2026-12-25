# Keep Kotlinx Serialization DTOs
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class com.pendentai.data.remote.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# SQLCipher native classes
-keep class net.sqlcipher.** { *; }
-keep class net.zetetic.** { *; }
