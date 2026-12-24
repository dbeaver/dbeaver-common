package com.dbeaver.jre

import kotlinx.coroutines.runInterruptible
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.UnixStat
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlin.io.path.invariantSeparatorsPathString

internal enum class JreFlavor { DESKTOP, CLI, SERVER }

private fun desktopModules(jdk: Jdk) = buildList {
    addAll(listOf(
        "java.compiler", "java.desktop", "java.logging", "java.management", "java.management.rmi",
        "java.naming", "java.net.http", "java.prefs", "java.rmi", "java.scripting", "java.security.jgss",
        "java.security.sasl", "java.sql", "java.sql.rowset", "java.xml", "jdk.accessibility", "jdk.charsets",
        "jdk.crypto.cryptoki", "jdk.crypto.ec", "jdk.dynalink", "jdk.httpserver", "jdk.jcmd", "jdk.jfr",
        "jdk.localedata", "jdk.management", "jdk.naming.dns", "jdk.naming.rmi", "jdk.net",
        "jdk.security.auth", "jdk.security.jgss", "jdk.unsupported", "jdk.xml.dom"
    ))
    if (jdk.distribution.vm == "openj9") {
        add("openj9.sharedclasses")
        add("openjceplus")
    }
    if (jdk.windows) add("jdk.crypto.mscapi")
}

internal suspend fun link(jlink: Path, jdk: Jdk, home: Path, image: Path) {
    val process = ProcessBuilder(
        jlink.toString(), "--no-header-files", "--no-man-pages", "--strip-debug",
        // Leave compression to the product installer. Keep formatting data for all locales.
        "--compress=zip-0",
        "--exclude-resources=glob:/jdk.localedata/**/TimeZoneNames_*.class,glob:/jdk.localedata/**/CurrencyNames_*.class",
        "--module-path", home.resolve("jmods").toString(),
        "--add-modules", desktopModules(jdk).joinToString(","),
        "--output", image.toString()
    ).inheritIO().start()
    try {
        val code = runInterruptible { process.waitFor() }
        check(code == 0) { "jlink failed for ${jdk.target} (exit $code)" }
    } finally {
        if (process.isAlive) {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly().waitFor()
        }
    }
}

internal fun clearDirectory(path: Path) {
    if (Files.exists(path)) {
        Files.walk(path).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
    }
    Files.createDirectories(path)
}

internal fun extractJdk(archive: Path, root: Path) {
    fun destination(name: String): Path {
        val relative = name.substringAfter('/', "")
        val result = root.resolve(relative).normalize()
        require(result.startsWith(root) && result != root) { "Invalid JDK entry: $name" }
        return result
    }

    fun unpack(input: InputStream, name: String, executable: Boolean) {
        val file = destination(name)
        Files.createDirectories(file.parent)
        Files.copy(input, file)
        if (executable) file.toFile().setExecutable(true, false)
    }

    Files.newInputStream(archive).buffered().use { input ->
        if (archive.toString().endsWith(".zip")) {
            ZipInputStream(input).use { zip -> readZip(zip, ::unpack) }
        } else {
            TarArchiveInputStream(GZIPInputStream(input)).use { tar -> readTar(tar, root, ::destination, ::unpack) }
        }
    }
}

private fun readZip(zip: ZipInputStream, unpack: (InputStream, String, Boolean) -> Unit) {
    while (true) {
        val entry = zip.nextEntry ?: break
        if (!entry.isDirectory) unpack(zip, entry.name, false)
    }
}

private fun readTar(
    tar: TarArchiveInputStream,
    root: Path,
    destination: (String) -> Path,
    unpack: (InputStream, String, Boolean) -> Unit
) {
    // Materialize links after extraction so archive entries never write through a link.
    val links = mutableMapOf<Path, Path>()
    while (true) {
        val entry = tar.nextEntry ?: break
        when {
            entry.isSymbolicLink -> {
                val file = destination(entry.name)
                val source = file.parent.resolve(entry.linkName).normalize()
                require(source.startsWith(root))
                links[file] = source
            }
            entry.isLink -> links[destination(entry.name)] = destination(entry.linkName)
            entry.isFile -> unpack(tar, entry.name, entry.mode and 0b001001001 != 0)
        }
    }
    for ((file, source) in links) {
        Files.createDirectories(file.parent)
        Files.copy(source, file)
    }
}

internal fun stageImage(jdk: Jdk, unpacked: Path, image: Path, stage: Path) {
    clearDirectory(stage)
    val home = if (jdk.mac) stage.resolve("Contents/Home") else stage
    if (jdk.mac) {
        Files.walk(unpacked).use { paths ->
            paths.filter { !it.startsWith(unpacked.resolve("Contents/Home")) && Files.isRegularFile(it) }
                .forEach { file ->
                    val to = stage.resolve(unpacked.relativize(file))
                    Files.createDirectories(to.parent)
                    Files.copy(file, to)
                }
        }
    }
    Files.walk(image).use { paths ->
        paths.filter { Files.isRegularFile(it) }.forEach { file ->
            val relative = image.relativize(file)
            val name = file.fileName.toString().lowercase()
            // Restore Authenticode signatures only for the binaries selected by jlink.
            val source = if (jdk.windows && (name.endsWith(".exe") || name.endsWith(".dll"))) {
                unpacked.resolve(relative)
            } else file
            val to = home.resolve(relative)
            Files.createDirectories(to.parent)
            Files.copy(source, to)
        }
    }
}

internal fun zipImage(stage: Path, archive: Path) {
    val partial = Files.createTempFile(archive.parent, "runtime-", ".part")
    try {
        ZipArchiveOutputStream(partial).use { zip ->
            writeEntries(stage, zip)
        }
        Files.move(partial, archive, REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(partial)
    }
}

private fun writeEntries(stage: Path, zip: ZipArchiveOutputStream) {
    Files.walk(stage).use { paths ->
        paths.filter { Files.isRegularFile(it) }.sorted().forEach { file ->
            val path = stage.relativize(file).invariantSeparatorsPathString
            val relative = path.removePrefix("Contents/Home/")
            val entry = ZipArchiveEntry("jre/$path")
            val executable = relative.substringBeforeLast('/') == "bin" || relative == "lib/jspawnhelper"
            entry.unixMode = UnixStat.FILE_FLAG or
                (if (executable) UnixStat.DEFAULT_DIR_PERM else UnixStat.DEFAULT_FILE_PERM)
            zip.putArchiveEntry(entry)
            Files.copy(file, zip)
            zip.closeArchiveEntry()
        }
    }
}
