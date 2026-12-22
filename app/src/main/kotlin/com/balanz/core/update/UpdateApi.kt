package com.balanz.core.update

import com.balanz.core.common.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject

data class Release(val version: String, val url: String, val size: Long, val sha256: String, val notes: List<String>)

class UpdateException(message: String) : Exception(message)

class UpdateEndpoints(val latest: String, val downloads: String) {
    @Inject constructor() : this(
        "https://api.github.com/repos/RividuPesara/Balanz/releases/latest",
        "https://github.com/RividuPesara/Balanz/releases/download/",
    )
}

// the only code in the app that goes online, and only after a tap on check for updates
class UpdateApi @Inject constructor(
    private val endpoints: UpdateEndpoints,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun latest(): Release = withContext(io) {
        val text = open(endpoints.latest) { input -> input.readBytes().decodeToString() }
        val found = runCatching { json.decodeFromString<GitHubRelease>(text) }.getOrElse { throw UpdateException("GitHub sent an answer Balanz can't read.") }
        val apk = found.assets.firstOrNull { it.name.endsWith(".apk") } ?: throw UpdateException("The newest release has no app file yet. Try again later.")
        val hash = apk.digest?.removePrefix("sha256:")?.takeIf { HASH.matches(it) }
        if (hash == null || !apk.url.startsWith(endpoints.downloads) || apk.size !in 1..MAX_BYTES) throw UpdateException("The newest release can't be checked, so it wasn't downloaded.")
        Release(found.tag.removePrefix("v"), apk.url, apk.size, hash, ReleaseNotes.lines(found.body.orEmpty()))
    }

    suspend fun download(release: Release, target: File, onProgress: (Float) -> Unit) = withContext(io) {
        target.parentFile?.mkdirs()
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            open(release.url) { input ->
                target.outputStream().use { out ->
                    val chunk = ByteArray(32 * 1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(chunk)
                        if (n < 0) break
                        done += n
                        if (done > release.size) break
                        digest.update(chunk, 0, n)
                        out.write(chunk, 0, n)
                        onProgress(done.toFloat() / release.size)
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (done != release.size || hash != release.sha256) throw UpdateException("The download was damaged. Try again.")
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
    }

    private fun <T> open(url: String, read: (InputStream) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            // the default agent would tell github the phone model and android version
            connection.setRequestProperty("User-Agent", "Balanz")
            when (connection.responseCode) {
                200 -> Unit
                403, 429 -> throw UpdateException("GitHub is busy right now. Try again in an hour.")
                404 -> throw UpdateException("There's no release to download yet.")
                else -> throw UpdateException("GitHub didn't answer properly. Try again later.")
            }
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    @Serializable
    private data class GitHubRelease(@SerialName("tag_name") val tag: String, val body: String? = null, val assets: List<GitHubAsset> = emptyList())

    @Serializable
    private data class GitHubAsset(val name: String, @SerialName("browser_download_url") val url: String, val size: Long, val digest: String? = null)

    private companion object {
        const val TIMEOUT_MILLIS = 15_000
        const val MAX_BYTES = 100L * 1024 * 1024
        val HASH = Regex("[0-9a-f]{64}")
        val json = Json { ignoreUnknownKeys = true }
    }
}
