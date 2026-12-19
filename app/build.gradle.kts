plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "com.redento"
    compileSdk = 37
    compileSdkMinor = 2
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "com.redento"
        minSdk = 26
        targetSdk = 37
        versionCode = 40
        versionName = "2.2.7"
        val target = providers.gradleProperty("targetAbi").orNull
            ?: if (providers.gradleProperty("arm64Only").orNull == "true") "arm64-v8a" else null
        val supportedAbis = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        require(target == null || target in supportedAbis) { "Arquitetura desconhecida: $target" }
        // The universal APK includes both Intel ABIs. Only compact builds select a single one.
        ndk { abiFilters.addAll(if (target == null) supportedAbis else setOf(target)) }
    }
    packaging { jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/*.so" } }
    buildFeatures { compose = true }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation(fileTree("libs") { include("*.jar") })
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("com.google.dagger:hilt-android:2.61")
    ksp("com.google.dagger:hilt-compiler:2.61")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.2")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")
    implementation("androidx.palette:palette:1.1.0")
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation("junit:junit:4.13.2")
}

val diagnosticBuildTools = android.buildToolsVersion
val diagnosticSigner = androidComponents.sdkComponents.sdkDirectory.map {
    it.file("build-tools/$diagnosticBuildTools/lib/apksigner.jar")
}
tasks.register<JavaExec>("diagnostico") {
    group = "verification"
    description = "Roda os testes e o Android Lint, compila o APK e verifica sua assinatura."
    dependsOn("testDebugUnitTest", "lintDebug", "assembleDebug")
    classpath(files(diagnosticSigner))
    mainClass.set("com.android.apksigner.ApkSignerTool")
    args("verify", "--verbose", "--print-certs",
        layout.buildDirectory.file("outputs/apk/debug/app-debug.apk").get().asFile.absolutePath)
}
