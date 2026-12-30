plugins {
    java
}

dependencies {
    // Isolated projects cannot enumerate the children of :games, so this mirrors the directory
    // scan settings.gradle.kts includes them with.
    isolated.rootProject.projectDirectory.dir("games").asFile
        .listFiles { dir -> dir.resolve("build.gradle.kts").isFile }
        ?.sorted()
        ?.forEach { runtimeOnly(project(":games:${it.name}")) }
}
