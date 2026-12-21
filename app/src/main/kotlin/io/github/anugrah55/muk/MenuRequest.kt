package io.github.anugrah55.muk

import java.util.Locale

/** A live menu is volatile. Resolve names, prices and Add controls again on every visit.
 * Only the restaurant and dish the user named may be used as search terms.
 */
data class MenuRequest(val restaurant: String, val dish: String, val ordering: Boolean) {
    data class Item(val name: String, val price: String, val offer: String, val add: Element?) {
        val description get() = listOf(name, price, offer).filter(String::isNotBlank).joinToString(" · ")
    }
    private val wanted = words(dish)
    private val merchant = words(restaurant)
    private fun elements(s: Screen) = s.elements.filter { it.owner == APP && it.enabled }

    fun menu(s: Screen) = s.app == APP && elements(s).any {
        (key(it) == "title" && words(it.label) == merchant ||
            key(it) == "edittext" && words(it.label.substringAfterLast("·")) == words("search in $restaurant"))
    } && elements(s).any { key(it) in setOf("dish_name","menu_offers_capsule","fab","backButtonSearch") }

    fun merchantRows(s: Screen): List<Element> {
        val nodes = elements(s)
        val names = nodes.filter { words(it.label) == merchant }
        return names.mapNotNull { name ->
            nodes.filter { it.clickable && it.window == name.window && it.bounds.contains(name.bounds.x,name.bounds.y) &&
                it.bounds.height < s.height / 3 && words(it.label).containsAll(merchant) &&
                !it.label.contains("all outlets",true) && !cart.matches(it.label) && !cartAction.containsMatchIn(it.label)
            }.minByOrNull { it.bounds.height * it.bounds.width }
        }.distinctBy { it.id }
    }

    fun search(s: Screen) = elements(s).singleOrNull { it.clickable && key(it) == "search_edit_text" &&
        it.label.contains("search",true) && !it.editable }
    fun field(s: Screen) = elements(s).singleOrNull { it.editable && key(it) == "edittext" &&
        it.label.contains("search restaurants or dishes",true) && !it.secret }

    fun searchEmpty(field: Element) = field.focused &&
        (field.label.startsWith("Search in ",true) || field.label.startsWith("Type to search restaurants",true))

    fun menuSearch(s: Screen) = elements(s).singleOrNull {
        key(it) == "button1" && it.clickable && it.label.endsWith("Search",true) }
    fun menuField(s: Screen) = elements(s).singleOrNull {
        key(it) == "edittext" && it.editable && it.label.contains("search in",true) &&
            words(it.label.substringAfterLast("·")) == words("search in $restaurant") && !it.secret }

    fun matches(s: Screen): List<Item> {
        if (!menu(s)) return emptyList()
        // A popup search can leave the original restaurant tree visible behind it.
        val field = menuField(s)
        val nodes = if (field == null) elements(s) else elements(s)
            .takeWhile { !(it.id > field.id && key(it) == "title" && words(it.label) == merchant) }
            .filter { it.window == field.window }
        val candidates = nodes.filter { key(it) == "dish_name" && it.bounds.height > 8 &&
            words(it.label).containsAll(wanted) }.map { title ->
            val row = nodes.singleOrNull {
                it.window == title.window && it.id < title.id && it.bounds.contains(title.bounds.x,title.bounds.y) &&
                    (key(it) == "base_container" && it.label.startsWith(title.label,true) ||
                        field != null && it.role == "FrameLayout" && it.viewId.isEmpty() &&
                            it.bounds.height < s.height*3/4 && it.label.contains(title.label,true))
            }
            val siblings = if (row == null) emptyList() else nodes.filter {
                it.id > row.id && it.window == title.window && row.bounds.contains(it.bounds.x,it.bounds.y)
            }.takeIf { list -> list.count { key(it) == "dish_name" } == 1 }.orEmpty()
            val price = siblings.singleOrNull { key(it) in setOf("dish_final_price","dish_original_price") &&
                amount.matches(it.label) }?.label.orEmpty()
            val offer = siblings.singleOrNull { key(it) == "dish_discount_text" &&
                promotion.matches(it.label) }?.label.orEmpty()
            val add = siblings.singleOrNull { key(it) == "text_view_title" && it.clickable &&
                it.label.trim().equals("add",true) }
            Item(title.label,price,offer,add)
        }
        return candidates.filter { words(it.name) == wanted }.ifEmpty { candidates }
    }

    fun decision(s: Screen): Act? {
        val items = matches(s)
        if (items.isEmpty()) return null
        val choice = items.singleOrNull()
        fun ask(text: String) = Act("ask_user","question" to text)
        val options = items.take(4).mapIndexed { i,item -> (i+1).toString() + ". " + item.description }.joinToString("\n")
        if (!ordering) return ask("Visible matches at $restaurant\n$options\nCheck final prices in the app.")
        if (choice == null || words(choice.name) != wanted) {
            return ask("Which dish at $restaurant?\n$options\nCart unchanged.")
        }
        if (choice.price.isEmpty() || choice.add == null)
            return ask("Check " + choice.description + " at $restaurant. I can’t verify the price and Add button together.")
        return Act("tap","id" to choice.add.id)
    }

    /** Only an explicit selection can narrow the previous request. A new gate
     * checks the freshly observed name and price before any cart interaction. */
    data class Choice(val restaurant: String, val names: List<String>, val at: Long) {
        fun resolve(text: String, app: String, time: Long): String? {
            if (app != APP || time-at !in 0..45_000L) return null
            val key = text.lowercase(Locale.ROOT).trim().trimEnd('!','.').removePrefix("the ")
                .removePrefix("option ").removeSuffix(" one")
            val index = when (key) {
                "first","one","1","1st" -> 0
                "second","two","2","2nd" -> 1
                "third","three","3","3rd" -> 2
                "fourth","four","4","4th" -> 3
                else -> return null
            }
            val name = names.getOrNull(index) ?: return null
            if (!name.matches(Regex("""[\p{L}\p{N} ()&.+-]{2,80}""")) ||
                cartAction.containsMatchIn(name) || compound.containsMatchIn(name)) return null
            val task = "Order $name from $restaurant on Zomato"
            if (TaskSequence.split(task).size != 1 || parse(task) != MenuRequest(restaurant,name,true)) return null
            return task
        }
    }

    companion object {
        const val APP = "com.application.zomato"
        private val pattern = Regex("""(?i)^(?:please )?(?:(?:open|launch) zomato (?:and |then |and then )?|(?:in|on) zomato[,]? )?(order|find|look up) (.{2,80}?) from (.{2,70}?)(?: (?:on|in|using|via) zomato)?[.!?]?$""")
        private val amount = Regex("""₹\s*[\d,]+(?:\.\d{1,2})?""")
        private val promotion = Regex("""(?i)get for ₹\s*[\d,]+(?:\.\d{1,2})?""")
        private val cart = Regex("""(?is).*?\b(?:view cart|checkout|place order|replace cart|clear cart)\b.*""")
        private val cartAction = Regex("""(?i)\b(?:add|buy|replace|clear|reorder|repeat|remove|checkout|place order|pay|proceed|confirm|tip|redeem|apply|increase|decrease)\b""")
        private val controlId = Regex("""(?i)(?:^|_)(?:add|plus|minus|increment|decrement|confirm|checkout|replace|payment|reorder|remove|place_order)(?:$|_)""")
        private val compound = Regex("""(?i)\b(?:then|also|pay|buy|add|replace|remove|delete|checkout|deliver to|order again)\b""")
        private fun words(value: String) = value.lowercase(Locale.ROOT).replace("biriyani","biryani")
            .split(Regex("""[^\p{L}\p{N}]+""")).filter(String::isNotEmpty).sorted()
        private fun key(e: Element) = e.viewId.substringAfterLast('/')
        fun parse(task: String, app: String = ""): MenuRequest? {
            if (app != APP && !Regex("""(?i)\bzomato\b""").containsMatchIn(task)) return null
            val match = pattern.matchEntire(task.trim()) ?: return null
            val (verb,dish,restaurant) = match.destructured
            if (Guard.secretText(task) || compound.containsMatchIn(dish+" "+restaurant) ||
                words(restaurant).isEmpty() || words(dish).isEmpty()) return null
            return MenuRequest(restaurant,dish,verb.equals("order",true))
        }

        /** Applies to model actions, debug actions, replay and the local resolver alike. */
        fun protect(a: Act, s: Screen, e: Element?, task: String): Check? {
            if (s.app != APP || e?.owner != APP || a.tool !in setOf("tap","long_press","set_value")) return null
            val id = key(e)
            if (!controlId.containsMatchIn(id) && !cartAction.containsMatchIn(e.label) && !cart.matches(e.label) &&
                !e.label.trim().matches(Regex("""[+−-]"""))) return null
            val request = parse(task,APP)
            if (request != null && request.ordering && a.tool == "tap") {
                val item = request.matches(s).singleOrNull()
                if (item?.add?.id == e.id && item.price.isNotBlank() && words(item.name) == words(request.dish))
                    return Check(Verdict.CONFIRM, "Tap Add at " + request.restaurant + "?\n" + item.description +
                        "\nReview any options or existing cart yourself. This does not place the order.")
            }
            return Check(Verdict.HANDOFF, "Check the cart, exact items and total yourself. No order was placed.")
        }
    }
}
