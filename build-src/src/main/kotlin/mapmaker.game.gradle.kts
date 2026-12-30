plugins {
    id("mapmaker.java-library")
    id("mapmaker.errorprone")
    alias(libs.plugins.javafmt)
}

val devServerClasspath = configurations.dependencyScope("devServer")
val devServerRuntime = configurations.resolvable("devServerRuntime") {
    extendsFrom(devServerClasspath.get())
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
    }
}

dependencies {
    devServerClasspath(project(":bin:development"))

    api(project(":modules:map-runtime"))

    implementation(libs.minestom)
    implementation(libs.bundles.adventure)

    testImplementation(project(":modules:test"))
    testImplementation(project(":modules:map-test"))
}

tasks.withType<Test>().configureEach {
    // As MapServerInitializer sets it, worlds share nodes like EventUtil.READ_ONLY_NODE
    systemProperty("minestom.event.multiple-parents", "true")
}

tasks.register<JavaExec>("devServer") {
    group = "application"
    description = "Runs the dev server with players joining this game's map"

    classpath = devServerRuntime.get()
    mainClass = "net.hollowcube.mapmaker.dev.DevMain"
    workingDir = isolated.rootProject.projectDirectory.asFile
    standardInput = System.`in`

    val dotenv = isolated.rootProject.projectDirectory.file(".env")
    providers.fileContents(dotenv).asText.orNull?.lineSequence()
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() && !it.startsWith("#") && "=" in it }
        ?.forEach { environment(it.substringBefore("=").trim(), it.substringAfter("=").trim().removeSurrounding("\"")) }

    environment("MAPMAKER_DEV_GAME", project.name)
    environment("MAPMAKER_DEV_GAME_DIR", layout.projectDirectory.asFile.absolutePath)
}
