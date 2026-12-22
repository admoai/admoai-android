package com.admoai.sdk

import android.content.Context
import android.view.View
import androidx.annotation.VisibleForTesting
import com.admoai.sdk.config.AppConfig
import com.admoai.sdk.config.DeviceConfig
import com.admoai.sdk.config.DeviceSignals
import com.admoai.sdk.config.SDKConfig
import com.admoai.sdk.config.UserConfig
import com.admoai.sdk.exception.AdMoaiConfigurationException
import com.admoai.sdk.exception.AdMoaiNetworkException
import com.admoai.sdk.interactive.BridgeProtocol
import com.admoai.sdk.interactive.BridgeTransport
import com.admoai.sdk.interactive.FormExperience
import com.admoai.sdk.interactive.FormExperienceType
import com.admoai.sdk.interactive.InteractiveExperienceOptIn
import com.admoai.sdk.interactive.LeadFormController
import com.admoai.sdk.interactive.LeadFormForeground
import com.admoai.sdk.interactive.LeadFormHost
import com.admoai.sdk.interactive.LeadFormPresentation
import com.admoai.sdk.interactive.LeadFormRegistry
import com.admoai.sdk.interactive.LeadFormScheduler
import com.admoai.sdk.interactive.LeadFormValueProvider
import com.admoai.sdk.interactive.MainLooperScheduler
import com.admoai.sdk.interactive.ProcessForeground
import com.admoai.sdk.interactive.SecureFormSurface
import com.admoai.sdk.interactive.SecureFormWebView
import com.admoai.sdk.model.common.normalizeSessionId
import com.admoai.sdk.model.common.sessionIdRejectionReason
import com.admoai.sdk.model.request.App
import com.admoai.sdk.model.request.CustomTargetingInfo
import com.admoai.sdk.model.request.DecisionRequest
import com.admoai.sdk.model.request.DecisionRequestBuilder
import com.admoai.sdk.model.request.Device
import com.admoai.sdk.model.request.Targeting
import com.admoai.sdk.model.request.User
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.DecisionResponse
import com.admoai.sdk.model.response.InteractiveExperience
import com.admoai.sdk.model.response.MatchedPoint
import com.admoai.sdk.model.response.SLIDE_AUTO_SWIPE_KEY
import com.admoai.sdk.model.response.SLIDE_DEFAULT_CLICK_KEY
import com.admoai.sdk.model.response.SLIDE_SWIPE_KEY
import com.admoai.sdk.model.response.SLIDE_VIEW_KEY
import com.admoai.sdk.model.response.Slide
import com.admoai.sdk.model.response.SlideChange
import com.admoai.sdk.model.response.TrackingDetail
import com.admoai.sdk.model.response.TrackingInfo
import com.admoai.sdk.network.AdMoaiApiService
import com.admoai.sdk.network.AdMoaiApiServiceImpl
import com.admoai.sdk.network.AdmoaiHttpRequest
import com.admoai.sdk.network.ThirdPartyTrackerDispatcher
import com.admoai.sdk.network.ThirdPartyTrackerEvent
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonPrimitive

class Admoai private constructor() {

    private var sdkConfig: SDKConfig? = null
    internal var apiService: AdMoaiApiService? = null
        internal set(value) {
            (field as? Closeable)?.close()
            field = value
        }

    /**
     * Fires `tracking.thirdPartyTrackers` through its own credential-isolated client — never
     * through [apiService], whose client carries the SDK User-Agent and Admoai headers.
     */
    internal var thirdPartyDispatcher: ThirdPartyTrackerDispatcher? = null
        internal set(value) {
            field?.close()
            field = value
        }

    private val configurationMutex = Mutex()

    @Volatile
    private var userConfig: UserConfig? = null

    // Read once per request into a local: a concurrent clearDeviceConfig() must not null it between reads.
    @Volatile
    private var deviceConfig: DeviceConfig? = null

    @Volatile
    private var appConfig: AppConfig? = null

    /** Sticky publisher-provided Journey session id; seeded into each builder, per-request setter wins. */
    @Volatile
    private var stickySessionId: String? = null

    /** Sponsored Pin view URLs already fired — see [trackPointView]. */
    @VisibleForTesting
    internal val pinViewLedger = ViewBeaconLedger()

    /**
     * Carousel slide view URLs already fired — see [trackSlideView]. Its own instance so slide
     * capacity never competes with pins'.
     */
    @VisibleForTesting
    internal val slideViewLedger = ViewBeaconLedger()

    /**
     * The recent answers' first-party URLs, so a URL fired through [fireTracking] can carry its
     * answer's timing pair (bounded, expiring, in memory only). Cleared with the view ledgers.
     */
    @VisibleForTesting
    internal val decisionTimings = DecisionTimingRegistry()

    /**
     * Serializes a slide's view claim + dispatch with slide clicks, so a click on another thread
     * can never overtake a view that was claimed but not yet dispatched: the view always goes out
     * before the click. Reentrant (a click calls [trackSlideView]).
     */
    private val slideDispatchLock = Any()

    /** Test seam: when set, [log] routes here instead of `android.util.Log` (a stub in JVM unit tests). */
    @VisibleForTesting
    internal var logSink: ((String, LogLevel, Throwable?) -> Unit)? = null

    /**
     * Test seam: called synchronously, in call order, with each first-party beacon URL the moment
     * the SDK hands it to the network layer. Dispatch order is the SDK's contract (a slide's view
     * goes out before its click); arrival order at a server is the network's, which no client
     * controls, so tests assert the former here.
     */
    @VisibleForTesting
    @Volatile
    internal var beaconObserver: ((String) -> Unit)? = null

    @Volatile
    private var leadFormValueProvider: LeadFormValueProvider? = null

    @Volatile
    private var preferenceCollectorDeclared: Boolean = false

    @Volatile
    private var saveToWalletDeclared: Boolean = false

    /** Test seam: whether this device's WebView can host the Lead Generation form. */
    @VisibleForTesting
    @Volatile
    internal var secureFormSurfaceAvailable: () -> Boolean = SecureFormSurface::isAvailable

    /** Test seam: builds the form transport in place of the real WebView (null = the real one). */
    @VisibleForTesting
    @Volatile
    internal var leadFormTransportFactory: ((Context, String) -> BridgeTransport)? = null

    /** Test seam: the foreground signal the form's deadlines count on (null = the app process's own). */
    @VisibleForTesting
    @Volatile
    internal var leadFormForeground: LeadFormForeground? = null

    /** Test seam: runs the form's main-thread work in place of the main looper (null = the real one). */
    @VisibleForTesting
    @Volatile
    internal var leadFormScheduler: LeadFormScheduler? = null

    private val leadFormRegistry = LeadFormRegistry()

    /** This device failed to create the form's WebView on the main thread: forms are off until restart. */
    @Volatile
    private var secureFormSurfaceFailed = false

    private fun canHostLeadForms(): Boolean = !secureFormSurfaceFailed && secureFormSurfaceAvailable()

    private fun onSecureFormSurfaceFailed() {
        if (secureFormSurfaceFailed) return
        secureFormSurfaceFailed = true
        log(
            "Lead Generation forms are off until the app restarts: this device could not create the " +
                "form's WebView (missing, disabled or updating). Requests no longer declare support.",
            LogLevel.WARNING
        )
    }

    private fun formScheduler(): LeadFormScheduler = leadFormScheduler ?: MainLooperScheduler

    /**
     * Opts in to Lead Generation: from now on each decision request declares support, and lists by
     * key name (never value) the standard attributes [valueProvider] says the app holds.
     */
    fun enableInteractiveExperiences(valueProvider: LeadFormValueProvider) {
        val previous = leadFormValueProvider
        leadFormValueProvider = valueProvider
        // Forms opened with another provider must not outlive it.
        if (previous != null && previous !== valueProvider) disposeAllLeadForms()
    }

    /**
     * Whether this app's requests declare Lead Generation support: it opted in
     * ([enableInteractiveExperiences]), has not opted out since, and this device can host the form.
     * The same answer as on iOS and Flutter.
     */
    val interactiveExperiencesEnabled: Boolean
        get() = leadFormValueProvider != null && canHostLeadForms()

    /**
     * Turns the Lead Generation opt-in off: requests stop declaring support, and every Lead
     * Generation form is disposed. Preference Collector surveys are left as they are (see
     * [disablePreferenceCollector]).
     */
    fun disableInteractiveExperiences() {
        leadFormValueProvider = null
        // Lead Generation forms only: a survey holds none of the app's values and stays open, as
        // turning surveys off leaves lead forms open. No form created before this call can look up or
        // send a value any more.
        val detached = leadFormRegistry.invalidateWhere { it.formType == FormExperienceType.LEAD_GENERATION }
        if (detached.isEmpty()) return
        formScheduler().post { detached.forEach { it.dispose() } }
    }

    /**
     * Declares that this app shows Preference Collector surveys: from now on each decision request
     * says so, and the app can receive survey ads. Surveys need no value provider and send no
     * attribute key. Independent of [enableInteractiveExperiences], which declares Lead Generation:
     * an app may declare either or both, and receives only the types it declared.
     *
     * Surveys are served on apiVersion "2025-11-01" only.
     */
    fun enablePreferenceCollector() {
        preferenceCollectorDeclared = true
    }

    /**
     * Stops declaring Preference Collector surveys: requests no longer ask for survey ads, and every
     * survey controller this SDK handed out is disposed. Lead Generation forms are left as they are.
     */
    fun disablePreferenceCollector() {
        preferenceCollectorDeclared = false
        val detached = leadFormRegistry.detachSurveys()
        if (detached.isEmpty()) return
        formScheduler().post { detached.forEach { it.dispose() } }
    }

    /**
     * Whether this app's requests declare Preference Collector surveys: it called
     * [enablePreferenceCollector], has not turned it off since, and this device can host the form.
     */
    val preferenceCollectorEnabled: Boolean
        get() = preferenceCollectorDeclared && canHostLeadForms()

    /**
     * Declares that this app shows Save to Wallet ads: from now on each decision request says so, and
     * the app can receive them. The ad is an ordinary creative. On a tap, open its `destination_url`
     * exactly as received, in the browser, and fire the creative's click. It needs no wallet code, no
     * permission and no value provider. Independent of [enableInteractiveExperiences] and
     * [enablePreferenceCollector]: an app receives only the types it declared.
     *
     * Save to Wallet ads are served on apiVersion "2025-11-01" only.
     */
    fun enableSaveToWallet() {
        saveToWalletDeclared = true
    }

    /** Stops declaring Save to Wallet ads: requests no longer ask for them. */
    fun disableSaveToWallet() {
        saveToWalletDeclared = false
    }

    /**
     * Whether this app's requests declare Save to Wallet ads: it called [enableSaveToWallet] and has
     * not turned it off since. Any device can show them.
     */
    val saveToWalletEnabled: Boolean
        get() = saveToWalletDeclared

    /**
     * Disposes every Lead Generation form this SDK handed out. Apps that do not use [UserConfig] call
     * it on sign-out and account switch, so one person's form never outlives them.
     */
    fun disposeAllLeadForms() {
        // The generation advances here, on the calling thread: a form created before this call can no
        // longer look up or send values, even while its disposal waits for the main thread.
        val detached = leadFormRegistry.invalidateAll()
        if (detached.isEmpty()) return
        formScheduler().post { detached.forEach { it.dispose() } }
    }

    /**
     * Creates the controller that prepares and opens the Lead Generation form of [creative], shown
     * as [presentation] and reporting to [host]. Returns null when the app has not opted in (see
     * [enableInteractiveExperiences]), the device has no secure form view, or the creative has no
     * usable Lead Generation experience: render that creative as before, or not at all.
     *
     * It never opens a Preference Collector survey: use [createFormController] for every form type.
     *
     * Call it on the main thread, once per served creative, and dispose the controller when its
     * form goes away.
     */
    fun createLeadFormController(
        context: Context,
        creative: Creative,
        presentation: LeadFormPresentation,
        host: LeadFormHost
    ): LeadFormController? {
        val lead = creative.interactiveExperience as? InteractiveExperience.LeadGeneration ?: return null
        return createController(context, lead.formExperience, presentation, host)
    }

    /**
     * Creates the controller that prepares and opens the form of [creative], whatever its type (see
     * [Creative.formExperience]): a Lead Generation form or a Preference Collector survey, shown as
     * [presentation] and reporting to [host]. Returns null when the app did not declare that type
     * ([enableInteractiveExperiences] for Lead Generation, [enablePreferenceCollector] for surveys),
     * the device has no secure form view, or the creative opens no usable form: render that creative
     * as an ordinary ad without the form, or not at all.
     *
     * A survey asks the app for no value. Call it on the main thread, once per served creative, and
     * dispose the controller when its form goes away.
     */
    fun createFormController(
        context: Context,
        creative: Creative,
        presentation: LeadFormPresentation,
        host: LeadFormHost
    ): LeadFormController? {
        val form = creative.formExperience ?: return null
        return createController(context, form, presentation, host)
    }

    private fun createController(
        context: Context,
        form: FormExperience,
        presentation: LeadFormPresentation,
        host: LeadFormHost
    ): LeadFormController? {
        // Read the generation before the provider: an opt-out or user change from here on makes the
        // controller stale, so registration below refuses it.
        val generation = leadFormRegistry.currentGeneration()
        // Likewise for surveys: read before the declaration, so a survey opt-out from here on makes
        // registration refuse this controller (the opt-out clears the declaration, then advances it).
        val surveyGeneration = leadFormRegistry.currentSurveyGeneration()
        val provider = leadFormValueProvider
        val declared = when (form.type) {
            FormExperienceType.LEAD_GENERATION -> provider != null
            FormExperienceType.PREFERENCE_COLLECTOR -> preferenceCollectorDeclared
            else -> false
        }
        if (!declared || !canHostLeadForms()) return null
        // The bridge can only carry an instance the contract allows; any other would never reach the form.
        if (!BridgeProtocol.validInstanceId(form.formInstanceId)) return null
        val origin = originOf(form.launchUrl) ?: return null
        val factory = leadFormTransportFactory
        // Only the application context is kept: a controller the app holds across a configuration
        // change must not keep the Activity it was created from. The form view borrows its parent's
        // context while attached (see SecureFormWebView).
        val appContext = context.applicationContext ?: context
        val controller = LeadFormController(
            descriptor = form,
            presentation = presentation,
            host = host,
            transportFactory = { factory?.invoke(appContext, origin) ?: SecureFormWebView(appContext, origin) },
            log = { log(it, LogLevel.DEBUG) },
            // A survey never sees the app's Lead Generation values.
            valueProvider = provider.takeIf { form.type == FormExperienceType.LEAD_GENERATION },
            fireTracking = ::fireFormEvent,
            scheduler = formScheduler(),
            registry = leadFormRegistry,
            generation = generation,
            blankView = { View(appContext) },
            onSurfaceUnavailable = ::onSecureFormSurfaceFailed,
            foreground = leadFormForeground ?: ProcessForeground
        )
        val survey = surveyGeneration.takeIf { form.type == FormExperienceType.PREFERENCE_COLLECTOR }
        if (!leadFormRegistry.register(controller, generation, survey)) {
            // The user changed or the app opted out while this controller was being created.
            formScheduler().post { controller.dispose() }
            return null
        }
        return controller
    }

    private fun originOf(url: String): String? = try {
        val uri = java.net.URI(url)
        val host = uri.host
        if (uri.scheme == null || host.isNullOrEmpty()) {
            null
        } else {
            // A frame reports its origin without the scheme's default port, so drop an explicit :443;
            // keep any other port.
            val scheme = uri.scheme.lowercase()
            val port = if (uri.port == -1 || (scheme == "https" && uri.port == 443)) "" else ":${uri.port}"
            "$scheme://${host.lowercase()}$port"
        }
    } catch (_: Exception) {
        null
    }

    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, _ -> }

    @VisibleForTesting
    internal var sdkScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coroutineExceptionHandler)

    private fun applyConfiguration(newConfig: SDKConfig) {
        this.sdkConfig = newConfig
        this.apiService = AdMoaiApiServiceImpl(newConfig, newConfig.networkClientEngine, logWarning = { message ->
            log(message, LogLevel.WARNING)
        })
        // Always `engine = null`: the dispatcher must own a private engine. Reusing
        // networkClientEngine would inherit a publisher-preconfigured OkHttp client's
        // cookie jar, cache and logging interceptors — voiding the isolation (and
        // URL-privacy) guarantees third-party dispatch exists to provide.
        this.thirdPartyDispatcher = ThirdPartyTrackerDispatcher(
            engine = null,
            scopeProvider = { sdkScope }
        ) { message, level -> log(message, level) }
    }

    suspend fun configure(newConfig: SDKConfig) {
        configurationMutex.withLock {
            if (!isInitialized()) {
                throw AdMoaiConfigurationException("SDK not initialized")
            }
            applyConfiguration(newConfig)
        }
    }

    /**
     * Sets the user config. When the user's [UserConfig.id] changes, every open Lead Generation form
     * is closed, so one person's details never appear in another person's form. Apps that do not use
     * [UserConfig] call [disposeAllLeadForms] on sign-out or account switch.
     */
    fun setUserConfig(newUserConfig: UserConfig?) {
        val previous = this.userConfig
        this.userConfig = newUserConfig
        if (newUserConfig?.id != previous?.id) disposeAllLeadForms()
    }

    /**
     * Clears the user config. When a user was set, every open Lead Generation form is closed; apps
     * that do not use [UserConfig] call [disposeAllLeadForms] on sign-out or account switch.
     */
    fun clearUserConfig() {
        val hadUser = this.userConfig != null
        this.userConfig = null
        if (hadUser) disposeAllLeadForms()
    }

    fun getUserConfig(): UserConfig? = this.userConfig

    fun setDeviceConfig(newDeviceConfig: DeviceConfig?) {
        this.deviceConfig = newDeviceConfig
    }

    fun clearDeviceConfig() {
        this.deviceConfig = null
    }

    fun getDeviceConfig(): DeviceConfig? = this.deviceConfig

    fun setAppConfig(newAppConfig: AppConfig?) {
        this.appConfig = newAppConfig
    }

    fun clearAppConfig() {
        this.appConfig = null
    }

    fun getAppConfig(): AppConfig? = this.appConfig

    /**
     * Sets the sticky Journey session id (seeded into each new builder). Rotation is explicit — the
     * SDK never generates or changes it. Blank/over-length values log a PII-safe reason token only.
     */
    fun setSessionId(sessionId: String?) {
        sessionIdRejectionReason(sessionId)?.let {
            log("Journey sessionId rejected ($it)", LogLevel.WARNING)
        }
        this.stickySessionId = normalizeSessionId(sessionId)
    }

    fun clearSessionId() {
        this.stickySessionId = null
    }

    fun getSessionId(): String? = this.stickySessionId

    fun createRequestBuilder(): DecisionRequestBuilder = DecisionRequestBuilder(stickySessionId) { reason ->
        log("Journey sessionId rejected ($reason)", LogLevel.WARNING)
    }

    fun prepareFinalDecisionRequest(initialDecisionRequest: DecisionRequest): DecisionRequest {
        val requestUser = initialDecisionRequest.user
        val globalUser = this.userConfig
        val deviceConf = this.deviceConfig
        val appConf = this.appConfig
        val mergedUserId = requestUser?.id ?: globalUser?.id
        val mergedUserIp = requestUser?.ip ?: globalUser?.ip
        val mergedUserTimezone = requestUser?.timezone ?: globalUser?.timezone ?: deviceConf?.timezone
        val mergedUserConsent = requestUser?.consent ?: globalUser?.consentData
        val mergedUser: User? = if (mergedUserId != null || mergedUserIp != null || mergedUserTimezone != null ||
            mergedUserConsent != null
        ) {
            User(id = mergedUserId, ip = mergedUserIp, timezone = mergedUserTimezone, consent = mergedUserConsent)
        } else {
            null
        }

        val requestTargeting = initialDecisionRequest.targeting
        val finalCustomTargetingInfo = mutableListOf<CustomTargetingInfo>()
        requestTargeting?.custom?.let { finalCustomTargetingInfo.addAll(it) }

        // `distance` has to be in both the test and the copy. A Sponsored Pin request often sets
        // no other axis, and rebuilding Targeting without it drops the publisher's search on the
        // floor: the engine then sees a Sponsored Pin campaign with no spatial question and serves
        // nothing, with no error to explain why.
        val mergedTargeting: Targeting? = if (requestTargeting?.geo != null || requestTargeting?.location != null ||
            requestTargeting?.destination != null ||
            requestTargeting?.distance != null ||
            finalCustomTargetingInfo.isNotEmpty()
        ) {
            Targeting(
                geo = requestTargeting?.geo,
                location = requestTargeting?.location,
                destination = requestTargeting?.destination,
                custom = if (finalCustomTargetingInfo.isNotEmpty()) finalCustomTargetingInfo.toList() else null,
                distance = requestTargeting?.distance
            )
        } else {
            null
        }

        val appObject = if (initialDecisionRequest.collectAppData && appConf != null) {
            App(
                name = appConf.appName,
                version = appConf.appVersion,
                identifier = appConf.packageName,
                buildNumber = appConf.buildNumber,
                language = appConf.language
            )
        } else {
            null
        }

        val deviceObject = if (initialDecisionRequest.collectDeviceData && deviceConf != null) {
            val devConf = deviceConf
            val (carrier, category) = DeviceSignals.resolve(devConf) { signal, e ->
                // The exception class only: a message could carry a value read from the device.
                log("Device $signal unavailable: ${e.javaClass.simpleName}", LogLevel.DEBUG)
            }
            Device(
                os = devConf.osName,
                osVersion = devConf.osVersion,
                model = devConf.model,
                manufacturer = devConf.manufacturer,
                id = devConf.deviceId,
                timezone = devConf.timezone,
                language = devConf.language,
                carrier = carrier,
                category = category?.wireValue
            )
        } else {
            null
        }

        if ((initialDecisionRequest.sessionId != null || initialDecisionRequest.journeyOpt != null) &&
            sdkConfig?.apiVersion == null
        ) {
            log("Journey context set but apiVersion is null; Journey will be ignored.", LogLevel.WARNING)
        }

        // Always from the opt-in state: a declaration carried by the request object is never trusted.
        val interactiveExperience = InteractiveExperienceOptIn.requestExtension(
            leadFormValueProvider,
            preferenceCollectorDeclared,
            saveToWalletDeclared,
            ::canHostLeadForms
        ) { e ->
            // The exception class only: a message could carry a value the app holds.
            log("Lead Generation value provider failed: ${e.javaClass.simpleName}", LogLevel.WARNING)
        }
        val declaredApiVersion = sdkConfig?.apiVersion
        if (interactiveExperience != null && (declaredApiVersion == null || declaredApiVersion < "2025-11-01")) {
            if (leadFormValueProvider != null) {
                log(
                    "Lead Generation ads are served on apiVersion \"2025-11-01\" only; " +
                        "this request declares support but will not be served one.",
                    LogLevel.WARNING
                )
            }
            if (interactiveExperience.supportedTypes?.contains(FormExperienceType.PREFERENCE_COLLECTOR.wireName) ==
                true
            ) {
                log(
                    "Preference Collector surveys are served on apiVersion \"2025-11-01\" only; " +
                        "this request declares surveys but will not be served one.",
                    LogLevel.WARNING
                )
            }
            if (saveToWalletDeclared) {
                log(
                    "Save to Wallet ads are served on apiVersion \"2025-11-01\" only; " +
                        "this request declares support but will not be served one.",
                    LogLevel.WARNING
                )
            }
        }

        return DecisionRequest(
            placements = initialDecisionRequest.placements,
            user = mergedUser,
            targeting = mergedTargeting,
            app = appObject,
            device = deviceObject,
            // Journey context flows through the builder; do not re-inject sticky here (honors a
            // per-request clear). Normalize so a directly-built DecisionRequest is trimmed too.
            sessionId = normalizeSessionId(initialDecisionRequest.sessionId),
            journeyOpt = initialDecisionRequest.journeyOpt,
            collectAppData = initialDecisionRequest.collectAppData,
            collectDeviceData = initialDecisionRequest.collectDeviceData,
            interactiveExperience = interactiveExperience
        )
    }

    /**
     * Requests ads from the AdMoai decision engine.
     *
     * The final request (the global user, app and device details merged in, and the device carrier
     * and category read) is built when the flow is collected, on [Dispatchers.IO], so the platform
     * reads never run on the caller's thread.
     *
     * @param initialDecisionRequest Decision request with placements and targeting
     * @return Flow emitting the decision response
     * @throws AdMoaiConfigurationException if SDK not initialized
     */
    fun requestAds(initialDecisionRequest: DecisionRequest): Flow<DecisionResponse> {
        if (!isInitialized() || sdkConfig == null) {
            throw AdMoaiConfigurationException("SDK not initialized")
        }
        val currentApiService = apiService ?: throw AdMoaiConfigurationException("API service not initialized")
        return flow {
            emitAll(
                currentApiService.requestAds(prepareFinalDecisionRequest(initialDecisionRequest)).onEach { response ->
                    // Only an answer that was measured (it decoded) is remembered (BR-2, BR-6).
                    DecisionTimingStamp.timingOf(response)?.let { timing ->
                        decisionTimings.remember(DecisionTimingStamp.firstPartyUrls(response), timing)
                    }
                }
            )
        }.flowOn(Dispatchers.IO)
    }

    fun getHttpRequestData(initialDecisionRequest: DecisionRequest): AdmoaiHttpRequest {
        if (!isInitialized() || sdkConfig == null) {
            throw AdMoaiConfigurationException("SDK not initialized")
        }
        val currentApiService = apiService ?: throw AdMoaiConfigurationException("API service not initialized")
        val finalDecisionRequest = prepareFinalDecisionRequest(initialDecisionRequest)
        return currentApiService.getHttpRequestData(finalDecisionRequest)
    }

    /**
     * Fires a tracking URL. When [url] is exactly one first-party URL of one recent answer this SDK
     * instance still remembers, the SDK adds that answer's timing values to it; otherwise it is
     * fired as given.
     */
    fun fireTracking(url: String) = dispatchTracking(url, decisionTimings.timingFor(url))

    /**
     * Fires [url], first adding [timing] (when not null) after the URL is validated. Never logs the
     * URL, with or without the values; [beaconObserver] sees the URL actually sent.
     */
    private fun dispatchTracking(url: String, timing: DecisionTiming?) {
        val currentApiService = apiService ?: return
        if (!isAbsoluteHttpUrl(url)) {
            // PII-safe: never log the opaque tracking URL / e= token, only a redacted reason.
            log("Tracking URL rejected: not an absolute http(s) URL", LogLevel.WARNING)
            return
        }
        val sent = timing?.appendedTo(url) ?: url
        beaconObserver?.invoke(sent)
        sdkScope.launch {
            try {
                currentApiService.fireTrackingUrl(sent).collect {}
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // fire-and-forget: network failures never propagate to the caller
            }
        }
    }

    /**
     * Fires a Lead Generation form event (form open, form start, Website click) the form's activation
     * authorized. Up to [FORM_EVENT_ATTEMPTS] attempts, at once and then after 1 s and 2 s, retrying
     * only a network failure or a 5xx; any other answer counts as delivered. The engine counts each
     * event once per form instance, so a retry never counts twice. Never logs the URL.
     */
    internal fun fireFormEvent(url: String) {
        val currentApiService = apiService ?: return
        if (!isAbsoluteHttpUrl(url)) {
            log("Tracking URL rejected: not an absolute http(s) URL", LogLevel.WARNING)
            return
        }
        beaconObserver?.invoke(url)
        sdkScope.launch {
            for (attempt in 1..FORM_EVENT_ATTEMPTS) {
                val retry = try {
                    currentApiService.fireTrackingUrl(url).collect {}
                    false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AdMoaiNetworkException) {
                    val status = e.statusCode
                    status == null || status >= 500
                } catch (_: Exception) {
                    true
                }
                if (!retry) return@launch
                if (attempt < FORM_EVENT_ATTEMPTS) delay(FORM_EVENT_BACKOFF_MS * attempt)
            }
            log("Lead form event not delivered after $FORM_EVENT_ATTEMPTS attempts", LogLevel.WARNING)
        }
    }

    /**
     * Fires the custom_event Journey completion beacon for [key] verbatim. Quiet by design: a no-op
     * when there are no completions (normal ads and final_stage serves carry none); warns only on a
     * key-miss against a non-empty list, and when firing with a null apiVersion (billing-critical —
     * the callback would hit the legacy tracking handler and not record).
     */
    fun fireCompletion(trackingInfo: TrackingInfo, key: String) {
        val completions = trackingInfo.completions
        if (completions.isNullOrEmpty()) return
        val url = completions.firstOrNull { it.key == key }?.url
        if (url == null) {
            log("Journey completion key not found in completions list", LogLevel.WARNING)
            return
        }
        if (sdkConfig?.apiVersion == null) {
            log("Firing Journey completion without apiVersion; it may not record.", LogLevel.WARNING)
        }
        dispatchTracking(url, trackingInfo.decisionTiming)
    }

    private fun isAbsoluteHttpUrl(url: String): Boolean = try {
        val uri = java.net.URI(url)
        (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrEmpty()
    } catch (_: Exception) {
        false
    }

    /**
     * Fires the canonical impression beacon and fans out every third-party impression tracker
     * (`tracking.thirdPartyTrackers`) exactly once, through the credential-isolated dispatcher.
     * A key with no canonical impression URL fires nothing — canonical or third-party — so
     * third-party counts can never exceed ours.
     */
    fun fireImpression(trackingInfo: TrackingInfo, key: String = "default") {
        val url = trackingInfo.impressions?.find { it.key == key }?.url ?: return
        dispatchTracking(url, trackingInfo.decisionTiming)
        // Fan out only when the canonical beacon actually fired — a rejected canonical
        // URL must not leave third-party counts above ours.
        if (!isAbsoluteHttpUrl(url)) return
        fireThirdPartyTrackers(trackingInfo, ThirdPartyTrackerEvent.Impression)
    }

    /**
     * Fires the canonical click beacon and fans out matching third-party click trackers:
     * `any`-click trackers on every valid key, `specific` trackers only when [key] equals their
     * `eventKey`. A key with no canonical click URL fires nothing at all.
     */
    fun fireClick(trackingInfo: TrackingInfo, key: String = "default") {
        val url = trackingInfo.clicks?.find { it.key == key }?.url ?: return
        dispatchTracking(url, trackingInfo.decisionTiming)
        if (!isAbsoluteHttpUrl(url)) return
        fireThirdPartyTrackers(trackingInfo, ThirdPartyTrackerEvent.Click(key))
    }

    // ---- Sponsored Pin point tracking ----

    /**
     * Reports that one pin became **visible to the user** (`pin_view`). Free.
     *
     * **Returning a point is not seeing it. Rendering a point is not seeing it.** The SDK draws
     * no map and cannot know whether a pin is clustered, behind a sheet or scrolled off screen,
     * so it never fires this for you — call it from whatever your map tells you about
     * visibility. Firing on parse would report views of pins nobody saw.
     *
     * Pin views are **in addition to** the creative's own impression, never summed into it: one
     * served creative is one impression however many pins it shows.
     *
     * **Once per decision response.** A pin is reported the first time it is shown for the
     * response that returned it; calling this again for the same point — a re-render, a zoom, a
     * cluster expanding — sends nothing. A new decision response returning the same location
     * carries a new view URL and is reported again. The SDK remembers the last 500 view URLs (ten
     * full responses), and a view is never retried: a beacon that failed to send is not re-sent on
     * the next render. Taps and clicks are never de-duplicated.
     */
    fun trackPointView(point: MatchedPoint) {
        val timing = point.tracking?.decisionTiming
        // The ledger keeps the original URL as its key; the values are added only when it dispatches.
        point.tracking?.views?.forEach { if (pinViewLedger.claim(it.url)) dispatchTracking(it.url, timing) }
    }

    /**
     * Reports that the user **tapped the marker** (`pin_tap`). Free.
     *
     * **A tap is not a click.** The user tapping a marker and a detail card opening is this and
     * nothing else. Only when they go on to activate the destination does [trackPointClick]
     * apply — calling that one for a card opening charges the advertiser for someone who only
     * looked.
     */
    fun trackPointTap(point: MatchedPoint) = fireAll(point.tracking?.taps, point.tracking?.decisionTiming)

    /**
     * Reports that the user **activated the pin's destination** (`click`). Billable at the
     * campaign's CPC, attributed to this location.
     *
     * Fire this **instead of** [fireClick] for the same action, never in addition — both would
     * count and charge it twice. Navigate to [MatchedPoint.clickUrl] verbatim; the engine has
     * already resolved which URL this pin should open.
     *
     * Third-party trackers do not fan out per point, so this fires the point's beacons only.
     */
    fun trackPointClick(point: MatchedPoint) = fireAll(point.tracking?.clicks, point.tracking?.decisionTiming)

    /**
     * Reports that several pins became visible at once (`pin_view` each) — the bulk form of
     * [trackPointView], for the usual case of a map drawing a screenful.
     *
     * Follows the same once-per-decision-response rule: call it on every render with whatever is
     * visible, and only pins not yet reported for their response send anything. A point named
     * twice in one call is reported once.
     *
     * There is deliberately no bulk tap or bulk click. Each of those is one user gesture, so a
     * plural form could only report something that did not happen — and for clicks, bill for it.
     */
    fun trackPointViews(points: List<MatchedPoint>) = points.forEach(::trackPointView)

    // ---- Carousel slide tracking ----

    /**
     * Reports that one slide became **visible to the user** (`slide_view`). Free.
     *
     * **Returning a slide is not showing it.** You decide when a slide counts as viewed — the
     * platform's rule is 50 % of it visible for one continuous second — and call this then. The
     * SDK draws nothing and never fires on its own.
     *
     * **Once per served instance.** A slide is reported the first time it is shown for the
     * decision response that returned it; scrolling back to it or re-rendering sends nothing. A
     * new response carries new signed view URLs and is reported again. A view is never retried.
     *
     * Trackers stay attached to their slide: pass the [Slide] you rendered, never the creative. A
     * slide served without tracking is a no-op.
     *
     * Only the slide's `slide_view` beacon is sent. A template may file further view events on the
     * slide; they are not this event and this call never fires them.
     */
    fun trackSlideView(slide: Slide) {
        synchronized(slideDispatchLock) {
            val timing = slide.tracking?.decisionTiming
            slide.tracking?.views?.filter { it.key == SLIDE_VIEW_KEY }
                ?.forEach { if (slideViewLedger.claim(it.url)) dispatchTracking(it.url, timing) }
        }
    }

    /**
     * Reports several slides becoming visible at once — the bulk form of [trackSlideView], with
     * the same once-per-response rule.
     */
    fun trackSlideViews(slides: List<Slide>) = slides.forEach(::trackSlideView)

    /**
     * Reports that the Carousel **moved to a slide**, and who moved it. Free.
     *
     * Call it once each time a different slide settles on screen after the first one, from the
     * pager's "page changed" callback (not on every scroll frame):
     *
     * - [SlideChange.USER]: the user moved it: a drag, a swipe, an arrow or a dot.
     * - [SlideChange.AUTOMATIC]: your app moved it on its own: an auto-play timer, never a move
     *   the user asked for with an arrow or a dot.
     *
     * It sends the slide's pending `slide_view` first (exactly what [trackSlideView] sends, so
     * never call both for the same move), then the slide's `slide_swipe` for a user's move or
     * `slide_auto_swipe` for an automatic one. Each is sent **once per slide per decision
     * response**: moving back to a slide, or looping through the Carousel again, sends nothing
     * more. A new response carries new signed URLs and counts again.
     *
     * The first slide shown when the Carousel appears is a view, not a move: report it with
     * [trackSlideView].
     *
     * A swipe is never billed and never fires a third-party tracker. A slide served without the
     * swipe tracker (an older engine) sends its view only; nothing fails.
     */
    fun trackSlideChange(slide: Slide, change: SlideChange) {
        synchronized(slideDispatchLock) {
            // The view first, under the same lock, so a swipe never reaches the network before the
            // view of its slide (the same rule a click follows).
            trackSlideView(slide)
            val key = if (change == SlideChange.USER) SLIDE_SWIPE_KEY else SLIDE_AUTO_SWIPE_KEY
            val timing = slide.tracking?.decisionTiming
            slide.tracking?.views.orEmpty().filter { it.key == key }
                .forEach { if (slideViewLedger.claim(it.url)) dispatchTracking(it.url, timing) }
        }
    }

    /**
     * Reports that the user **activated a slide** (`click`). Billable.
     *
     * A click on a slide that was not reported as viewed yet sends the slide's `slide_view` first,
     * then the slide's `default` click. Every such click also fans out the creative's third-party
     * click trackers for `default` once. A slide with no `default` click records its view only: no
     * click and no fan-out. Other click events a template files on the slide (for example a "save
     * offer" button) are not a slide tap and are never sent by this call.
     *
     * **Do not route a slide tap through [fireClick]**: a Carousel has no creative-level click, so
     * that sends nothing.
     */
    fun trackSlideClick(slide: Slide, creative: Creative) {
        synchronized(slideDispatchLock) {
            // A tap proves the slide was on screen, so its view counts (once) even when the slide
            // carries no click tracker; a click the slide cannot record sends no click and no fan-out.
            trackSlideView(slide)
            // Only the `default` click is the tap. A template may file other click events on the
            // slide (a "save offer" button); those are not this gesture and are never sent here.
            val clicks = slide.tracking?.clicks.orEmpty().filter { it.key == SLIDE_DEFAULT_CLICK_KEY }
            if (clicks.isEmpty()) return@synchronized
            clicks.forEach { dispatchTracking(it.url, slide.tracking?.decisionTiming) }
            // One fan-out per tap, whatever number of `default` beacons the slide carries, and only
            // when one of them was actually valid (same rule as [fireClick]).
            if (clicks.none { isAbsoluteHttpUrl(it.url) }) return@synchronized
            fireThirdPartyTrackers(creative.tracking, ThirdPartyTrackerEvent.Click(SLIDE_DEFAULT_CLICK_KEY))
        }
    }

    // ---- Standard format custom events ----

    /**
     * Reports that a Tap-to-expand creative actually expanded (custom event `expand`). Not a
     * click: no click is sent and no third-party click tracker fires.
     */
    fun fireExpand(trackingInfo: TrackingInfo) = fireCustomEvent(trackingInfo, "expand")

    /** Reports that an expanded creative was closed (custom event `close`). Not a click. */
    fun fireClose(trackingInfo: TrackingInfo) = fireCustomEvent(trackingInfo, "close")

    /**
     * Reports that the user tapped a Branded Assets asset (custom event `asset_tap`). Not a click:
     * use [fireClick] for the creative's destination.
     */
    fun fireAssetTap(trackingInfo: TrackingInfo) = fireCustomEvent(trackingInfo, "asset_tap")

    private fun fireAll(items: List<TrackingDetail>?, timing: DecisionTiming?) {
        items?.forEach { dispatchTracking(it.url, timing) }
    }

    private fun fireThirdPartyTrackers(trackingInfo: TrackingInfo, event: ThirdPartyTrackerEvent) {
        val trackers = trackingInfo.thirdPartyTrackers
        if (trackers.isNullOrEmpty()) return
        thirdPartyDispatcher?.dispatch(trackers, event)
    }

    fun fireCustomEvent(trackingInfo: TrackingInfo, key: String) {
        val url = trackingInfo.custom?.find { it.key == key }?.url ?: return
        dispatchTracking(url, trackingInfo.decisionTiming)
    }

    fun fireVideoEvent(trackingInfo: TrackingInfo, key: String) {
        val url = trackingInfo.videoEvents?.find { it.key == key }?.url ?: return
        dispatchTracking(url, trackingInfo.decisionTiming)
    }

    internal fun log(message: String, level: LogLevel = LogLevel.INFO, throwable: Throwable? = null) {
        // WARNING/ERROR always emit (misuse must surface even with debug logging off).
        if (sdkConfig?.enableLogging == true || level == LogLevel.WARNING || level == LogLevel.ERROR) {
            logSink?.let {
                it(message, level, throwable)
                return
            }
            val tag = "AdMoaiSDK"
            when (level) {
                LogLevel.DEBUG -> android.util.Log.d(tag, message, throwable)
                LogLevel.INFO -> android.util.Log.i(tag, message, throwable)
                LogLevel.WARNING -> android.util.Log.w(tag, message, throwable)
                LogLevel.ERROR -> android.util.Log.e(tag, message, throwable)
            }
        }
    }

    enum class LogLevel { DEBUG, INFO, WARNING, ERROR }

    companion object {
        /** Attempts per Lead Generation form event, the same in every Admoai SDK. */
        internal const val FORM_EVENT_ATTEMPTS = 3

        /** Wait before the second attempt; the third waits twice as long. */
        internal const val FORM_EVENT_BACKOFF_MS = 1_000L

        @Volatile private var instance: Admoai? = null
        private val singletonMutex = Mutex()
        private var isSdkInitialized = false

        /**
         * Initialize SDK with minimal configuration.
         */
        @JvmStatic
        @JvmOverloads
        fun initialize(
            baseUrl: String,
            apiVersion: String? = null,
            enableLogging: Boolean = false,
            defaultLanguage: String? = null,
            sessionId: String? = null
        ) {
            val config = SDKConfig(
                baseUrl = baseUrl,
                apiVersion = apiVersion,
                enableLogging = enableLogging,
                defaultLanguage = defaultLanguage
            )
            initialize(config)
            // initialize() runs once at startup before any request, so setting sessionId here is safe.
            sessionId?.let { getInstance().setSessionId(it) }
        }

        /**
         * Initializes (or re-initializes) the SDK.
         *
         * Re-initializing resets the sticky Journey [setSessionId] value and the record of Sponsored
         * Pin and slide views already fired ([trackPointView], [trackSlideView]). Because this class is a process singleton,
         * `initialize()` used to reuse the existing instance and only reapply config, leaving a
         * previous session id in place — so a publisher calling `initialize()` at logout, account
         * switch or environment switch silently carried the old Journey session into the next
         * user's requests. On iOS and Flutter initialization produces a fresh SDK
         * value/instance, so the session never survived there.
         *
         * Use [configure] to change configuration on a running SDK without touching session state.
         */
        @JvmStatic
        fun initialize(sdkConfig: SDKConfig) {
            val immutableSdkConfig = sdkConfig.copy()
            synchronized(singletonMutex) {
                if (instance == null) {
                    instance = Admoai()
                } else {
                    // Publishers re-initialize at logout and account switch: no open form may outlive it.
                    instance!!.disposeAllLeadForms()
                }
                instance!!.applyConfiguration(immutableSdkConfig)
                instance!!.clearSessionId()
                instance!!.pinViewLedger.clear()
                instance!!.slideViewLedger.clear()
                instance!!.decisionTimings.clear()
                isSdkInitialized = true
            }
        }

        @JvmStatic
        fun getInstance(): Admoai = instance ?: throw IllegalStateException("SDK not initialized")

        fun isInitialized(): Boolean = isSdkInitialized

        @VisibleForTesting
        internal fun resetForTesting() {
            synchronized(singletonMutex) {
                (instance?.apiService as? Closeable)?.close()
                instance?.thirdPartyDispatcher?.close()
                instance?.leadFormValueProvider = null
                instance?.preferenceCollectorDeclared = false
                instance?.saveToWalletDeclared = false
                instance?.secureFormSurfaceAvailable = SecureFormSurface::isAvailable
                instance?.leadFormTransportFactory = null
                instance?.leadFormScheduler = null
                instance?.leadFormForeground = null
                instance?.leadFormRegistry?.clear()
                instance?.decisionTimings?.clear()
                instance = null
                isSdkInitialized = false
            }
        }
    }
}
