import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.testing.Test
import org.gradle.language.jvm.tasks.ProcessResources

plugins {
    alias(libs.plugins.shadow)
}

description = "Exact OpenAntiESP distribution for Paper 1.21.11 build 132"

dependencies {
    implementation(project(":core"))
    implementation(project(":paper-common"))
    implementation(project(":nms-1_21_11"))

    // Both dependencies are supplied by the server. PacketEvents is also a
    // hard dependency in plugin.yml, so it must never be shaded here.
    compileOnly(libs.paperApi12111)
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

tasks.named<ProcessResources>("processResources") {
    val resourceProperties = mapOf(
        "version" to project.version.toString(),
        "apiVersion" to "1.21.11",
        "minecraftVersion" to "1.21.11",
        "paperBuild" to "132",
        "minimumJava" to "21",
        "adapterId" to "paper-1_21_11",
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
    archiveBaseName.set("OpenAntiESP-paper-1.21.11-build132")
    archiveClassifier.set("")
    mergeServiceFiles()
    relocate("it.unimi.dsi.fastutil", "dev.openantiesp.internal.fastutil")
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
    manifest {
        attributes(
            "Implementation-Title" to "OpenAntiESP",
            "Implementation-Version" to project.version,
            "Paper-Minecraft-Version" to "1.21.11",
            "Paper-Build" to "132",
            "Build-Java-Release" to "21",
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
            "dev/openantiesp/nms/v1_21_11/NativeAdapter_1_21_11.class",
        )
        systemProperty(
            "openantiesp.forbiddenAdapter",
            "dev/openantiesp/nms/v26_2/NativeAdapter_26_2.class",
        )
        systemProperty("openantiesp.expectedApiVersion", "1.21.11")
        systemProperty("openantiesp.expectedAdapterClassMajor", "65")
        systemProperty("openantiesp.expectedPaperBuild", "132")
        systemProperty("openantiesp.expectedMinimumJava", "21")
        systemProperty("openantiesp.expectedAdapterId", "paper-1_21_11")
    }
}

tasks.named("assemble") {
    dependsOn(tasks.named("shadowJar"))
}
