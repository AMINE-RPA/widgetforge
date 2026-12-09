# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keep,includedescriptorclasses class app.widgetforge.**$$serializer { *; }
-keepclassmembers class app.widgetforge.** {
    *** Companion;
}
-keepclasseswithmembers class app.widgetforge.** {
    kotlinx.serialization.KSerializer serializer(...);
}
