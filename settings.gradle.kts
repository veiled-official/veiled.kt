pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("com.gradleup.nmcp.settings") version "1.6.2"
}

nmcpSettings {
    centralPortal {
        username = providers.environmentVariable("MAVEN_CENTRAL_USERNAME").orElse("").get()
        password = providers.environmentVariable("MAVEN_CENTRAL_PASSWORD").orElse("").get()
        publicationName = "Veiled Kotlin SDK"
    }
}

rootProject.name = "veiled-kt"
