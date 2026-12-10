# Kotlinx Serialization: DTO мобильного API и Room-снимки.
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ru.ritg.assessmentritg.data.remote.**$$serializer { *; }
-keepclassmembers class ru.ritg.assessmentritg.data.remote.** {
    *** Companion;
}
-keepclasseswithmembers class ru.ritg.assessmentritg.data.remote.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Retrofit/OkHttp: интерфейсы создаются рефлексией.
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep interface ru.ritg.assessmentritg.data.remote.MobileApi { *; }

# Room генерирует реализации DAO в том же пакете.
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Предупреждения необязательных зависимостей OkHttp/Coil.
-dontwarn org.slf4j.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
