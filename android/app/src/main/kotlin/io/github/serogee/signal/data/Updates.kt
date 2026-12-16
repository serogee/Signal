package io.github.serogee.signal.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

const val RELEASES = "https://api.github.com/repos/serogee/Signal/releases/latest"
private const val DOWNLOADS = "https://github.com/serogee/Signal/releases/download"

/** A release on GitHub. [code] is 10203 for version 1.2.3, the same as in scripts/release.ts. */
data class Release(val name: String, val code: Int) {
    /** The address is made here and not read from GitHub's answer, so that it can only be this app's. */
    val url get() = "$DOWNLOADS/v$name/v-signal-$name.apk"
}

private val VERSION = Regex("""v?(\d{1,4})\.(\d{1,2})\.(\d{1,2})""")

fun releaseOf(version: String): Release? {
    val (major, minor, patch) = VERSION.matchEntire(version)?.destructured ?: return null
    return Release("$major.$minor.$patch", major.toInt() * 10_000 + minor.toInt() * 100 + patch.toInt())
}

/** The release in GitHub's answer, when it has the file of the app. */
fun releaseOfJson(json: String): Release? {
    val answer = JSONObject(json)
    val release = releaseOf(answer.getString("tag_name")) ?: return null
    val files = answer.getJSONArray("assets")
    return release.takeIf { (0 until files.length()).any { files.getJSONObject(it).getString("name") == release.url.substringAfterLast('/') } }
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Found(val release: Release) : UpdateState
    data class Downloading(val percent: Int) : UpdateState
    data class Ready(val file: File) : UpdateState
    data object Failed : UpdateState
}

/** What [Updates] needs from the internet and the phone. */
interface UpdateSource {
    /** Null when there is no release yet. */
    suspend fun latest(): Release?

    /** Downloads the app, and checks that it is a newer V-Signal with the same signing key. */
    suspend fun download(release: Release, onPercent: (Int) -> Unit): File
}

/** Looks for a newer version, only when the owner asks. It goes on while another screen is open. */
class Updates(val version: String, private val scope: CoroutineScope, private val source: UpdateSource) {
    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    private var work: Job? = null

    /** So that the owner can check again the next time. */
    fun forgetUpToDate() {
        if (state == UpdateState.UpToDate) state = UpdateState.Idle
    }

    fun check() = work {
        state = UpdateState.Checking
        val release = source.latest()
        val installed = releaseOf(version)?.code ?: 0
        state = if (release != null && release.code > installed) UpdateState.Found(release) else UpdateState.UpToDate
    }

    fun get(release: Release) = work {
        state = UpdateState.Downloading(0)
        state = UpdateState.Ready(source.download(release) { state = UpdateState.Downloading(it) })
    }

    private fun work(block: suspend () -> Unit) {
        if (work?.isActive == true) return
        work = scope.launch {
            try {
                block()
            } catch (error: IOException) {
                Log.w("Updates", "The update did not work", error)
                state = UpdateState.Failed
            } catch (error: JSONException) {
                Log.w("Updates", "Could not read the answer of GitHub", error)
                state = UpdateState.Failed
            }
        }
    }
}

class GitHubUpdates(private val context: Context) : UpdateSource {
    private val folder = File(context.cacheDir, "updates")

    override suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        // The file of the last update is of no more use.
        folder.deleteRecursively()
        val connection = open(RELEASES)
        try {
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> releaseOfJson(connection.inputStream.bufferedReader().readText())
                HttpURLConnection.HTTP_NOT_FOUND -> null
                else -> throw IOException("GitHub answered $code")
            }
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun download(release: Release, onPercent: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val file = File(folder, "v-signal-${release.name}.apk")
        val connection = open(release.url)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("GitHub answered ${connection.responseCode}")
            val size = connection.contentLengthLong
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val part = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = 0
                    while (true) {
                        ensureActive()
                        val count = input.read(part)
                        if (count < 0) break
                        output.write(part, 0, count)
                        done += count
                        val percent = if (size > 0) (done * 100 / size).toInt() else 0
                        if (percent != shown) withContext(Dispatchers.Main) { onPercent(percent) }
                        shown = percent
                    }
                    if (size > 0 && done != size) throw IOException("The download stopped early")
                }
            }
        } finally {
            connection.disconnect()
        }
        val problem = problemOf(file, release)
        if (problem != null) {
            file.delete()
            throw IOException(problem)
        }
        file
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "V-Signal")
    }

    /** Android checks the key again, but says only that the app was not installed. */
    private fun problemOf(file: File, release: Release): String? {
        val packages = context.packageManager
        val new = packages.getPackageArchiveInfo(file.path, SIGNERS) ?: return "The file is not an app"
        val old = packages.getPackageInfo(context.packageName, SIGNERS)
        return when {
            new.packageName != context.packageName -> "The file is another app"
            new.versionName != release.name || new.code <= old.code -> "The file is another version"
            new.signers.isEmpty() || new.signers != old.signers -> "The file has another signing key"
            else -> null
        }
    }
}

@Suppress("DEPRECATION")
private val SIGNERS =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

@Suppress("DEPRECATION")
private val PackageInfo.signers: Set<Signature>
    get() = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) signingInfo?.apkContentsSigners else signatures).orEmpty().toSet()

@Suppress("DEPRECATION")
private val PackageInfo.code get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()

/** A version from npm run app:dev has another signing key, so Android cannot update it with a release. */
val Context.isTestVersion get() = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

/** Opens Android's installer, which asks the owner first. */
fun Context.installIntent(file: File): Intent = Intent(Intent.ACTION_VIEW)
    .setDataAndType(FileProvider.getUriForFile(this, "$packageName.updates", file), "application/vnd.android.package-archive")
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
