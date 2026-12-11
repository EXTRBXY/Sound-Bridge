package io.github.extrbxy.soundbridge.update

import android.content.Context
import io.github.extrbxy.soundbridge.BuildConfig
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class UpdateStatus {
    IDLE,
    CHECKING,
    CURRENT,
    CHECK_FAILED,
    DOWNLOADING,
    DOWNLOAD_FAILED
}

internal data class UpdateState(
    val release: UpdateRelease?,
    val prompt: Boolean,
    val status: UpdateStatus = UpdateStatus.IDLE,
    val progress: Float? = null,
    val installRequest: File? = null
) {
    val busy: Boolean get() = status == UpdateStatus.CHECKING || status == UpdateStatus.DOWNLOADING
}

internal class AppUpdates(private val context: Context, private val scope: CoroutineScope) {
    private val preferences = context.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
    private val client = GitHubUpdates(BuildConfig.VERSION_NAME)
    private val cachedRelease =
        newerRelease(preferences.getString("release", "").orEmpty(), BuildConfig.VERSION_NAME)
    private val mutableState =
        MutableStateFlow(UpdateState(cachedRelease, canPrompt(cachedRelease)))
    private var lastAttempt: Long? = null
    val state = mutableState.asStateFlow()

    fun check(manual: Boolean = false) {
        val previous = state.value
        if (previous.busy || previous.installRequest != null) return
        val now = System.currentTimeMillis()
        val lastCheck = preferences.getLong("last_check", 0)
        val checkDue = intervalElapsed(lastCheck, now, CHECK_INTERVAL_MS)
        val retryDue = lastAttempt?.let { intervalElapsed(it, now, POLL_INTERVAL_MS) } ?: true
        if (!manual && (!checkDue || !retryDue)) return
        lastAttempt = now
        mutableState.value = previous.copy(status = UpdateStatus.CHECKING)
        scope.launch {
            try {
                val release = withContext(Dispatchers.IO) { client.latest() }
                preferences.edit()
                    .putString("release", release?.tag)
                    .putLong("last_check", now)
                    .apply()
                val status =
                    if (manual && release == null) UpdateStatus.CURRENT else UpdateStatus.IDLE
                mutableState.value = UpdateState(
                    release = release,
                    prompt = canPrompt(release) && (state.value.prompt || !manual),
                    status = status
                )
            } catch (_: IOException) {
                val status = if (manual) UpdateStatus.CHECK_FAILED else UpdateStatus.IDLE
                mutableState.value = state.value.copy(status = status)
            }
        }
    }

    fun dismissPrompt() {
        val release = state.value.release ?: return
        preferences.edit().putString("dismissed", release.tag).apply()
        mutableState.value = state.value.copy(prompt = false)
    }

    fun prepareInstall() {
        val previous = state.value
        val release = previous.release ?: return
        if (previous.busy || previous.installRequest != null) return
        dismissPrompt()
        mutableState.value = state.value.copy(status = UpdateStatus.DOWNLOADING)
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { cachedOrDownload(release) }
                mutableState.value = state.value.copy(
                    status = UpdateStatus.IDLE,
                    progress = null,
                    installRequest = file
                )
            } catch (_: IOException) {
                mutableState.value =
                    state.value.copy(status = UpdateStatus.DOWNLOAD_FAILED, progress = null)
            }
        }
    }

    fun consumeInstallRequest() {
        mutableState.value = state.value.copy(installRequest = null)
    }

    private fun canPrompt(release: UpdateRelease?): Boolean =
        release != null && release.tag != preferences.getString("dismissed", null)

    private fun cachedOrDownload(release: UpdateRelease): File {
        val directory = File(context.cacheDir, "updates")
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("Update cache unavailable")
        }
        val destination = File(directory, "SoundBridge-${release.version}.apk")
        if (destination.isFile && isExpectedApk(destination, release)) return destination
        val temporary = File(context.cacheDir, "soundbridge-update-in-progress.apk")
        try {
            client.download(release, temporary) { progress ->
                // While downloading, main-thread commands leave this state unchanged.
                mutableState.value = state.value.copy(progress = progress)
            }
            if (!isExpectedApk(temporary, release)) {
                throw IOException("Unexpected APK package or version")
            }
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            directory.listFiles()?.filter { it != destination }?.forEach { it.delete() }
            return destination
        } finally {
            temporary.delete()
        }
    }

    // The int overload supports Android 12. The system checks the signing certificate.
    @Suppress("DEPRECATION")
    private fun isExpectedApk(file: File, release: UpdateRelease): Boolean {
        val info =
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0) ?: return false
        return info.packageName == context.packageName && info.versionName == release.version &&
            info.longVersionCode > BuildConfig.VERSION_CODE
    }

    companion object {
        const val POLL_INTERVAL_MS = 30 * 60 * 1000L
        private const val CHECK_INTERVAL_MS = 47 * POLL_INTERVAL_MS
    }
}

internal fun intervalElapsed(previous: Long, now: Long, interval: Long): Boolean =
    now < previous || now - previous >= interval
