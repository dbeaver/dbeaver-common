package com.dbeaver.jre

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val WINDOWS = "windows"
private const val MACOS = "macosx"
private const val X64 = "x86_64"
private const val ARM64 = "aarch64"

@Serializable
internal data class Catalog(val current: Int, val releases: Map<Int, Release>) {
    companion object {
        fun load(): Catalog {
            val resource = checkNotNull(Catalog::class.java.getResource("/jdk-releases.json"))
            return Json.decodeFromString(resource.readText())
        }
    }

    fun plan(version: Int?, os: String?, arch: String?): BuildPlan {
        val major = version ?: current
        val release = requireNotNull(releases[major]) { "No Java $major release in the catalog" }
        val targets = release.distributions.flatMap { distribution ->
            require(distribution.javaVersion.substringBefore('.') == major.toString())
            require(distribution.vm in setOf("hotspot", "openj9"))
            distribution.artifacts.map { Jdk(major, distribution, it) }
        }
        require(targets.distinctBy { it.target }.size == targets.size) { "Duplicate Java $major target" }
        val host = targets.singleOrNull { it.target == hostTarget() }
            ?: error("No Java $major jlink for host ${hostTarget()}")
        val systems = os?.split(',')?.map(String::trim) ?: targets.map { it.artifact.os }.distinct()
        val architectures = arch?.split(',')?.map(String::trim)
        val selected = targets.filter {
            it.artifact.os in systems && (architectures == null || it.artifact.arch in architectures)
        }
        for (system in systems) {
            val matches = selected.filter { it.artifact.os == system }
            require(matches.isNotEmpty()) { "Unsupported Java $major target OS: $system (arch=$arch)" }
            for (cpu in architectures.orEmpty()) {
                require(matches.any { it.artifact.arch == cpu }) { "Unsupported Java $major target: $system-$cpu" }
            }
        }
        return BuildPlan(host, selected)
    }
}

@Serializable
internal data class Release(val distributions: List<Distribution>)

@Serializable
internal data class Distribution(
    val vendor: String,
    val vm: String,
    val javaVersion: String,
    val distributionVersion: String,
    val artifacts: List<Artifact>
)

@Serializable
internal data class Artifact(val os: String, val arch: String, val url: String, val sha256: String) {
    init {
        require(os in setOf("linux", MACOS, WINDOWS) && arch in setOf(X64, ARM64))
        require(url.startsWith("https://") && (url.endsWith(".zip") || url.endsWith(".tar.gz")))
        require(sha256.matches(Regex("[a-f0-9]{64}"))) { "Invalid SHA-256 for $url" }
    }
}

internal data class BuildPlan(val host: Jdk, val targets: List<Jdk>)

internal data class Jdk(val major: Int, val distribution: Distribution, val artifact: Artifact) {
    val target = "${artifact.os}-${artifact.arch}"
    val archiveName = "jre-$major-$target-${JreFlavor.DESKTOP.name.lowercase()}.zip"
    val windows = artifact.os == WINDOWS
    val mac = artifact.os == MACOS
}

private fun hostTarget(): String {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    val system = when {
        os.startsWith(WINDOWS) -> WINDOWS
        os.startsWith("mac") -> MACOS
        else -> os
    }
    val cpu = when (arch) {
        "amd64" -> X64
        "arm64" -> ARM64
        else -> arch
    }
    return "$system-$cpu"
}
