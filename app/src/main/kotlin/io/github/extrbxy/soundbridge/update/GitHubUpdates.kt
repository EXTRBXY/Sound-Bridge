package io.github.extrbxy.soundbridge.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URISyntaxException
import java.security.DigestInputStream
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import org.json.JSONException
import org.json.JSONObject

internal class GitHubUpdates(private val installedVersion: String) {
    fun latest(): UpdateRelease? {
        val uri = URI("https://api.github.com/repos/$REPOSITORY/releases/latest")
        return request(uri, accept = "application/vnd.github+json") { response ->
            when (response.responseCode) {
                404 -> null

                200 -> parseRelease(response.inputStream.use { it.readTextBounded(512 * 1024) })

                else -> throw IOException(
                    "GitHub release request failed with HTTP ${response.responseCode}"
                )
            }
        }
    }

    private fun parseRelease(json: String): UpdateRelease? {
        try {
            val payload = JSONObject(json)
            if (payload.getBoolean("draft") || payload.getBoolean("prerelease")) return null
            val release =
                newerRelease(payload.getString("tag_name"), installedVersion) ?: return null
            val assets = payload.getJSONArray("assets")
            val required = mutableSetOf(APK_NAME, "$APK_NAME.sha256")
            for (index in 0 until assets.length()) {
                val asset = assets.getJSONObject(index)
                val name = asset.getString("name")
                if (name in required &&
                    asset.optString("browser_download_url") == release.assetUrl(name)
                ) {
                    required.remove(name)
                }
            }
            if (required.isNotEmpty()) throw IOException("GitHub release assets are missing")
            return release
        } catch (error: JSONException) {
            throw IOException("Invalid GitHub release response", error)
        }
    }

    fun download(release: UpdateRelease, destination: File, progress: (Float?) -> Unit) {
        val checksum = downloadAsset(release.assetUrl("$APK_NAME.sha256")) { response ->
            response.inputStream.use { apkChecksum(it.readTextBounded(512)) }
        } ?: throw IOException("Invalid APK checksum")
        val digest = MessageDigest.getInstance("SHA-256")
        downloadAsset(release.assetUrl(APK_NAME)) { response ->
            val size = response.contentLengthLong
            if (size > MAX_APK_BYTES) throw IOException("APK is too large")
            var downloaded = 0L
            progress(null)
            DigestInputStream(response.inputStream, digest).use { input ->
                destination.outputStream().buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        downloaded += read
                        if (downloaded > MAX_APK_BYTES) throw IOException("APK is too large")
                        output.write(buffer, 0, read)
                        if (size > 0) progress((downloaded.toFloat() / size).coerceAtMost(1f))
                    }
                }
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != checksum) throw IOException("APK checksum mismatch")
    }

    private fun <T> downloadAsset(url: String, read: (HttpsURLConnection) -> T): T {
        var uri = URI(url)
        repeat(5) {
            if (!isReleaseDownload(uri)) throw IOException("Unexpected asset host")
            val redirect = request(uri) { response ->
                when (response.responseCode) {
                    200 -> return read(response)

                    301, 302, 303, 307, 308 -> response.getHeaderField("Location")
                        ?: throw IOException("GitHub redirect has no destination")

                    else -> throw IOException(
                        "GitHub download failed with HTTP ${response.responseCode}"
                    )
                }
            }
            uri = try {
                uri.resolve(URI(redirect))
            } catch (error: URISyntaxException) {
                throw IOException("Invalid GitHub redirect", error)
            }
        }
        throw IOException("Too many GitHub redirects")
    }

    private inline fun <T> request(
        uri: URI,
        accept: String? = null,
        read: (HttpsURLConnection) -> T
    ): T {
        val connection = uri.toURL().openConnection() as HttpsURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("User-Agent", "SoundBridge/$installedVersion")
        if (accept != null) connection.setRequestProperty("Accept", accept)
        return try {
            read(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun InputStream.readTextBounded(limit: Int): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = read(buffer)
            if (read == -1) return output.toString(Charsets.UTF_8.name())
            if (output.size() + read > limit) throw IOException("GitHub response is too large")
            output.write(buffer, 0, read)
        }
    }

    private companion object {
        const val MAX_APK_BYTES = 100L * 1024 * 1024
    }
}
