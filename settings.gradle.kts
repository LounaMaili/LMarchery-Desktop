pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "LMarchery-Desktop"

val shared = rootDir.resolve("shared/lmarchery")
val expected = rootDir.resolve("gradle/lmarchery-core.ref").readText().trim()
require(expected.matches(Regex("[0-9a-f]{40}"))) { "La référence du cœur doit être un SHA complet." }
require(shared.resolve(".git").exists()) {
    "Initialisez le sous-module LMarchery avec git submodule update --init."
}

fun readGit(vararg args: String): String {
    val process = ProcessBuilder(listOf("git", "-C", shared.absolutePath) + args)
        .redirectErrorStream(true)
        .apply { environment()["GIT_OPTIONAL_LOCKS"] = "0" }
        .start()
    val result = process.inputStream.bufferedReader().use { it.readText().trim() }
    check(process.waitFor() == 0) { "Le cœur LMarchery n’est pas vérifiable : " + result }
    return result
}

check(readGit("rev-parse", "HEAD") == expected) {
    "Révision du cœur LMarchery inattendue. Utilisez git submodule update --init."
}
check(readGit("status", "--porcelain", "--untracked-files=all", "--", "core/model", "core/scoring", "core/export").isEmpty()) {
    "Les sources JVM épinglées ont des modifications locales."
}

include(":core")
project(":core").projectDir = rootDir.resolve("gradle")
for (module in listOf("model", "scoring", "export")) {
    val path = ":core:" + module
    include(path)
    project(path).projectDir = shared.resolve("core/" + module)
}
