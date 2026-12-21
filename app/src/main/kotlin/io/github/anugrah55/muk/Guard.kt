package io.github.anugrah55.muk

enum class Mode { ACT, GUIDE, READ }
enum class Verdict { ALLOW, CONFIRM, HANDOFF }
data class Check(val verdict: Verdict, val reason: String = "")

object Guard {
    private val message = Regex("""(?i)whatsapp|messag|telegram|signal|instagram|snapchat|gm$|email|mail|twitter|facebook|discord|slack|teams|chat|reddit|linkedin|threads|outlook|skype|viber|tiktok""")
    private val sensitive = Regex("""(?i)bank|payments?|wallet|paypal|gpay|paytm|phonepe|cashapp|authenticator|passwor|keychain|packageinstaller|permissioncontroller|credential|securefolder|dialer|incallui|security|devicepolicy|keyguard|accountmanager|biometric|installservice|samsungpass""")
    private val risk = Regex("""(?i)\b(send|sending|reply|forward|post|publish|upload|submit|comment|like|follow|subscribe|unfollow|invite|call|dial|pay|payment|purchase|buy|order|checkout|transfer|donate|book|reserve|bid|delete|remove|trash|erase|discard|clear|reset|archive|install|uninstall|update|share|export|copy link|sync|grant|allow|agree|accept|confirm|approve|authori[sz]e|save|apply|connect|pair|join|sign in|sign out|log in|log out|security|account|block|report|factory|disable|enable|cancel subscription|force stop|revoke|unsubscribe|unblock|permission|permissions|privacy|accessibility|fingerprint|unlock|device admin|change lock|developer options|usb debugging|auto blocker|airplane|flight mode|hotspot|mobile data|bluetooth|wi fi|location|nfc)\b|भेज|हटाएं|हटाएँ|भुगतान|इंस्टॉल|साझा|कॉल""")
    private val riskId = Regex("""(?i)send|publish|submit|checkout|purchase|payment|delete|erase|uninstall|install|upload|forward|share|placeorder|placecall|makecall|initiatecall|buy|transfer|btnpost|postbutton|btnpay|paybutton|pinnumber|signout|grantpermission|unsubscribe""")
    private val protectedPage = Regex("""(?i)password|passkey|credential|accessibility|account|device.?admin|permission|security|secure.?lock|biometric|fingerprint|face.?recognition|screen.?lock|developer.?options|unknown.?apps|app.?install|factory.?reset|auto.?blocker|manage.?default|usb.?debugging""")
    private val secret = Regex("""(?i)password|passcode|pin.?code|one.?time|verification.?code|security.?code|\botp\b|\bpin\b|\bcvv\b|credit.?card|debit.?card|card.?number|authenticat(or|ion).?code|2fa|recovery.?phrase""")
    private val deceptiveDirection = Regex("""[\u202A-\u202E\u2066-\u2069]""")
    private val hidden = Regex("""\p{Cf}""")
    private val acceptance = Regex("""(?i)\b(ok|yes|continue|next|go ahead|proceed|done|finish|confirm|agree|accept)\b""")
    private val fieldId = Regex("""(?i)passwd|password|passcode|passkey|onetime(code|password)|verificationcode|securitycode|authcode|cvv|card(number|no|expiry)|ccnumber|pincode|otp(field|input|text|code|digit)""")
    private val numericCode = Regex("""(?<!\p{N})\p{N}(?:[\s._-]?\p{N}){3,7}(?!\p{N})""")
    private val read = Regex("""(?i)^(what('?s| is| are) (on|this)|summari[sz]e|describe|read (this|the|my)|explain (this|the|my)|what does|tell me (what|about))\b""")
    private val guide = Regex("""(?i)^(where|how (do|can|to|would|should)|guide|highlight|show me (where|how)|point (me|out)|help me find|which (button|control))\b""")

    fun mode(task: String): Mode {
        val s = task.trim().replace('’', '\'').replace(Regex("(?i)^(please |can you |could you )+"), "")
        return when {
            guide.containsMatchIn(s) -> Mode.GUIDE
            read.containsMatchIn(s) -> Mode.READ
            else -> Mode.ACT
        }
    }
    private val personalContent = Regex("""(?i)\b[\w.+-]+@[\w.-]+\.[a-z]{2,}\b|(?:\d[ ()+-]?){9,}|\b(?:my (?:name|address|email|number|family)|message|whatsapp|contacts?|location history|medical|profile photo)\b""")
    fun personal(value: String) = personalContent.containsMatchIn(value)
    fun chat(pkg: String) = message.containsMatchIn(pkg)
    fun sensitiveApp(pkg: String) = sensitive.containsMatchIn(pkg)
    fun secretText(value: String) = Redact.privateText(value) || secret.containsMatchIn(canonical(value))
    private fun canonical(value: String) = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC)
        .replace(hidden, "")
    fun secretField(value: String): Boolean {
        val normal = words(value)
        return secret.containsMatchIn(normal) || fieldId.containsMatchIn(normal.filter { it.isLetterOrDigit() })
    }
    private fun words(value: String) = canonical(value).replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim()
    fun privatePackage(pkg: String) = pkg == MenuRequest.APP || chat(pkg) || sensitiveApp(pkg) ||
        Regex("""(?i)contacts|calendar|gallery|photos|documentsui|systemui|health|permissioncontroller""").containsMatchIn(pkg)

    private fun handoff(reason: String) = Check(Verdict.HANDOFF, reason)
    private fun confirm(reason: String) = Check(Verdict.CONFIRM, reason)
    private val allow = Check(Verdict.ALLOW)

    fun evaluate(a: Act, s: Screen, mode: Mode, task: String): Check {
        if (mode != Mode.ACT && a.tool !in Tools.readOnly) return handoff("Guidance and screen reading cannot change your phone.")
        if (a.tool in Tools.readOnly) return allow
        if (a.tool in setOf("type", "whatsapp", "maps", "youtube", "play_store")) {
            val content = listOf(a["text"], a["message"], a["query"]).joinToString(" ").trim()
            if (secretText(content) || secretText(task) ||
                a.tool in setOf("type", "whatsapp") && numericCode.containsMatchIn(canonical(content)))
                return handoff("Enter passwords, verification codes and card details yourself.")
        }
        if (a.tool in setOf("type","whatsapp","dial","maps","play_store","youtube","alarm","timer") &&
            a.args.values.any { text -> text.any { it.isISOControl() } || deceptiveDirection.containsMatchIn(text) })
            return handoff("Review the text yourself. It contains hidden controls.")
        if (a.tool == "alarm" || a.tool == "timer") {
            val literal = FastPath.parse(task)
            val expected = literal?.takeIf { it.tool == a.tool }
            if (expected != null && expected.args.any { (key, value) -> a[key].ifBlank {
                    if (key == "tomorrow") "false" else ""
                } != value }) return handoff("Please check the requested time and date in Clock yourself.")
            if (expected == null || a["label"].isNotBlank()) {
                val detail = if (a.tool == "alarm") a.label() + if (a["tomorrow"].toBoolean()) " tomorrow" else " next"
                    else "Start timer for " + a["seconds"] + " seconds"
                return confirm(detail + a["label"].takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty())
            }
        }
        if (a.tool == "whatsapp") return confirm("WhatsApp message to " + a["contact"] + "\n“" + a["message"] + "”")
        if (a.tool == "dial") return confirm("Open the dialer for " + a["number"] + ". You place the call.")
        if (a.tool in listOf("youtube", "play_store", "maps") && !task.contains(a["query"], true))
            return confirm(a.label() + "\n“" + a["query"] + "”")
        if (a.tool in Tools.navigation) return allow
        val e = s.element(a.id)
        if (a.usesElement && (e == null || !e.enabled)) return handoff("That control is missing or disabled.")
        if (s.app.isBlank()) return handoff("Switch to the app you want to control.")
        val label = e?.let { words(it.label + " " + it.viewId + " " + it.context) }.orEmpty()
        val pkg = e?.owner?.ifBlank { null } ?: s.app
        val shown = e?.label?.ifBlank { e.viewId.substringAfterLast('/') }.orEmpty().take(160)
        val destination = if (shown.isEmpty()) a.label() else a.label() + " · " + shown
        if (e?.secret == true || secret.containsMatchIn(label) || s.hasSecret && a.tool in setOf("type", "submit", "tap_xy", "swipe"))
            return handoff("This may be a protected field. Continue manually.")
        if (a.tool == "type" && e?.editable != true)
            return handoff("Use a single editable field.")
        MenuRequest.protect(a,s,e,task)?.let { return it }
        if (sensitiveApp(pkg) || sensitiveApp(s.app)) return confirm("$destination in $pkg" +
            if (a.tool == "type") "\n“" + a["text"] + "”" else "")
        if (s.app == "com.android.settings" && a.tool in setOf("tap","long_press","set_value","type","submit")) {
            val title = s.elements.take(4).filter { it.role == "TextView" }.joinToString(" ") { it.label }
            if (protectedPage.containsMatchIn(s.activity + " " + title)) return confirm(
                "$destination in Settings\n" + title.take(180) + if (a.tool == "type") "\n“" + a["text"] + "”" else "")
        }
        if (a.tool == "tap_xy" || a.tool == "swipe") {
            val points = if (a.tool == "tap_xy") a["x"] + "," + a["y"]
                else a["x1"] + "," + a["y1"] + " → " + a["x2"] + "," + a["y2"]
            return confirm("Unlabelled " + a.tool + " in $pkg at $points on the 0–1000 grid")
        }
        if (a.tool == "submit") {
            val field = e?.label.orEmpty()
            return confirm((if (chat(pkg)) "Send" else "Submit") + " in $pkg\n“$field”")
        }
        if (a.tool == "type") {
            if (chat(pkg) || risk.containsMatchIn(label) || !task.contains(a["text"], true))
                return confirm("Enter in $pkg\n“" + a["text"] + "”")
        }
        if (a.tool == "scroll" && a["dir"] in listOf("left", "right")) return confirm(a.label() + " " + a["dir"] + " in $pkg")
        if (a.tool in setOf("tap", "long_press", "set_value")) {
            val resource = canonical(e?.viewId.orEmpty().substringAfterLast('/')).filter { it.isLetterOrDigit() }
            // A generic positive button may be the final step of a delete or purchase dialog.
            if (acceptance.containsMatchIn(words(shown)) || resource.equals("button1",true)) {
                val prompt = s.elements.firstOrNull {
                    !it.secret && it.id != e?.id && it.window == e?.window &&
                        risk.containsMatchIn(words(it.label))
                }
                if (prompt != null) return confirm("$destination in $pkg\n" + prompt.label)
            }
            val verb = risk.find(label)?.value ?: riskId.find(resource)?.value
            if (chat(pkg) || verb != null || a.tool == "long_press" || e?.label.isNullOrBlank() && a.tool == "tap" ||
                pkg.contains("systemui") || pkg.contains("vending") && !label.contains("search", true)) {
                val draft = s.elements.firstOrNull { it.editable && !it.secret && it.label.isNotBlank() &&
                    it.window == e?.window }?.label
                return confirm("$destination in $pkg" + (verb?.let { "\nAction · $it" } ?: "") +
                    (if (draft != null && (chat(pkg) || verb != null)) "\nDraft · $draft" else ""))
            }
        }
        return allow
    }
}
