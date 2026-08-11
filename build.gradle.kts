import io.papermc.paperweight.userdev.PaperweightUserExtension
import io.papermc.paperweight.userdev.ReobfArtifactConfiguration
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    base
    alias(libs.plugins.paperweight.userdev) apply false
    alias(libs.plugins.shadow) apply false
}

group = "dev.openantiesp"
version = providers.gradleProperty("pluginVersion").get()

val buildJava = libs.versions.java.get().toInt()
val baselineJavaRelease = 21
val junitBom = libs.junit.bom
val junitJupiter = libs.junit.jupiter
val junitPlatformLauncher = libs.junit.platform.launcher
val fastutil = libs.fastutil
val paperApi12111 = libs.paperApi12111
val paperApi262 = libs.paperApi262
val packetEventsSpigot = libs.packeteventsSpigot
val paperDevBundle12111 = libs.paperDevBundle12111
val paperDevBundle262 = libs.paperDevBundle262
val jmhCore = libs.jmh.core
val jmhGenerator = libs.jmh.generator.annprocess

subprojects {
    group = rootProject.group
    version = rootProject.version

    pluginManager.apply("java-library")

    extensions.configure<JavaPluginExtension> {
        // Gradle and javac always run on JDK 25. Most modules still emit Java 21
        // bytecode so the 1.21.11 artifact does not accidentally inherit Java 25
        // class files from build tooling.
        toolchain.languageVersion.set(JavaLanguageVersion.of(buildJava))
        withSourcesJar()
    }

    dependencies {
        add("testImplementation", platform(junitBom))
        add("testImplementation", junitJupiter)
        add("testRuntimeOnly", junitPlatformLauncher)
    }

    tasks.withType<JavaCompile>().configureEach {
        options.release.set(baselineJavaRelease)
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all", "-parameters"))
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }

    tasks.withType<AbstractArchiveTask>().configureEach {
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

    dependencyLocking {
        lockAllConfigurations()
    }
}

project(":core") {
    dependencies {
        add("implementation", fastutil)
    }
}

project(":paper-common") {
    dependencies {
        add("api", project(":core"))
        add("compileOnly", paperApi12111)
        add("compileOnly", packetEventsSpigot)
        add("testCompileOnly", paperApi12111)
        add("testCompileOnly", packetEventsSpigot)
        add("testRuntimeOnly", paperApi12111)
        add("testRuntimeOnly", packetEventsSpigot)
    }
}

// Compile the exact same common sources against the 26.2 API and package this
// variant in the 26.2 distribution. A single 1.21.11-compiled common jar can
// otherwise pass source compilation yet retain obsolete method descriptors at
// runtime on 26.2.
project(":paper-common-26_2") {
    extensions.getByType<SourceSetContainer>().named("main") {
        java.srcDir(rootProject.file("paper-common/src/main/java"))
        resources.srcDir(rootProject.file("paper-common/src/main/resources"))
    }
    dependencies {
        add("api", project(":core"))
        add("compileOnly", paperApi262)
        add("compileOnly", packetEventsSpigot)
    }
    tasks.withType<JavaCompile>().configureEach {
        options.release.set(buildJava)
    }
}

fun Project.configureNativeAdapter(
    devBundle: Provider<MinimalExternalModuleDependency>,
    release: Int,
    commonProject: String,
) {
    pluginManager.apply("io.papermc.paperweight.userdev")

    extensions.configure<PaperweightUserExtension> {
        // Paper's Mojang-mapped runtime consumes these classes directly. Do not
        // create or publish a Spigot-reobfuscated adapter artifact.
        reobfArtifactConfiguration.set(ReobfArtifactConfiguration.MOJANG_PRODUCTION)
    }

    dependencies {
        add("implementation", project(commonProject))
        add("paperweightDevelopmentBundle", devBundle)
    }

    tasks.withType<JavaCompile>().configureEach {
        options.release.set(release)
    }
}

project(":nms-1_21_11") {
    configureNativeAdapter(paperDevBundle12111, baselineJavaRelease, ":paper-common")
}

project(":nms-26_2") {
    configureNativeAdapter(paperDevBundle262, buildJava, ":paper-common-26_2")
}

project(":packet-fixtures") {
    pluginManager.apply("java-test-fixtures")

    dependencies {
        add("api", project(":core"))
        add("compileOnly", paperApi12111)
        add("compileOnly", packetEventsSpigot)
        add("testImplementation", project(":paper-common"))
    }
}

project(":benchmarks") {
    dependencies {
        add("implementation", project(":core"))
        add("implementation", jmhCore)
        add("annotationProcessor", jmhGenerator)
    }

    val mainSourceSet = extensions.getByType<SourceSetContainer>().named("main")
    tasks.register<JavaExec>("jmh") {
        group = "benchmark"
        description = "Runs the OpenAntiESP JMH benchmark suite."
        classpath(mainSourceSet.map { it.runtimeClasspath })
        mainClass.set("org.openjdk.jmh.Main")
    }
}

tasks.register("distributions") {
    group = "build"
    description = "Builds both exact, independently audited Paper distribution jars."
    dependsOn(
        ":distribution-1_21_11:shadowJar",
        ":distribution-26_2:shadowJar",
    )
}

tasks.named("assemble") {
    dependsOn("distributions")
}

tasks.named("check") {
    dependsOn(
        ":core:test",
        ":paper-common:test",
        ":paper-common-26_2:compileJava",
        ":packet-fixtures:test",
        ":distribution-1_21_11:test",
        ":distribution-26_2:test",
    )
}
