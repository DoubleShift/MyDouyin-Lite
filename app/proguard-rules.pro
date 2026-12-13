# Keep JNI native bridge methods intact
-keep class dev.atomcode.mydouyinlite.core.RustCoreBridge { *; }

# Keep kotlinx.serialization models & serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class dev.atomcode.mydouyinlite.data.model.** { *; }
-keepclassmembers class dev.atomcode.mydouyinlite.data.model.** { *; }
-keepclassmembers class dev.atomcode.mydouyinlite.data.** {
    @kotlinx.serialization.Serializable <fields>;
}

# 精简体积：去掉日志输出与调试元数据
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}
-dontwarn **