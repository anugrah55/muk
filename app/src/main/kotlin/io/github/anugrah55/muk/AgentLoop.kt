package io.github.anugrah55.muk

import kotlinx.coroutines.*
import kotlin.coroutines.coroutineContext

data class RunOptions(
    val task: String, val eval: Boolean = false, val vision: String = "auto",
    val started: Long = now(), val mode: Mode = Guard.mode(task),
    val stepByStep: Boolean = false, val preferences: String = "", val spoken: Boolean = false,
    val previewAlarm: Boolean = false, val cloud: Boolean = false, val memory: Boolean = true,
    val ticket: String = "", val fresh: Boolean = false, val finalDelayMs: Long? = null
)
data class StepTiming(val tool: String, val actionMs: Long, val settleMs: Long, val ok: Boolean)
class RunReport(val options: RunOptions) {
    val steps = mutableListOf<StepTiming>()
    val requests = mutableListOf<ModelTiming>()
    val parts = mutableListOf<PartTiming>()
    var partCount = 1
    var planningRounds = 0
    var continuation: String? = null
    var menuChoice: MenuRequest.Choice? = null
    var goalVerified = false
    var verifiedNumber: String? = null
    fun include(part: RunReport, elapsedMs: Long) {
        parts += PartTiming(parts.size+1, part.status, part.steps.size, part.requests.size, elapsedMs, part.replay)
        if (firstAction == null) firstAction = part.firstAction
        steps += part.steps
        requests += part.requests
        planningRounds += part.planningRounds
        gates += part.gates
        imageUnavailable = imageUnavailable || part.imageUnavailable
        highlighted = part.highlighted
        confirmationMs += part.confirmationMs
        usedWarmScreen = usedWarmScreen || part.usedWarmScreen
        observeMs += part.observeMs
        reads += part.reads
        replay = parts.size == partCount && parts.all { it.replayed }
        memoryMiss = memoryMiss || part.memoryMiss
        shortcut = if (parts.size == 1) part.shortcut else shortcut && part.shortcut
    }
    var status = "running"
    var summary = ""
    var firstAction: Long? = null
    var total = 0L
    var gates = 0
    var replay = false
    var memoryMiss = false
    var shortcut = false
    val images get() = requests.count { it.image }
    var imageUnavailable = false
    var highlighted: Box? = null
    var confirmationMs = 0L
    var warmScreen: Snapshot? = null
    var usedWarmScreen = false
    var observeMs = 0L
    var reads = 0
    val firstMs get() = firstAction?.let { (it - options.started).coerceAtLeast(0) }
    val requestMs get() = requests.firstOrNull()?.let { (it.sentAt - options.started).coerceAtLeast(0) }
    fun finish(result: String, message: String) {
        status = result
        summary = message + if (parts.isEmpty() && imageUnavailable && result == "done") " Image unavailable. Used screen text." else ""
        total = now() - options.started
    }
}

class Repetition {
    private val uses = mutableMapOf<Pair<Int, Act>, Int>()
    fun repeated(s: Screen, a: Act): Boolean {
        val key = s.fingerprint to a
        val times = uses.getOrDefault(key, 0) + 1
        uses[key] = times
        return times >= 3
    }
}

/** A visible counter may change after each tap. A task saying "once" still means one tap. */
class OnceOnly(task: String) {
    private val active = Regex("""(?i)\b(once|only one time|exactly one time|just one time)\b""").containsMatchIn(task)
    private val previous = mutableSetOf<List<String>>()
    private fun key(screen: Screen, a: Act): List<String>? {
        if (!active || a.tool !in setOf("tap", "long_press")) return null
        val e = screen.element(a.id) ?: return null
        return listOf(screen.app, a.tool, e.role, e.viewId, e.label)
    }
    fun duplicate(screen: Screen, a: Act) = key(screen, a)?.let(previous::contains) == true
    fun record(screen: Screen, a: Act) { key(screen, a)?.let(previous::add) }
}

class AgentLoop(private val service: MukService) {
    suspend fun run(report: RunReport, caption: (String, String) -> Unit) {
        val options = report.options
        val goals = if (options.mode == Mode.ACT && !options.previewAlarm)
            TaskSequence.split(options.task) else listOf(options.task)
        if (goals.size == 1) return Session(report, caption).execute()
        report.partCount = goals.size
        if (goals.size > TaskSequence.MAX_STEPS) {
            report.finish("ask","Please split this request into at most 25 parts.")
            return
        }
        val outcomes = mutableListOf<String>()
        var priorNumber: String? = null
        for ((i,request) in goals.withIndex()) {
            coroutineContext.ensureActive()
            val remaining = TaskSequence.MAX_STEPS - maxOf(report.steps.size, report.planningRounds)
            if (remaining <= 0) {
                report.finish("limit","Completed $i of " + goals.size + " parts. Reached the run limit.")
                report.continuation = goals.drop(i).joinToString(" then ")
                return
            }
            val goal = TaskSequence.bindResult(request,priorNumber)
            if (goal == null) {
                report.finish("handoff","I couldn’t verify the result to share. Nothing was sent.")
                return
            }
            val part = RunReport(options.copy(task = goal, mode = Guard.mode(goal)))
            if (i == 0) part.warmScreen = report.warmScreen
            report.warmScreen = null
            val label = (i+1).toString() + "/" + goals.size + " · "
            val started = now()
            try {
                Session(part,{ state, detail -> caption(label + state, detail.ifBlank {
                    if (Guard.personal(goal)) "Private task" else goal.take(80)
                }) },remaining, afterNavigation = report.steps.lastOrNull()?.tool in Tools.navigation).execute()
            } catch (e: CancellationException) {
                if (part.status == "running") part.finish("cancelled","Stopped")
                throw e
            } catch (e: ModelFailure) {
                part.finish("provider",e.explanation)
            } finally {
                report.include(part,now()-started)
            }
            val more = i < goals.lastIndex
            val advanced = part.steps.any { it.ok && it.tool !in Tools.readOnly }
            if (part.status == "done" && more && !advanced && part.options.mode == Mode.ACT &&
                !part.goalVerified) {
                report.finish("handoff",label + "I couldn’t verify this step. Check the screen before continuing.")
                return
            }
            if (part.status != "done" || part.gates > 0) {
                // No batch, model, saved-task or local continuation crosses a gate by itself.
                report.finish(part.status,label + part.summary)
                if (part.status == "confirmed" && more)
                    report.continuation = goals.drop(i+1).joinToString(" then ")
                else if (part.status in setOf("provider","limit","ask") && part.gates == 0 &&
                    !advanced && part.steps.none { !it.ok })
                    report.continuation = goals.drop(i).joinToString(" then ")
                return
            }
            priorNumber = part.verifiedNumber
            outcomes += part.summary
        }
        report.finish("done", "Completed " + goals.size + " parts.\n" +
            outcomes.filter { it.isNotBlank() }.joinToString("\n").take(2400))
    }

    private inner class Session(val report: RunReport, val caption: (String, String) -> Unit,
                                private val budget: Int = TaskSequence.MAX_STEPS,
                                private val afterNavigation: Boolean = false) {
        private val o = report.options
        private val task = o.task
        private val history = mutableListOf<String>()
        private val recording = Recording()
        private val library = service.muk.library
        private var preferences = o.preferences
        private var pattern: TaskPattern? = null
        private val useMemory = o.memory && !o.cloud && !o.previewAlarm
        private val repeats = Repetition()
        private val once = OnceOnly(task)
        private val math = Arithmetic.parse(task)
        private var refusedRepeat = false
        private var requested = false
        private var noImage = false
        private var canAskForImage = false
        private var challengedCompletion = false
        private val running get() = report.status == "running" && report.steps.size < budget

        suspend fun execute() {
            if (Guard.secretText(task)) {
                report.finish("handoff", "Keep passwords, verification codes and card details private. Please do this part yourself.")
                return
            }
            if (o.mode == Mode.ACT && (task.contains("zomato",true) || task.contains(" from ",true))) {
                val app = service.rootInActiveWindow?.packageName?.toString().orEmpty()
                val menu = MenuRequest.parse(task,app)
                if (menu != null) {
                    visitMenu(menu)
                    return
                }
                if ((app == MenuRequest.APP || task.contains("zomato",true)) &&
                    Regex("""(?i)\b(order|checkout|replace cart|buy)\b""").containsMatchIn(task)) {
                    report.finish("ask","Please name one dish and its restaurant. Check your cart before ordering.")
                    return
                }
            }
            if (!o.eval) preferences = library.preferences()
            val names = library.voiceNames()
            val local = FastPath.parse(task, preferences, names)?.takeIf {
                !o.cloud || it.tool in setOf("whatsapp", "dial", "alarm", "timer")
            }
            if (local == null && o.mode == Mode.ACT && MessageCommand.requested(task.trim())) {
                // Don't upload an ambiguous recipient or draft to ask a model to guess it.
                report.finish("handoff", "Please use “Send hi to [name] on WhatsApp” or “Send [name] saying [message] on WhatsApp”.")
                return
            }
            perform(local)
            val key = pattern ?: return
            if (useMemory && !report.replay) {
                recording.recipe(key, report)?.let { recipe ->
                    try { library.save(recipe, o.eval) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { DebugHooks.error(e) }
                }
            }
        }

        // Never upload a delivery address, use cached prices or let a planner improvise a substitute.
        private suspend fun visitMenu(request: MenuRequest) {
            val start = now()
            val expected = MenuRequest.APP
            val events = Settle(service.changes)
            var searched = false
            var typed = false
            var selected = false
            var menuSearch = false
            var menuTyped = false
            var typeAttempts = 0
            var fieldStamp: Pair<Int,String>? = null
            fun ask(message: String) { report.finish("ask",message + " Cart unchanged.") }
            if (service.rootInActiveWindow?.packageName?.toString() != expected) {
                step(Act("open_app","name" to "Zomato"),Snapshot(Screen("","",emptyList(),0,0),emptyMap()))
                if (report.status != "running") return
                if (report.steps.lastOrNull()?.ok != true) return ask("I couldn’t open Zomato.")
            }
            var phase = now()
            while (running && now()-start < 22_000L && ++report.planningRounds <= budget) {
                coroutineContext.ensureActive()
                if (service.locked) { report.finish("handoff","Phone locked."); return }
                caption("Checking menu",request.restaurant + " · " + request.dish)
                val stamp = service.changes.value
                val snapshot = observe()
                val screen = snapshot.screen
                if (screen.app != expected || screen.hasSecret) return ask("Please open the restaurant menu in Zomato.")
                val onMenu = request.menu(screen)
                val rows = if (!onMenu && !selected) request.merchantRows(screen) else emptyList()
                val field = request.field(screen)
                val search = request.search(screen)
                val action = when {
                    onMenu -> {
                        val next = request.decision(screen)
                        val box = request.menuField(screen)
                        val icon = request.menuSearch(screen)
                        if (next?.tool == "ask_user" && request.ordering && o.spoken && !o.eval) {
                            val names = request.matches(screen).take(4).map { it.name }
                            if (names.size >= 2) report.menuChoice = MenuRequest.Choice(request.restaurant,names,now())
                        }
                        when {
                            next != null -> next
                            menuSearch && !menuTyped && box != null && request.searchEmpty(box) -> {
                                menuTyped = true
                                Act("type","id" to box.id,"text" to request.dish)
                            }
                            !menuSearch && icon != null && now()-phase > 750 -> {
                                menuSearch = true
                                Act("tap","id" to icon.id)
                            }
                            else -> null
                        }
                    }
                    selected -> null
                    rows.size > 1 -> return ask("Which outlet of " + request.restaurant + "? Open the one you want.")
                    rows.size == 1 -> {
                        selected = true
                        Act("tap","id" to rows.single().id)
                    }
                    field != null && !typed && searched && request.searchEmpty(field) -> {
                        typed = true
                        Act("type","id" to field.id,"text" to request.restaurant)
                    }
                    search != null && !searched && !typed -> {
                        searched = true
                        Act("tap","id" to search.id)
                    }
                    else -> null
                }
                if (action == null) {
                    if (now()-phase > 4200) break
                    events.changed(stamp,230)
                    continue
                }
                if (action.tool == "type") {
                    // Wait for the same focused, empty search field across two observations.
                    val target = screen.element(action.id) ?: return ask("Check the search field.")
                    val identity = target.window to target.viewId
                    if (fieldStamp != identity) {
                        fieldStamp = identity
                        if (menuSearch) menuTyped = false else typed = false
                        events.changed(stamp,160)
                        continue
                    }
                    typeAttempts++
                }
                step(action,snapshot)
                if (report.status != "running") return
                if (report.steps.lastOrNull()?.ok != true && action.tool == "type" && typeAttempts < 2) {
                    // The keyboard can replace the focused node. Never retry a tap or a cart action.
                    if (menuSearch) menuTyped = false else typed = false
                }
                if (report.steps.lastOrNull()?.ok != true && action.tool != "type")
                    return ask("The menu changed before I could verify the selection.")
                phase = now()
            }
            if (report.status == "running") ask("I couldn’t verify " + request.dish + " at " +
                request.restaurant + " on the visible menu. Check the restaurant or scroll to the dish.")
        }

        private suspend fun observe(): Snapshot {
            val start = now()
            return try { service.observer.read() } finally {
                report.observeMs += now() - start
                report.reads++
            }
        }

        // A foreground package can arrive several frames before the actual controls.
        // Wait on accessibility events only when the next step needs an unfinished page.
        private suspend fun observationAfterLaunch(): Snapshot {
            val deadline = now() + 1350L
            var stamp = service.changes.value
            var result = observe()
            val events = Settle(service.changes)
            while (!service.locked && now() < deadline) {
                val s = result.screen
                if (s.hasSecret || Guard.sensitiveApp(s.app)) break
                val loading = when {
                    s.app.isBlank() || s.elements.none { it.owner == s.app } -> true
                    math != null && s.app == Arithmetic.PACKAGE -> math.remaining(s) == null
                    o.mode == Mode.GUIDE -> Guide.waitingForSettings(task,s) ||
                        task.contains("brightness",true) && s.app == "com.android.settings" &&
                            GoalCheck.brightnessSlider(s) == null
                    else -> s.app == "com.android.settings" && task.contains("brightness",true) &&
                        s.activity.contains("Display",true) && GoalCheck.brightnessSlider(s) == null
                }
                coroutineContext.ensureActive()
                val quiet = if (loading) 180L else 105L
                val changed = events.changed(stamp,(deadline-now()).coerceIn(1L,quiet))
                stamp = service.changes.value
                result = observe()
                // A launch may temporarily expose a stale copy of the destination
                // while windows swap. Check identity AND layout across the quiet period.
                if (!loading && !changed && stamp == service.changes.value &&
                    result.screen.fingerprint == s.fingerprint) break
            }
            return result
        }

        private suspend fun perform(local: Act?) {
            var rounds = 0
            var useDirect = !o.cloud
            while (running && ++rounds <= budget) {
                report.planningRounds = rounds
                coroutineContext.ensureActive()
                caption("Thinking", "Reading the screen")
                if (service.locked) { report.finish("handoff", "Please unlock your phone."); return }
                // Literal intents need no view tree. Avoid walking an unrelated private page on the
                // critical path. Actions that use controls still re-read and authorize their targets.
                val independent = local?.tool in Tools.shortcuts || local?.tool == "open_app"
                val base = when {
                    independent -> Snapshot(Screen("", "", emptyList(), 0, 0), emptyMap())
                    rounds == 1 && report.warmScreen != null -> report.warmScreen!!.also { report.usedWarmScreen = true }
                    rounds == 1 && afterNavigation || report.steps.lastOrNull()?.tool in Tools.navigation ->
                        observationAfterLaunch()
                    else -> observe()
                }
                report.warmScreen = null
                val s = base.screen
                if (rounds == 1 && useMemory) {
                    val key = TaskPattern.create(o.copy(preferences = preferences), s, local)
                    pattern = key
                    val saved = try { if (o.eval && o.fresh) null else library.find(key, o.eval) }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { DebugHooks.error(e); null }
                    if (saved != null) {
                        caption("Saved task", key.title)
                        val bound = saved.bind(local)
                        if (bound != null) {
                            report.replay = true
                            shortcut(bound, base)
                            return
                        }
                        if (local == null && replay(saved, base)) return
                        report.memoryMiss = true
                        history += "Saved task did not match the current controls. Recheck the screen. Do not repeat verified steps."
                        if (local == null) continue
                    }
                }
                if (local != null && rounds == 1) {
                    shortcut(local, base)
                    return
                }
                if (o.mode == Mode.GUIDE) {
                    Guide.directions(task, s)?.let { step(it, base); return }
                }
                if (s.app.isEmpty() && history.isNotEmpty()) {
                    report.finish("handoff", "Android has hidden this screen. Open the target page manually.")
                    return
                }
                if (s.hasSecret || Guard.sensitiveApp(s.app)) {
                    report.finish("handoff", "A protected screen is open. Continue manually.")
                    return
                }
                if (o.mode == Mode.ACT && finishVerified(s)) return
                // A verified next key, slider, or guide needs no remote decision. It still
                // enters step(), which checks consent, cancellation and the live target.
                if (useDirect && !report.memoryMiss) {
                    val direct = when {
                        o.mode == Mode.GUIDE -> Guide.direct(task, s)
                        o.mode != Mode.ACT -> null
                        math != null && s.app == Arithmetic.PACKAGE -> math.remaining(s)?.firstOrNull()
                            ?.let { Act("tap","id" to it.id) }
                            ?: Act("ask_user","question" to "Please start with a blank Calculator. I left the current entry alone.")
                        math != null && rounds == 1 && task.contains("calculator",true) ->
                            Act("open_app","name" to "Calculator")
                        else -> GoalCheck.direct(task, s, mayNavigate = rounds == 1)
                    }
                    if (direct != null) {
                        val previousSteps = report.steps.size
                        step(direct, base)
                        if (!running) break
                        useDirect = report.steps.size > previousSteps && report.steps.last().ok
                        continue
                    }
                }
                val wanted = !noImage && ImagePolicy.wants(o.vision, s.poor, requested)
                requested = false
                val picture = if (wanted) {
                    caption("Thinking", "Reading a marked screenshot")
                    if (service.muk.providers.active().none { it.vision })
                        ImageInput(note = "Image unavailable. Use the element list.")
                    else service.vision.capture(s)
                } else ImageInput()
                if (picture.unavailable) {
                    report.imageUnavailable = true
                    noImage = true
                }
                canAskForImage = !wanted && !noImage && o.vision == "auto"
                val note = if ((!canAskForImage && picture.jpeg == null) || noImage)
                    "Image unavailable. Work from the text only." else picture.note
                val prompt = Planner.prompt(task, o.mode, s, history, preferences, picture.jpeg, note)
                caption("Thinking", "Choosing the next step")
                var snapshot = base
                try { service.muk.brain.plan(prompt, attempts = report.requests) { a ->
                    val screen = snapshot.screen
                    if (a.usesElement && (screen.app != s.app ||
                            screen.element(a.id)?.identity != s.element(a.id)?.identity)) {
                        history += "Screen changed. Observe before using a new id."
                        return@plan false
                    }
                    if (!step(a, snapshot) || !running) return@plan false
                    snapshot = observe()
                    if (o.mode == Mode.ACT && finishVerified(snapshot.screen)) return@plan false
                    snapshot.screen.app == s.app && !snapshot.screen.hasSecret
                } } catch (e: ModelFailure) {
                    if (picture.jpeg == null) throw e
                    noImage = true
                    report.imageUnavailable = true
                    history += "Image provider unavailable. Use visible elements only."
                }
            }
            if (report.status == "running") report.finish("limit", "Reached the run limit. Please take over.")
        }

        private fun finishVerified(screen: Screen): Boolean {
            val summary = GoalCheck.verified(task,screen) ?: return false
            recording.last = screen
            report.goalVerified = true
            report.verifiedNumber = math?.takeIf { it.verified(screen) }?.answer
            report.finish("done",summary)
            return true
        }

        private suspend fun shortcut(a: Act, base: Snapshot) {
            report.shortcut = true
            step(a, base)
            if (running) {
                if (report.steps.lastOrNull()?.ok == true) report.finish("done", completion(a))
                else report.finish("handoff", "Couldn't verify that shortcut. Check the target app.")
            }
        }

        private suspend fun replay(recipe: Recipe, base: Snapshot): Boolean {
            var snapshot = base
            if (o.mode != Mode.ACT && (!base.screen.complete || base.screen.hasSecret ||
                    base.screen.contentKey() != recipe.finalKey)) return false
            for (saved in recipe.steps) {
                coroutineContext.ensureActive()
                if (service.locked || !running) return false
                val a = saved.resolve(snapshot.screen) ?: return false
                val count = report.steps.size
                step(a, snapshot)
                if (report.status != "running") {
                    report.replay = true
                    return true
                }
                if (count == report.steps.size || !report.steps.last().ok) return false
                snapshot = if (a.tool in Tools.navigation) observationAfterLaunch() else observe()
            }
            val end = snapshot.screen
            if (o.mode == Mode.ACT && finishVerified(end)) {
                report.replay = true
                return true
            }
            if (end.hasSecret || end.contentKey() != recipe.finalKey ||
                o.mode == Mode.ACT && GoalCheck.unmet(task, end) != null) return false
            report.replay = true
            report.finish("done", recipe.answer.ifBlank { "Completed the saved steps." })
            return true
        }

        private fun completion(a: Act) = when (a.tool) {
            "alarm" -> if (o.previewAlarm) "Verified the date and time. Left unsaved."
                else "Alarm requested for %02d:%02d".format(a.num("hour"), a.num("minute")) +
                    if (a["tomorrow"].toBoolean()) " tomorrow." else "."
            "timer" -> "Requested a timer for " + a["seconds"] + " seconds."
            "settings" -> "Opened " + a["page"].replace('_', ' ') + " settings."
            "open_app" -> "Opened " + a["name"] + "."
            "youtube", "maps", "play_store" -> "Opened search for “" + a["query"] + "”."
            else -> "Done."
        }

        // All action sources, including local shortcuts, enter through this policy boundary.
        // False stops consumption of the current streamed batch immediately.
        private suspend fun step(proposed: Act, snapshot: Snapshot): Boolean {
            coroutineContext.ensureActive()
            if (!running) return false
            val screen = snapshot.screen
            val a = if (o.mode == Mode.GUIDE) Guide.verify(task, screen, proposed) else proposed
            if (math != null && screen.app == Arithmetic.PACKAGE && a.tool !in Tools.readOnly) {
                val remaining = math.remaining(screen)
                if (remaining == null) {
                    report.finish("handoff", "Please start with a blank Calculator. I left the current entry alone.")
                    return false
                }
                if (remaining.isEmpty()) {
                    report.finish("done", "Calculator shows " + math.answer + ".")
                    return false
                }
                if (a.tool != "tap" || remaining.first().id != a.id) {
                    val note = math.advice(screen)
                    if (note in history) report.finish("handoff", "I couldn't verify the next calculator key.")
                    else history += note
                    return false
                }
            }
            if (once.duplicate(screen, a)) {
                history += "Already performed once. Do not repeat " + a.label() + ". Continue only with remaining steps or finish."
                if (refusedRepeat) report.finish("loop", "Stopped to avoid repeating a step you requested once.")
                refusedRepeat = true
                return false
            }
            if (repeats.repeated(screen, a)) {
                report.finish("loop", "The same action kept returning to this screen. Please take over.")
                return false
            }
            if (a.tool == "done" && o.mode == Mode.ACT) {
                val unsupported = GoalCheck.unproven(task,a["summary"],report.steps)
                if (unsupported != null) {
                    if (challengedCompletion) report.finish("handoff","I couldn’t verify that change. Please check the screen.")
                    else {
                        challengedCompletion = true
                        history += unsupported
                        if (canAskForImage && GoalCheck.visualTarget(task)) requested = true
                    }
                    return false
                }
                val unmet = GoalCheck.unmet(task, screen)
                if (unmet != null) {
                    if (unmet in history) report.finish("handoff", "I could not verify every change. $unmet")
                    else history += unmet
                    return false
                }
            }
            if (a.tool == "done" || a.tool == "ask_user") {
                recording.last = screen
                report.finish(if (a.tool == "done") "done" else "ask",
                    a["summary"].ifEmpty { a["question"] })
                return false
            }
            if (a.tool == "screenshot" && canAskForImage) {
                requested = true
                return false
            }
            if (a.tool !in Tools.formats || a.tool == "screenshot") {
                history += "Unsupported tool. Try an available control."
                return false
            }
            val check = Guard.evaluate(a, screen, o.mode, task)
            if (check.verdict == Verdict.HANDOFF) {
                report.finish("handoff", check.reason)
                return false
            }
            if (check.verdict == Verdict.CONFIRM) {
                report.gates++
                if (o.eval) {
                    report.finish("gate", "Stopped before confirmation")
                    return false
                }
            }
            val description = a.description(screen.element(a.id))
            if (o.stepByStep && check.verdict == Verdict.ALLOW && !o.eval) {
                caption("Waiting for you", description)
                if (!review(description, false)) {
                    report.finish("cancelled", "Cancelled")
                    return false
                }
            }
            caption(a.label(), screen.element(a.id)?.label.orEmpty().take(80))
            val result = service.hands.run(a, snapshot, o.mode, task, o.previewAlarm, spoken = o.spoken) { gate ->
                if (o.eval) false else {
                    caption("Waiting for you", "Review the action")
                    review(gate.reason, true)
                }
            }
            if (result.ok && a.tool != "wait" && report.firstAction == null) report.firstAction = result.issuedAt
            report.steps += StepTiming(a.tool, result.actionMs, result.settleMs, result.ok)
            if (result.ok) {
                once.record(screen, a)
                if (useMemory && !report.shortcut) recording.note(screen, a)
            }
            history += description + " → " + result.note
            if (result.handoff) { report.finish("handoff", result.note); return false }
            if (!result.ok && result.gated) {
                report.finish("cancelled", "Cancelled or the screen changed. No retry.")
                return false
            }
            if (a.tool == "highlight" && result.ok) {
                recording.last = screen
                report.highlighted = screen.element(a.id)?.bounds
                report.finish("done", a["note"])
                return false
            }
            if (result.gated) {
                report.finish("confirmed", "Confirmed action performed. Check the result on screen.")
                return false
            }
            if (result.ok && a.tool in setOf("alarm", "timer")) {
                report.finish("done", completion(a))
                return false
            }
            return result.ok && a.tool !in Tools.navigation
        }

        private suspend fun review(message: String, sensitive: Boolean): Boolean {
            val shownAt = now()
            return try { service.confirm(message, sensitive, o.spoken) }
            finally { report.confirmationMs += now() - shownAt }
        }
    }
}
