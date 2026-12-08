import java.time.Duration

plugins {
    `java-library`
}

repositories {
    // This code is duplicated in the java-binary configuration, should make any changes there also.
    val centralLibs = listOf(libs.minestom, libs.polar, libs.posthog, libs.adventure.api, libs.luau.core)
        .mapNotNull { it.get().version }
    if (centralLibs.any { it == "dev" }) {
        mavenLocal {
            content {
                includeGroup("net.minestom")
                includeGroup("dev.hollowcube")
                includeGroup("net.kyori")
            }
        }
    }
    if (centralLibs.any { it.endsWith("-SNAPSHOT") || it.matches(Regex("^.+-(\\d{8})\\.(\\d{6})-(\\d+)\$")) }) {
        maven(url = "https://central.sonatype.com/repository/maven-snapshots/") {
            content {
                includeGroup("net.minestom")
                includeGroup("dev.hollowcube")
                includeGroup("net.kyori")
            }
        }
    }

    mavenCentral()
}

dependencies {
    implementation(libs.autoservice.annotations)
    annotationProcessor(libs.autoservice)

    implementation(libs.annotations)
    implementation(libs.slf4j)

    testImplementation(libs.junit.api)
    testImplementation(libs.junit.params)
    testImplementation(libs.junit.engine)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
        vendor = JvmVendorSpec.matching("GraalVM")
        nativeImageCapable = true
    }
}

tasks.withType<Test> {
    useJUnitPlatform()

    systemProperty("minestom.inside-test", "true")

    jvmArgs("--sun-misc-unsafe-memory-access=allow")

    // A test that blocks (a dead socket, a missed latch) fails instead of stalling the run. The
    // thread mode is what makes the timeout fire on a test stuck in uninterruptible I/O.
    systemProperty("junit.jupiter.execution.timeout.default", "30s")
    systemProperty("junit.jupiter.execution.timeout.thread.mode.default", "SEPARATE_THREAD")
    timeout = Duration.ofMinutes(5)
}
