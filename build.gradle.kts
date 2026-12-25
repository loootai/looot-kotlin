import com.vanniktech.maven.publish.SonatypeHost
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.0.21"
    id("com.vanniktech.maven.publish") version "0.30.0"
}

group = "ai.looot"
version = "0.1.0"

repositories {
    mavenCentral()
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // Refuse JDK APIs newer than 17 even when the build runs on a newer JDK.
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

tasks.test {
    useJUnitPlatform()
}

mavenPublishing {
    // Uploads stop at "validated"; publish by hand on central.sonatype.com.
    publishToMavenCentral(SonatypeHost.CENTRAL_PORTAL, automaticRelease = false)
    if (providers.gradleProperty("signingInMemoryKey").isPresent) {
        signAllPublications()
    }

    coordinates("ai.looot", "looot-kotlin", version.toString())

    pom {
        name.set("looot-kotlin")
        description.set("Kotlin client for the looot API: one token for data providers, runs with fallback, typed errors.")
        inceptionYear.set("2026")
        url.set("https://github.com/loootai/looot-kotlin")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/licenses/MIT")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("looot")
                name.set("looot")
                url.set("https://looot.ai")
            }
        }
        scm {
            url.set("https://github.com/loootai/looot-kotlin")
            connection.set("scm:git:https://github.com/loootai/looot-kotlin.git")
            developerConnection.set("scm:git:https://github.com/loootai/looot-kotlin.git")
        }
    }
}
