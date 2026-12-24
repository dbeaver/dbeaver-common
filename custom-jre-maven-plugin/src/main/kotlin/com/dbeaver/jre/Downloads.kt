package com.dbeaver.jre

import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.apache.maven.plugin.logging.Log
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.HexFormat
import javax.net.ssl.SSLHandshakeException
import kotlin.random.Random

private const val ATTEMPTS = 5

private suspend fun backoff(attempt: Int, retryAfter: String? = null) {
    val seconds = retryAfter?.toLongOrNull() ?: retryAfter?.let {
        runCatching {
            val date = ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME)
            Duration.between(ZonedDateTime.now(), date).seconds + 1
        }.getOrNull()
    }
    delay(maxOf(Random.nextLong(1000L shl attempt), Duration.ofSeconds(seconds ?: 0).toMillis()))
}

internal suspend fun <T> retryLockedFile(action: suspend () -> T): T {
    var attempt = 0
    while (true) {
        try {
            return action()
        } catch (e: FileSystemException) {
            val locked = e.reason?.contains("used by another process", ignoreCase = true) == true
            if (!locked || attempt == ATTEMPTS - 1) throw e
            backoff(attempt++)
        }
    }
}

internal class JdkDownloads(
    private val cache: Path,
    private val network: Semaphore,
    private val cpu: Semaphore,
    private val disk: Semaphore,
    private val log: Log
) : AutoCloseable {
    private val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    override fun close() = client.close()

    fun path(artifact: Artifact): Path = cache.resolve(artifact.url.substringAfterLast('/'))

    suspend fun fetch(artifact: Artifact) {
        val destination = path(artifact)
        if (Files.isRegularFile(destination)) return
        val request = HttpRequest.newBuilder(URI.create(artifact.url)).timeout(Duration.ofMinutes(15)).build()
        val partial = Files.createTempFile(cache, "jdk-", ".part")
        try {
            downloadWithRetries(request, partial)
            retryLockedFile { Files.move(partial, destination) }
        } finally {
            Files.deleteIfExists(partial)
        }
    }

    private class TemporaryHttpError(code: Int, val retryAfter: String?) : IOException("HTTP $code")

    private suspend fun downloadWithRetries(request: HttpRequest, partial: Path) {
        var attempt = 0
        while (true) {
            try {
                network.withPermit { runInterruptible { transfer(request, partial) } }
                return
            } catch (e: IOException) {
                if (e is SSLHandshakeException || e is FileSystemException || attempt == ATTEMPTS - 1) throw e
                log.warn("Retrying ${request.uri()}: ${e.message}")
                backoff(attempt++, (e as? TemporaryHttpError)?.retryAfter)
            }
        }
    }

    private fun transfer(request: HttpRequest, partial: Path) {
        val response = client.send(request) { info ->
            if (info.statusCode() == 200) HttpResponse.BodySubscribers.ofFile(partial)
            else HttpResponse.BodySubscribers.replacing(partial)
        }
        when (val code = response.statusCode()) {
            200 -> return
            408, 429, in 500..599 -> throw TemporaryHttpError(code, response.headers().firstValue("Retry-After").orElse(null))
            else -> error("HTTP $code for ${request.uri()}")
        }
    }

    suspend fun verify(artifact: Artifact) {
        val archive = path(artifact)
        repeat(2) { attempt ->
            val actual = retryLockedFile {
                cpu.withPermit { disk.withPermit { runInterruptible { digest(archive) } } }
            }
            if (actual == artifact.sha256) return
            retryLockedFile { Files.delete(archive) }
            check(attempt == 0) { "SHA-256 mismatch for $archive: expected ${artifact.sha256}, got $actual" }
            log.warn("SHA-256 mismatch for $archive; downloading again")
            fetch(artifact)
        }
    }

    private fun digest(file: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file).use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return HexFormat.of().formatHex(digest.digest())
    }
}
