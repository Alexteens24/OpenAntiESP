pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://repo.papermc.io/repository/maven-public/") {
            name = "Paper"
        }
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/") {
            name = "Paper"
        }
        maven("https://repo.codemc.io/repository/maven-releases/") {
            name = "CodeMC"
        }
    }
}

rootProject.name = "OpenAntiESP"

include(
    "core",
    "paper-common",
    "paper-common-26_2",
    "nms-1_21_11",
    "nms-26_2",
    "packet-fixtures",
    "benchmarks",
    "distribution-1_21_11",
    "distribution-26_2",
)
