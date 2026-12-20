plugins {
    // 12.2.0 beta 89: AGP 9.4 (needed by Compose 1.14 / material3 1.6.0-alpha03), Kotlin is built into AGP 9, so there is no kotlin.android plugin
    id("com.android.application") version "9.4.1" apply false
    // the Compose compiler plugin also sets the Kotlin version that AGP's built-in Kotlin uses
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
