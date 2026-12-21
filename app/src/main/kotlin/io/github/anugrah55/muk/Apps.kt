package io.github.anugrah55.muk

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

class Apps(private val context: Context) {
    private val defaults = mapOf(
        "zomato" to MenuRequest.APP, "settings" to "com.android.settings", "youtube" to "com.google.android.youtube",
        "whatsapp" to "com.whatsapp", "playstore" to "com.android.vending",
        "googleplaystore" to "com.android.vending", "instagram" to "com.instagram.android",
        "chrome" to "com.android.chrome", "maps" to "com.google.android.apps.maps",
        "googlemaps" to "com.google.android.apps.maps", "clock" to "com.sec.android.app.clockpackage",
        "calculator" to "com.sec.android.app.popupcalculator", "contacts" to "com.samsung.android.app.contacts"
    )

    private val mutex = Mutex()
    private var cached: List<Pair<String,String>>? = null
    private var refreshedAt = 0L

    /** Labels can require hundreds of resource loads. Keep them only in process memory. */
    @Suppress("DEPRECATION")
    private suspend fun entries(refresh: Boolean = false) = mutex.withLock {
        if (!refresh && now() - refreshedAt < 300_000L) cached?.let { return@withLock it }
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val index = pm.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map {
                currentCoroutineContext().ensureActive()
                it.activityInfo.packageName to normalize(it.loadLabel(pm).toString())
            }
        cached = index
        refreshedAt = now()
        index
    }

    suspend fun prepare() = withContext(Dispatchers.IO) { entries(); Unit }

    suspend fun find(name: String): String? = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val wanted = normalize(name)
        if (wanted.isEmpty()) return@withContext null
        defaults[wanted]?.let { if (pm.getLaunchIntentForPackage(it) != null) return@withContext it }
        val match = choose(entries(), name)
        if (match != null && pm.getLaunchIntentForPackage(match) != null) return@withContext match
        if (match == null && now() - refreshedAt < 15_000L) return@withContext null
        choose(entries(refresh = true), name)
    }

    suspend fun open(pkg: String): Boolean {
        val intent = if (pkg == "com.android.settings")
            Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        else context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        currentCoroutineContext().ensureActive()
        return launch(intent)
    }

    fun launch(intent: Intent): Boolean = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    companion object {
        internal fun choose(entries: List<Pair<String,String>>, name: String): String? {
            val wanted = normalize(name)
            if (wanted.isEmpty()) return null
            val matches = entries.mapNotNull { (pkg,label) ->
                val score = when {
                    label == wanted || name == pkg -> 0
                    wanted.length >= 3 && label.startsWith(wanted) -> 1
                    wanted.length >= 4 && wanted in label -> 2
                    wanted.length >= 4 && distance(label, wanted) <= if (wanted.length > 6) 2 else 1 -> 3
                    else -> return@mapNotNull null
                }
                pkg to score
            }.sortedBy { it.second }.distinctBy { it.first }
            if (matches.size > 1 && matches[0].second == matches[1].second) return null
            return matches.firstOrNull()?.first
        }
        fun normalize(value: String) = value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        fun distance(a: String, b: String): Int {
            if (kotlin.math.abs(a.length - b.length) > 2) return 3
            val row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                var diagonal = row[0]
                row[0] = i + 1
                for (j in b.indices) {
                    val old = row[j + 1]
                    row[j + 1] = minOf(old + 1, row[j] + 1, diagonal + if (a[i] == b[j]) 0 else 1)
                    diagonal = old
                }
            }
            return row.last()
        }
    }
}
