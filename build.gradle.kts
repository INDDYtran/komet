plugins {
    id("com.android.application") version "8.7.3" apply false
    // 2.3.21 statt 2.2.21: LiteRT-LM 0.20.0 ist mit Kotlin 2.4 gebaut, dessen
    // Metadaten liest erst dieser Compiler (bis 2.4). KSP ist seit 2.3.x von Kotlin entkoppelt.
    id("org.jetbrains.kotlin.android") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21" apply false
    id("com.google.devtools.ksp") version "2.3.7" apply false
}
