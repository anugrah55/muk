package io.github.anugrah55.muk

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class Apps(private val context: Context) {
    private val defaults = mapOf(
        "settings" to "com.android.settings", "youtube" to "com.google.android.youtube",
        "whatsapp" to "com.whatsapp", "playstore" to "com.android.vending",
        "googleplaystore" to "com.android.vending", "instagram" to "com.instagram.android",
        "chrome" to "com.android.chrome", "maps" to "com.google.android.apps.maps",
        "googlemaps" to "com.google.android.apps.maps", "clock" to "com.sec.android.app.clockpackage",
        "calculator" to "com.sec.android.app.popupcalculator", "contacts" to "com.samsung.android.app.contacts"
    )

    @Suppress("DEPRECATION")
    suspend fun find(name: String): String? = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val wanted = normalize(name)
        if (wanted.isEmpty()) return@withContext null
        defaults[wanted]?.let { if (pm.getLaunchIntentForPackage(it) != null) return@withContext it }
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = pm.queryIntentActivities(launcher, 0).asSequence()
            .filter { it.activityInfo.packageName != context.packageName }
            .map {
                val label = normalize(it.loadLabel(pm).toString())
                val score = when {
                    label == wanted || name == it.activityInfo.packageName -> 0
                    wanted.length >= 3 && label.startsWith(wanted) -> 1
                    wanted.length >= 4 && wanted in label -> 2
                    wanted.length >= 4 && distance(label, wanted) <= if (wanted.length > 6) 2 else 1 -> 3
                    else -> 10
                }
                it.activityInfo.packageName to score
            }.filter { it.second < 10 }.sortedBy { it.second }.distinctBy { it.first }.take(2).toList()
        if (matches.size == 2 && matches[0].second == matches[1].second) null else matches.firstOrNull()?.first
    }

    suspend fun open(name: String): Boolean {
        val pkg = find(name) ?: return false
        if (pkg == "com.android.settings") {
            return launch(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return launch(intent)
    }

    fun launch(intent: Intent): Boolean = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    companion object {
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
