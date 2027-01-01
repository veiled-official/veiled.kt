import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.3.20"
    `maven-publish`
    signing
}

group = "lol.veiled"
version = "1.0.0"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test-junit5"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
    withSourcesJar()
    withJavadocJar()
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        allWarningsAsErrors.set(true)
        freeCompilerArgs.addAll(
            "-Xjsr305=strict",
        )
    }
}

sourceSets {
    create("examples") {
        kotlin.srcDir("examples/reference-bot")
        compileClasspath += sourceSets["main"].output + configurations["compileClasspath"]
        runtimeClasspath += output + compileClasspath
    }
}

tasks.named("check") {
    dependsOn(tasks.named("compileExamplesKotlin"))
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}

tasks.jar {
    from("LICENSE") {
        into("META-INF")
    }
}

tasks.named<Jar>("javadocJar") {
    from("README.md")
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            groupId = "lol.veiled"
            artifactId = "veiled-kt"
            version = project.version.toString()

            pom {
                name.set("Veiled Kotlin SDK")
                description.set("Zero-dependency Kotlin 2.3 / JDK 21 SDK for the Veiled Bot API v10, Raw Gateway v10 (zlib-stream), Ed25519 interaction verification, and Kord compatibility.")
                url.set("https://github.com/veiled-official/veiled.kt")

                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/licenses/MIT")
                    }
                }

                developers {
                    developer {
                        id.set("veiled-official")
                        name.set("Veiled Contributors")
                        url.set("https://veiled.lol")
                    }
                }

                scm {
                    connection.set("scm:git:https://github.com/veiled-official/veiled.kt.git")
                    developerConnection.set("scm:git:ssh://git@github.com:veiled-official/veiled.kt.git")
                    url.set("https://github.com/veiled-official/veiled.kt")
                }
            }
        }
    }
}

val signingKey = providers.environmentVariable("MAVEN_GPG_PRIVATE_KEY").orNull
if (!signingKey.isNullOrBlank()) {
    signing {
        useInMemoryPgpKeys(signingKey, providers.environmentVariable("MAVEN_GPG_PASSPHRASE").orNull)
        sign(publishing.publications["maven"])
    }
}
