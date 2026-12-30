plugins {
    id("mapmaker.java-binary")
    id("mapmaker.packer-data")
    id("mapmaker.all-games")
}

repositories {
    mavenLocal()
    mavenCentral()
}

dependencies {
    implementation(project(":bin:config"))

    implementation(project(":modules:map-core"))
    implementation(project(":modules:map-runtime"))
    implementation(project(":modules:map-editor"))
    implementation(project(":games:obstacle-review"))

    implementation(libs.minestom)
    implementation(libs.polar)
    implementation(libs.bundles.adventure)
    implementation(libs.nats)

    implementation(libs.slf4j.jul)
    implementation(libs.logback)
    implementation(libs.bundles.otel) {
        exclude(group = "io.opentelemetry", module = "opentelemetry-exporter-sender-okhttp")
    }
    implementation(libs.bundles.prometheus)
}

application {
    mainClass = "net.hollowcube.mapmaker.map.MapMain"
}
