package io.github.anugrah55.muk

import java.math.BigDecimal
import java.util.Locale

/** Independent feedback for ordinary binary calculations on Samsung's English keypad.
 * The model still chooses actions. A plausible answer is insufficient evidence that it entered them.
 */
data class Arithmetic(val expression: String, val answer: String) {
    companion object {
        const val PACKAGE = "com.sec.android.app.popupcalculator"
        private val request = Regex("""(?i)^(?:please )?(?:calculate|compute|work out) (\d{1,7}(?:\.\d{1,4})?)\s*(plus|minus|times|multiplied by|divided by|[x×+÷*/−-])\s*(\d{1,7}(?:\.\d{1,4})?)(?: (?:in|on|using) (?:the )?(?:samsung )?calculator(?: app)?)?[.!?]?$""")
        fun parse(task: String): Arithmetic? {
            val match = request.matchEntire(task.trim()) ?: return null
            val (a,op,b) = match.destructured
            val x = a.toBigDecimal()
            val y = b.toBigDecimal()
            val sign = when (op.lowercase(Locale.ROOT)) {
                "plus", "+" -> '+'
                "minus", "−", "-" -> '-'
                "divided by", "÷", "/" -> '/'
                else -> '*'
            }
            val value = when (sign) {
                '+' -> x + y
                '-' -> x - y
                '*' -> x * y
                else -> try { x.divide(y) } catch (_: ArithmeticException) { return null }
            }
            val result = value.stripTrailingZeros().toPlainString()
            if (result.length > 12) return null
            return Arithmetic(a + sign + b, result)
        }
    }

    private fun field(s: Screen): String? = s.elements.singleOrNull {
        it.owner == PACKAGE && it.viewId == "$PACKAGE:id/calc_edt_formula"
    }?.label?.lowercase(Locale.ROOT)?.replace(",", "")?.replace('−','-')

    fun verified(s: Screen): Boolean {
        val field = field(s) ?: return false
        return field.startsWith("$answer calculation result") || field == "calculation result $answer"
    }
    private fun entered(s: Screen): String? {
        val field = field(s) ?: return null
        if (!field.startsWith("calculator input field")) return null
        return field.removePrefix("calculator input field").trim()
            .replace("times","*").replace("multiply","*").replace("×","*")
            .replace("plus","+").replace("minus","-").replace("divided by","/").replace("÷","/")
            .replace(" ","").let { if (it == "0") "" else it }
    }

    fun remaining(s: Screen): List<Element>? {
        if (verified(s)) return emptyList()
        val prefix = entered(s) ?: return null
        if (!expression.startsWith(prefix)) return null
        return (expression.drop(prefix.length) + "=").map { key ->
            val suffix = when (key) {
                '=' -> "equal"
                '+' -> "add"
                '-' -> "sub"
                '*' -> "mul"
                '/' -> "div"
                '.' -> "dot"
                else -> "0$key"
            }
            s.elements.singleOrNull { it.owner == PACKAGE && it.enabled && it.clickable &&
                it.viewId == "$PACKAGE:id/calc_keypad_btn_$suffix" } ?: return null
        }
    }

    fun advice(s: Screen): String {
        if (s.app != PACKAGE) return "Open Calculator first."
        if (verified(s)) return "Calculator result field verified. Finish now."
        val keys = remaining(s) ?: return "Unexpected formula or keyboard. Ask the user to prepare a blank calculator."
        return "Unfinished formula. Use tap only. Remaining keypad ids in order including equals: " +
            keys.joinToString(", ") { it.id.toString() } + ". Batch up to four. Do not repeat earlier keys. A preview is not the final result."
    }
}
