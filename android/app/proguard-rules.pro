# =====================================================================
# PoetrySprout (诗词萌芽) R8 / Proguard 保留规则
# =====================================================================

# 保留泛型签名、内部类与封闭方法（Gson TypeToken 还原 List<String> / List<List<String>> / List<Int> 必需）
-keepattributes Signature, InnerClasses, EnclosingMethod

# Gson TypeToken 规则
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Kotlin @Keep 注解支持
-keep class androidx.annotation.Keep
-keep @androidx.annotation.Keep class * { *; }
-keepclasseswithmembers class * {
    @androidx.annotation.Keep <fields>;
    @androidx.annotation.Keep <methods>;
}

# 显式保留所有 Gson 反射序列化 / 反序列化模型（含私有或 internal 成员）
-keep class cn.falimora.poetry.core.algorithm.AlgoConfig { *; }
-keep class cn.falimora.poetry.core.algorithm.PoetryScheduler$SnapshotV2Dto { *; }
-keep class cn.falimora.poetry.data.local.PresetCatalogPayload { *; }
-keep class cn.falimora.poetry.data.local.PresetPoem { *; }

# Room 实体、DAO、Database 与 TypeConverters
-keep class cn.falimora.poetry.data.local.** { *; }

# Kotlin 枚举 values() / valueOf() 保留（PoemStatus / ActiveSubPhase / ReviewRating / AssistMode 等）
-keepclassmembers enum cn.falimora.poetry.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# OkHttp / Okio 可选平台检测类抑制告警
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
