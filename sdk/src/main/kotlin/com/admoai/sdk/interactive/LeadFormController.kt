package com.admoai.sdk.interactive

import android.os.Handler
import android.os.Looper
import android.view.View
import com.admoai.sdk.DecisionTiming
import com.admoai.sdk.monotonicNanos as defaultMonotonicNanos
import java.net.URLEncoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * What the controller needs from the page it drives: a view, a way to load the launch URL, to send
 * one bridge text and to hear one. The SDK's real implementation is [SecureFormWebView].
 */
internal interface BridgeTransport {
    val view: View?

    fun load(url: String)

    fun send(text: String)

    fun setOnMessage(listener: (String) -> Unit)

    fun setOnRendererGone(listener: () -> Unit)

    /** Called once when the view refused a navigation the form tried (a POST or a second page). */
    fun setOnNavigationBlocked(listener: () -> Unit)

    /**
     * Called once when the form's entry page could not be loaded: with the HTTP status the server
     * answered (400 or more), or `null` when the page could not be reached at all.
     */
    fun setOnLoadFailed(listener: (httpStatus: Int?) -> Unit)

    /**
     * Replaces a surface whose renderer is gone with a fresh one behind the same [view], so a retry
     * can load the form again. Listeners stay registered.
     */
    fun renew()

    /**
     * Whether the form's view is on screen: attached to a window, shown, with a non-empty visible
     * rectangle. A transport that cannot tell answers true.
     */
    val isOnScreen: Boolean

    /** Called with the new value each time [isOnScreen] changes. */
    fun setOnScreenChanged(listener: (Boolean) -> Unit)

    fun destroy()
}

/** Runs work on the main thread: now-or-soon ([post]) and later ([postDelayed], cancellable). */
internal interface LeadFormScheduler {
    fun post(block: () -> Unit)

    /** Runs [block] after [delayMs]; the returned function cancels it. */
    fun postDelayed(delayMs: Long, block: () -> Unit): () -> Unit

    /** The clock [postDelayed] counts on, in milliseconds. */
    fun now(): Long
}

/** The real scheduler: the main looper. [post] runs at once when already on the main thread. */
internal object MainLooperScheduler : LeadFormScheduler {
    private val handler by lazy { Handler(Looper.getMainLooper()) }

    override fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    override fun postDelayed(delayMs: Long, block: () -> Unit): () -> Unit {
        val task = Runnable(block)
        handler.postDelayed(task, delayMs)
        return { handler.removeCallbacks(task) }
    }

    // Handler delays count uptime, which also stops while the device sleeps.
    override fun now(): Long = android.os.SystemClock.uptimeMillis()
}

/**
 * Prepares and opens one form: a Lead Generation form or a Preference Collector survey ([formType]).
 * Create one per served creative with [com.admoai.sdk.Admoai.createFormController] (any form type the
 * app declared) or [com.admoai.sdk.Admoai.createLeadFormController] (Lead Generation only).
 *
 * The app still renders the creative, fires its impression and its single click. The controller
 * never fires a click, never fetches another ad and never shows a stale form.
 *
 * Typical use: [prepare] while the creative is on screen; on the viewer's tap call [open], read
 * [state], and fire the creative's click only when the state is not [LeadFormState.Expired],
 * [LeadFormState.Disposed] or a [LeadFormState.Failed] that cannot be retried; add [view] to the
 * screen right after the tap, under your own loading UI (never hidden), and call [setVisible] with
 * `true` as soon as that screen is on screen (and `false` when it is hidden again). The form reports
 * itself visible once it is ready; a ready form the app does not show within 30 seconds of foreground
 * time fails retryably, and [retry] shows it again. [dispose] when the form goes away, whatever the
 * reason.
 *
 * Every step of the handshake with the form's page has a deadline from the shared contract, counted
 * in foreground time only. A missed deadline ends in a retryable [LeadFormState.Failed]; [retry] (or
 * the viewer's next tap through [open]) loads the page again in the same view, and a tap already
 * made is kept. A message the SDK refuses while it waits for that very step ends the form.
 *
 * Not thread-safe: call every method from the main thread. The form's messages are delivered on the
 * main thread too.
 */
class LeadFormController internal constructor(
    private val descriptor: FormExperience,
    /** How the app shows the form; told to the form so it draws its own close button only full screen. */
    val presentation: LeadFormPresentation,
    host: LeadFormHost,
    transportFactory: () -> BridgeTransport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val channel: String = newChannel(),
    private val log: (String) -> Unit = {},
    /** The app's Lead Generation values; null for a form that asks the app for none (a survey). */
    private val valueProvider: LeadFormValueProvider?,
    private val fireTracking: (String) -> Unit = {},
    private val scheduler: LeadFormScheduler,
    private val registry: LeadFormRegistry? = null,
    private val generation: Long = 0L,
    private val contract: BridgeContract = BridgeContract,
    /** A view to hand out when no secure surface could be created (null: [view] throws instead). */
    private val blankView: (() -> View)? = null,
    /** The monotonic clock a stamped deadline is judged on. */
    private val elapsedRealtime: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    /** Told when the device proved it cannot create the form's WebView, so requests stop declaring support. */
    private val onSurfaceUnavailable: () -> Unit = {},
    /** Whether the caller is on the main thread (a WebView created elsewhere throws by design). */
    private val isMainThread: () -> Boolean = ::onMainThread,
    /** Whether the app is in the foreground: the form's deadlines count only foreground time. */
    private val foreground: LeadFormForeground = AlwaysForeground,
    /** The monotonic clock the form's page load is timed on (BR-5b), in nanoseconds. */
    private val monotonicNanos: () -> Long = ::defaultMonotonicNanos
) {
    // Released on dispose, so a controller the app keeps never keeps the host or the factory's context.
    private var host: LeadFormHost? = host
    private var transportFactory: (() -> BridgeTransport)? = transportFactory

    private var session = BridgeSession(descriptor.formInstanceId, channel, descriptor.type)
    private val mutableState = MutableStateFlow<LeadFormState>(LeadFormState.Idle)
    private var transport: BridgeTransport? = null
    private var surfaceUnavailable = false

    /** When the latest load of the page started, until the page answers `prepared` (BR-5b). */
    private var formLoadStartNanos: Long? = null

    /** How long the latest load took, once the page answered `prepared`; null until then. */
    private var formLoadMs: Long? = null

    /** The form ended and its surface was destroyed: no new one is ever created for it. */
    private var transportReleased = false

    /** The form reached a final state; set before the state is published so a waiting form gets its place first. */
    private var finished = false

    /** Set while a retryable failure frees the hidden place, before the state is published. */
    private var failingForNow = false

    /** The view the app was handed, kept so [view] answers with it for the controller's whole life. */
    private var heldView: View? = null

    /** The page reported the Website click before the Website link was handed to the app. */
    private var websiteClickPending = false
    private var fallbackView: View? = null

    /** The viewer tapped (the app called [open]); kept across retries until the form is activated. */
    private var openRequested = false
    private var pendingOpen = false
    private var visibleRequested = false
    private var visibleOnWire = false
    private var bridgeReadyCount = 0
    private var activateSent = false
    private var activatedReceived = false
    private var submittedReceived = false
    private var websiteLinkHanded = false
    private var pageMessageReceived = false
    private var disposed = false

    /** The next [retry] loads the page again (it never arrived, a deadline passed, or its renderer is gone). */
    private var reloadOnRetry = false
    private var loadStarted = false
    private var everVisible = false

    /** Waiting for a hidden place (see [LeadFormRegistry.placeFreed]); [waitingSince] orders the queue. */
    internal var isWaitingToPrepare = false
        private set
    internal var waitingSince = 0L
        private set

    private var requested: Set<StandardAttributeKey> = emptySet()
    private var events: Map<String, String> = emptyMap()

    /**
     * A survey's step URLs since the last `activated`, by step id (contract pack F2, `step_event`).
     * A new activation replaces them; the fired set below survives it (and, for a survey, a reopen by a
     * new controller on the same creative), so a step is reported once
     * per form instance even across reloads.
     */
    private val stepUrls = LinkedHashMap<String, String>()
    private var fired: MutableSet<String> = HashSet()
    private var lookupId = 0
    private var prefillDone = true
    private var cancelLookupTimer: (() -> Unit)? = null
    private var lookupDeadline = 0L
    private var cancelDeadline: (() -> Unit)? = null
    private var deadlineId = 0

    /** The armed deadline: what it waits for, its time left, and whether its clock runs now. */
    private var deadlineArmed = false
    private var deadlineRunning = false
    private var deadlineLeft = 0L
    private var deadlineStartedAt = 0L
    private var awaiting: Set<String> = emptySet()
    private var awaitingVisible = false
    private var stopObservingForeground: (() -> Unit)? = null

    /** The last failure was the visible deadline: a retry shows the live page again, without reloading. */
    private var visibleTimedOut = false

    /** True once a user change or opt-out invalidated this controller: it must release no value. */
    private fun stale(): Boolean = registry?.isCurrent(generation) == false

    internal val isDisposed: Boolean
        get() = disposed

    /**
     * True while this form holds a loaded hidden view that has never been shown: it counts toward
     * the hidden bound. A form that ended has lost its view and frees its place.
     */
    internal val countsAsHiddenPrepared: Boolean
        get() = !disposed && !finished && !failingForNow && loadStarted && !everVisible &&
            mutableState.value !is LeadFormState.Failed

    /** Where the form is now. */
    val state: StateFlow<LeadFormState> = mutableState.asStateFlow()

    /** The form instance this controller drives, as the decision response named it. */
    val formInstanceId: String = descriptor.formInstanceId

    /** What kind of form this controller opens. */
    val formType: FormExperienceType = descriptor.type

    /**
     * The view that shows the form: the same view for the controller's whole life, also across a
     * retry. It loads nothing by itself: [prepare] or [open] does. Throws [IllegalStateException]
     * after [dispose].
     */
    fun view(): View {
        check(!disposed) { "The controller was disposed" }
        heldView?.let { return it }
        ensureTransport()?.view?.let {
            heldView = it
            return it
        }
        fallbackView?.let { return it }
        val blank = blankView?.invoke() ?: throw IllegalStateException("The form has no view")
        fallbackView = blank
        return blank
    }

    /**
     * Loads the form hidden and prepares it, so a later [open] is quick. Safe to repeat. When two
     * other forms are already loaded and hidden, this one waits and starts as soon as a place frees
     * (one of them is shown, ends or is disposed); [open] never waits.
     */
    fun prepare() = prepare(force = false)

    private fun prepare(force: Boolean) {
        if (disposed || mutableState.value != LeadFormState.Idle) return
        if (expired()) {
            expire()
            return
        }
        if (!force && registry?.mayPrepare(this) == false) {
            if (!isWaitingToPrepare) {
                isWaitingToPrepare = true
                waitingSince = ++waitSequence
            }
            return
        }
        isWaitingToPrepare = false
        val t = ensureTransport() ?: return
        loadStarted = true
        mutableState.value = LeadFormState.Preparing
        load(t)
    }

    /** Called by the registry when a hidden place freed. */
    internal fun resumeWaitingPrepare() {
        if (!isWaitingToPrepare) return
        prepare(force = false)
    }

    /**
     * The viewer's tap: activates the form as soon as it is prepared. Safe to repeat. After a
     * failure that can be retried, the tap retries and the form opens once it is ready. Read [state]
     * right after: when it is [LeadFormState.Expired], [LeadFormState.Disposed] or a
     * [LeadFormState.Failed] that cannot be retried, nothing will open, so do not fire the click.
     */
    fun open() {
        if (disposed) return
        tapped = true
        stopExpiryWatch()
        when (val s = mutableState.value) {
            LeadFormState.Idle, LeadFormState.Preparing, LeadFormState.Prepared -> if (expired()) {
                expire()
                return
            }

            is LeadFormState.Failed -> if (s.retryable && !visibleTimedOut && expired()) {
                expire()
                return
            }

            else -> Unit
        }
        when (val s = mutableState.value) {
            LeadFormState.Idle -> {
                openRequested = true
                pendingOpen = true
                prepare(force = true)
            }

            LeadFormState.Preparing -> {
                openRequested = true
                pendingOpen = true
            }

            LeadFormState.Prepared -> {
                openRequested = true
                activate()
            }

            is LeadFormState.Failed -> if (s.retryable) {
                openRequested = true
                retry()
            }

            else -> Unit
        }
    }

    /** Tells the form whether the app is showing it right now. Repeating the same value does nothing. */
    fun setVisible(visible: Boolean) {
        if (disposed || visible == visibleRequested) return
        visibleRequested = visible
        when (mutableState.value) {
            LeadFormState.ReadyToShow -> if (visible) becomeVisible()
            LeadFormState.Visible, LeadFormState.Submitting, is LeadFormState.Submitted -> syncVisibility()
            else -> Unit
        }
    }

    /**
     * Call it from the app's back handling. Returns `true` when the SDK consumed the press: the form
     * is on screen, so the form goes back one step itself (or asks the app to close through
     * [LeadFormHost.onRequestClose] on its first step and on its confirmation). Returns `false` when
     * the form is not on screen: the press belongs to the app. While a submission is in progress the
     * press is consumed and nothing happens. The SDK never closes the form on back by itself.
     */
    fun handleBack(): Boolean {
        if (disposed || !visibleOnWire) return false
        return when (mutableState.value) {
            LeadFormState.Visible, is LeadFormState.Submitted -> {
                // The press is consumed even when the transport is down: the form is still on screen.
                send("back")
                true
            }

            LeadFormState.Submitting -> true

            else -> false
        }
    }

    /**
     * Retries after a failure that reported `retryable`. Does nothing in any other state. A tap the
     * viewer already made is kept: the form opens once it is ready again.
     */
    fun retry() {
        if (disposed) return
        val failed = mutableState.value as? LeadFormState.Failed ?: return
        if (!failed.retryable) return
        if (visibleTimedOut) {
            // The page is alive and activated: show it again, no reload and no expiry check.
            visibleTimedOut = false
            mutableState.value = LeadFormState.ReadyToShow
            if (mutableState.value != LeadFormState.ReadyToShow) return
            if (visibleRequested) becomeVisible()
            if (mutableState.value == LeadFormState.ReadyToShow) arm(VISIBLE_TIMEOUT_MS, emptySet(), visible = true)
            return
        }
        if (expired()) {
            expire()
            return
        }
        if (reloadOnRetry) {
            reload()
            return
        }
        if (activateSent) {
            activate()
        } else if (send("retry_prepare")) {
            pendingOpen = openRequested
            mutableState.value = LeadFormState.Preparing
            arm(contract.preparedTimeoutMs, PREPARED_ENDS)
        }
    }

    /**
     * Ends the form: tells it to drop what it holds, destroys the view and ignores everything after.
     * Safe to repeat. Call it whenever the form goes away.
     */
    fun dispose() {
        if (disposed) return
        disposed = true
        stopExpiryWatch()
        isWaitingToPrepare = false
        lookupId++
        cancelLookupTimer?.invoke()
        cancelLookupTimer = null
        disarm()
        requested = emptySet()
        events = emptyMap()
        stepUrls.clear()
        val t = transport
        if (t != null) {
            if (pageMessageReceived) {
                try {
                    t.send(session.encode("dispose", EMPTY))
                } catch (_: Throwable) {
                    // Best effort: the page may already be gone.
                }
            }
            release(t)
        }
        transport = null
        host = null
        transportFactory = null
        heldView = null
        // Free the place first: the oldest waiting form gets it before a collector can prepare another.
        registry?.placeFreed()
        mutableState.value = LeadFormState.Disposed
    }

    override fun toString(): String =
        "LeadFormController(formInstanceId=$formInstanceId, presentation=$presentation, state=${mutableState.value})"

    /**
     * The deadline is judged on the monotonic clock when the response carried the server's time
     * (see [FormExperience.deadlineElapsedRealtimeMillis]), so a device clock
     * set wrong neither expires a fresh form nor keeps an old one; otherwise on the device clock.
     */
    private fun expired(): Boolean {
        // A survey this SDK already opened reopens on its session: the engine's clock ends it, through
        // the page's `expired` answer, never the serve deadline (PC-BR-164, PC-BR-166).
        if (reopensSession()) return false
        val monotonic = descriptor.deadlineElapsedRealtimeMillis
        return if (monotonic != null) elapsedRealtime() >= monotonic else clock() >= descriptor.expiresAtEpochMillis
    }

    /** The preparation passed its deadline: the page holds the token, so its view is released. */
    private fun expire() = end(LeadFormState.Expired)

    /** Moves to a state the form never leaves, releasing the view and the hidden place it held. */
    private fun end(state: LeadFormState) {
        disarm()
        stopExpiryWatch()
        isWaitingToPrepare = false
        pendingOpen = false
        finished = true
        transport?.let { release(it) }
        transport = null
        transportReleased = true
        // Free the place first: the oldest waiting form gets it before a collector can prepare another.
        registry?.placeFreed()
        mutableState.value = state
    }

    private fun release(t: BridgeTransport) {
        try {
            t.setOnMessage { }
            t.setOnRendererGone { }
            t.setOnNavigationBlocked { }
            t.setOnLoadFailed { }
            t.setOnScreenChanged { }
            t.destroy()
        } catch (_: Throwable) {
            // Nothing more to release.
        }
    }

    /**
     * The transport, created on first use. A surface the device cannot create (its WebView is
     * missing, disabled or updating) ends the form instead of throwing into the app.
     */
    private fun ensureTransport(): BridgeTransport? {
        transport?.let { return it }
        if (surfaceUnavailable || transportReleased || disposed) return null
        val t = try {
            transportFactory?.invoke() ?: return null
        } catch (e: Throwable) {
            surfaceUnavailable = true
            surfaceFailed(e)
            return null
        }
        t.setOnMessage { text -> onMessage(text) }
        t.setOnRendererGone { onRendererGone() }
        t.setOnNavigationBlocked { onNavigationBlocked() }
        t.setOnLoadFailed { status -> onLoadFailed(status) }
        t.setOnScreenChanged { updateDeadlineClock() }
        transport = t
        if (heldView == null) heldView = t.view
        return t
    }

    /**
     * The form's WebView could not be created. On the main thread that is the device (its WebView is
     * missing, disabled or updating): the SDK is told, so requests stop declaring support. Off the
     * main thread it is the app's mistake (a WebView must be created on the main thread): this form
     * ends, and nothing else changes.
     */
    private fun surfaceFailed(e: Throwable) {
        val mainThread = isMainThread()
        log(
            "Lead form surface could not be created: ${e.javaClass.simpleName}" +
                if (mainThread) "" else " (called off the main thread)"
        )
        if (mainThread) onSurfaceUnavailable()
        end(LeadFormState.Failed(SURFACE_UNAVAILABLE, false))
    }

    /**
     * Loads the form page. A load renews a WebView that already loaded something, which can fail
     * like a first creation (a WebView provider missing or updating): the form then ends instead of
     * throwing into the app or staying `Preparing` with no deadline.
     */
    private fun load(t: BridgeTransport) {
        arm(contract.bridgeReadyTimeoutMs, setOf("bridge_ready"))
        try {
            // Every load restarts the form load time: a value measured before belongs to the old load.
            val launchUrl = launchUrlWithIdentity()
            formLoadMs = null
            formLoadStartNanos = monotonicNanos()
            t.load(launchUrl)
        } catch (e: Throwable) {
            surfaceFailed(e)
        }
    }

    /** Loads the page again in the same view, with the same identity, after a failure the SDK started over. */
    private fun reload() {
        val t = transport ?: return
        reloadOnRetry = false
        // A fresh page: a fresh bridge session, and nothing of the previous page's handshake counts.
        session = BridgeSession(descriptor.formInstanceId, channel, descriptor.type)
        bridgeReadyCount = 0
        activateSent = false
        activatedReceived = false
        requested = emptySet()
        events = emptyMap()
        stepUrls.clear()
        lookupId++
        cancelLookupTimer?.invoke()
        cancelLookupTimer = null
        prefillDone = true
        pendingOpen = openRequested
        mutableState.value = LeadFormState.Preparing
        load(t)
    }

    private fun launchUrlWithIdentity(): String {
        val base = descriptor.launchUrl.substringBefore('#')
        return "$base#instanceId=${encode(formInstanceId)}&channel=${encode(channel)}"
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private val ended: Boolean
        get() = when (val s = mutableState.value) {
            LeadFormState.Expired, LeadFormState.Disposed -> true
            is LeadFormState.Failed -> !s.retryable
            else -> false
        }

    /**
     * Starts the deadline of the step the controller now waits for (one step at a time). [ends] are
     * the page's messages that end it; a refused message of one of those types ends the form. The
     * clock counts only foreground time: it pauses while the app is in the background and resumes
     * with the time left.
     */
    private fun arm(timeoutMs: Long, ends: Set<String>, visible: Boolean = false) {
        disarm()
        // A collector may have disposed the controller inline on the state published just before.
        if (disposed || finished) return
        deadlineArmed = true
        deadlineLeft = timeoutMs
        awaiting = ends
        awaitingVisible = visible
        if (stopObservingForeground == null) stopObservingForeground = foreground.observe(::onForegroundChanged)
        if (deadlineMayRun()) startDeadlineClock()
    }

    private fun startDeadlineClock() {
        if (deadlineRunning) return
        val id = ++deadlineId
        deadlineRunning = true
        deadlineStartedAt = scheduler.now()
        cancelDeadline = scheduler.postDelayed(deadlineLeft) { onDeadline(id) }
    }

    private fun pauseDeadlineClock() {
        if (!deadlineRunning) return
        deadlineId++
        cancelDeadline?.invoke()
        cancelDeadline = null
        deadlineRunning = false
        deadlineLeft = (deadlineLeft - (scheduler.now() - deadlineStartedAt)).coerceAtLeast(0L)
    }

    /**
     * A deadline counts only foreground time; the visible bound also only the time the form's view is
     * on screen, so a ready form that waits off screen (scrolled away, another screen on top) never
     * fails for it and is shown as soon as it comes back.
     */
    private fun deadlineMayRun(): Boolean =
        foreground.isForeground && (!awaitingVisible || transport?.isOnScreen != false)

    private fun onForegroundChanged(@Suppress("UNUSED_PARAMETER") inForeground: Boolean) = updateDeadlineClock()

    private fun updateDeadlineClock() {
        if (disposed || !deadlineArmed) return
        if (deadlineMayRun()) startDeadlineClock() else pauseDeadlineClock()
    }

    private fun disarm() {
        deadlineId++
        cancelDeadline?.invoke()
        cancelDeadline = null
        deadlineArmed = false
        deadlineRunning = false
        awaiting = emptySet()
        awaitingVisible = false
        stopObservingForeground?.invoke()
        stopObservingForeground = null
    }

    private fun onDeadline(id: Int) {
        if (disposed || id != deadlineId || ended) return
        val visible = awaitingVisible
        disarm()
        val code = contract.handshakeTimeoutErrorCode
        if (visible) {
            // The form was ready but the app never showed it: the live page is kept for a retry.
            log("Lead form was ready but not shown in time")
            visibleTimedOut = true
        } else {
            log("Lead form handshake deadline passed")
            reloadOnRetry = true
        }
        pendingOpen = false
        failForNow(code)
    }

    private fun onRendererGone() {
        if (disposed || ended) return
        disarm()
        if (activatedReceived) {
            // The page was activated: what the viewer typed is gone with the renderer.
            end(LeadFormState.Failed(RENDERER_GONE, false))
            return
        }
        // Before activation nothing was lost. The dead WebView is retired at once and a fresh one
        // takes its place in the same view; a retry loads the form in it, and a tap already made is kept.
        try {
            transport?.renew()
        } catch (e: Throwable) {
            surfaceFailed(e)
            return
        }
        reloadOnRetry = true
        pendingOpen = false
        failForNow(RENDERER_GONE)
    }

    /**
     * A failure the viewer can retry. A form waiting in it is not a hidden prepared form: its place
     * goes to the oldest waiting form first, so a queued prewarm never waits behind a failed one.
     */
    private fun failForNow(code: String) {
        pendingOpen = false
        failingForNow = true
        registry?.placeFreed()
        failingForNow = false
        mutableState.value = LeadFormState.Failed(code, true)
    }

    private fun onNavigationBlocked() {
        if (disposed || ended) return
        end(LeadFormState.Failed("navigation_blocked", false))
    }

    /**
     * The form's entry page never arrived. Only the entry page counts: once the bridge is up, an
     * error on anything the page loads afterwards is not the form failing to load.
     */
    private fun onLoadFailed(httpStatus: Int?) {
        if (disposed || ended || bridgeReadyCount > 0) return
        disarm()
        if (httpStatus == null || httpStatus >= 500 || httpStatus == 429 || httpStatus == 408) {
            // A server error, rate limiting (429), a timeout (408) or a network blip: retry() loads
            // the page again in the same view.
            reloadOnRetry = true
            pendingOpen = false
            failForNow("temporary_failure")
            return
        }
        end(LeadFormState.Failed("form_not_available", false))
    }

    private fun onMessage(text: String) {
        if (disposed) return
        when (val received = session.receive(text)) {
            is Received.Refused -> {
                log("Lead form message refused: ${received.reason}")
                // A page whose bridge_ready this SDK refuses (an unknown bridge version, a bad payload)
                // can never be talked to: the form ends at once, with no deadline to wait out.
                // So does a refused message of a type the current step waits for: it would otherwise
                // run out the deadline and loop as a retryable failure.
                val type = received.type
                if (!ended && type != null && (type == "bridge_ready" || type in awaiting)) {
                    end(LeadFormState.Failed(BRIDGE_ERROR, false))
                }
            }

            is Received.Accepted -> {
                pageMessageReceived = true
                handle(received.type, received.payload)
            }
        }
    }

    private fun handle(type: String, payload: JsonObject) {
        if (type == "request_close") {
            host?.onRequestClose(this)
            return
        }
        if (ended) return
        when (type) {
            "bridge_ready" -> onBridgeReady()

            "prepared" -> onPrepared()

            "activated" -> onActivated(payload)

            "prefill_applied" -> onPrefillApplied()

            "prepare_failed" -> onPrepareFailed(payload)

            "fatal_error" -> fail(payload.string("errorCode"))

            "submitting" -> if (isVisibleState()) mutableState.value = LeadFormState.Submitting

            "submit_failed" -> if (mutableState.value == LeadFormState.Submitting) {
                mutableState.value = LeadFormState.Visible
            }

            "submitted" -> onSubmitted(payload)

            "request_external_url" -> onExternalUrl(payload)

            "event" -> onEvent(payload)

            // A repeated step keeps the URL it was first given.
            "step_event" -> stepUrls.putIfAbsent(payload.string("stepId"), payload.string("url"))

            else -> Unit
        }
    }

    private fun isVisibleState(): Boolean =
        mutableState.value == LeadFormState.Visible || mutableState.value == LeadFormState.Submitting

    private fun onBridgeReady() {
        bridgeReadyCount++
        disarm()
        if (activatedReceived) {
            // The page reloaded by itself after activation: what the viewer typed is gone.
            end(LeadFormState.Failed("reloaded", false))
            return
        }
        val current = mutableState.value
        val lateAfterDeadline = current is LeadFormState.Failed && current.retryable && reloadOnRetry
        if (bridgeReadyCount > 1 || lateAfterDeadline) {
            // The page reloaded before activation, or became ready after its deadline passed: start the
            // preparation over in this page, keeping a tap the viewer already made.
            reloadOnRetry = false
            pendingOpen = openRequested
            activateSent = false
            // The SDK did not start this load, so it cannot know when it began: never report a duration
            // from an earlier page load.
            formLoadMs = null
            formLoadStartNanos = null
            mutableState.value = LeadFormState.Preparing
            // A collector may dispose (or otherwise move) the controller inline on `Preparing`.
            if (mutableState.value != LeadFormState.Preparing) return
        }
        val initialized = send(
            "initialize",
            buildJsonObject {
                put("preparationToken", descriptor.preparationToken)
                put("presentation", presentation.wire)
            }
        )
        if (initialized) {
            arm(
                contract.preparedTimeoutMs,
                PREPARED_ENDS
            )
        } else {
            end(LeadFormState.Failed(BRIDGE_ERROR, false))
        }
    }

    private fun onPrepared() {
        val s = mutableState.value
        // The page's own recovery (a retry of its own after a failure it reported) is followed, never dropped.
        val recovering = s is LeadFormState.Failed && s.retryable && !activateSent && !reloadOnRetry
        if (s != LeadFormState.Preparing && !recovering) return
        disarm()
        formLoadStartNanos?.let { start ->
            formLoadMs = DecisionTiming.wholeMilliseconds(start, monotonicNanos())
            formLoadStartNanos = null
        }
        val tapQueued = pendingOpen || (recovering && openRequested)
        pendingOpen = false
        mutableState.value = LeadFormState.Prepared
        // A collector may open() inline on `Prepared`, and that call already activates. Only activate
        // here when the state is still `Prepared` afterwards.
        if (tapQueued && mutableState.value == LeadFormState.Prepared) activate()
    }

    private fun activate() {
        if (expired()) {
            // A tap queued before the deadline, or a retry after it: the preparation is no longer valid.
            expire()
            return
        }
        if (send("activate")) {
            activateSent = true
            mutableState.value = LeadFormState.Activating
            arm(contract.activatedTimeoutMs, ACTIVATED_ENDS)
        }
    }

    private fun onActivated(payload: JsonObject) {
        // Every accepted `activated` replaces the survey step table (the page resends its steps right
        // after it), even one that changes no state; `fired` is kept, so a step still fires once per instance.
        stepUrls.clear()
        val s = mutableState.value
        // The page's own recovery after an activation failure it reported is followed, never dropped.
        val recovering = s is LeadFormState.Failed && s.retryable && activateSent && !reloadOnRetry
        if (s != LeadFormState.Activating && !recovering) return
        disarm()
        if (recovering) {
            mutableState.value = LeadFormState.Activating
            // A collector may dispose the controller inline on `Activating`: then nothing more happens.
            if (disposed || mutableState.value != LeadFormState.Activating) return
        }
        activatedReceived = true
        requested = payload.getValue("requestedAttributeKeys").jsonArray
            .mapNotNull { StandardAttributeKey.fromWireName((it as JsonPrimitive).content) }
            .toSet()
        events = payload.getValue("events").jsonArray.associate {
            val item = it.jsonObject
            item.string("name") to item.string("url")
        }
        // A survey exchanges no prefill: it is ready to show as soon as it is activated. From now on it
        // is opened: a later controller on the same creative reopens it on its session.
        if (descriptor.type == FormExperienceType.PREFERENCE_COLLECTOR) {
            registry?.markSurveyOpened(this)?.let { shared ->
                shared.addAll(fired)
                fired = shared
            }
            onPrefillApplied()
        } else {
            startPrefill()
        }
    }

    /** Asks the app for the requested values, at most once per activation, within the contract's time. */
    private fun startPrefill() {
        val id = ++lookupId
        cancelLookupTimer?.invoke()
        cancelLookupTimer = null
        prefillDone = false
        if (stale()) {
            dispose()
            return
        }
        // A form that asks the app for no value (a survey) answers the handshake with no value.
        val provider = valueProvider
        if (requested.isEmpty() || provider == null) {
            finishPrefill(id, null)
            return
        }
        lookupDeadline = clock() + contract.prefillLookupTimeoutMs
        cancelLookupTimer = scheduler.postDelayed(contract.prefillLookupTimeoutMs) { finishPrefill(id, null) }
        try {
            provider.lookUpValues(requested) { values ->
                // Copy on the caller's thread, inside a guard: the app's map may change later or throw
                // when read (a Java caller may even pass null); nothing it hands over is read on the main thread.
                val copy: Map<StandardAttributeKey, String>? = try {
                    values.toMap()
                } catch (_: Throwable) {
                    null
                }
                scheduler.post { finishPrefill(id, copy) }
            }
        } catch (e: Throwable) {
            log("Lead Generation value lookup failed: ${e.javaClass.simpleName}")
            finishPrefill(id, null)
        }
    }

    private fun finishPrefill(id: Int, values: Map<StandardAttributeKey, String>?) {
        if (disposed || id != lookupId || prefillDone) return
        if (stale()) {
            // The user changed or the app opted out: release nothing, the form is going away.
            dispose()
            return
        }
        prefillDone = true
        cancelLookupTimer?.invoke()
        cancelLookupTimer = null
        if (mutableState.value != LeadFormState.Activating) return
        // An answer past the deadline counts as no answer, even when the timeout task has not run yet.
        val answer = if (clock() > lookupDeadline) null else values
        val message = buildJsonObject { put("values", LeadFormPrefill.values(answer, requested, contract)) }
        // Checked and sent under the registry's lock: a user change on another thread cannot land
        // between the check and the send, so nothing of the previous user ever reaches the page.
        val prefilled = if (registry == null) {
            send("prefill", message)
        } else {
            registry.whileCurrent(generation) { send("prefill", message) } ?: run {
                dispose()
                return
            }
        }
        // Without the prefill the page has nothing to answer: a failed send ends the form, as a failed initialize does.
        if (prefilled) {
            arm(
                contract.prefillAppliedTimeoutMs,
                setOf("prefill_applied")
            )
        } else {
            end(LeadFormState.Failed(BRIDGE_ERROR, false))
        }
    }

    private fun onEvent(payload: JsonObject) {
        val name = payload.string("name")
        if (name == FORM_STAGE_REACH) {
            // Fires the URL the page gave for this step, never one the SDK composes; a step it never
            // gave is dropped. At most once per step per form instance.
            val stepId = payload.string("stepId")
            val url = stepUrls[stepId] ?: return
            if (fired.add("$FORM_STAGE_REACH:$stepId")) fireEvent(url)
            return
        }
        val url = events[name] ?: return
        if (name == WEBSITE_CTA_CLICK && !websiteLinkHanded) {
            // The Website click is counted only when the Website link is handed to the app. A click the
            // page reports first waits for that hand-off; with no hand-off it is never reported.
            websiteClickPending = true
            return
        }
        if (!fired.add(name)) return
        fireEvent(url)
    }

    /**
     * Fires a form event with the timing values of the answer that carried the form and the form's
     * own load time, added once here: `fireTracking` retries this exact string, so every attempt
     * sends the same address. A form without a pair fires the URL as given.
     */
    private fun fireEvent(url: String) {
        fireTracking(descriptor.decisionTiming?.appendedTo(url, formLoadMs) ?: url)
    }

    private fun onPrefillApplied() {
        if (mutableState.value != LeadFormState.Activating) return
        disarm()
        openRequested = false
        mutableState.value = LeadFormState.ReadyToShow
        if (mutableState.value != LeadFormState.ReadyToShow) return
        // A collector may already have shown the form inline on `ReadyToShow`: one signal, one notification.
        // Otherwise the app has a bounded time to show it.
        if (visibleRequested) becomeVisible()
        // Bounded either way: also when the visibility could not be told to the form.
        if (mutableState.value == LeadFormState.ReadyToShow) arm(VISIBLE_TIMEOUT_MS, emptySet(), visible = true)
    }

    private fun becomeVisible() {
        if (send("became_visible")) {
            if (awaitingVisible) disarm()
            visibleOnWire = true
            val first = !everVisible
            everVisible = true
            // A form on screen no longer counts as hidden: the oldest waiting form gets the place before
            // a collector of `Visible` can prepare another one.
            if (first) registry?.placeFreed()
            mutableState.value = LeadFormState.Visible
        }
    }

    private fun syncVisibility() {
        if (visibleRequested == visibleOnWire) return
        if (send(if (visibleRequested) "became_visible" else "became_hidden")) visibleOnWire = visibleRequested
    }

    private fun onPrepareFailed(payload: JsonObject) {
        disarm()
        val code = payload.string("errorCode")
        if (code == "expired") {
            expire()
            return
        }
        // The contract's error catalog has the last word: a code it marks final is never retryable.
        val pageSaysRetryable = payload["retryable"]?.jsonPrimitive?.content == "true"
        val retryable = BridgeProtocol.retryable(code, pageSaysRetryable)
        if (!retryable) {
            end(LeadFormState.Failed(code, false))
            return
        }
        failForNow(code)
    }

    private fun fail(code: String) {
        if (code == "expired") expire() else end(LeadFormState.Failed(code, false))
    }

    private fun onSubmitted(payload: JsonObject) {
        if (!isVisibleState()) return
        submittedReceived = true
        // The session already refused a receipt of the other form type: a survey's is its responseId.
        val receipt = if (descriptor.type == FormExperienceType.PREFERENCE_COLLECTOR) "responseId" else "leadId"
        mutableState.value = LeadFormState.Submitted(payload.string(receipt), payload.string("submittedAt"))
    }

    private fun onExternalUrl(payload: JsonObject) {
        val purpose = LeadFormLinkPurpose.entries.firstOrNull { it.wire == payload.string("purpose") } ?: return
        if (purpose == LeadFormLinkPurpose.WEBSITE_CTA && !submittedReceived) return
        val target = host ?: return
        val url = payload.string("url")
        if (purpose == LeadFormLinkPurpose.WEBSITE_CTA) {
            websiteLinkHanded = true
            if (websiteClickPending) {
                websiteClickPending = false
                events[WEBSITE_CTA_CLICK]?.let { if (fired.add(WEBSITE_CTA_CLICK)) fireEvent(it) }
            }
        }
        target.onOpenExternalLink(this, purpose, url)
    }

    private fun JsonObject.string(key: String): String = (getValue(key) as JsonPrimitive).content

    /** Encodes and sends one app message; a message the contract refuses fails the controller. */
    private fun send(type: String, payload: JsonObject = EMPTY): Boolean {
        val t = transport ?: return false
        val text = try {
            session.encode(type, payload)
        } catch (e: IllegalArgumentException) {
            log("Lead form message not sent: ${e.message}")
            return false
        }
        return try {
            t.send(text)
            true
        } catch (e: Exception) {
            log("Lead form transport failed: ${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * A survey this SDK instance already opened, through this or another controller on the same
     * creative: the serve deadline, which judges only the first open (PC-BR-143), no longer applies.
     * Asked at every check, so a controller created before the first open follows it.
     */
    private fun reopensSession(): Boolean = descriptor.type == FormExperienceType.PREFERENCE_COLLECTOR &&
        registry?.wasSurveyOpened(descriptor.formInstanceId) == true

    /** The viewer tapped this form at least once: from then on only [open] judges its deadline. */
    private var tapped = false
    private val weakSelf = java.lang.ref.WeakReference(this)
    private var cancelExpiryWatch: (() -> Unit)? = null
    private var stopExpiryForeground: (() -> Unit)? = null

    /**
     * A survey never tapped moves to [LeadFormState.Expired] by itself at its deadline, so the app can
     * stop showing its creative before a tap that could never open it. Lead Generation forms keep
     * their behaviour: only [prepare] and [open] judge their deadline.
     */
    private fun watchExpiry() {
        cancelExpiryWatch = null
        if (disposed || ended || tapped) return
        if (reopensSession()) {
            // Opened already: only the page's `expired` answer can end it, so there is nothing to watch.
            stopExpiryWatch()
            return
        }
        if (expired()) {
            expire()
            return
        }
        val monotonic = descriptor.deadlineElapsedRealtimeMillis
        val left = if (monotonic != null) monotonic - elapsedRealtime() else descriptor.expiresAtEpochMillis - clock()
        // Judged again when it fires: a timer that ran early (or a clock that moved) arms again. The
        // timer holds the form weakly: a survey the app dropped is never kept alive until its deadline.
        val self = weakSelf
        cancelExpiryWatch = scheduler.postDelayed(left.coerceAtLeast(EXPIRY_RECHECK_MS)) { self.get()?.watchExpiry() }
    }

    private fun onForegroundForExpiry(back: Boolean) {
        if (back && cancelExpiryWatch != null) {
            cancelExpiryWatch?.invoke()
            watchExpiry()
        }
    }

    private fun stopExpiryWatch() {
        cancelExpiryWatch?.invoke()
        cancelExpiryWatch = null
        stopExpiryForeground?.invoke()
        stopExpiryForeground = null
    }

    init {
        if (descriptor.type == FormExperienceType.PREFERENCE_COLLECTOR) {
            // The deadline is real time (the token expires on the server whatever the app does), but
            // the timer runs on uptime, which a sleeping device stops: back in the foreground, judge again.
            // The process lifecycle outlives every form: it holds this one weakly, and a listener whose
            // form was collected unsubscribes itself.
            val self = weakSelf
            var unsubscribe: (() -> Unit)? = null
            unsubscribe = foreground.observe { back ->
                val form = self.get()
                if (form == null) unsubscribe?.invoke() else form.onForegroundForExpiry(back)
            }
            stopExpiryForeground = unsubscribe
            watchExpiry()
            if (cancelExpiryWatch == null) stopExpiryWatch()
        }
    }

    private companion object {
        val EMPTY = JsonObject(emptyMap())

        val PREPARED_ENDS = setOf("prepared", "prepare_failed")
        val ACTIVATED_ENDS = setOf("activated", "prepare_failed")

        /** Orders the forms waiting for a hidden place, first come first served. */
        private var waitSequence = 0L
    }
}

private const val SURFACE_UNAVAILABLE = "surface_unavailable"

private const val RENDERER_GONE = "renderer_gone"

private const val BRIDGE_ERROR = "bridge_error"

/** The shortest wait before a survey's deadline is judged again. */
private const val EXPIRY_RECHECK_MS = 1_000L

private const val WEBSITE_CTA_CLICK = "website_cta_click"
private const val FORM_STAGE_REACH = "form_stage_reach"

/** How long a ready form may wait for the app to show it, in foreground time. The same in every Admoai SDK. */
private const val VISIBLE_TIMEOUT_MS = 30_000L

private fun onMainThread(): Boolean = try {
    Looper.myLooper() == Looper.getMainLooper()
} catch (_: Throwable) {
    true // no Android runtime (a JVM test): nothing to tell apart
}
