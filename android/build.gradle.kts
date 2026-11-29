plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}

// Výstupy buildu mimo synchronizaci iCloudu (složky *.nosync se nesynchronizují).
// Jinak iCloud během buildu vytváří kopie "soubor 2.xml" a build padá.
allprojects {
    layout.buildDirectory.set(rootProject.file("build.nosync/${project.name}"))
}
