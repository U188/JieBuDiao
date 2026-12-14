plugins {
    // AGP stays on 8.7.x: 8.5.x is rejected by the Compose 1.9 / lifecycle 2.9 AAR metadata, and 8.6.x brings nothing but a
    // lintVital failure on the bundled org.json. Chaquopy 15.0.x (documented up to AGP 8.5) builds fine on 8.7.x and is
    // the last Chaquopy with minSdk 21 (Android 5.0).
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.4.10" apply false
    id("org.jetbrains.kotlin.jvm") version "2.4.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10" apply false
    // Embedded CPython for TVBox Python sites; normal :app builds include it unless -Pidj.python=false.
    id("com.chaquo.python") version "15.0.1" apply false
}
