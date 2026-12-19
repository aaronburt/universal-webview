# Keep kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.webshell.config.**$$serializer { *; }
-keepclassmembers class dev.webshell.config.** {
    *** Companion;
}
-keepclasseswithmembers class dev.webshell.config.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Tink crypto primitives
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite {
    <fields>;
}
