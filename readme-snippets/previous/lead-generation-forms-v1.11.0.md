<!-- The "Lead Generation forms" section of sdk/README.md as published in v1.11.0, verbatim. Compiled against
     this SDK by :readme-snippets, so code written from the previous release keeps building. Never edit. -->
## Lead Generation forms

A Lead Generation creative is an ordinary native creative whose tap opens a form instead of a
website. Admoai hosts the form, and it runs inside your app, either **inline** in the card the
creative sits in or **full screen**. The viewer fills it in without leaving your app. The lead goes
to the advertiser: as a CSV they download from the Ad Manager and, if they set one up, to a webhook.

The advertiser buys a lead, not a visit. Your code decides three things:

- **Your app renders the creative and fires its impression and its single click.** Nothing in the
  form fires the creative's click for you. If your app fires it twice, or once more "for the form",
  the advertiser is billed twice.
- **The form is shown only when the viewer asked for it.** The SDK can load the form hidden while
  the creative is on screen, so the tap opens it quickly. Nothing is shown, and no personal value is
  read, before the tap.
- **One person's details never appear in another person's form.** When the signed-in user changes,
  every open form closes. The SDK does it for you when you use `UserConfig`, and gives you a call for
  when you do not.

### What it is and what you need

| Requirement | Value |
|---|---|
| SDK version | **1.10.0 or newer** (the first release with Lead Generation forms) |
| Android | API 24+ (`minSdk` unchanged). The device's WebView must support `WebViewFeature.WEB_MESSAGE_LISTENER`, which an up-to-date Android System WebView does. On a device without it the SDK does not declare support, so it never gets a form. |
| Decision API version | `apiVersion = "2025-11-01"` in `SDKConfig`. On `2025-01-01` the request is accepted, the declaration is ignored, and no creative ever carries a form. |
| Tenant | Admoai enables Lead Generation per tenant. Until it is enabled for you, opting in changes nothing: your requests are accepted and you get ordinary creatives. |
| SDK dependencies | The SDK brings `androidx.webkit` and `androidx.lifecycle:lifecycle-process`. Nothing else changes. |
| Your dependencies for the examples | `androidx.browser:browser` (Custom Tabs), `androidx.activity:activity-ktx`, `androidx.lifecycle:lifecycle-runtime-ktx`; for the Compose example also `androidx.activity:activity-compose`, `androidx.lifecycle:lifecycle-runtime-compose` 2.8 or newer, and **Compose UI 1.7 or newer** (Compose BOM `2024.09.00` or newer) for `ui`, `foundation` and `material3`. The lines are below |

<!-- x-release-please-start-version -->
```kotlin
dependencies {
    implementation("com.admoai:admoai-android:1.11.0")
}
```
<!-- x-release-please-end-version -->

```kotlin
dependencies {
    implementation("androidx.browser:browser:1.8.0")      // Custom Tabs for the form's links
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    // Only for the Compose example (4b): Compose UI 1.7 or newer.
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
}
```

Every Lead Generation type lives in the package **`com.admoai.sdk.interactive`**. The descriptor
lives in `com.admoai.sdk.model.response`. The examples below import exactly what they use.

**No permission and no manifest change are needed.** The form is a WebView that the SDK creates
and locks down (see [Platform notes](#platform-notes)).

### Quick start

<a id="lead-generation-quick-start"></a>
The whole flow has seven parts. The SDK does not draw the creative and never fires its impression or
click; your app does.

1. At startup: initialize with `apiVersion = "2025-11-01"` and opt in with a value provider.
2. Request ads as usual. A creative whose `interactiveExperience` is a
   `InteractiveExperience.LeadGeneration` gets a controller.
3. While the creative is on screen: fire its impression once and call `prepare()`.
4. On tap: call `open()`, read the state, and fire the click only if the form will open.
5. Put `controller.view()` on screen right away, with your own loading UI laid over it (never hide
   the form's view), and report visibility with `setVisible`. Remove the loading UI on `Visible`.
6. Answer the state: a retry offer with a Close on a retryable failure, a Close while loading, and
   hide the creative when the form ended.
7. Open the form's links (privacy policy, the advertiser's Website) in a Custom Tab, and dispose
   the controller when the form closes.

The examples share four pieces of app code. Copy them as they are.

**1. Startup and the value provider.** `CurrentUser` stands for whatever your app keeps about the
signed-in user.

```kotlin
package com.example.leadforms

import android.app.Application
import com.admoai.sdk.Admoai
import com.admoai.sdk.config.SDKConfig
import com.admoai.sdk.interactive.LeadFormValueProvider
import com.admoai.sdk.interactive.LeadFormValues
import com.admoai.sdk.interactive.StandardAttributeKey

/** What your app already holds about the signed-in user, in memory. */
data class SignedInUser(val fullName: String, val email: String)

object CurrentUser {
    @Volatile
    var value: SignedInUser? = null
}

/** Declares the keys the app holds and, after the viewer's tap, hands over their values. */
class SessionValueProvider : LeadFormValueProvider {
    // Called each time a request is built, on the thread that builds it. Answer from memory.
    override fun availableKeys(): Set<StandardAttributeKey> {
        val user = CurrentUser.value ?: return emptySet()
        return buildSet {
            if (user.fullName.isNotBlank()) add(StandardAttributeKey.FULL_NAME)
            if (user.email.isNotBlank()) add(StandardAttributeKey.EMAIL)
        }
    }

    // Called on the main thread, after the tap, only for the keys this form asks for. Answer once.
    override fun lookUpValues(keys: Set<StandardAttributeKey>, completion: LeadFormValues) {
        val user = CurrentUser.value
        val values = buildMap {
            if (user != null) {
                if (StandardAttributeKey.FULL_NAME in keys) put(StandardAttributeKey.FULL_NAME, user.fullName)
                if (StandardAttributeKey.EMAIL in keys) put(StandardAttributeKey.EMAIL, user.email)
            }
        }
        completion.complete(values)
    }
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Admoai.initialize(SDKConfig(baseUrl = "https://api.admoai.com", apiVersion = "2025-11-01"))
        Admoai.getInstance().enableInteractiveExperiences(SessionValueProvider())
        LeadForms.init(this)
    }
}
```

**2. `LeadForms`: one place that owns the forms.** It keeps each controller for as long as its form
lives, not as long as a screen instance, so a form survives a rotation (see
[Platform notes](#platform-notes)). Each form is tied to the **screen** that shows its creative,
given as a `LifecycleOwner`: the Activity in an app with one screen per Activity; in a
single-Activity app, the Fragment's `viewLifecycleOwner` or, in Compose,
`LocalLifecycleOwner.current` (the navigation destination). A Compose app that changes screens
without Navigation Compose has one `LifecycleOwner`, the Activity, so an opened inline form there
lives until its Close button or until the Activity finishes. When that screen goes away for good,
its forms are closed and their WebViews freed. `LeadForms` fires the impression and the click once
each, closes forms, and opens the form's links.

```kotlin
package com.example.leadforms

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.admoai.sdk.Admoai
import com.admoai.sdk.interactive.LeadFormController
import com.admoai.sdk.interactive.LeadFormHost
import com.admoai.sdk.interactive.LeadFormLinkPurpose
import com.admoai.sdk.interactive.LeadFormPresentation
import com.admoai.sdk.interactive.LeadFormState
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.InteractiveExperience
import java.util.WeakHashMap

/** Owns every Lead Generation controller of the app. Main thread only. */
object LeadForms : LeadFormHost {
    private lateinit var app: Application
    private val controllers = HashMap<String, LeadFormController>()
    private val screens = WeakHashMap<LifecycleOwner, MutableSet<String>>()
    private val impressed = HashSet<String>()
    private val tapped = HashSet<String>()
    private val clicked = HashSet<String>()
    private val waitingForScreen = HashSet<String>() // opened forms whose screen was recreated

    fun init(application: Application) {
        app = application
    }

    /**
     * The controller for a creative whose `interactiveExperience` is a `LeadGeneration`, tied to
     * [screen], the `LifecycleOwner` that shows the creative, in [activity]. The live controller is
     * reused (after a rotation, or a scroll back in a list). Null means: do not show this creative,
     * a tap would lead nowhere. That is also the answer for a form the viewer already opened and that
     * has ended since (closed, expired or failed): its creative is done.
     */
    fun controllerFor(
        screen: LifecycleOwner,
        activity: Activity,
        creative: Creative,
        presentation: LeadFormPresentation
    ): LeadFormController? {
        val experience = creative.interactiveExperience as? InteractiveExperience.LeadGeneration ?: return null
        val id = experience.formInstanceId
        val controller = find(id)
            ?: if (id in tapped) {
                return null // opened before and ended since: never a second form for the same creative
            } else {
                Admoai.getInstance().createLeadFormController(app, creative, presentation, this) ?: return null
            }
        controllers[id] = controller
        waitingForScreen -= id
        closeWithScreen(screen, activity, id)
        return controller
    }

    /** The live controller of a form, or null when it ended (or the process was restarted). */
    fun find(formInstanceId: String): LeadFormController? {
        // Forget forms that ended without a close from the app (the SDK disposed them, or they failed).
        controllers.values.filter { ended(it.state.value) }.forEach { close(it) }
        return controllers[formInstanceId]
    }

    /** Whether the viewer already tapped this form's creative: it survives a rotation and a scroll. */
    fun wasTapped(controller: LeadFormController): Boolean = controller.formInstanceId in tapped

    /**
     * Call once the creative is really on screen (at least half of it, as for any impression): fires
     * the impression once and loads the form hidden.
     */
    fun onScreen(controller: LeadFormController, creative: Creative) {
        if (impressed.add(controller.formInstanceId)) Admoai.getInstance().fireImpression(creative.tracking)
        controller.prepare()
    }

    /**
     * The viewer's tap. Opens the form first. Then it fires the creative's click, once, but only
     * when the form will open. Returns whether it will open.
     */
    fun tap(controller: LeadFormController, creative: Creative): Boolean {
        tapped += controller.formInstanceId
        controller.open()
        val willOpen = when (val state = controller.state.value) {
            LeadFormState.Expired, LeadFormState.Disposed -> false
            is LeadFormState.Failed -> state.retryable
            else -> true
        }
        if (willOpen && clicked.add(controller.formInstanceId)) {
            Admoai.getInstance().fireClick(creative.tracking)
        }
        return willOpen
    }

    /** Whether the form ended for good: hide its creative, and request a new ad if you want one. */
    fun ended(state: LeadFormState): Boolean = when (state) {
        LeadFormState.Expired, LeadFormState.Disposed -> true
        is LeadFormState.Failed -> !state.retryable
        else -> false
    }

    /** Closes a form. Never call it while the state is Submitting. */
    fun close(controller: LeadFormController) {
        controller.dispose()
        controllers.remove(controller.formInstanceId)
    }

    /**
     * The creative left for good (its screen finished, or its item was removed), never on a
     * rotation: close its form and free its WebView, unless the lead is being sent.
     */
    fun release(controller: LeadFormController) {
        if (controller.state.value != LeadFormState.Submitting) close(controller)
    }

    /**
     * Closes the forms of [screen] when it is destroyed. A screen recreated by the system keeps a form
     * the viewer opened until a screen claims it again through the same creative, or until a screen
     * goes away for good; a form never opened is closed either way, since a recreated screen usually
     * shows a new ad. "Recreated" means a configuration change (rotation) for any screen, and, only
     * when the screen is the Activity itself, an Activity the system destroyed without finishing it.
     * A Fragment view or a navigation destination destroyed outside a configuration change counts as
     * gone for good (so with "Don't keep activities" its forms are closed).
     */
    private fun closeWithScreen(screen: LifecycleOwner, activity: Activity, formInstanceId: String) {
        val forms = screens.getOrPut(screen) {
            mutableSetOf<String>().also { ids ->
                screen.lifecycle.addObserver(object : DefaultLifecycleObserver {
                    override fun onDestroy(owner: LifecycleOwner) {
                        val rotating = activity.isChangingConfigurations ||
                            (screen === activity && !activity.isFinishing)
                        ids.forEach { id ->
                            if (rotating && id in tapped) {
                                waitingForScreen += id
                            } else {
                                controllers[id]?.let { release(it) }
                            }
                        }
                        if (!rotating) {
                            waitingForScreen.toList().forEach { id -> controllers[id]?.let { release(it) } }
                            waitingForScreen.clear()
                        }
                    }
                })
            }
        }
        forms += formInstanceId
    }

    // The form asks to close: its close button, "Not now", Back on its first stage, or after sending.
    override fun onRequestClose(controller: LeadFormController) = close(controller)

    // The privacy policy (any time) or the advertiser's Website (only after a submission).
    override fun onOpenExternalLink(controller: LeadFormController, purpose: LeadFormLinkPurpose, url: String) {
        val uri = Uri.parse(url) // exactly as given: add nothing to it
        val tab = CustomTabsIntent.Builder().build()
        tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) // opened from the Application context
        try {
            tab.launchUrl(app, uri)
        } catch (e: ActivityNotFoundException) {
            try {
                app.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                // No browser on the device: nothing opens, and the form stays as it was.
            }
        }
    }
}

/** The Activity behind a Context (a View's or a composable's), or null. */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
```

**3. Request an ad and route its creative.** Only a creative whose `interactiveExperience` is
`InteractiveExperience.LeadGeneration` goes through `LeadForms`; an ordinary creative is shown and
tracked exactly as before.

```kotlin
package com.example.leadforms

import android.graphics.Rect
import android.view.View
import android.view.ViewTreeObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.admoai.sdk.Admoai
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.InteractiveExperience
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Requests one ad for [placementKey], draws it with [render] (your own drawing, as for any native
 * ad) and wires its tap. [screen] is the screen that shows it: the Activity, or a Fragment's
 * `viewLifecycleOwner` in a single-Activity app. [creativeView] is the view [render] drew the
 * creative into. A Lead Generation creative is bound, and its impression fired, only once it is
 * really on screen.
 */
fun showAd(screen: LifecycleOwner, placementKey: String, creativeView: View, render: (Creative) -> Unit) {
    val sdk = Admoai.getInstance()
    val request = sdk.createRequestBuilder().addPlacement(key = placementKey).build()
    screen.lifecycleScope.launch {
        val creative = try {
            sdk.requestAds(request).first().data?.firstOrNull()?.creatives?.firstOrNull()
        } catch (e: Exception) {
            null // no ad this time: show nothing in the slot
        } ?: return@launch
        when (creative.interactiveExperience) {
            // An ordinary creative: draw it, fire its impression and its click as you always did.
            null -> render(creative)
            // A Lead Generation creative: its tap opens the form (full screen here; 4b shows inline).
            is InteractiveExperience.LeadGeneration -> {
                render(creative)
                creativeView.doOnceHalfVisible { bindFullScreenLeadCreative(screen, creativeView, creative) }
            }
            // A form this SDK cannot open: do not show this creative, a tap would lead nowhere.
            is InteractiveExperience.Unsupported -> creativeView.visibility = View.GONE
        }
    }
}

/**
 * Runs [block] once, the first time at least half of this view is on screen. It watches only while
 * the view is attached, so a view that is never half visible leaves nothing behind when it goes.
 */
fun View.doOnceHalfVisible(block: () -> Unit) {
    val visible = Rect()
    var attachListener: View.OnAttachStateChangeListener? = null
    val preDraw = object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            if (isShown && height > 0 && getGlobalVisibleRect(visible) && visible.height() * 2 >= height) {
                viewTreeObserver.removeOnPreDrawListener(this)
                attachListener?.let { removeOnAttachStateChangeListener(it) }
                block()
            }
            return true
        }
    }
    attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = v.viewTreeObserver.addOnPreDrawListener(preDraw)

        override fun onViewDetachedFromWindow(v: View) = v.viewTreeObserver.removeOnPreDrawListener(preDraw)
    }
    addOnAttachStateChangeListener(attachListener)
    if (isAttachedToWindow) viewTreeObserver.addOnPreDrawListener(preDraw)
}
```

**4a. Full screen.** The screen with the creative prepares the form and handles the tap. A
dedicated Activity shows the form.

```kotlin
package com.example.leadforms

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.admoai.sdk.interactive.LeadFormPresentation
import com.admoai.sdk.interactive.LeadFormController
import com.admoai.sdk.interactive.LeadFormState
import com.admoai.sdk.model.response.Creative
import kotlinx.coroutines.launch

/**
 * Binds a creative whose `interactiveExperience` is `InteractiveExperience.LeadGeneration`, once per
 * creative, shown in [screen] (the Activity, or a Fragment's `viewLifecycleOwner`). Call it once the
 * creative is really on screen (as for any impression; `showAd` uses `doOnceHalfVisible`). Its form
 * is closed when [screen] goes away for good.
 */
fun bindFullScreenLeadCreative(screen: LifecycleOwner, creativeView: View, creative: Creative) {
    val activity = creativeView.context.findActivity() ?: return
    val controller = LeadForms.controllerFor(screen, activity, creative, LeadFormPresentation.FULL_SCREEN)
    if (controller == null) {
        creativeView.visibility = View.GONE // the form cannot open here: a tap would lead nowhere
        return
    }
    LeadForms.onScreen(controller, creative)
    creativeView.setOnClickListener {
        // The form screen is `singleTop`: a second tap while it opens brings back the same screen.
        if (LeadForms.tap(controller, creative)) {
            activity.startActivity(LeadFormActivity.intent(activity, controller.formInstanceId))
        }
    }
    // Once the form closed, expired or failed for good, the creative goes away: its tap would open nothing.
    screen.lifecycleScope.launch {
        screen.repeatOnLifecycle(Lifecycle.State.STARTED) {
            controller.state.collect { if (LeadForms.ended(it)) creativeView.visibility = View.GONE }
        }
    }
}

class LeadFormActivity : ComponentActivity() {
    private var controller: LeadFormController? = null
    private var form: View? = null
    private lateinit var overlay: LinearLayout
    private lateinit var loading: ProgressBar
    private lateinit var retry: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // After process death the form is gone with the process: there is nothing to show.
        val controller = intent.getStringExtra(EXTRA_FORM)?.let { LeadForms.find(it) }
        if (controller == null) {
            finish()
            return
        }
        this.controller = controller

        // The form's view is on screen from the start and never hidden; the loading and retry UI is laid
        // over it, so the form reports itself visible as soon as it is ready.
        val form = controller.view()
        (form.parent as? ViewGroup)?.removeView(form) // still attached to the previous Activity after a rotation
        this.form = form
        loading = ProgressBar(this)
        retry = Button(this).apply { text = "Try again"; setOnClickListener { controller.retry() } }
        overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.WHITE)
            isClickable = true // the form under the overlay gets no taps
            addView(loading)
            addView(retry)
            // A way out while loading and after a failure: until the form shows its own close button.
            addView(Button(context).apply { text = "Close"; setOnClickListener { closeForm() } })
        }
        val root = FrameLayout(this)
        root.addView(form, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
        // Keep the form clear of the status and navigation bars and of the keyboard (Android 15 draws
        // edge to edge); the manifest entry below sets adjustResize.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)

        // Every back press goes to the form first: it goes back one stage and keeps the answers.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (controller.handleBack()) return
                closeForm() // the form is not on screen (loading or failed): the press closes it
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                controller.state.collect { render(controller, it) }
            }
        }
    }

    private fun render(controller: LeadFormController, state: LeadFormState) {
        if (LeadForms.ended(state)) {
            closeForm()
            return
        }
        // This screen is started (the collector runs only then), so the form's view is really on screen.
        controller.setVisible(true)
        val formShown = state == LeadFormState.Visible || state == LeadFormState.Submitting ||
            state is LeadFormState.Submitted
        overlay.visibility = if (formShown) View.GONE else View.VISIBLE
        loading.visibility = if (state is LeadFormState.Failed) View.GONE else View.VISIBLE
        retry.visibility = if (state is LeadFormState.Failed) View.VISIBLE else View.GONE
    }

    override fun onStop() {
        super.onStop()
        controller?.setVisible(false)
    }

    override fun onDestroy() {
        // The form's view must not stay a child of this destroyed screen; a rotation adds it to the next one.
        form?.let { (it.parent as? ViewGroup)?.removeView(it) }
        // A rotation keeps the form; leaving the screen for good closes it.
        if (isFinishing) controller?.let { if (it.state.value != LeadFormState.Submitting) LeadForms.close(it) }
        super.onDestroy()
    }

    private fun closeForm() {
        controller?.let { if (it.state.value != LeadFormState.Submitting) LeadForms.close(it) }
        finish()
    }

    companion object {
        private const val EXTRA_FORM = "formInstanceId"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

        fun intent(context: Context, formInstanceId: String): Intent =
            Intent(context, LeadFormActivity::class.java).putExtra(EXTRA_FORM, formInstanceId)
    }
}
```

Register `App` as your application class (or move its three calls into the `Application` class you
already have) and declare the Activity, in `AndroidManifest.xml`:

```xml
<application android:name=".App">
    <activity
        android:name=".LeadFormActivity"
        android:exported="false"
        android:launchMode="singleTop"
        android:windowSoftInputMode="adjustResize" />
</application>
```

**4b. Inline (Jetpack Compose).** The form replaces the creative inside its card. Inline, the form
draws **no close button of its own**, so the card always offers one.

```kotlin
package com.example.leadforms

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.admoai.sdk.interactive.LeadFormController
import com.admoai.sdk.interactive.LeadFormPresentation
import com.admoai.sdk.interactive.LeadFormState
import com.admoai.sdk.model.response.Creative

/** A card for a creative whose `interactiveExperience` is a `LeadGeneration`: the form opens inside it. */
@OptIn(ExperimentalFoundationApi::class) // BringIntoViewRequester, to show the opened form whole
@Composable
fun LeadGenerationCard(creative: Creative, creativeContent: @Composable () -> Unit) {
    val activity = LocalContext.current.findActivity() ?: return
    val screen = LocalLifecycleOwner.current // the navigation destination, or the Activity
    val controller = remember(creative) {
        LeadForms.controllerFor(screen, activity, creative, LeadFormPresentation.INLINE)
    } ?: return // not shown: a tap would lead nowhere, or its form already ended
    val state by controller.state.collectAsState()
    // Kept by LeadForms, so a rotation or a scroll back does not forget that the form was opened.
    var tapped by remember(controller) { mutableStateOf(LeadForms.wasTapped(controller)) }
    val lifecycle by screen.lifecycle.currentStateFlow.collectAsState()
    val started = lifecycle.isAtLeast(Lifecycle.State.STARTED)

    // The creative counts as seen when at least half of it is in the viewport (impression and prewarm).
    var creativeSeen by remember(controller) { mutableStateOf(false) }
    LaunchedEffect(controller, creativeSeen, started) {
        if (creativeSeen && started) LeadForms.onScreen(controller, creative)
    }

    // A card that leaves for good (not a rotation) before its form was opened frees its WebView. An
    // opened form is closed by its Close button, or with its screen (LeadForms).
    DisposableEffect(controller) {
        onDispose {
            if (!activity.isChangingConfigurations && !LeadForms.wasTapped(controller)) {
                LeadForms.release(controller)
            }
        }
    }

    if (LeadForms.ended(state)) return // closed, expired or failed for good: the card is gone

    val formShown = state == LeadFormState.Visible || state == LeadFormState.Submitting ||
        state is LeadFormState.Submitted

    // The form counts as on screen when any part of it is in the viewport (the viewer can scroll to
    // the rest).
    var formInViewport by remember(controller) { mutableStateOf(false) }
    // Set by the tap only, so the card scrolls into view when it opens, never when it is composed again.
    var openedNow by remember(controller) { mutableStateOf(false) }

    // While the opened form is in view, the system back button goes to it first; while it is not
    // shown yet (loading, failed) the press closes it.
    BackHandler(enabled = tapped && formInViewport) {
        if (!controller.handleBack()) LeadForms.release(controller)
    }

    if (!tapped) {
        Box(
            Modifier
                .onGloballyPositioned { if (it.visibleFraction() >= 0.5f) creativeSeen = true }
                .clickable {
                    tapped = true
                    openedNow = true
                    LeadForms.tap(controller, creative)
                }
        ) { creativeContent() }
        return
    }

    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(openedNow) {
        if (openedNow) {
            bringIntoView.bringIntoView()
            openedNow = false
        }
    }

    Column(Modifier.bringIntoViewRequester(bringIntoView)) {
        // Inline, closing is the card's job in every state (never while the lead is being sent).
        TextButton(
            onClick = { LeadForms.close(controller) },
            enabled = state != LeadFormState.Submitting,
            modifier = Modifier.align(Alignment.End)
        ) { Text("Close") }
        // The form's view is on screen from the tap and never hidden: the loading and retry UI is laid
        // over it, so the form reports itself visible as soon as it is ready.
        Box(
            Modifier
                .fillMaxWidth()
                .height(560.dp)
                .onGloballyPositioned { formInViewport = it.visibleFraction() > 0f }
        ) {
            AndroidView(
                factory = { controller.view().also { (it.parent as? ViewGroup)?.removeView(it) } },
                modifier = Modifier.fillMaxSize()
            )
            if (!formShown) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.White)
                        // Taps stop here, not on the form under it; a swipe still scrolls the feed.
                        .pointerInput(Unit) {},
                    contentAlignment = Alignment.Center
                ) {
                    if (state is LeadFormState.Failed) {
                        Button(onClick = { LeadForms.tap(controller, creative) }) { Text("Try again") }
                    } else {
                        CircularProgressIndicator() // the form is opening
                    }
                }
            }
        }
        ReportVisibility(controller, formInViewport && started)
    }
}

/** Tells the form whether it is really on screen: in the viewport, with the app in the foreground. */
@Composable
private fun ReportVisibility(controller: LeadFormController, onScreen: Boolean) {
    DisposableEffect(controller, onScreen) {
        controller.setVisible(onScreen)
        onDispose { controller.setVisible(false) }
    }
}

/** The share of this layout's height inside the window, clipped by every scrolling ancestor. */
private fun LayoutCoordinates.visibleFraction(): Float =
    if (size.height == 0) 0f else boundsInWindow().height / size.height

```

`LeadForms.tap` repeats nothing that must happen once. After a retryable failure, the next tap
retries. The click was already fired on the first tap and is never fired again.

### Step 1: declare support in the ad request

Opting in is explicit: updating the SDK alone changes nothing in your requests.

```kotlin
import com.admoai.sdk.Admoai

Admoai.getInstance().enableInteractiveExperiences(SessionValueProvider())  // opt in
Admoai.getInstance().interactiveExperiencesEnabled                         // true, if this device can host the form
Admoai.getInstance().disableInteractiveExperiences()                       // opt out; closes every open form
```

From then on, **every decision request** carries the declaration. The SDK adds it as each request is
built, so you never add it yourself. A value you put on a hand-built `DecisionRequest` is replaced.
The declaration says that the app can open a form, and it names the Standard keys your provider
holds **right now** (`availableKeys()`). **Only key names leave the app with the request, never a
value.**

**Without the opt-in, this app is never served a Lead Generation ad**; the placement's other ads
serve as usual. **The key list never decides whether an ad is served**: it only decides which fields
arrive prefilled, and an empty list is valid.

A key in the declaration is a promise: if a form asks for that key after the viewer taps, your
provider can supply its value. Declare only what you hold for the signed-in user at that moment.

| Key (`StandardAttributeKey`) | Wire key | Type | Limit | Allowed values |
|---|---|---|---|---|
| `FIRST_NAME` | `firstName` | text | 256 characters | any |
| `LAST_NAME` | `lastName` | text | 256 characters | any |
| `FULL_NAME` | `fullName` | text | 256 characters | any |
| `EMAIL` | `email` | text | 256 characters | the form checks the format |
| `PHONE` | `phone` | text | 256 characters | the form checks the format |
| `AGE` | `age` | a whole number, as text | 256 characters | the form checks the range |
| `GENDER` | `gender` | one value | n/a | `female`, `male`, `other`, `prefer_not_to_say` |

**There are no Custom keys: the advertiser's own questions are always typed by the viewer.** Only
these seven Standard fields can be declared and prefilled.

Opting in again with a different provider closes every open form, so a form never asks a provider
that did not open it.

### Step 2: read the response

Each creative tells you what its tap opens through `creative.interactiveExperience`:

| Value | Meaning | What to do |
|---|---|---|
| `null` | A normal creative | Render it as you always did |
| `InteractiveExperience.LeadGeneration` | A tap opens a Lead Generation form | Create a controller (below) |
| `InteractiveExperience.Unsupported` | A form this SDK cannot open (an unknown type, or a malformed descriptor) | **Do not show the creative.** A tap would lead nowhere |

A Lead Generation creative is also a standard format: `creative.metadata?.effectiveStandardFormatKey`
is `"lead_generation"`. Its content keys are `image` (always), `headline`, `supporting_text` and
`cta_text` (optional; hide a missing one). **A tap anywhere on the creative opens the form**, not
only on the `cta_text` button.

The descriptor (`InteractiveExperience.LeadGeneration`) carries:

| Property | Type | Meaning |
|---|---|---|
| `formId` | `String` | The advertiser's form |
| `preparedVersionId` | `String` | The form version prepared for this ad. The version is fixed only when the viewer opens it |
| `formInstanceId` | `String` | This serve's form instance; a good key for your own bookkeeping |
| `prefillAttributeKeys` | `List<StandardAttributeKey>` | The keys this form version asks for, in catalog order |
| `expiresAtEpochMillis` | `Long` | When the preparation expires: **15 minutes after the decision** |

The form's address and its one-time token are kept inside the SDK and never exposed.

**The 15-minute deadline.** A served Lead Generation creative can be opened for 15 minutes. After
that, `open()` turns the controller to `Expired` and nothing loads. A creative that stays on screen
longer, such as a pinned card or a screen left open, should be replaced by a new ad request.
For an ad that came from `requestAds`, the SDK measures the deadline on the server's clock (the
response's `Date` header) and then on a clock the device cannot change, so a device clock set wrong
changes nothing. A descriptor your own code decoded (for example from a cached response) is judged
against the device clock.

**When `createLeadFormController` returns null** for a creative whose `interactiveExperience` is a
`LeadGeneration`, do not show that creative: its tap would lead nowhere. This happens when:

- the app has not opted in;
- the device's WebView cannot host the form;
- the descriptor cannot be opened (for example a malformed form instance).

A creative whose `interactiveExperience` is `null` is an ordinary creative: render it as you always
did, with no controller (`createLeadFormController` returns null for it too).

Call `createLeadFormController(context, creative, presentation, host)` on the main thread, once
per served creative. `presentation` is `LeadFormPresentation.FULL_SCREEN` or `LeadFormPresentation.INLINE`.
It is fixed for that controller.

### Step 3: prewarm (optional)

`prepare()` loads the form hidden while the creative is on screen, so the tap opens it in a moment.
Nothing is shown and no value is read. Call it when the creative becomes visible. Calling it again
does nothing. Prewarming is optional: `open()` prepares the form when it has not been prepared.

At most **two forms are loaded and hidden at once** per app. A third `prepare()` waits, and it
starts by itself, in order, as soon as one of the two is shown, fails, ends or is disposed. A tap on
a waiting form loads it at once.

Close a prepared form you no longer need: `LeadForms` in the Quick start closes the forms of a screen
when that screen goes away for good (an Activity that finishes, a Fragment view or navigation
destination that is removed), and the inline card releases an unopened form when the card
leaves (`LeadForms.release`; never on a rotation, never while `Submitting`). Without that, each
unopened form keeps a WebView and one of the two places, and prewarming stops for the whole app.

### Step 4: the tap

On the viewer's tap, in this order:

1. Call `controller.open()`.
2. Read `controller.state.value`. When it is `Expired`, `Disposed` or a `Failed` that cannot be
   retried, the form will not open. Do not fire the click: hide the creative (or request a new ad).
3. Otherwise fire the creative's click with `fireClick(creative.tracking)`, **once**, on the first
   tap only.
4. Right away, put `controller.view()` on screen where the form will show, and **lay your own
   loading UI over it**. Never hide the form's view (no `GONE`, no `INVISIBLE`, no zero size)
   while it loads. The form takes a moment to activate and prefill.
5. Call `setVisible(true)` as soon as that screen is on screen (inline: as soon as any part of the
   form's area is in view; bring the card into view when it opens), and `setVisible(false)` when it is
   hidden again (another screen on top, the app in the background). **On Android the app reports
   visibility.** The form reports itself visible, and counts its opening, as soon as it is ready
   and you said it is on screen. Remove your loading UI when the state is `Visible`.
6. Always offer a way out: a Close control while it loads and after a failure (and, inline, all
   the time; see [Step 7](#step-7-closing)).

A form that is ready but that your app does not report on screen within **30 seconds** fails with
`temporary_failure`, retryable; `retry()` then shows the same form again, with no reload. The 30
seconds count only while the app is in the foreground **and the form's view is on screen**
(attached, shown, at least partly visible): a viewer who scrolls the form away or opens another
screen before it is shown comes back to the form, never to a failure.

`LeadForms.tap` in the [Quick start](#lead-generation-quick-start) does steps 1 to 3, and both Quick start screens
do steps 4 to 6. A second tap never fires a
second click. After a retryable failure, a tap retries: `open()` does that by itself, and the form
opens once it is ready.

### Step 5: values

When the viewer taps and the form version is fixed, the SDK asks your `LeadFormValueProvider`:

- **`availableKeys()`** runs each time a request is built, on the thread that builds it: a
  background thread for `requestAds`, your own thread for `getHttpRequestData`. Answer from memory:
  never read storage or call a server here.
- **`lookUpValues(keys, completion)`** is called on the main thread, after the tap, only for the keys
  this form asks for, and only for the signed-in user. Call `completion.complete(values)` once, from
  any thread, with the values you hold. Leave out a key you do not hold.
- **The deadline is 1.5 seconds.** A value that arrives later is ignored and the field stays empty;
  the viewer types it. Never fetch inside `lookUpValues`.
- **Invalid values are dropped one by one.** The SDK trims each value and drops a blank one, one
  longer than 256 characters, or a `gender` outside the four allowed values. The form validates
  the rest: an email that is not an email stays empty.
- **Consent is yours to decide.** Declare and hand over only what the viewer agreed to share with
  advertisers in your app. If they did not agree, return `emptySet()` and `emptyMap()`: the form
  still works and the viewer types every field.
- An answer that arrives after the signed-in user changed is ignored. A form never receives the
  previous person's details.

If your app holds no profile data, opt in with a provider that holds nothing:

```kotlin
import com.admoai.sdk.interactive.LeadFormValueProvider
import com.admoai.sdk.interactive.LeadFormValues
import com.admoai.sdk.interactive.StandardAttributeKey

val noPrefill = object : LeadFormValueProvider {
    override fun availableKeys(): Set<StandardAttributeKey> = emptySet()

    override fun lookUpValues(keys: Set<StandardAttributeKey>, completion: LeadFormValues) {
        completion.complete(emptyMap())
    }
}
```

### Step 6: states

`controller.state` is a `StateFlow<LeadFormState>`.

| State | What the viewer sees | What your app does |
|---|---|---|
| `Idle` | The creative | Show the creative |
| `Preparing` | The creative; after a tap, your loading UI over the form's view | Keep the creative. After a tap, the form's view with your loading UI over it, and a Close |
| `Prepared` | The creative | Keep the creative |
| `Activating` | Your loading UI over the form's view | Keep the loading UI and the Close; the form is activating and prefilling |
| `ReadyToShow` | Your loading UI over the form's view | Nothing more if you already called `setVisible(true)`: the form becomes `Visible` at once. Otherwise call it now (within 30 s) |
| `Visible` | The form | Remove your loading UI; report `setVisible(false/true)` as visibility changes |
| `Submitting` | The form, sending the lead | **Do not close the form**, not even on back |
| `Submitted(leadId, submittedAt)` | The form's confirmation | Leave it; the viewer closes it (inline: with your Close button) |
| `Failed(errorCode, retryable = true)` | Your retry offer, over the form's view | Offer "Try again" (`retry()`, or a tap through `open()`) and Close. Withdraw the offer as soon as the state moves on |
| `Failed(errorCode, retryable = false)` | Nothing of the form | Hide the creative (or request a new ad). Send no automatic new request |
| `Expired` | Nothing of the form | Same as a failure that cannot be retried |
| `Disposed` | Nothing of the form | The form closed: hide the creative. **The SDK can dispose it on its own** (see [Step 7](#step-7-closing)) |

A failed submission is not a state: the form shows its own error and keeps the viewer's answers, so
the viewer can send again.

### Step 7: closing

Every way a form closes:

| How | Who starts it | What your app is told | What your app does |
|---|---|---|---|
| The form's close button (full screen only) | Viewer | `onRequestClose(controller)` | Dispose and remove the form |
| "Not now" on the review stage | Viewer | `onRequestClose` | Same |
| The form's Back arrow on its first stage (inline) | Viewer | `onRequestClose` | Same |
| System back or the back gesture, while the form is shown | Viewer | Your `OnBackPressedCallback` / `BackHandler`; pass it to `handleBack()` | The form goes back one stage with every answer kept, or, on its first stage and on its confirmation, calls `onRequestClose`. While `Submitting` the press is consumed |
| System back while the form is not shown (loading, failed) | Viewer | `handleBack()` returns `false` | The press is yours: close the form |
| Your Close control while it loads or after a retryable failure | Viewer | n/a | Call `dispose()` (`LeadForms.close`) and remove the form |
| After sending: the confirmation | Viewer | `onRequestClose` (full screen: its close button) | Inline, the form shows no close button: your card's Close button closes it |
| Your own Close button, or the screen that shows the creative going away for good (its Activity finishing, its Fragment view or navigation destination removed) | Your app | n/a | Call `dispose()` (`LeadForms.close`, or `LeadForms` does it when the screen goes away); never while `Submitting` |
| A tap outside, if you host the form in a dialog | Viewer | Your dialog | Do not dismiss on an outside tap. Treat the dialog's dismiss request like the back button |
| The signed-in user changed (`setUserConfig` with another id, `clearUserConfig`), `disableInteractiveExperiences()`, `disposeAllLeadForms()`, `Admoai.initialize` again | SDK | The state becomes `Disposed`; **no callback** | Hide the creative and the form |
| Failure that cannot be retried, or expiry | SDK | `Failed(retryable = false)` or `Expired` | Hide the creative |

After a close, **hide the creative or request a new ad**. Do not leave the old creative tappable:
its form is gone, and a tap would fire a click that opens nothing.

If your app does not use `UserConfig`, call `Admoai.getInstance().disposeAllLeadForms()` on
sign-out and on account switch.

### Step 8: the Website button and links

The form asks your app to open two kinds of link, both through
`onOpenExternalLink(controller, purpose, url)`:

| `purpose` | When | What to do |
|---|---|---|
| `LeadFormLinkPurpose.PRIVACY_POLICY` | Any time the form is shown | Open it outside the form |
| `LeadFormLinkPurpose.WEBSITE_CTA` | Only after the lead was sent, on the confirmation | Open it outside the form |

- **Open the URL exactly as given**, in a Custom Tab or the browser, never inside the form's view.
  Add no token, no form value and no identifier.
- **The Website click is counted when the link is handed to your app.** The SDK reports it once per
  form, and only after it called `onOpenExternalLink` with `WEBSITE_CTA`.
- **A form that was already sent shows no Website button when it is opened again** (for example the
  same creative opened a second time). The viewer sees the confirmation only, and no Website click
  is counted.
- The form stays as it was while the link is open; the viewer comes back to it.

### Request to tracking

| Event | Who fires it | When | SDK call | Double counting |
|---|---|---|---|---|
| Impression | **Your app** | The creative is really on screen | `fireImpression(creative.tracking)` | Fire once per served creative |
| Click | **Your app** | The viewer's first tap, after `open()`, only when the form will open | `fireClick(creative.tracking)` | Fire once; a second tap fires nothing |
| `form_open` | SDK (automatic) | The first time the form becomes `Visible`: it is ready and your app reported it on screen | none | Once per form, also counted once by the server. A viewer who closes while it loads produces none |
| `form_start` | SDK (automatic) | The viewer's first answer in the form, or their first Continue | none | Once per form |
| `form_submit` | **Admoai's server** | The lead is accepted | none: **your app does nothing** | The server counts it once; neither the SDK nor your app reports it |
| `website_cta_click` | SDK (automatic) | The Website link was handed to your app | none | Once per form; never when no link was handed |

The SDK tries each form event up to three times if the network fails: at once, then after 1 and 2
seconds. **No value ever goes into tracking or logs**, and request logs show tracking addresses
without their query. An advertiser's webhook can receive the same lead more than once; repeats carry
the same `lead_id`.

### Errors

`Failed.errorCode` is for your logs. Decide what to do from `retryable`, never from the code, and
never show the code to the viewer.

| `errorCode` | Meaning | `retryable` | What to show |
|---|---|---|---|
| `temporary_failure` | The form page could not be loaded (no network, a 5xx, 408 or 429), a step of its start-up did not answer in time, or the form was ready but not shown within 30 seconds | yes, except when the form itself reports it as final | Your retry offer. `retry()` (or the next tap) loads it again in the same view, or shows it again |
| `rate_limited` | Too many requests right now | yes | Your retry offer |
| `renderer_gone` | The system ended the WebView's renderer | yes before the form was activated, no after | Before: your retry offer (a fresh WebView in the same view). After: hide the creative |
| `form_not_available` | Lead Generation is not available for this app or form right now (the page answered 404 or another 4xx, or the form says so) | no | Hide the creative |
| `navigation_blocked` | The page tried to leave the form, so the SDK closed it | no | Hide the creative |
| `reloaded` | The page reloaded by itself after it was activated and lost the viewer's answers | no | Hide the creative |
| `bridge_error` | The page and the SDK cannot talk: an unknown bridge version, or a message the SDK refuses while it waits for that very message | no | Hide the creative |
| `surface_unavailable` | The device could not create the form's WebView (missing, disabled or updating) | no | Hide the creative |
| `revoked` | The form session is no longer valid | no | Hide the creative |
| `unauthorized` | The form session was not accepted | no | Hide the creative |

These are the only codes your app can receive. A form session that expired is not a `Failed` state:
it is `Expired`. A failed submission never reaches your app; the form shows it and keeps the
answers. `temporary_failure` can come back with `retryable = false` when the form reports it as
final, which is one more reason to decide from `retryable` only.

### Journey Lead Forms

A Journey Takeover can have Lead Generation screens. Such a screen is served as a creative with the
same `interactiveExperience` descriptor and is handled exactly like any Lead Generation creative,
with the same controller, steps, states and tracking. Keep your Journey integration as it is
([Journey Ads](#journey-ads)): the same `sessionId`, the same Journey beacons.

- **A Journey with Lead Generation screens is served only to an app that declares support.** Without
  the opt-in, or on a device that cannot host the form, that Journey is never started.
- **Form events never complete a Journey.** Sending the form is not the Journey's completion event.
- A request at a Lead Generation stage that does not declare support gets no Lead Generation
  screen. The Journey keeps its place and resumes there on a later request that does.
- Journey Lead Forms are not served in a playground yet.

### Platform notes

**Rotation and configuration changes.** Keep the controller in a place that outlives the Activity:
an application-scoped holder like `LeadForms`, or a `ViewModel`. Do not keep it in the Activity.
- Keep the served creative across the rotation too, in a `ViewModel` (not in saved state, which
  would bring back a stale creative after process death): the new screen
  finds the open form again through the same creative. A screen that requests a new ad each time it
  is created loses an open inline form on a rotation: `LeadForms` closes forms nobody opened at
  once, and an opened form nobody claimed again when a screen goes away for good.
- The controller keeps only the application context. It keeps its `LeadFormHost` until `dispose()`,
  so **the host must outlive Activities and must not be one** (nor capture one): `LeadForms` is an
  application-scoped object for that reason. A host that is an Activity is leaked by a rotation
  and keeps receiving callbacks after it.
- Remove `controller.view()` from your layout in `onDestroy`: the view must not stay a child of a
  destroyed screen.
- After a rotation, take `controller.view()` out of its previous parent
  (`(view.parent as? ViewGroup)?.removeView(view)`) before you add it to the new screen. The form,
  its stage and the viewer's answers are kept.
- Call `setVisible(false)` in `onStop` and `setVisible(true)` again when shown.

**Process death.** A form cannot survive the process: its controller, WebView and one-time token
live in memory only. After the system restarts your app, `LeadForms.find` returns null. Finish the
form screen and show no stale creative; request a new ad instead.

**Keyboard and insets.** The form scrolls the focused field into view inside its own area. Give it
the space: full screen, use `android:windowSoftInputMode="adjustResize"` on the form's Activity
(on Android 15, with edge-to-edge, also apply the IME and system-bar insets to its root view).
Inline, give the form a fixed height, for example 520 to 600 dp; it scrolls inside.

**Dark mode and accessibility.** The advertiser configures the form's appearance in the Ad
Manager; your app cannot style it. TalkBack reads the form like any web page. Your own loading,
retry and Close controls need content descriptions like the rest of your UI.

**What the secure surface guarantees.**
- Only the form's own origin, in the main frame, can talk to the SDK. There is no
  `addJavascriptInterface`.
- The form view makes exactly one page load. A navigation away, a page form post or a second page
  ends the form with `navigation_blocked`.
- It cannot open windows or pop-ups, read files or content providers, load mixed content, use DOM
  storage or third-party cookies, or download files.
- It cannot raise any system prompt: camera, microphone and location requests are denied, file
  pickers do not open, and JavaScript `alert`, `confirm` and `prompt` are answered without any UI.
  A long press on a link or an image opens no preview and no menu. A long press on text opens the
  selection toolbar with Copy (and Paste in a field) only: Share, Web search and Translate, which
  would leave your app, are removed.
- It uses its own WebView profile where the device supports one. The view holds the application
  context and borrows your screen's context only while attached.

**Time limits count only while your app is in the foreground** (the SDK reads the app's process
lifecycle, `ProcessLifecycleOwner`; if your app removed the androidx.startup provider that sets it
up, the time limits also count the time in the background). Every wait of the form's start-up,
and the 30 seconds a ready form waits to be shown, pause while the app is in the background or the
phone is locked, and resume on return. The 30 seconds also pause while the form's view is off
screen. A viewer who switches apps mid-load comes back to a form
that is still loading, not to a failure. The 15-minute deadline of a served creative is the
server's and does not pause.

**The time limits.** The form's start-up steps wait at most 20 seconds for the page to be ready,
30 seconds for the preparation, 30 seconds for the activation and 5 seconds for the prefill; a ready
form waits 30 seconds for your app to show it. All of them count foreground time only.

**Other facts worth knowing.**
- `controller.view()` throws `IllegalStateException` after `dispose()`.
- A form that was already sent and is opened again goes to `Visible` (its confirmation), not to
  `Submitted`, and shows no Website button.
- When a form ends (a failure that cannot be retried, or expiry), the SDK removes its view from your
  layout by itself; when you dispose it, the same.
- The opt-in survives a second `Admoai.initialize`; open forms do not (they are closed).

**Threading.** Call every controller method on the main thread. State changes and host callbacks
arrive on the main thread.

### Testing your integration

1. **Unit-test your own logic around the controller, not the controller.** Its constructor is
   internal, so it cannot be faked. Keep your tap, close and state handling in small functions, like
   `LeadForms.ended` and `LeadForms.tap`, and test them with `LeadFormState` values. `Failed`,
   `Submitted` and the state objects can be built in tests.
2. **Check the request.** With logging on, `getHttpRequestData(request)` shows the body: after
   `enableInteractiveExperiences`, it carries
   `"interactiveExperience": {"supported": true, "availableAttributeKeys": [...]}`, with key names
   only.
3. **Get a real form.** Ask your Admoai contact for a test Lead Generation campaign on your test
   placement (Lead Generation must be enabled for your tenant). Then check, on a device:
   - the tap opens the form after a short loading;
   - your values are prefilled;
   - back goes one stage back;
   - the confirmation closes;
   - the Website link opens in a Custom Tab.
4. **Check the failure paths:**
   - airplane mode before the tap (`temporary_failure`, then Try again);
   - a tap more than 15 minutes after the ad was served (`Expired`: no click, the creative hides);
   - sign out while a form is open (`Disposed`).
5. **Rotate the device** with the form open: it stays, with its answers.

### For AI coding agents

Do:
- Set `apiVersion = "2025-11-01"` and call `enableInteractiveExperiences` once at startup.
- Know that without the opt-in this app is never served a Lead Generation ad, and that the key list
  only decides which fields arrive prefilled, never whether an ad is served (an empty list is valid).
- Hide a creative whose `interactiveExperience` is `Unsupported`, or whose
  `createLeadFormController` returned null.
- On tap: `open()` first, read `state.value`, then `fireClick` once, only when the state is not
  `Expired`, `Disposed` or a `Failed` that cannot be retried.
- Put `controller.view()` on screen right after the tap, with your loading UI laid over it, never
  hidden; call `setVisible(true/false)` with real visibility.
- Offer a Close control in every state of the form: while loading, after a failure, and inline
  all the time.
- Route every back press through `handleBack()` first.
- Implement both `LeadFormHost` methods. Open links in a Custom Tab, unchanged.
- Keep controllers outside Activities (application scope or a ViewModel). Remove `view()` from its
  old parent before adding it to a new one.
- Answer every `LeadFormState`, including `Failed`, `Expired` and `Disposed`.
- Give an inline form a Close button of your own.

Do not:
- Fire the click before `open()`, more than once, or for a form that will not open.
- Fetch values inside `lookUpValues` or `availableKeys`.
- Close the form while it is `Submitting`.
- Load the form's links inside its view, or change a URL.
- Leave the creative tappable after its form closed, expired or failed for good.
- Try to declare custom keys: only the seven Standard keys exist.
- Send an automatic new ad request when a form fails.
