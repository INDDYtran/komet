# Release läuft mit R8 (isMinifyEnabled = true). Alles, was per JNI, Reflection oder
# aus generiertem Code angesprochen wird, muss erhalten bleiben – sonst startet die App
# und stirbt beim ersten Modellaufruf.

# LiteRT-LM: die Kotlin-Klassen werden von der nativen liblitertlm_jni.so über
# Signaturen gesucht. Umbenennen ist hier tödlich.
-keep class com.google.ai.edge.litertlm.** { *; }
-keepclassmembers class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**

# MediaPipe/TFLite-Reste, die als transitive Abhängigkeit mitkommen.
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**

# Room: Entities, DAOs und die generierten Implementierungen werden über Namen und
# generische Signaturen instanziiert.
-keep class de.komet.chat.data.** { *; }
-keepclassmembers class de.komet.chat.data.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.paging.**

# Kotlin-Reflection (u. a. von Room und Coroutines genutzt).
-keepclassmembers class kotlin.Metadata { public <methods>; }
-dontwarn kotlinx.coroutines.**

# OkHttp warnt ohne diesen Block über optionale Konsolen-/BouncyCastle-Pfade.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
