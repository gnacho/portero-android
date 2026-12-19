# kotlinx-serialization: keep the generated serializers, which are looked up by
# name and would otherwise be stripped only in the release build.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class app.portero.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class app.portero.**$$serializer { *; }
