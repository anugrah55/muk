package io.github.anugrah55.muk

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import kotlinx.coroutines.*
import java.util.Locale

data class Recipient(val name: String, val number: String)

class ContactPermissionActivity : Activity() {
    companion object {
        internal var request: CompletableDeferred<Boolean>? = null
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (request == null) { finish(); return }
        if (state == null) requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 41)
    }
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 41) request?.complete(results.firstOrNull() == PackageManager.PERMISSION_GRANTED)
        finish()
    }
    override fun onDestroy() {
        if (!isChangingConfigurations) request?.complete(false)
        super.onDestroy()
    }
}

class Contacts(private val service: MukService) {
    private suspend fun permission(): Boolean {
        if (service.granted(Manifest.permission.READ_CONTACTS)) return true
        val answer = CompletableDeferred<Boolean>()
        ContactPermissionActivity.request = answer
        return try {
            service.startActivity(Intent(service, ContactPermissionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
            val allowed = withTimeoutOrNull(90000) { answer.await() } ?: false
            if (allowed) Settle(service.changes).after(Act("back"), service.changes.value)
            allowed
        } finally { ContactPermissionActivity.request = null }
    }

    suspend fun resolve(name: String, spoken: Boolean): Recipient? {
        if (!permission() || service.locked) return null
        val names = service.muk.library.voiceNames()
        val alternatives = names.nearby(name)
        // An explicit nickname resolves to the saved spelling before this lookup.
        // Never map an approximate name to a number without a separate user choice.
        val exact = directory(name).exact(name)
        if (exact != null && alternatives.isEmpty() && (!spoken || names.isSavedName(name))) return exact
        val index = directory(null)
        if (exact != null && alternatives.isEmpty() && index.exact(name) == exact &&
            withContext(Dispatchers.Default) { index.suggestions(name).all { it == exact } }) return exact
        if (service.locked) return null
        val selected = RecipientPicker(service).choose(index, name, alternatives) ?: return null
        // The contact may have been edited while the chooser was visible.
        return selected.takeIf { !service.locked && directory(it.name).contains(it) }
    }

    private suspend fun directory(name: String?): RecipientIndex = withContext(Dispatchers.IO) {
        val iso = runCatching { service.getSystemService(TelephonyManager::class.java).networkCountryIso }
            .getOrNull().orEmpty().ifBlank { Locale.getDefault().country }.uppercase(Locale.ROOT)
        val projection = arrayOf(Phone.DISPLAY_NAME_PRIMARY, Phone.NORMALIZED_NUMBER, Phone.NUMBER)
        val candidates = mutableSetOf<Recipient>()
        val selection = if (name != null) Phone.DISPLAY_NAME_PRIMARY + " = ? COLLATE NOCASE" else null
        val args = name?.let { arrayOf(it.trim()) }
        service.contentResolver.query(Phone.CONTENT_URI, projection, selection, args, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                ensureActive()
                val label = cursor.getString(0) ?: continue
                if (name != null && !name.trim().equals(label.trim(),true)) continue
                val raw = cursor.getString(2) ?: continue
                val number = cursor.getString(1) ?: PhoneNumberUtils.formatNumberToE164(raw, iso) ?: continue
                if (number.matches(Regex("""\+[1-9][0-9]{6,14}"""))) candidates += Recipient(label, number)
            }
        }
        RecipientIndex(candidates.toList())
    }
}
