# Preserve kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.koori.skipad.data.model.**$$serializer { *; }
-keepclassmembers class com.koori.skipad.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.koori.skipad.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
