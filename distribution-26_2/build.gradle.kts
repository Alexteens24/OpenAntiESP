import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    alias(libs.plugins.shadow)
}

description = "Exact OpenAntiESP distribution for Paper 26.2 build 84"

dependencies {
    implementation(project(":core"))
    implementation(project(":paper-common-26_2"))
    implementation(project(":nms-26_2"))

    // Both dependencies are supplied by the server. PacketEvents is also a
    // hard dependency in plugin.yml, so it must never be shaded here.
    compileOnly(libs.paperApi262)
    compileOnly(libs.packeteventsSpigot)
}

sourceSets {
    main {
        resources.srcDir(rootProject.file("distribution/src/main/resources"))
    }
    test {
        java.srcDir(rootProject.file("distribution/src/test/java"))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
}

tasks.named<ProcessResources>("processResources") {
    val resourceProperties = mapOf(
        "version" to project.version.toString(),
        "apiVersion" to "26.2",
        "minecraftVersion" to "26.2",
        "paperBuild" to "84",
        "minimumJava" to "25",
        "adapterId" to "paper-26_2",
    )
    inputs.properties(resourceProperties)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand(resourceProperties)
    }
    filesMatching("META-INF/openantiesp/runtime.properties") {
        expand(resourceProperties)
    }
}

tasks.named<Jar>("jar") {
    enabled = false
}

tasks.shadowJar {
    archiveBaseName.set("OpenAntiESP-paper-26.2-build84")
    archiveClassifier.set("")
    mergeServiceFiles()
    relocate("it.unimi.dsi.fastutil", "dev.openantiesp.internal.fastutil")
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
    manifest {
        attributes(
            "Implementation-Title" to "OpenAntiESP",
            "Implementation-Version" to project.version,
            "Paper-Minecraft-Version" to "26.2",
            "Paper-Build" to "84",
            "Build-Java-Release" to "25",
            "paperweight-mappings-namespace" to "mojang",
        )
    }
}

tasks.named<Test>("test") {
    dependsOn(tasks.shadowJar)
    inputs.file(tasks.shadowJar.flatMap { it.archiveFile })
    doFirst {
        systemProperty(
            "openantiesp.shadedJar",
            tasks.shadowJar.get().archiveFile.get().asFile.absolutePath,
        )
        systemProperty(
            "openantiesp.expectedAdapter",
            "dev/openantiesp/nms/v26_2/NativeAdapter_26_2.class",
        )
        systemProperty(
            "openantiesp.forbiddenAdapter",
            "dev/openantiesp/nms/v1_21_11/NativeAdapter_1_21_11.class",
        )
        systemProperty("openantiesp.expectedApiVersion", "26.2")
        systemProperty("openantiesp.expectedAdapterClassMajor", "69")
        systemProperty("openantiesp.expectedPaperBuild", "84")
        systemProperty("openantiesp.expectedMinimumJava", "25")
        systemProperty("openantiesp.expectedAdapterId", "paper-26_2")
    }
}

tasks.named("assemble") {
    dependsOn(tasks.named("shadowJar"))
}
