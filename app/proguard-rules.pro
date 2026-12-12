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

# JNA looks up its own classes, fields and callbacks by name from native code (Lazysodium rides on it).
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# Lazysodium's libsodium bindings are JNA interface/structure classes reached by reflection.
-keep class com.goterl.lazysodium.** { *; }
-keepclassmembers class com.goterl.lazysodium.** { *; }
-dontwarn com.goterl.lazysodium.**

# The Cast framework reads its options provider by the name in the manifest.
-keep class it.micheledg.materialious.app.CastOptionsProvider { *; }
