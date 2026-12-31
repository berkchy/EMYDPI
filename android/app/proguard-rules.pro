-keep class hev.htproxy.** { *; }
# JNI giriş noktaları (varsa) küçültmeden koru
-keepclasseswithmembernames class * {
    native <methods>;
}
