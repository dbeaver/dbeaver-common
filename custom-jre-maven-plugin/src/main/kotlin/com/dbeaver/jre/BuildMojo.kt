package com.dbeaver.jre

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.apache.maven.plugin.AbstractMojo
import org.apache.maven.plugin.MojoExecutionException
import org.apache.maven.plugin.logging.Log
import org.apache.maven.plugins.annotations.Mojo
import org.apache.maven.plugins.annotations.Parameter
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.time.TimeSource

/** Assembles desktop runtime archives for selected targets when customJre.build is enabled. */
@Mojo(name = "build", threadSafe = true)
class BuildMojo : AbstractMojo() {
    @field:Parameter(property = "customJre.build", defaultValue = "false")
    private var build = false

    @field:Parameter(property = "customJre.javaVersion")
    private var javaVersion: Int? = null

    @field:Parameter(property = "customJre.os")
    private var os: String? = null

    @field:Parameter(property = "customJre.arch")
    private var arch: String? = null

    @field:Parameter(property = "customJre.downloads", defaultValue = "2")
    private var downloads = 2

    @field:Parameter(property = "customJre.cpu")
    private var cpu: Int? = null

    @field:Parameter(property = "customJre.io", defaultValue = "2")
    private var io = 2

    @field:Parameter(property = "customJre.links", defaultValue = "2")
    private var links = 2

    @field:Parameter(defaultValue = "\${project.build.directory}", readonly = true)
    private lateinit var directory: File

    @field:Parameter(property = "customJre.outputDirectory", defaultValue = "\${project.build.directory}/jre")
    private lateinit var outputDirectory: File

    override fun execute() {
        if (!build) {
            log.info("Skipping runtime generation (enable with -DcustomJre.build=true)")
            return
        }
        try {
            val plan = Catalog.load().plan(javaVersion, os, arch)
            val builder = RuntimeBuilder(
                directory.toPath(), outputDirectory.toPath(), log,
                Limits(downloads, cpu ?: Runtime.getRuntime().availableProcessors(), io, links)
            )
            runBlocking(Dispatchers.IO) { builder.build(plan) }
        } catch (e: IllegalArgumentException) {
            throw MojoExecutionException("Invalid runtime configuration: ${e.message}", e)
        } catch (e: IOException) {
            throw MojoExecutionException("Runtime I/O failed: ${e.message}", e)
        } catch (e: IllegalStateException) {
            throw MojoExecutionException("Runtime build failed: ${e.message}", e)
        }
    }
}

private data class Limits(val downloads: Int, val cpu: Int, val io: Int, val links: Int)

private class RuntimeBuilder(
    private val directory: Path,
    private val output: Path,
    private val log: Log,
    limits: Limits
) {
    private val network = Semaphore(limits.downloads)
    private val processors = Semaphore(limits.cpu)
    private val disk = Semaphore(limits.io)
    private val linkers = Semaphore(limits.links)
    private val work = directory.resolve("runtime-work")

    suspend fun build(plan: BuildPlan) {
        val jobs = (listOf(plan.host) + plan.targets).distinct().associateWith { Job(it) }
        val host = jobs.getValue(plan.host)
        Files.createDirectories(output)
        val cache = Files.createDirectories(directory.resolve("downloads"))
        try {
            JdkDownloads(cache, network, processors, disk, log).use { source ->
                // No other transfer, even during retries, until the native download completes.
                host.download(source)
                coroutineScope {
                    val native = async { host.prepare(source) }
                    plan.targets.map { target ->
                        async {
                            val job = jobs.getValue(target)
                            if (job !== host) {
                                job.download(source)
                                job.prepare(source)
                            }
                            native.await()
                            job.assemble(host.home.resolve(if (plan.host.windows) "bin/jlink.exe" else "bin/jlink"))
                        }
                    }.awaitAll()
                }
            }
            // Only publish complete archives after every requested target has succeeded.
            for (jdk in plan.targets) {
                retryLockedFile { Files.move(jobs.getValue(jdk).archive, output.resolve(jdk.archiveName), REPLACE_EXISTING) }
            }
        } finally {
            log.info("Runtime build summary (milliseconds):")
            for (job in jobs.values) log.info(job.summary())
        }
    }

    private inner class Job(val jdk: Jdk) {
        val root = work.resolve("${jdk.major}-${jdk.target}")
        val archive = root.resolve(jdk.archiveName)
        private val unpacked = root.resolve("jdk")
        val home = if (jdk.mac) unpacked.resolve("Contents/Home") else unpacked
        private val image = root.resolve("image")
        private val stage = root.resolve("stage")
        private val timings = linkedMapOf<String, Long>()
        private var status = "pending"
        private var start = TimeSource.Monotonic.markNow()
        private var elapsed = 0L

        fun summary() = "${jdk.target}: $timings total=$elapsed $status"

        private suspend fun step(name: String, action: suspend () -> Unit) {
            status = "interrupted at $name"
            val clock = TimeSource.Monotonic.markNow()
            try {
                action()
            } finally {
                timings[name] = clock.elapsedNow().inWholeMilliseconds
                elapsed = start.elapsedNow().inWholeMilliseconds
            }
        }

        suspend fun download(source: JdkDownloads) {
            start = TimeSource.Monotonic.markNow()
            log.info("${jdk.target}: ${jdk.distribution.vendor} ${jdk.distribution.distributionVersion}")
            step("download") { source.fetch(jdk.artifact) }
        }

        suspend fun prepare(source: JdkDownloads) {
            step("verify") { source.verify(jdk.artifact) }
            step("extract") {
                retryLockedFile {
                    disk.withPermit {
                        runInterruptible {
                            clearDirectory(root)
                            extractJdk(source.path(jdk.artifact), unpacked)
                            check(Files.isDirectory(home.resolve("jmods"))) { "Missing JMODs in $home" }
                        }
                    }
                }
            }
            status = "toolchain ready"
        }

        suspend fun assemble(jlink: Path) {
            step("link") {
                linkers.withPermit {
                    processors.withPermit { link(jlink, jdk, home, image) }
                }
            }
            step("stage") {
                retryLockedFile {
                    disk.withPermit { runInterruptible { stageImage(jdk, unpacked, image, stage) } }
                }
            }
            step("zip") {
                retryLockedFile {
                    processors.withPermit {
                        disk.withPermit { runInterruptible { zipImage(stage, archive) } }
                    }
                }
            }
            status = "OK"
        }
    }
}
