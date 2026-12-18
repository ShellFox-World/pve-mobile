# kotlinx.serialization : garder les serializers générés des modèles stockés
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class fr.shellfox.pvemobile.data.**$$serializer { *; }
-keepclassmembers class fr.shellfox.pvemobile.data.** { *** Companion; kotlinx.serialization.KSerializer serializer(...); }
-keep class fr.shellfox.pvemobile.data.ServerConfig { *; }
-keep enum fr.shellfox.pvemobile.data.AuthMode { *; }
# Tink (security-crypto)
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
# OkHttp
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
