import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.serialization")
    kotlin("plugin.compose")
}

val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "sk.miband.navigator"
    compileSdk = 35
    defaultConfig {
        // MUSÍ sa zhodovať s "package" v vela/src/manifest.json (Xiaomi Wear SDK páruje appky podľa package name)
        applicationId = "sk.miband.navigator"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "MAPY_API_KEY", "\"${localProps.getProperty("MAPY_API_KEY", "")}\"")
        // Len ak SDK vracia prázdne connectedNodes: ID náramku (pozri docs/SPIKE.md)
        buildConfigField("String", "WEAR_NODE_ID", "\"${localProps.getProperty("WEAR_NODE_ID", "")}\"")
    }
    // Jeden keystore pre APK aj .rpk (Xiaomi páruje appky podľa package name + podpisu).
    // Cesta a heslá v local.properties: SIGN_STORE, SIGN_STORE_PASS, SIGN_ALIAS, SIGN_KEY_PASS.
    val signStore = localProps.getProperty("SIGN_STORE")?.let { rootProject.file(it) }?.takeIf { it.exists() }
    if (signStore != null) {
        signingConfigs.create("shared") {
            storeFile = signStore
            storePassword = localProps.getProperty("SIGN_STORE_PASS")
            keyAlias = localProps.getProperty("SIGN_ALIAS")
            keyPassword = localProps.getProperty("SIGN_KEY_PASS")
        }
        buildTypes["debug"].signingConfig = signingConfigs["shared"]
        buildTypes["release"].signingConfig = signingConfigs["shared"]
    }
    buildFeatures { buildConfig = true; compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }

    // Reálna implementácia Xiaomi Wear SDK sa kompiluje len ak je .aar v app/libs/
    // (inak beží aplikácia so simulovaným náramkom LoopbackWearSdk).
    val hasXiaomiSdk = file("libs").listFiles()?.any { it.extension == "aar" } == true
    sourceSets["main"].java.srcDirs(if (hasXiaomiSdk) listOf("src/xiaomi/java") else emptyList<String>())
    defaultConfig.buildConfigField("boolean", "HAS_XIAOMI_SDK", hasXiaomiSdk.toString())
}

dependencies {
    implementation(project(":core"))

    // Xiaomi Wear Third-Party App SDK – .aar z Xiaomi developer portálu (názov súboru podľa stiahnutej verzie)
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.work:work-runtime-ktx:2.10.0")          // prefetch dlaždíc
    implementation("androidx.datastore:datastore-preferences:1.1.1")   // nastavenia
    implementation("androidx.room:room-ktx:2.6.1")                     // uložené trasy (v1.0)

    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Mapa v telefóne (plánovanie): MapLibre s raster zdrojom Mapy.com dlaždíc
    implementation("org.maplibre.gl:android-sdk:11.7.1")
}
