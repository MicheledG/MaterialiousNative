# kotlinx.serialization: keep the generated serializers of @Serializable classes.
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations
-keep,includedescriptorclasses class it.micheledg.materialious.**$$serializer { *; }
-keepclassmembers class it.micheledg.materialious.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

# BouncyCastle is reached by name through its provider.
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# OkHttp optional TLS providers and annotations.
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.jsse.**
-dontwarn javax.annotation.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
