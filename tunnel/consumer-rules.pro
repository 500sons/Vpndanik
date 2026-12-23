# Нативный код ищет эти классы и методы по именам
-keep class org.amnezia.awg.GoBackend { *; }
-keep interface org.amnezia.awg.SocketProtector { *; }
-keepclassmembers class * implements org.amnezia.awg.SocketProtector { boolean protect(int); }
-dontwarn javax.annotation.**
