plugins {
    id("mapmaker.java-library")
    id("mapmaker.errorprone")
    alias(libs.plugins.javafmt)
}

dependencies {
    api(project(":modules:map-runtime"))

    implementation(libs.minestom)
    implementation(libs.bundles.adventure)
    implementation(libs.included.schem)
    implementation(libs.zstd)

    testImplementation(project(":modules:test"))
}
