package io.github.extrbxy.soundbridge.update

import java.net.URI

internal const val APK_NAME = "SoundBridge.apk"
internal const val REPOSITORY = "EXTRBXY/Sound-Bridge"
private val stableVersion = Regex("""(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)""")
private val checksumLine = Regex("""([0-9a-fA-F]{64}) [ *]SoundBridge\.apk""")
private val releaseHosts =
    setOf("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

internal data class UpdateRelease(val tag: String) {
    val version: String get() = tag.removePrefix("v")

    fun assetUrl(name: String): String =
        "https://github.com/$REPOSITORY/releases/download/$tag/$name"
}

internal fun newerRelease(tag: String, installedVersion: String): UpdateRelease? {
    if (!tag.startsWith("v")) return null
    val candidate = versionParts(tag.drop(1)) ?: return null
    val installed = versionParts(installedVersion) ?: return null
    for (index in candidate.indices) {
        val comparison = candidate[index].compareTo(installed[index])
        if (comparison != 0) return if (comparison > 0) UpdateRelease(tag) else null
    }
    return null
}

private fun versionParts(version: String): List<Int>? {
    val parts = stableVersion.matchEntire(version)?.groupValues?.drop(1) ?: return null
    return parts.map { it.toIntOrNull() ?: return null }
}

internal fun isReleaseDownload(uri: URI): Boolean = uri.scheme == "https" &&
    uri.host in releaseHosts && uri.userInfo == null && (uri.port == -1 || uri.port == 443)

internal fun apkChecksum(text: String): String? =
    checksumLine.matchEntire(text.trim())?.groupValues?.get(1)?.lowercase()
