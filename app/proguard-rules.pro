# Keep kotlinx-serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class app.murmur.** { *** Companion; }
-keepclasseswithmembers class app.murmur.** { kotlinx.serialization.KSerializer serializer(...); }
