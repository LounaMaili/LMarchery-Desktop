import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
}

version = "0.2.0"
kotlin.jvmToolchain(21)

val coreRevision = file("gradle/lmarchery-core.ref").readText().trim()
subprojects {
    if (path.startsWith(":core:")) {
        version = coreRevision
        layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("shared/" + name))
        tasks.withType<Jar>().configureEach {
            manifest.attributes("Implementation-Version" to coreRevision)
        }
    }
}

allprojects {
    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }
    tasks.withType<Test>().configureEach { useJUnitPlatform() }
}

dependencies {
    implementation(project(":core:export"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

sourceSets.test {
    resources.srcDir("shared/lmarchery/core/export/src/test/resources")
}

compose.desktop {
    application {
        mainClass = "com.lmarchery.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Rpm, TargetFormat.Deb, TargetFormat.Msi)
            packageName = "LMarcheryDesktop"
            packageVersion = project.version.toString()
            modules("java.desktop", "java.logging", "jdk.localedata", "jdk.unsupported")
        }
    }
}

tasks.register<JavaExec>("writeDemoArchive") {
    description = "Génère les archives V4 et V8 synthétiques pour les recettes graphiques."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.lmarchery.desktop.DemoArchiveKt"
    args(listOf("d1-synthetique", "d2-recette", "d2c-archive-b", "v8-environnement").map {
        layout.buildDirectory.file("demo/$it.lmarchery.json").get().asFile.absolutePath
    })
}

// Resolve both CI platforms when refreshing verification metadata on either host.
val verificationWindowsRuntime by configurations.creating
val verificationLinuxRuntime by configurations.creating
listOf(verificationWindowsRuntime, verificationLinuxRuntime).forEach { configuration ->
    configuration.attributes {
        val runtimeAttributes = configurations.getByName("runtimeClasspath").attributes
        runtimeAttributes.keySet().forEach { key ->
            @Suppress("UNCHECKED_CAST")
            val typedKey = key as Attribute<Any>
            attribute(typedKey, checkNotNull(runtimeAttributes.getAttribute(typedKey)))
        }
    }
}
dependencies {
    verificationWindowsRuntime(compose.desktop.windows_x64)
    verificationLinuxRuntime(compose.desktop.linux_x64)
}
tasks.register("resolveDesktopDependencies") {
    description = "Résout les dépendances JVM et natives Linux/Windows pour la vérification SHA-256."
    doLast {
        allprojects.forEach { project ->
            project.configurations.filter { it.isCanBeResolved }.forEach { it.resolve() }
        }
    }
}

// Offscreen Compose tests isolate their native extraction and require no desktop session.
tasks.test {
    systemProperty("java.awt.headless", "true")
    systemProperty("skiko.data.path", layout.buildDirectory.dir("test-skiko").get().asFile.absolutePath)
}
