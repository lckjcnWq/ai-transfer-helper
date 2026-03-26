# ========================
# AuraTranslate ProGuard / R8 Rules
# ========================

# ---- 通用 ----
-keepattributes *Annotation*
-keepattributes Signature
-keepattributes Exceptions

# ---- Release 移除 Log.d/v ----
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}

# ---- Hilt ----
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ComponentSupplier { *; }

# ---- Room ----
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao interface *
-dontwarn androidx.room.paging.**

# ---- Coroutines ----
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembernames class kotlinx.** {
    volatile <fields>;
}

# ---- OkHttp ----
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# ---- ONNX Runtime (JNI 必须保留) ----
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# ---- Vosk (JNI 必须保留) ----
-keep class org.vosk.** { *; }
-dontwarn org.vosk.**

# ---- MLKit Language Identification ----
-keep class com.google.mlkit.nl.languageid.** { *; }
-dontwarn com.google.mlkit.**

# ---- Domain Model (Room Entity 需要字段名) ----
-keep class com.auramarker.translate.domain.model.** { *; }
-keep class com.auramarker.translate.data.local.entity.** { *; }

# ---- Data layer: 仅保留 JNI/反射必须的类 ----
-keep class com.auramarker.translate.data.local.ChatMessageDao_Impl { *; }
-keep class com.auramarker.translate.data.local.AppDatabase_Impl { *; }
