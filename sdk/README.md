# Admoai Android SDK

The Admoai Android SDK is a lightweight wrapper around the Decision Engine API, enabling Android applications to request, render, and track native and video advertisements with advanced targeting capabilities.

## Features

- **Native Ads** – Multiple template types (wide, image+text, text-only), plus the standard
  [Carousel](#carousel) and [Branded Assets](#branded-assets) formats
- **Admoai standard formats** – Native Display, Carousel, Tap-to-expand, Branded Assets, Standard Video,
  Sponsored Pin Locations, Lead Generation and Save to Wallet, plus templates based on a standard. Read
  [Admoai standard formats](#admoai-standard-formats): the SDK draws none of them, and only a Lead
  Generation form reports its own events
- **Video Ads** – JSON, VAST Tag, and VAST XML delivery methods
- **Journey Ads** – Multi-stage, single-advertiser takeovers across a user session
- **Sponsored Pin Locations** – Promote an advertiser's real places as pins on your map.
  Read [Sponsored Pin Locations](#sponsored-pin-locations) before integrating: the SDK
  renders nothing and never infers that a pin was seen, so the measurement contract is
  yours to honour
- **Lead Generation forms** – A native creative whose tap opens an Admoai-hosted form inside your app,
  inline or full screen, prefilled with the Standard values you hold. Read
  [Lead Generation forms](#lead-generation-forms): your app still fires the creative's impression
  and its one click, and opens the form's links
- **Preference Collector surveys** – A native creative whose tap opens a short Admoai-hosted survey,
  on the same controller as Lead Generation forms. Read
  [Preference Collector surveys](#preference-collector-surveys): declare surveys and use API version
  `2025-11-01`
- **Save to Wallet** – A native creative whose tap leads to a pass for the viewer's phone wallet, with no
  wallet code in your app. Read [Save to Wallet](#save-to-wallet): declare it first
- **Audience Signals** – Send eight Standard audience keys, plus your own segment codes, that advertisers
  can target the same way across publishers. Read [Audience Signals](#audience-signals): you compute
  the values, the SDK only sends them
- **Rich Targeting** – Geo, location, destination, and custom key-value targeting
- **Format Filter** – Request native-only, video-only, or any format
- **User Consent** – GDPR compliance with consent management
- **Event Tracking** – Impressions, clicks, video quartiles, Carousel slide views and swipes (manual and automatic), and custom events
- **Jetpack Compose** – Native `rememberAdState` integration
- **Per-Request Control** – Override user/device data collection per request

## Requirements

- **Android API** 24+ (Android 7.0)
- **Kotlin** 1.8+
- **JDK** 17+

## Installation

Add the dependency to your app's `build.gradle.kts`:

<!-- x-release-please-start-version -->
```kotlin
dependencies {
    implementation("com.admoai:admoai-android:1.12.1")
}
```
<!-- x-release-please-end-version -->

Or in Groovy (`build.gradle`):

<!-- x-release-please-start-version -->
```groovy
dependencies {
    implementation 'com.admoai:admoai-android:1.12.1'
}
```
<!-- x-release-please-end-version -->

---

## Quick Start

### 1. Initialize the SDK

```kotlin
val config = SDKConfig(
    baseUrl = "https://api.admoai.com",
    apiVersion = "2025-11-01",         // Recommended: gates Journey Ads, video, POI targeting and more
    enableLogging = true,              // Optional: for debugging
    networkRequestTimeoutMs = 30000L   // Optional: 30s timeout
)

Admoai.initialize(sdkConfig = config)
val sdk = Admoai.getInstance()
```

`initialize` takes no `Context`. There is also a shorthand overload, which is the most convenient way to set a
Journey session id up front:

```kotlin
Admoai.initialize(
    baseUrl = "https://api.admoai.com",
    apiVersion = "2025-11-01",
    enableLogging = false,
    defaultLanguage = "en",
    sessionId = null                   // see Journey Ads
)
```

### 2. Configure User Settings (Optional)

```kotlin
sdk.setUserConfig(
    UserConfig(
        id = "user_123",
        ip = "203.0.113.1",
        timezone = TimeZone.getDefault().id,
        consentData = Consent(gdpr = true)
    )
)

// Auto-populate device and app info
sdk.setDeviceConfig(DeviceConfig.systemDefault())
sdk.setAppConfig(AppConfig.systemDefault())
```

### 3. Build and Send a Request

```kotlin
val request = sdk.createRequestBuilder()
    .addPlacement(key = "home", format = PlacementFormat.NATIVE)
    .addPlacement(key = "promotions", format = PlacementFormat.VIDEO)
    .addGeoTarget(id = 2643743)  // London
    .addCustomTarget(key = "category", value = "news")
    .build()

// Request ads (returns Flow<DecisionResponse>, emitting once)
sdk.requestAds(request).collect { response ->
    response.data?.forEach { adData ->
        adData.creatives?.forEach { creative ->
            // Render creative
        }
    }
}
```

### 4. Extract Content

```kotlin
creative.contents?.find { it.key == "headline" }?.value?.toString()
creative.contents?.find { it.key == "poster_image" }?.value?.toString()
creative.contents?.find { it.key == "video_asset" }?.value?.toString()
```

### 5. Track Events

```kotlin
// Impressions
sdk.fireImpression(creative.tracking)

// Clicks
sdk.fireClick(creative.tracking)

// Video quartiles 
sdk.fireVideoEvent(creative.tracking, "start")           // 0%
sdk.fireVideoEvent(creative.tracking, "first_quartile")  // 25%
sdk.fireVideoEvent(creative.tracking, "midpoint")        // 50%
sdk.fireVideoEvent(creative.tracking, "third_quartile")  // 75%
sdk.fireVideoEvent(creative.tracking, "complete")        // 98%
sdk.fireVideoEvent(creative.tracking, "skip")            // on skip

// Custom events
sdk.fireCustomEvent(creative.tracking, "companionOpened")
```

### 6. Clean Up on Logout

```kotlin
sdk.clearUserConfig()
sdk.clearDeviceConfig()
sdk.clearAppConfig()
```

---

## Sample App

The sample app was removed on 2026-10-21 (it is kept under the git tag `sample-app-archive`;
see the [repository README](../README.md#sample-app)). This guide is the reference integration. The
sample used to demonstrate:

- Native ad templates
- Video playback with VAST and JSON
- Tracking implementation
- Compose integration

---

## Jetpack Compose Integration

The SDK provides native Compose support through `rememberAdState`:

```kotlin
@Composable
fun AdScreen() {
    val request = remember {
        DecisionRequest(
            placements = listOf(Placement(key = "home"))
        )
    }
    
    val adState by rememberAdState(request)
    
    when (adState) {
        AdState.Idle -> { /* Ready */ }
        AdState.Loading -> CircularProgressIndicator()
        is AdState.Success -> {
            val creative = adState.response.data?.firstOrNull()?.creatives?.firstOrNull()
            creative?.let { AdCard(it) }
        }
        is AdState.Error -> {
            Text("Error: ${adState.exception.message}")
        }
    }
}
```

### AdState

| State | Description |
|-------|-------------|
| `AdState.Idle` | Initial state, ready to load |
| `AdState.Loading` | Request in progress |
| `AdState.Success` | Response received, contains `response` |
| `AdState.Error` | Request failed, contains `exception` |

### Benefits

- **Declarative** – State management follows Compose principles
- **Lifecycle-aware** – Automatically handles composition lifecycle
- **Less boilerplate** – No separate ViewModel required
- **Reactive** – Built on Kotlin Flow

---

## API version

`apiVersion` in `SDKConfig` chooses which version of the decision API answers your app. It is
optional. When you set it, the SDK sends it as a version header with every request; when you do not,
the SDK sends no version and the engine answers with its default version.

**From 4 January 2027 the default version is `2025-11-01`.** An app that sets no `apiVersion` then
gets what an app that sets `2025-11-01` gets.

| What your app sets | What answers it |
|---|---|
| `apiVersion` `"2025-11-01"` (recommended) | `2025-11-01`, as before |
| `apiVersion` `"2025-01-01"` | `2025-01-01`, as before, until that version is retired. A retired version answers HTTP 410, so plan to move to `2025-11-01` |
| no `apiVersion` | `2025-11-01` from 4 January 2027; `2025-01-01` before |

Setting `"2025-11-01"` is still the safest choice: your app keeps the same answers whatever the
default is.

### What changes for an app that sets no `apiVersion`

From 4 January 2027 such an app can see these differences:

- **An app on Android SDK older than 1.5.0 can lose every ad of a call.** Those builds fail the whole
  response, reported as a network error, when it holds a Carousel (and 1.0.0 also when it holds a
  video). Upgrade to 1.5.0 or later, or set `apiVersion`.

- **A placement asked without `format` can be answered by any format.** Before, it got native ads
  only. Now it can get a video (JSON, VAST tag or VAST XML), a Carousel or another Admoai standard
  format. Lead Generation forms and Preference Collector surveys still come only to an app that
  declares it can open them. If your app renders native ads only, ask for native, as in the example
  below.
- **A Carousel comes with its slides**, as one `group` content entry with tracking for each slide
  (see [Carousel](#carousel)). Before, it came without its slides, or not at all.
- **A Sponsored Pin ad needs a distance search.** A request with no distance search gets no Sponsored
  Pin ad: another ad can win the slot, or no ad comes back. A request with one gets the campaign's
  pins (see [Sponsored Pin Locations](#sponsored-pin-locations)).
- **Destination and point-of-interest targeting apply.** An ad targeted only by a destination or a
  point of interest serves only to requests that match it. Before, it served to every request.
- **An ad whose third-party trackers cannot be used is not served,** and its slot comes back empty.
  The trackers of an ad that is served are fired by the SDK for you (see
  [Third-party Event Trackers](#third-party-event-trackers-automatic)).
- **A malformed destination or distance in the targeting is refused** with HTTP 422, so the call
  returns an error instead of ads. Before, both were ignored.
- **A request with a `sessionId` can be answered by a Journey Ad**, or get no ad (see
  [Journey Ads](#journey-ads)). A request without one is not affected.
- **Responses carry more fields**, such as `delivery`, `vast`, video tracking events, third-party
  trackers and more metadata. The SDK reads them; your app needs no change.

Example: pin the version, and ask for native ads on a placement that renders only native ads.

```kotlin
Admoai.initialize(
    SDKConfig(
        baseUrl = "https://api.admoai.com",
        apiVersion = "2025-11-01"    // the same answers before and after 4 January 2027
    )
)
val sdk = Admoai.getInstance()

val request = sdk.createRequestBuilder()
    .addPlacement(key = "home", format = PlacementFormat.NATIVE)   // native only: no video, no Carousel
    .build()
```

---

## Request Builder

The `DecisionRequestBuilder` provides a fluent API:

```kotlin
val request = sdk.createRequestBuilder()
    // Placements
    .addPlacement(key = "home")
    .addPlacement(key = "promotions", format = PlacementFormat.VIDEO)
    
    // User overrides (per-request)
    .setUserId("user_123")
    .setUserIp("203.0.113.1")
    .setUserTimezone("America/New_York")
    .setUserConsent(gdpr = true)                 // or setUserConsent(Consent(gdpr = true))
    
    // Targeting
    .addGeoTarget(id = 2643743)
    .addLocationTarget(latitude = 37.7749, longitude = -122.4194)
    .addDestinationTarget(latitude = 37.7749, longitude = -122.4194, minConfidence = 0.7)
    .addCustomTarget(key = "category", value = "news")
    
    // Journey Ads (see the Journey Ads section)
    .setSessionId("3f1c-…")                      // overrides the sticky session id
    .setJourneyOpt(JourneyOpt.OPT_OUT)
    
    // Data collection
    .disableAppCollection()
    .disableDeviceCollection()
    
    .build()
```

Every setter has a matching clear: `clearGeoTargeting()`, `clearLocationTargeting()`,
`clearDestinationTargeting()`, `clearCustomTargeting()`, `clearTargeting()`, `clearPlacements()`,
`clearUser()`, `clearSessionId()`, `clearJourneyOpt()`, and `clearAll()`. Plural setters
(`setGeoTargets`, `setLocationTargets`, `setDestinationTargets`, `setCustomTargets`, `setPlacements`)
replace the whole list instead of appending.

`clearAll()` resets a builder for reuse: it drops placements, targeting and user, stops automatic
app and device collection, and clears `journeyOpt`. It deliberately **keeps** the sticky
`sessionId` — that is session-scoped state, not per-request state, so a journey survives a builder
reset. Call `clearSessionId()` to drop it explicitly. Re-enable collection with a fresh builder from
`createRequestBuilder()`.

> Matches the iOS and Flutter SDKs exactly, so the same call puts the same request on the wire on
> every platform.

---

## Response Structure

```kotlin
DecisionResponse
├── success: Boolean
├── data: List<AdData>?
│   └── AdData
│       ├── placement: String
│       └── creatives: List<Creative>?
│           └── Creative
│               ├── id: String?
│               ├── contents: List<Content>     // Key-value pairs
│               ├── advertiser: Advertiser?
│               ├── template: TemplateInfo?     // {key, style}
│               ├── tracking: TrackingInfo      // Tracking URLs
│               ├── delivery: String?           // "json", "vast_tag", "vast_xml"
│               ├── vast: VastData?             // {tagUrl} or {xmlBase64}
│               ├── journey: JourneyInfo?       // Journey metadata (null on normal ads)
│               └── verificationScriptResources: List<VerificationScriptResource>?  // OM verification data
├── errors: List<Error>?
└── warnings: List<Warning>?
```

Every field is optional and decoded tolerantly: an unknown or missing value becomes `null` rather than
throwing, so a future server change can never break an older SDK build.

---

## Journey Ads

A **Journey Ad** is a single-advertiser takeover that unfolds across several screens of one user session.
Instead of an independent decision per placement, one advertiser holds the journey: the Decision Engine walks
the user through an ordered set of **stages**, remembers how far they got, and suppresses competing ads on the
placements it owns until the journey ends.

All of that logic — eligibility, which stage serves next, takeover protection, frequency capping, completion,
billing — belongs to the **engine**. The SDK's role is deliberately narrow:

| The SDK does | The SDK never does |
|---|---|
| Forwards the `sessionId` and `journeyOpt` you set | Generate, rotate, or persist a `sessionId` for you |
| Surfaces read-only journey metadata on the served creative | Decide which stage serves, or advance the journey |
| Fires exactly the tracking URLs the engine returned | Rebuild, rewrite, or auto-fire tracking URLs |

<!-- MIRRORED SECTION START — this Journey Ads guide is duplicated in admoai-ios, admoai-android
     (sdk/README.md) and admoai-flutter. Prose must stay equivalent in all three; only the code
     samples differ. Change all three together. -->

### Why your integration matters commercially

A Journey Ad is **one advertiser buying one user's activity as a single deal**, usually priced **CPT** (cost per
trip) — the advertiser pays once for the whole journey, not per impression. In exchange, competing ads are
suppressed on the placements the journey owns.

That moves real commercial weight into your app:

| If your app… | Consequence |
|---|---|
| Sends a different `sessionId` per screen | The journey restarts at stage 1 forever. The advertiser's multi-screen story never happens and the campaign under-delivers. |
| Never fires the completion beacon (on `custom_event` deals) | The journey never completes, so **CPT revenue is never recorded**. |
| Fills a journey-owned slot with a different advertiser's ad when the journey returns no ad | Breaks the single-brand exclusivity the advertiser paid for. |
| Uses journey metadata (stage keys, node ids) to drive app logic or layout | Breaks silently the moment someone edits the campaign. |

**None of this raises an error at request time.** Requests succeed, ads appear, and the problem only shows up
later in reporting — which is why the checklist and the checks at the end of this section matter more than usual.

### What is new for you: one session, every call

This is the first Admoai feature where a **sequence** of requests behaves differently from a set of unrelated
ones. A journey can only progress if the engine can tell that two requests belong to the same session, and the
only thing that tells it that is your `sessionId`.

So the one new obligation is: **every decision request during a user's session must carry the same
`sessionId`.**

- Send a *different* value and the engine sees a new visitor — the journey restarts at stage 1.
- Send *none* and journeys never activate — you get normal ads. That is a safe, valid default.

### What Journey Ads require

`2025-11-01` or later: set `apiVersion = "2025-11-01"`, or leave it unset from 4 January 2027, when the
engine's default is `2025-11-01`. On `2025-01-01` the engine ignores the journey fields completely and serves
normal ads — silently, with no error — and Journey completion tracking will not record.

`2025-11-01` is not only about Journey Ads. It gates several capabilities, so unless you have a specific reason
not to, set it: **Journey Ads**, **video ads**, **POI / destination targeting**, **mid-flight campaign
changes**, **Open Measurement** support, and the **format filter**.

```kotlin
Admoai.initialize(
    baseUrl = "https://api.admoai.com",
    apiVersion = "2025-11-01",
    sessionId = "3f1c-…"          // your own value; see the rules below
)
```

### What a session actually is

The most common mistake is reaching for something identity-shaped — a login, a user id, an app launch.
**A session is one activity, not one user and not one app run.** Define it as the thing that starts and
finishes in your product, because that is the unit the advertiser is buying.

Examples, **not prescriptions** — pick the equivalent in your own product:

| Product | One `sessionId` = | Starts | Ends |
|---|---|---|---|
| Ride-hailing | one ride | user opens the booking flow | ride completed or cancelled |
| Delivery | one order | checkout begins | order delivered |
| Micromobility | one trip | unlock | lock / trip ends |

Two consequences worth internalising:

- **Login is usually the wrong boundary.** A user who takes three rides today should produce three `sessionId`
  values, not one — otherwise all three collapse into a single journey.
- **Concurrent activities need separate ids.** If your product allows two live orders at once, give each its
  own `sessionId` (a per-request override is the simplest way). One id for both makes them share one journey
  and one stage pointer.

### The `sessionId` rules

| Rule | Why it matters |
|---|---|
| **You own the value** | The SDK never invents one. You decide what it is and when it changes. |
| **Identical for the whole session** | Progression depends on it. One differing request restarts the journey. |
| **Sticky by default** | Set it once; every builder from `createRequestBuilder()` is seeded with it. |
| **It is not a user id** | It identifies one *session*, not one *person*. A value that never changes means journeys can never restart; a value that changes per screen means they never progress. |
| **Max 256 bytes, trimmed** | Blank becomes absent. Longer values log a warning and are still sent. |
| **Treat it as PII** | Keep it out of your own logs, analytics, and crash reports. |

```kotlin
val sdk = Admoai.getInstance()

sdk.setSessionId("3f1c-…")   // applies to every builder created afterwards
sdk.getSessionId()           // read the current sticky value
sdk.clearSessionId()         // stop sending it (journeys stop activating)
```

Per-request override — rarely needed, and it wins over the sticky value:

```kotlin
val request = sdk.createRequestBuilder()
    .addPlacement(key = "home")
    .setSessionId("a-different-session")
    .build()
```

**When to rotate it.** Start a new value when a genuinely new session begins — a fresh app launch, a login or
logout, or the end of a business activity such as a completed trip. Do **not** rotate per screen or per
request: that is the single most common way to break journey progression.

### Opt-in and opt-out

There are three states, and the difference between *omitted* and *opt-out* is the one to internalise:

| `journeyOpt` | On the wire | Behaviour |
|---|---|---|
| not set (default) | field absent | Journeys may serve, and an active journey continues. Correct for normal traffic. |
| `JourneyOpt.OPT_IN` | `"in"` | Explicitly asks for a journey. Same permissive effect as omitting. |
| `JourneyOpt.OPT_OUT` | `"out"` | Suppresses journeys for this request **and closes any active journey** for the session. Normal ads serve instead. |

> **Common mistake:** assuming that *not* sending `journeyOpt` means "no journey". Omitting is **permissive**.
> `OPT_OUT` is the only way to keep a session out of journeys.

```kotlin
val request = sdk.createRequestBuilder()
    .addPlacement(key = "home")
    .setJourneyOpt(JourneyOpt.OPT_OUT)   // or OPT_IN; omit for default behaviour
    .build()
```

Opting out **ends** the active journey rather than pausing it. If the same session later opts in, the engine
starts a *new* journey with a new `journeyInstanceId` — the old one never resumes. The same is true after a
journey completes: completed journeys are terminal.

> **The exception to "omitted is permissive".** Once a session has explicitly opted out, that refusal is
> remembered. Later requests that simply **omit** `journeyOpt` do **not** re-enable journeys for it — the
> session must re-consent with an explicit `OPT_IN`. So a consent toggle that sends `OPT_OUT` when off and
> *nothing* when on will leave journeys permanently disabled for that session.

### Reading journey metadata

Read-only extensions on `Creative`, all in `com.admoai.sdk.utils`. On a normal ad they return `null` / `false`.

| Accessor | Returns |
|---|---|
| `isJourneyAd()` | `true` when this creative is part of a journey |
| `journeyInstanceId()` | Id of this journey run — stable across its stages |
| `journeyDefinitionKey()` | Key of the journey definition being served |
| `journeyStageKey()` / `journeyStageId()` | The stage this serve belongs to |
| `journeyStageNodeId()` | The specific node (placement + template) that served |
| `journeyDealId()` | The journey deal — constant for the whole journey |
| `journeySessionId()` | The session id the engine matched, echoed back |
| `journeyOptStatus()` | The opt state the engine applied (`JourneyOpt?`) |
| `journeyPricingModel()` / `journeyFallbackBillingMode()` | Commercial metadata, informational |
| `isJourneyCompletion()` | `true` when this serve completed the journey (see below) |
| `hasCompletionUrl()` | `true` when a completion beacon is present and must be fired |

These are for logging, debugging, and your own analytics. **Do not** drive rendering decisions off stage keys
or node ids — the engine owns progression, and hard-coding its shape will break when the journey is edited.

`creative.metadata?.impId` carries the **render-level attribution key**, minted per served creative
and present on every journey serve (`null` on normal ads). Use it to reconcile a specific render
against reporting. It is not a substitute for the tracking token — the encrypted `e=` token stays
authoritative server-side — and the SDK derives nothing from it. `metadata` also carries
`skipOffsetSeconds` and `endCardMode` for video creatives.

### Completion

A journey ends in one of two mutually exclusive ways. Which one applies is **configured per campaign in the Ad
Manager** by Admoai ad-ops — the engine reads that configuration and applies it in the ad response; it does not
decide it. You do not pick, but you must handle both:

**1. `custom_event` — you fire a beacon.** The creative carries a completion beacon and completion is only
recorded when you fire it. This is what bills the campaign, so a missed fire is lost revenue.

> **Do not hard-code the completion key.** The key is **campaign-specific** — it is the event name the Admoai
> ad operator configured for this deal, so it differs between campaigns and is not a fixed string you can rely
> on. Read it from `creative.tracking.completions`, which carries exactly one entry when the deal uses
> `custom_event`. Passing a key that is not in that list logs a warning and fires **nothing** — no error, no
> completion, no revenue.

```kotlin
// Read the key the engine returned; never invent it locally.
val completion = creative.tracking.completions?.firstOrNull()
if (completion != null) {
    // Fire once, when the action the campaign is paying for actually happens
    // (ride booked, order placed, …) — not on render.
    sdk.fireCompletion(creative.tracking, key = completion.key)
}
```

Which **app action** should trigger it is a commercial decision the SDK cannot tell you. Get it from your
Admoai contact before you ship — see [Before you ship](#before-you-ship).

`fireCompletion` is a safe no-op when there is no completion beacon, so calling it unconditionally cannot
misfire — but it also will not tell you anything, which is why `hasCompletionUrl()` exists.

**2. `final_stage` — the engine records it.** Completion is marked server-side at decision time and there is
**no** beacon to fire. Detect it if you want to react in your UI:

```kotlin
if (creative.isJourneyCompletion()) {
    // Final stage of the journey served. Fire only the normal impression.
}
```

Fire the normal impression in both cases. The completion beacon is *additional*, never a replacement.

Completion is **idempotent server-side**, so firing twice will not double-charge the advertiser — but still
fire **once**: repeated callbacks add confusing analytics rows and make debugging harder.

### No-ad is a valid, expected outcome

Because a takeover holds its placements for one advertiser, a journey-owned placement may return **no ad**
rather than a competing brand. This is correct behaviour, not an error and not a fill failure.

```kotlin
val adData = response.data?.firstOrNull()
if (adData == null || adData.isNoAd()) {
    // Render nothing, collapse the slot. Do NOT substitute your own or another network's ad,
    // and do NOT immediately retry the same placement in a loop.
}
```

Treat `creatives` being `[]`, `null`, or absent identically; `isNoAd()` / `hasCreative()` already do.

Collapse the slot and carry on; request again when your app naturally reaches its next ad opportunity. A later
request may well serve — the answer depends on placement, stage, time and campaign state. See
[Why a journey can stop serving](#why-a-journey-can-stop-serving) for the reasons behind a no-ad, worth reading
before reporting one as an SDK bug.

### Worked example: a ride-hailing session

One session id, three screens, one journey. Note that nothing about the journey is steered by the app — it
simply keeps sending the same session id.

```kotlin
// ── App start: one session id for this whole ride ─────────────────────────────
class RideSession(private val sdk: Admoai = Admoai.getInstance()) {

    fun begin() {
        // Your own value. A UUID per app launch or per trip is a good default.
        sdk.setSessionId(UUID.randomUUID().toString())
    }

    fun end() {
        // The trip is over: the next ride must be a new journey.
        sdk.clearSessionId()
    }
}

// ── Screen 1: choosing a vehicle ─────────────────────────────────────────────
suspend fun loadVehicleScreenAd(sdk: Admoai): Creative? {
    val request = sdk.createRequestBuilder()
        .addPlacement(key = "vehicleSelection")   // sessionId is already seeded
        .build()

    val response = sdk.requestAds(request).first()
    val adData = response.data?.firstOrNull() ?: return null
    if (adData.isNoAd()) return null              // takeover may hold this slot

    val creative = adData.creatives?.firstOrNull() ?: return null
    sdk.fireImpression(creative.tracking)         // always, journey or not
    return creative
}

// ── Screen 2 and 3: same session, later stages ───────────────────────────────
// Identical code with key = "journey" and key = "rideSummary". The engine advances
// the stage because the session id matches; the app does not track stages at all.

// ── When the ride is booked: the action the campaign pays for ─────────────────
fun onRideBooked(sdk: Admoai, creative: Creative) {
    if (creative.hasCompletionUrl()) {
        sdk.fireCompletion(creative.tracking, key = "journey_complete")
    }
}
```

### Worked example: honouring a personalisation toggle

A user who turns off personalised advertising should still see normal ads — so opt out of journeys rather than
stopping requests.

```kotlin
val builder = sdk.createRequestBuilder().addPlacement(key = "home")

if (!userAllowsPersonalisedAds) {
    builder.setJourneyOpt(JourneyOpt.OPT_OUT)   // ends any active journey; normal ads still serve
}

val response = sdk.requestAds(builder.build()).first()
```

### Journey ads with video

Journey creatives support the same three delivery modes as normal ads (`json`, `vast_tag`, `vast_xml`) — see
[Video Ad Support](#video-ad-support). One rule bears repeating because it causes double-billing:

> For `vast_tag` and `vast_xml`, impression, quartile, and click beacons live **inside the VAST document** and
> belong to your player. Do not also fire `creative.tracking` for those events. The SDK never auto-fires
> anything, so this is entirely under your control.

### Common mistakes

| Mistake | Consequence | Do this instead |
|---|---|---|
| A new `sessionId` per screen or per request | The journey restarts at stage 1 forever and never progresses | One id per activity, rotated only when the activity ends |
| Reusing a user id, account id or login as the `sessionId` | Every activity by that user collapses into a single journey | Mint an opaque id per activity |
| No `sessionId` at all | Journeys never activate; the feature is silently off (ordinary ads still serve) | Set it once via `Admoai.initialize(sessionId = …)` |
| Omitting `journeyOpt` to mean "no journeys" | Permissive — journeys still serve, and an active one continues | Send `JourneyOpt.OPT_OUT` explicitly |
| Expecting opt-out to pause a journey | The instance is **closed**; a later opt-in starts a brand-new one | Treat opt-out as terminal |
| Sending `JourneyOpt.OPT_OUT`, then omitting `journeyOpt` to re-enable | A stored opt-out persists, so journeys stay off for that session | Send `JourneyOpt.OPT_IN` explicitly to re-consent |
| `apiVersion` set to `2025-01-01` | Journey fields are ignored silently, and completions do not record | Set `2025-11-01` |
| Not firing the `custom_event` completion beacon | The journey never completes and CPT never bills | Fire it once when the agreed action happens |
| Hard-coding the completion key | The key is campaign-specific; a wrong key fires **nothing** and only logs a warning | Read it from `creative.tracking``.completions` |
| Firing a completion on a `final_stage` deal | Nothing to fire; the call is a no-op | Check `isJourneyCompletion()` and fire only the impression |
| Firing the completion on render instead of on the action | Completions and CPT revenue are reported for journeys that never delivered the outcome | Fire on the real user action |
| Filling a journey-owned slot with another ad when the journey returns no ad | Breaks the single-brand takeover the advertiser paid for | Collapse the slot |
| Immediately re-requesting the same placement in a loop after a no-ad | Wasted calls; a placement the journey is holding will not free up mid-loop | Collapse, then request again at your next natural ad opportunity |
| Treating a repeated `journeyStageKey()` as a bug | One stage can own several surfaces, so it legitimately repeats | Use `journeyStageNodeId()` for the no-repeat rule |
| Using journey metadata to drive app logic or layout | Breaks silently the moment someone edits the campaign | Render from `contents` / `template` |
| Rebuilding or appending to a tracking URL | Invalidates the encrypted token; attribution is lost | Fire the string verbatim |
| Firing SDK video events for VAST delivery | Every event counts twice | Let the player's VAST beacons do it |

### Verifying your integration

Two checks catch nearly every integration bug:

1. **Log `journeySessionId()` and `journeyInstanceId()` across a full session.** The instance id must stay
   constant while the user moves through screens. If it changes, your session id is changing.
2. **Log `journeyStageNodeId()`, not just `journeyStageKey()`.** `journeyStageNodeId()` must **never repeat**
   while the same `journeyInstanceId()` is active — each node serves at most once per journey.
   `journeyStageKey()` **may** repeat, and that is not a bug: one stage can own several surfaces, and the
   engine will serve another unserved node from a stage it already served without advancing. The real red flag
   is the stage key stuck on the **first** stage while the instance id keeps changing — that means every call
   is starting a new journey, i.e. a session id problem.

### How long a journey stays alive

A journey's server-side progress has an **idle expiry**, configured by the Admoai ad operator **per journey
definition** — not per campaign, and not by your app. It defaults to **24 hours** and can be set to anything
from minutes to days.

Two things follow, and the second surprises people:

- **The clock runs from the last activity, not from the start.** Every serve refreshes it, so an active journey
  does not expire mid-use.
- **After the idle window the journey is gone — even if your `sessionId` never changed.** The next request
  starts a **new** journey at stage 1 with a new `journeyInstanceId`. An unchanged `sessionId` is not enough to
  keep a journey alive.

Pick the window to match how long your activity realistically pauses. *As an example only:* a delivery product
whose orders complete within a couple of hours has no reason to keep state for a day. Agree the value with your
Admoai contact — there is no universally correct number.

### Why a journey can stop serving

**Frequency capping** decides whether a **new** journey may start. It is set per deal by Admoai ad-ops, as
"X times per Y period". There is **no default — if it is not configured, no cap applies.** Two properties
matter to you:

- It **never interrupts a journey already in progress.** A cap filling up mid-journey cannot cut the user off.
- It is scoped per **user + deal**, so it only applies when you send a **user id**. Without one, journey
  frequency capping cannot apply.

**Edge cases — uncommon, but they explain a journey that stops mid-session.** An active journey can end early
if the deal's **budget** runs out, its **pacing** limit is reached, an **event cap** is hit, or it falls outside
its **parting** window (the times of day and days of week the campaign is allowed to serve). Add the idle expiry
above, a **mandatory stage** with nothing servable on the requested placement, and an explicit **opt-out**, and
you have the full list.

Your app's response is identical in every case: collapse the slot and carry on. The distinction only matters
when someone asks ad-ops why delivery stopped.

### How your integration shows up in reporting

Journey reporting is computed from the events your app fires and the session boundaries you chose, so these
numbers are only as good as the integration. What a publisher and an advertiser will be looking at:

| Metric | What it is | What your app affects |
|---|---|---|
| **Journeys started** | How many journeys began | Your session boundaries. A `sessionId` per screen inflates this; one per login collapses many activities into one. |
| **Completions** | Journeys that reached the finish | Firing the completion beacon on `custom_event` deals. Ad-ops chooses which stages must be served for a journey to count as finished — any combination — and that is reconciled against billing. |
| **Avg duration** | Average time between a journey's first and last event | Whether the journey actually progresses. A restarting journey reports many short ones instead of one real one. |
| **Avg attention time** | Estimated time the ad was on screen: average duration × an attention percentage set on the **journey definition** | Same as duration. This is **estimated from configuration, not measured viewability** — it is not Open Measurement and never affects billing. |
| **CTR** | Clicks ÷ impressions, counted per event | Firing impressions and clicks. |
| **Journey CTR** | Journeys clicked at least once ÷ journeys started | Each journey counts **once** however many times it was clicked, and completion is irrelevant. It reads **higher** than CTR because a journey spans several placements — that is expected, not a bug. |

### Before you ship

**Get these from your Admoai contact.** Guessing any of them produces an integration that looks fine and
reports wrongly:

| What | Why you need it |
|---|---|
| Placement keys owned by the journey | Which of your surfaces participate |
| The billable app action | Which real user action fires completion |
| Completion mode (`custom_event` or `final_stage`) | Whether you fire anything at all |
| Idle expiry for the definition | How long a paused activity survives |
| Video delivery mode (JSON or VAST) | Who owns the video beacons |
| Whether a user id is expected | Frequency capping needs one |

**Then check your own integration:**

- [ ] `apiVersion = "2025-11-01"` is set.
- [ ] One `sessionId` per **activity** (see [What a session actually is](#what-a-session-actually-is)), not per screen and not per login.
- [ ] `journeyInstanceId()` is constant across one activity; `journeyStageNodeId()` never repeats.
- [ ] Completion key is read from `creative.tracking.completions`, never hard-coded.
- [ ] Completion fires **once**, on the agreed action — not on render.
- [ ] Normal impression still fires on journey serves.
- [ ] A journey no-ad collapses the slot; no substitute ad, no retry loop.
- [ ] Consent toggle sends an explicit `OPT_IN` to re-enable, not an omitted field.
- [ ] Nothing fires automatically; VAST beacons left to the player.
- [ ] UI renders from `contents` / `template`, never from journey metadata.

### Glossary

For product and ops readers.

| Term | Meaning |
|---|---|
| **Journey** | One advertiser's multi-screen experience across a single user activity. |
| **Journey definition** | The reusable template: ordered stages, and the idle-expiry setting. |
| **Journey deal** | A campaign bought against a definition: pricing, budget, caps, flight dates. |
| **Instance** (`journeyInstanceId`) | One concrete run of a deal for one session. The unit reporting and billing reconcile on. |
| **Stage** | One ordered step of a journey. May own several surfaces. |
| **Stage node** | One placement + template within a stage. Serves at most once per instance. |
| **Takeover protection** | Suppression of competing ads on placements a journey owns. |
| **CPT** | Cost per trip — the advertiser pays once per journey, not per impression. |
| **Completion** | The moment the journey is considered fulfilled; what CPT bills on. |
| **Parting** | The times of day / days of week a campaign may serve. |
| **Pacing** | Spreading delivery over the flight instead of spending at once. |

### Questions publishers ask

**We do not implement `sessionId` at all. Can we still request ads?**
Yes. Everything works exactly as before — only Journey Ads are ineligible. Journeys never activate, ordinary
ads keep serving. It is a valid, safe default.

**Is `apiVersion` only about Journey Ads?**
No. `2025-11-01` also gates video ads, the format filter, mid-flight campaign changes and Open Measurement
support. Journey Ads are one of several reasons to set it — set it unless you have a specific reason not to.

**Two users share a device. Same `sessionId`?**
No. A session is one activity by one user. On account switch, rotate it.

**The app was killed mid-activity. Reuse the id or rotate?**
Reuse it if the activity is still the same one — that is the whole point of it being yours to persist. Rotate
only when the activity itself ends.

**Our `sessionId` never changed, but the journey restarted at stage 1. Why?**
Almost certainly the idle expiry — see [How long a journey stays alive](#how-long-a-journey-stays-alive).

**How do we tell the completion beacon apart from our own template custom events?**
They are separate lists. Your template's events are in `tracking.custom` and unchanged. The journey completion
beacon is the single entry in `tracking.completions`, fired with `fireCompletion`.

**We fired the completion twice. Did we double-charge the advertiser?**
No — completion is idempotent server-side. Still fire once; duplicates only clutter analytics.

**We never fire it. What happens?**
On a `custom_event` deal the journey never completes and **CPT revenue is never recorded**. Nothing errors.
This is the most expensive mistake on this page.

**The user opted out, then we stopped sending `journeyOpt`. Why no journeys?**
A stored opt-out is remembered and an omitted field does not clear it. Send an explicit `OPT_IN`.

**A journey stopped serving mid-session and we never opted out.**
See [Why a journey can stop serving](#why-a-journey-can-stop-serving).

<!-- MIRRORED SECTION END -->

---

## Audience Signals

Advertisers want to reach "business accounts that were active last week" the same way on every
publisher they buy. Audience Signals make that possible: Admoai defines **eight Standard audience
keys**, with a fixed set of values each, and your request sends the ones that describe the current
user. An advertiser targets those keys in the Ad Manager once, and the campaign works across
publishers.

**You compute the values; the SDK never infers or calculates them.** It does not read your user
database, count activity or work out an age bracket. You decide from your own first-party facts which
bucket applies, and the SDK puts that value on the wire as a custom target. Everything here is
optional: a request that calls none of these helpers is byte-for-byte what earlier SDK versions sent.

> **Everything in this section needs Audience Signals enabled for your workspace.** On a workspace
> without it, the Decision Engine refuses the **whole request**, so it serves zero ads, not just
> fewer: a Standard key or `publisher_segments` gets HTTP 422 with error code `10028`, and a device
> `carrier` or `category` gets HTTP 400 with error code `10009`. Ask your Admoai contact to enable it
> before you ship any of the helpers or `systemDefault(context)`. See
> [Reading the error code](#reading-the-error-code).

### The Standard keys

Seven of the keys have a typed helper with an enum, so a typo does not compile. Each enum constant
carries the exact, case-sensitive string sent on the wire (`wireValue`).

| Key | Setter | Enum | Values (wire string → Kotlin constant) |
|---|---|---|---|
| `age_group` | `setAgeGroup(...)` | `AgeGroup` | `under_18` → `UNDER_18`, `18_24` → `AGE_18_24`, `25_34` → `AGE_25_34`, `35_44` → `AGE_35_44`, `45_54` → `AGE_45_54`, `55_64` → `AGE_55_64`, `65_plus` → `AGE_65_PLUS` |
| `gender` | `setGender(...)` | `Gender` | `female` → `FEMALE`, `male` → `MALE`, `other` → `OTHER`, `prefer_not_to_say` → `PREFER_NOT_TO_SAY` |
| `account_type` | `setAccountType(...)` | `AccountType` | `personal` → `PERSONAL`, `business` → `BUSINESS`, `family` → `FAMILY`, `student` → `STUDENT`, `other` → `OTHER` |
| `subscription_status` | `setSubscriptionStatus(...)` | `SubscriptionStatus` | `none` → `NONE`, `trial` → `TRIAL`, `active` → `ACTIVE`, `paused` → `PAUSED`, `expired` → `EXPIRED` |
| `account_tenure` | `setAccountTenure(...)` | `AccountTenure` | `0_30d` → `DAYS_0_30`, `31_90d` → `DAYS_31_90`, `91_365d` → `DAYS_91_365`, `366d_plus` → `DAYS_366_PLUS` |
| `activity_frequency_30d` | `setActivityFrequency30d(...)` | `ActivityFrequency30d` | `0` → `ZERO`, `1_2` → `TIMES_1_2`, `3_9` → `TIMES_3_9`, `10_plus` → `TIMES_10_PLUS` |
| `last_activity_recency` | `setLastActivityRecency(...)` | `LastActivityRecency` | `never` → `NEVER`, `0_7d` → `DAYS_0_7`, `8_30d` → `DAYS_8_30`, `31_90d` → `DAYS_31_90`, `91d_plus` → `DAYS_91_PLUS` |

The eighth key, `publisher_segments`, is your own list of segment codes; see
[Publisher segments](#publisher-segments).

#### What each value means

Every publisher computes the buckets the same way, so an advertiser's audience means the same thing
on every app it buys. **Send a value only when you know the fact.** When you do not, call the setter
with `null` (or never call it): a missing key is valid and matches no rule that needs it. Never fill
the gap with `NONE`, `ZERO`, `NEVER`, `OTHER` or `PREFER_NOT_TO_SAY`; each of those states a known fact.

| Key | What it measures | Values that need care |
|---|---|---|
| `age_group` | The user's age in **completed years** at the time of the request. `under_18` is below 18, each numbered bucket includes both end ages (`25_34` is 25 to 34), `65_plus` starts at 65. | Unknown age: leave it out. |
| `gender` | The gender the user stated in their profile. Never inferred. | `prefer_not_to_say` is a choice the user recorded, never a default for a missing answer. `other` is a stated gender other than female or male. An app that already sends `gender` as a raw custom target (`addCustomTarget(key = "gender", value = ...)`) may keep sending `non-binary`, `non_binary` or `nonbinary`: the engine reads these three spellings as `other` (targeting and reporting). The enum offers only the four values. |
| `account_type` | The account or profile the request is made for: the one selected now, not every membership the user has. | `other` is a known type outside the four named ones, not "unknown". |
| `subscription_status` | The state of the one subscription or pass relevant to this request. | `none` means known to have no current or previous relevant subscription. With no single relevant subscription, leave it out or use a segment. |
| `account_tenure` | The age of the user's **account**, from its creation: not the age of the app installation. | Days are explained below. |
| `activity_frequency_30d` | How many activities the user **completed** in the last 30 days, that is 30 × 24 hours up to the request. An activity is one completed use of your service: a ride, a parking session, a ticket, a rental. Booked, cancelled or failed ones do not count. | `0` (`ZERO`) means known to have completed none in the window. |
| `last_activity_recency` | Days since the user's latest **completed** activity. | `never` means known to have never completed one. |

**Days** (`account_tenure`, `last_activity_recency`) are completed 24-hour periods between two UTC
instants: `floor(seconds / 86400)`. Day 0 starts at the moment the account was created or the activity
was completed, so `0_7d` is days 0 to 7. A negative or unavailable duration is unknown: leave the key
out rather than sending day 0.

The enums live in `com.admoai.sdk.model.request.audience`. One value deserves a warning:
`setActivityFrequency30d(ActivityFrequency30d.ZERO)` sends `"0"` — a **string**, never the number `0`. The
key names are also available as constants in `AudienceKeys` (for example
`AudienceKeys.AGE_GROUP`).

```kotlin
val request = sdk.createRequestBuilder()
    .addPlacement(key = "home")
    .setAgeGroup(AgeGroup.AGE_25_34)
    .setActivityFrequency30d(ActivityFrequency30d.ZERO)
    .build()
```

`targeting.custom` in the request body:

```json
[
  {"key": "age_group", "value": "25_34"},
  {"key": "activity_frequency_30d", "value": "0"}
]
```

### Publisher segments

Segments are your own groupings ("vip", "commuter"), named by you and registered in the Ad Manager.

**Set** them with one call; a later call replaces the earlier list:

```kotlin
val request = sdk.createRequestBuilder()
    .addPlacement(key = "home")
    .setPublisherSegments(listOf("vip", "commuter", "vip"))
    .build()
```

`targeting.custom` in the request body (duplicates removed, order kept):

```json
[
  {"key": "publisher_segments", "value": ["vip", "commuter"]}
]
```

**Clear** them with `setPublisherSegments(null)` or `setPublisherSegments(emptyList())`: the entry is
removed and nothing else changes. The SDK never sends an empty array.

**Reset** the builder with `clearCustomTargeting()` (removes segments together with every other
custom key, Standard ones included), `clearTargeting()` or `clearAll()`. After any of them the
request carries no `publisher_segments` until you set them again.

The rules:

- **Always a list on the wire**, even for one code.
- **Every code must match `^[a-zA-Z0-9_]+$`.** If any code does not, the whole call throws
  `IllegalArgumentException` and the builder is left unchanged. The SDK does not trim whitespace or
  change case to "repair" a code, and the error names the position of the bad code, not its value.
- **A code is at most 32 characters.** The Ad Manager refuses to register a longer one, so a longer
  code can never match an Ad. The SDK does not check the length; keep your codes within it.
- **At most 20 segments per request.** The Decision Engine refuses a request with more than 20
  `publisher_segments` codes (HTTP 422, error code `10076`), so no ad is served for it. The SDK does not trim the list
  for you: send the 20 that matter most.
- **Register codes in the Ad Manager first.** The SDK does not check whether a code is registered or
  archived; the engine decides. An archived code can still be sent by an app that is already
  installed, and a code the workspace has not registered is rejected by the engine (HTTP 422, error
  code `10029`).
- **Use the helper, not a raw custom target.** `setPublisherSegments` removes duplicates and never
  sends an empty list, and it rejects a malformed code before anything is sent. A list built by hand
  with `addCustomTarget` is sent as given: a repeated code is refused (HTTP 422, error code `10073`),
  a malformed one such as `airport-commuter` is refused (HTTP 422, error code `10029`), and an empty
  list matches no Ad.

### Removing a value, and mixing with your own custom keys

Passing `null` to a typed helper (`setAgeGroup(null)`) removes that key and nothing else. Typed
helpers and `addCustomTarget` share one key space, so for the same key **the last write wins**. Your
existing custom keys keep working next to the Standard ones, unchanged. The SDK does no alias
conversion: if your old rule used `25-34`, it keeps sending `25-34`; it is not turned into `25_34`.

`setCustomTargets(list)` replaces the **whole** custom list, and the Standard keys and
`publisher_segments` live in that list. Call the typed helpers after it, or add your own keys with
`addCustomTarget`: a `setCustomTargets` call after `setAgeGroup` drops the age group.

### Reading the error code

When the engine refuses a request, the flow throws, and the engine's error code is on the exception:

- **HTTP 422** (a key or value it does not accept, for example `10028`, `10029`, `10073`, `10076`):
  `AdMoaiValidationException`, with the codes in `e.errors`.
- **Any other 4xx** (for example the 400 `10009` for a device carrier or category on a workspace
  without Audience Signals): `AdMoaiNetworkException`, with `e.statusCode` and the codes in `e.errors`.

```kotlin
sdk.requestAds(request)
    .catch { e ->
        val codes = when (e) {
            is AdMoaiValidationException -> e.errors.map { it.code }   // 422
            is AdMoaiNetworkException -> e.errors.map { it.code }      // 400 and other 4xx
            else -> emptyList()
        }
        log("ad request refused: $codes ${e.message}")                // the message carries them too
    }
    .collect { response -> /* render */ }
```

`errors` is empty when the response had no readable body, and on a 5xx.

### API version

Audience **reporting dimensions** require `apiVersion = "2025-11-01"`:

```kotlin
val config = SDKConfig(
    baseUrl = "https://api.admoai.com",
    apiVersion = "2025-11-01"
)
Admoai.initialize(sdkConfig = config)
```

On older versions the keys still target, but they are not reported as audience dimensions.

### Device carrier and category

Two more signals live on the device object rather than in targeting. Both are optional, and their
absence is normal.

- **Carrier** is the operator of the device's *default data subscription*. It is **not** proof of
  the network in use: a phone on Wi-Fi can still report its mobile operator.
- **Category** is `PHONE`, `TABLET` or `OTHER`. A device is a tablet when the shortest side of its
  full display is at least 600 dp; rotation and split-screen do not change that. Known TV, watch,
  car or desktop hardware is `OTHER`.

No carrier is sent when there is no SIM, no default data subscription or no telephony. No category is
sent when the display cannot be read. Placeholder operator names such as `--`, `unknown` or `wifi`
are dropped.

**Collection is opt-in.** By default the SDK sends neither field; only `systemDefault(context)`
turns automatic collection on:

```kotlin
sdk.setDeviceConfig(DeviceConfig.systemDefault(context))
```

`systemDefault(context)` keeps only the application context, reads both values **fresh for every
request** (so a SIM or display change is picked up), and needs no permission. The context-free
`DeviceConfig.systemDefault()` keeps working and sends neither value. From Java, the overload with a
context is `DeviceConfig.systemDefaultWithSignals(context)`, and `systemDefault()`,
`systemDefault("id")` and `systemDefault(null)` keep their 1.8.x meaning. To set them yourself, which
wins over the collected values:

```kotlin
sdk.setDeviceConfig(
    DeviceConfig.systemDefault(context).copy(carrier = "Movistar", category = DeviceCategory.TABLET)
)
// or: DeviceConfig(carrier = "Movistar", category = DeviceCategory.TABLET)
```

A value you set always wins, even when it cleans to nothing: a carrier set to `" wifi "` sends no
carrier at all, never the collected one.

What each setup puts in the request's `device` object (other device fields left out):

| Setup | `device` carries |
|---|---|
| Nothing set, or `DeviceConfig.systemDefault()` (default) | no `carrier`, no `category` |
| `DeviceConfig.systemDefault(context)` on a phone with a SIM | `{"carrier": "Movistar", "category": "phone"}` |
| `DeviceConfig.systemDefault(context)` on a Wi-Fi-only tablet | `{"category": "tablet"}` |
| `DeviceConfig(carrier = "Movistar", category = DeviceCategory.TABLET)` | `{"carrier": "Movistar", "category": "tablet"}` |
| `systemDefault(context)` when the display cannot be read | no `category` (a category you set is still sent) |

A missing `carrier` or `category` is normal: do not substitute a placeholder.

`disableDeviceCollection()` on a request drops the whole device object, carrier and category
included. After `sdk.clearDeviceConfig()` nothing is sent until you set a device config again.

> **Carrier and category need Audience Signals enabled for your workspace.** On a workspace without
> it, the Decision Engine refuses the whole request when it carries either field (HTTP 400, error code
> `10009`, read from `AdMoaiNetworkException.errors`), so **every** request gets zero ads, not only
> the field. Ask your Admoai contact to enable it before you ship `systemDefault(context)` or manual
> values.

Carrier and category are **reported, not targetable** in this version: an advertiser cannot target
them yet, so they never decide which ad serves.

> The iOS SDK does not collect the carrier automatically (a platform limit), so do not promise
> identical carrier coverage across platforms.

### Worked example

```kotlin
Admoai.initialize(
    baseUrl = "https://api.admoai.com",
    apiVersion = "2025-11-01"
)
val sdk = Admoai.getInstance()
sdk.setDeviceConfig(DeviceConfig.systemDefault(context))

val request = sdk.createRequestBuilder()
    .addPlacement(key = "home")
    .setAgeGroup(AgeGroup.AGE_25_34)
    .setAccountType(AccountType.BUSINESS)
    .setActivityFrequency30d(ActivityFrequency30d.ZERO)
    .setPublisherSegments(listOf("vip", "commuter"))
    .addCustomTarget(key = "loyalty_tier", value = "gold")   // your existing key, unchanged
    .build()

sdk.requestAds(request).collect { response -> /* render */ }
```

`targeting.custom` in the request body is:

```json
[
  {"key": "age_group", "value": "25_34"},
  {"key": "account_type", "value": "business"},
  {"key": "activity_frequency_30d", "value": "0"},
  {"key": "publisher_segments", "value": ["vip", "commuter"]},
  {"key": "loyalty_tier", "value": "gold"}
]
```

Values are strings, except `publisher_segments`, which is a list of strings.

### Before you ship

- [ ] Compute each bucket from your own data, using the shared definitions in
      [What each value means](#what-each-value-means), and leave a key out when you do not know it.
- [ ] Ship the helpers only once Audience Signals is enabled for your workspace; before that the
      engine refuses the keys (HTTP 422, error code `10028`).
- [ ] Register your segment codes in the Ad Manager before sending them.
- [ ] Keep segment codes to 32 characters and send at most 20 per request.
- [ ] Turn on carrier and category only on purpose (`systemDefault(context)`), and only once Audience
      Signals is enabled for your workspace.
- [ ] Update your Ads deliberately: existing Ads with custom rules are **not** satisfied by the new
      keys automatically.
- [ ] Do not plan on carrier or category targeting yet: there are no targeting controls for them.
- [ ] Set `apiVersion = "2025-11-01"` so audience reporting dimensions are recorded.

---

## Event Tracking

The SDK fires tracking beacons as HTTP GETs. Every `fire*` method is **fire-and-forget**: it returns `Unit`,
dispatches on the SDK's own scope, and never throws into your call site. A failed beacon is logged (when
logging is enabled) rather than surfaced, so do not build retry logic around a return value.

A click beacon records the click and nothing else. The tracking endpoint answers a click with a `302` to the
creative's destination, which is meant for browsers; the SDK takes that response as final and never requests
the destination. Opening it is your app's job — call `fireClick` and navigate from the creative's contents.

The SDK fires **only** what you ask it to — nothing is ever fired automatically.

### Available Methods

```kotlin
// Impressions (fired when the ad is displayed)
sdk.fireImpression(trackingInfo, key = "default")

// Clicks (fired on user tap)
sdk.fireClick(trackingInfo, key = "default")

// Video events (JSON delivery only)
sdk.fireVideoEvent(trackingInfo, key = "start")

// Custom events
sdk.fireCustomEvent(trackingInfo, key = "companionOpened")

// Carousel slides (see Carousel): the first slide shown, every move, every tap that opens
sdk.trackSlideView(slide)
sdk.trackSlideChange(slide, SlideChange.USER)        // SlideChange.AUTOMATIC when your timer moved it
sdk.trackSlideClick(slide, creative)

// Journey completion — custom_event campaigns only, see Journey Ads
sdk.fireCompletion(trackingInfo, key = "journey_complete")

// Any URL the engine handed you, fired as returned, plus the SDK's own timing values
sdk.fireTracking(url)
```

### Tracking Keys

Each tracking type supports multiple keys. Use `"default"` for standard events, or a custom key defined in your
campaign configuration. A key that is not present in the list is a no-op with a warning, never a crash.

Tracking URLs are **opaque**: identity is carried inside an encrypted token. Fire them exactly as received —
never parse, rebuild, or append to them. The SDK adds optional timing values of its own to Admoai tracking events;
you do not need to do anything.

### Third-party Event Trackers (automatic)

#### Why this exists commercially

Advertisers often buy through an agency, and the agency counts impressions and clicks on **its own ad
server** (Google CM360 and similar) before it will activate or renew a campaign. Their trafficking sheet
supplies fixed measurement URLs — "GET this URL of mine every time the ad is shown". Without a safe way to
fire those URLs, campaigns stall at activation. This feature closes that gap, and **it asks nothing of your
integration**: if your app already calls `fireImpression`/`fireClick` at the right moments, agency
measurement works the day the campaign is configured.

#### What the SDK does — and never does

- It **does** fire each matching third-party URL automatically when you call
  `fireImpression(trackingInfo)` or `fireClick(trackingInfo, key)`. Your call sites do not change.
- It **never** fires anything on its own — no view-lifecycle hooks, no visibility detection. You still
  decide when an impression or click happened, exactly as before.
- It **never** lets a third-party tracker affect your app: dispatch is fire-and-forget on a separate,
  dedicated HTTP client, so a slow or dead agency server cannot delay rendering, the Admoai beacon, or the
  other trackers.

#### What arrives in the response

Under `X-Decision-Version: 2025-11-01`, a creative that carries trackers gains one extra, read-only list.
There are exactly three shapes:

```jsonc
"tracking": {
  "impressions": [...], "clicks": [...],            // canonical — unchanged
  "thirdPartyTrackers": [                            // absent when the campaign has none
    { "trackerId": "tpt_…", "eventType": "impression", "url": "https://…" },
    { "trackerId": "tpt_…", "eventType": "click", "matchType": "any", "url": "https://…" },
    { "trackerId": "tpt_…", "eventType": "click", "matchType": "specific",
      "eventKey": "cta_tap", "url": "https://…" }
  ]
}
```

You can read `creative.tracking.thirdPartyTrackers` (e.g. to display in a debug screen), but you never fire
these yourself — the helpers own dispatch.

#### When exactly a tracker fires — and why

| Your call | What fires alongside the canonical beacon |
|---|---|
| `fireImpression(trackingInfo)` | every `eventType: "impression"` tracker |
| `fireClick(trackingInfo, key = "anyValidKey")` | every `matchType: "any"` click tracker |
| `fireClick(trackingInfo, key = "cta_tap")` | the above **plus** every `matchType: "specific"` tracker whose `eventKey == "cta_tap"` |
| A key with **no canonical URL** | **nothing** — canonical or third-party |

The "specific" shape exists because an operator can tie a tracker to one named click event (say, the CTA
button) instead of every tap on the card — the agency then counts CTA engagement, not card touches.

Worked example — same code you already have:

```kotlin
// Ad displayed:
admoai.fireImpression(creative.tracking)
// → 1 Admoai impression beacon + 1 GET per impression tracker

// User taps the CTA (a click event your template names "cta_tap"):
admoai.fireClick(creative.tracking, key = "cta_tap")
// → 1 Admoai click beacon + every any-click tracker + the cta_tap-specific trackers
```

#### The guarantees behind the counts

Agencies reconcile their numbers against Admoai reporting, so dispatch is deliberately strict:

- **One attempt per matching unique URL per invocation.** No retries, no queuing, no re-fire on app
  lifecycle. Calling `fireImpression` twice fires everything twice — by design, the SDK never
  second-guesses your event reporting.
- **Third-party can never out-count Admoai**: trackers fire only when the canonical beacon for that key
  fires.
- **The URL goes out byte-identical** to what the operator stored. A URL the platform cannot represent
  verbatim (e.g. a raw `%%MACRO%%` placeholder) is discarded rather than fired mutated — a corrupted URL
  would silently skew the agency's counts.
- **Credential isolation**: a plain GET on a dedicated client with its own engine — no Admoai headers, no
  cookies stored or sent, redirects never followed, no caching. The agency sees an anonymous hit, never
  your users' or Admoai's identity.
- **Privacy**: tracker URLs never appear in SDK logs (outcomes log the `trackerId` only).

#### What can you configure? Nothing — by design

There is no opt-in, no opt-out, and no per-tracker setting on the SDK side. Which trackers exist, on which
events, is entirely a campaign-configuration decision made in the Ad Manager by the people trafficking the
campaign — the SDK is a faithful dispatcher. Older SDK versions simply ignore the field, so upgrading is
the only integration step that exists.

#### "Why didn't my tracker fire?"

1. **Wrong API version** — the field is only served under `X-Decision-Version: 2025-11-01`.
2. **The key had no canonical URL** — an unknown key is a safe no-op for everything.
3. **A `specific` tracker on a different key** — it only fires when the reported key equals its `eventKey`.
4. **The URL is not a plain, final HTTPS URL** — macro placeholders and malformed URLs are discarded
   (check the campaign configuration).
5. **VAST-delivered video** — the engine never serves third-party trackers with VAST creatives; the player
   owns those beacons.

---

## Sponsored Pin Locations

An advertiser buys a **format**, not a template: a Sponsored Pin Location campaign promotes real
places — their shops, branches, pickup points — as pins on your map.

Those places are **Advertiser Locations**: an inventory the advertiser maintains in the Ad
Manager, each with a name, coordinates, an optional address and an optional destination URL. They
group them into **Location Sets** ("all airport counters", "stores open past 10pm") and attach a
selection to a campaign as its **Distance Targeting**.

Two halves make it work, and they belong to different people:

- the **advertiser** says *which places* — their Locations, in the Ad Manager;
- **you** say *where to look and how far* — the distance search, on the request.

That is why the Ad Manager has no radius or bounds control anywhere. The campaign cannot know
where your user is looking; only your request does.

### Why your integration matters commercially

A Sponsored Pin campaign is bought on the promise that a real person saw a real shop near them.
Three parts of that promise live in your code and nowhere else:

- **Whether a pin is on screen.** We cannot see your map. If you report a view for every pin you
  drew, the advertiser pays attention to numbers that describe nothing.
- **Which pin the user chose.** Attribution is per location, so "someone clicked" is worth far
  less than "someone clicked *Providencia*".
- **Whether an action was a look or a decision.** A tap that opens a card is free. A click that
  opens the shop is billable. Confusing them bills the advertiser for curiosity.

Get those three right and the campaign reports honestly. Get them wrong and the numbers are
confidently false, which is worse than missing.

### What the SDK does, and never does

| The SDK does | The SDK never does |
|---|---|
| Send your distance search and validate it before the network call | Render a map, a pin, a cluster or a card |
| Give you typed, tolerant access to the places that came back | Decide whether a pin is visible |
| Fire the beacon you ask it to, exactly once per call | Fire anything because a response was parsed |
| Resolve nothing about the destination — the server already did | Re-derive a pin's click URL from the creative |

**Rendering is yours.** Deliberately: you know your map, your clustering, your sheets and your
scroll position, and we do not. The whole measurement contract rests on that honesty.

### Before anything else: the API version

```kotlin
Admoai.initialize(
    SDKConfig(
        baseUrl = "https://api.admoai.com",
        apiVersion = "2025-11-01"   // REQUIRED — see below
    )
)
val sdk = Admoai.getInstance()
```

**On `2025-01-01`, no pins come back at all.** The decision API is versioned by header, and
`2025-01-01` has no concept of Matched Points: the response is a perfectly ordinary, perfectly
empty-of-pins ad — no error, no warning. If `matchedPoints` is always empty, check this first. A
request with no `apiVersion` gets the engine's default version, `2025-11-01` from 4 January 2027
(see [API version](#api-version)).

### Asking for pins

Two overloads of the same method, one per shape. A call naming both a radius and a rectangle, or neither, does not compile.

**A radius**, when you have a point and a sensible distance — a user's location, a searched
address:

```kotlin
val request = sdk.createRequestBuilder()
    .addPlacement(key = "map")
    .setDistanceTargeting(
        latitude = viewer.latitude,
        longitude = viewer.longitude,
        radiusMeters = 8000.0        // metres
    )
    .build()
```

**Bounds**, when the user is looking at a region — the natural call for a map that pans and
zooms, because it matches what is actually on screen:

```kotlin
val visible = googleMap.projection.visibleRegion.latLngBounds
val request = sdk.createRequestBuilder()
    .addPlacement(key = "map")
    .setDistanceTargeting(
        latitude = googleMap.cameraPosition.target.latitude,
        longitude = googleMap.cameraPosition.target.longitude,
        bounds = DistanceBounds(
            north = visible.northeast.latitude, south = visible.southwest.latitude,
            east  = visible.northeast.longitude, west = visible.southwest.longitude
        )
    )
    .build()
```

The origin stays required for a bounds search. "Nearest first" needs somewhere to measure from,
and the centre of the viewport is not necessarily where the user is.

**`limit`** is optional and **narrows** the campaign's own cap — it can never widen it. The
advertiser sets a maximum (20 by default); your limit asks for no more than N of those. Omit it to
take as many as the campaign allows:

```kotlin
.setDistanceTargeting(latitude = lat, longitude = lng, radiusMeters = 5000.0, limit = 10)
```

`clearDistanceTargeting()` removes the search and leaves every other targeting axis alone.

**A Sponsored Pin campaign does not serve without a distance search — at all.** Not "serves with
no pins": the response carries no ad. A publisher who asked no spatial question has no map, and
rendering the creative with an empty pin list would bill for something nobody can act on, so the
campaign is dropped from the auction. The practical consequence: only request the Sponsored Pin
placement from a surface that can send a search. Asking for it from a screen with no map looks
exactly like a fill problem and is not one.

### What the SDK checks, and what the server decides

Checked locally, before any network call, because they are mistakes no round trip should be spent
on — each throws `IllegalArgumentException`:

- latitude in [-90, 90], longitude in [-180, 180];
- a radius greater than zero;
- bounds with north above south and west below east (a rectangle crossing the antimeridian is
  refused in this version);
- a limit greater than zero.

**Not** checked locally, on purpose:

- **The radius and diagonal ceilings** (50 km and 100 km today). They are server policy. An SDK
  that hard-codes them ships a client that refuses what a newer engine would accept, and every
  publisher would need an app release to benefit from a raised limit. The server's error is the
  authority.
- **Whether any pins will match.** That is the question the request exists to ask.

### `distance` is not `setLocationTargets`

The one thing every integrator asks. They look alike on the wire and are completely different
questions:

| | what it answers | what it affects |
|---|---|---|
| `setLocationTargets` | where is the **viewer**? | whether a campaign is eligible to serve at all |
| `distance` | where am **I looking**, and how far? | which of an eligible campaign's places come back |

They compose, and neither implies the other. A Sponsored Pin request often sends both: one says
the user is in Santiago, the other says show me what is within 8 km of this corner.

### Reading the pins

```kotlin
sdk.requestAds(request).collect { response ->
    response.data.orEmpty().forEach { adData ->
        val creative = adData.creatives?.firstOrNull() ?: return@forEach

        creative.matchedPoints.forEach { point ->
            googleMap.addMarker(
                MarkerOptions()
                    .position(LatLng(point.latitude, point.longitude))
                    .title(point.name)
                    .snippet(point.address)       // may be null
            )
        }
    }
}
```

| field | type | notes |
|---|---|---|
| `id` | String | the Advertiser Location's public id — the unit of attribution |
| `name` | String | the shop's name, as the advertiser maintains it |
| `address` | String? | null when the location has none |
| `latitude`, `longitude` | Double | where to draw it |
| `distance` | Int | **metres** from the point you searched around |
| `clickUrl` | String? | where this pin goes — already resolved, see below |
| `tracking` | object? | this point's own beacons |

Points come back **nearest first**. They hang off the creative, so with several winning ads each
creative keeps its own — there is no flat list to confuse.

A creative that is not a Sponsored Pin creative returns an empty list, never an error. Code that
does not know about pins keeps working unchanged: the points ride inside `contents` as one more
entry, and every version of this SDK has tolerated entries it does not recognise.

The pin's own image, `pinImage`, is a creative-level content key: read it like any other content,
with `creative.contents.getContent("pinImage")` (see [Reading content](#reading-content)).

### The click URL is already decided

`point.clickUrl` is the answer. The server has already applied the precedence — the location's own
URL, unless the campaign deliberately overrides every pin with the creative's default.

**Do not fall back to the creative's URL when it is null.** This is the single most likely place
for a well-meaning integration to go wrong, because the creative also has a URL and it is right
there. A pin with no destination is a pin you render and do not make tappable-through. Falling
back silently defeats a campaign that points each shop at its own page, and the bug surfaces
months later as "our clicks all go to the homepage".

### The three events, and what each one costs

| call | fires when | cost |
|---|---|---|
| `fireImpression(creative.tracking)` | the creative is on screen — **once**, however many pins it shows | the campaign's **CPM** |
| `trackPointView(point)` | that specific pin became visible to the user | free |
| `trackPointTap(point)` | the user tapped that marker | free |
| `trackPointClick(point)` | the user activated that pin's destination | the campaign's **CPC** |

Three consequences worth stating plainly:

1. **A screenful of pins is one impression.** Five pins is one impression and five views. Pin views
   are in addition to the impression, never summed into it.
2. **A tap is not a click.** Opening your detail card is a tap and nothing more.
3. **`trackPointClick` replaces `fireClick` for that action.** Never both — both would count and
   charge the same click twice.

Nothing in the SDK encodes a price. The cost rides inside the signed token the server minted, so
a pricing change never needs an app release.

### Worked example 1 — a map screen, end to end

Ask, render, then report only what was genuinely seen:

```kotlin
class SponsoredPinMapFragment : Fragment(), OnMapReadyCallback {
    private val pins = mutableMapOf<String, MatchedPoint>()   // marker id -> point
    private var creative: Creative? = null
    private var reportedImpression = false

    // 1. ASK. One request per meaningful map move, not per frame.
    private fun loadPins(centre: LatLng) {
        val request = sdk.createRequestBuilder()
            .addPlacement(key = "map")
            .setDistanceTargeting(
                latitude = centre.latitude, longitude = centre.longitude, radiusMeters = 8000.0
            )
            .build()

        lifecycleScope.launch {
            sdk.requestAds(request).collect { response ->
                val served = response.data?.firstOrNull()?.creatives?.firstOrNull()
                if (served == null) {
                    clearPins()            // no ad: show no sponsored pins at all
                    return@collect
                }
                creative = served
                reportedImpression = false

                // 2. RENDER. Entirely your code — the SDK draws nothing.
                clearPins()
                served.matchedPoints.forEach { point ->
                    val marker = googleMap.addMarker(markerOptions(point))!!
                    pins[marker.id] = point
                }
            }
        }
    }

    // 3. REPORT what the user actually saw, never what you merely drew.
    private fun onMapIdle() {
        val served = creative ?: return

        // The creative's own impression: ONCE per served creative, however many pins it shows.
        if (!reportedImpression) {
            sdk.fireImpression(served.tracking)
            reportedImpression = true
        }

        // One view per pin that is genuinely on screen. Pins already reported for this
        // response send nothing, so there is no "already seen" set to keep.
        val bounds = googleMap.projection.visibleRegion.latLngBounds
        val nowVisible = pins.values
            .filter { bounds.contains(LatLng(it.latitude, it.longitude)) }

        sdk.trackPointViews(nowVisible)
    }
}
```

The three numbered comments are the whole contract. Note what is missing: nothing fires when the
response arrives, and nothing fires when a marker is added.

### Worked example 2 — a detail card, and the one expensive mistake

```kotlin
// The user taps a marker and your detail sheet slides up.
googleMap.setOnMarkerClickListener { marker ->
    val point = pins[marker.id] ?: return@setOnMarkerClickListener false

    sdk.trackPointTap(point)        // FREE. The sheet opening is not a click.
    showDetailSheet(point)
    true
}

// The user taps "Order now" inside that sheet.
fun onDetailCtaClicked(point: MatchedPoint) {
    sdk.trackPointClick(point)      // BILLABLE at the campaign's CPC.

    // Do NOT also call sdk.fireClick(...) — that would charge the click twice.
    point.clickUrl?.let { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
}
```

If your marker navigates straight to the destination with no card in between, that is a
`trackPointClick` — and a `trackPointTap` beside it if you want the interaction counted, which
remains free.

### Reporting a screenful at once

A map that draws twenty pins reports twenty views. The bulk call saves you the loop:

```kotlin
sdk.trackPointViews(nowVisiblePoints)
```

Call it on every render with whatever is on screen. **Each pin is reported once per decision
response**: re-rendering the same response — a zoom, a pan, a cluster expanding — sends nothing for
pins already reported, and only the newly visible ones fire. A new response returning the same
location is a new view and is reported again. `trackPointView` follows the same rule. The SDK
remembers the last 500 view URLs (ten full responses), forgets them on `initialize()`, and never
retries a view that failed to send. Taps and clicks are never de-duplicated: two taps are two taps.

There is deliberately no bulk tap and no bulk click. Each of those is one user gesture, so a
plural form could only report something that did not happen.

### Journey Ads

Identical. A Journey screen whose creative is a Sponsored Pin creative exposes `matchedPoints` the
same way and takes the same three calls. A returned Matched Point is not a Journey stage
impression — the stage's own impression event is, exactly as for every other screen type.

### Common mistakes

| Mistake | Consequence | Do this instead |
|---|---|---|
| `apiVersion` set to `2025-01-01` | No pins ever come back; the response looks like an ordinary ad | Set `2025-11-01` |
| Reporting a view when the response arrives | Views for pins nobody saw; the advertiser's numbers describe nothing | Report from your map's visibility signal |
| Reporting a view when a marker is added | Same, including pins inside a collapsed cluster or off screen | Check the pin is genuinely on screen |
| Re-reporting a view on every camera idle | One render inflates to dozens of views | Keep a per-render set of already-reported ids |
| `trackPointClick` when a card opens | The advertiser is charged CPC for someone who only looked | `trackPointTap` for the card, `trackPointClick` for the destination |
| `trackPointClick` **and** `fireClick` for one action | The click is counted and charged twice | Fire only `trackPointClick` |
| Firing the creative impression once per pin | A five-pin render bills five impressions instead of one | Fire it once per served creative |
| Falling back to the creative's URL when `clickUrl` is null | Silently defeats per-location destinations | Treat null as "this pin has no destination" |
| Re-deriving or rebuilding a tracking URL | Invalidates the signed token; the event is lost | Fire it verbatim |
| Hard-coding 50 km or 100 km in your app | You refuse searches a newer server would accept | Let the server answer |
| Sending a new request on every camera frame | Hammers the API and churns pins under the user | One request per settled map move |
| Treating an empty `matchedPoints` as an error | Normal: no campaign matched that search | Render no sponsored pins |
| Requesting the placement without a distance search | **No ad at all**, which reads as a fill problem | Only request it where you can send a search |
| Using `distance` to decide whether the user is in a region | Wrong tool; it does not gate eligibility | Use `setLocationTargets` |

### Two self-checks that catch most integration bugs

**1. Your view count should exceed your impression count, and never equal it by accident.**

```kotlin
// Self-check 1 — log what you are about to report.
Log.d("SPL", "impression: 1, views: ${nowVisible.size}, pins drawn: ${creative.matchedPoints.size}")
```

One served creative showing five visible pins should print one impression and five views. If
impressions and views are always equal, you are reporting one view per creative rather than per
pin. If views equal the number of pins *drawn* rather than *seen*, your visibility check is not
doing anything.

**2. Open a card, close it, and check nothing was charged.**

Tap a marker, let the card open, close it without touching the CTA. Exactly one `pin_tap` should
have been reported and zero clicks. If a click appears, `trackPointClick` is wired to the card
instead of the destination — the one mistake in this API that costs the advertiser money.

### How your integration shows up in reporting

The advertiser sees, per location: pin views, pin taps, clicks, and the rates between them. A
location they attached but that never matched shows a row of zeros with a dash for its rates —
deliberately, because "never seen" and "seen and ignored" are different facts and only one of them
is a reason to drop a shop.

A location the campaign later stops targeting keeps its history and is labelled as no longer
targeted. Dropping a shop does not erase what it earned.

### Before you ship

- `apiVersion` is `2025-11-01`.
- Your distance search is sent on the placement the campaign is booked against.
- Pins render from `matchedPoints`, and the screen renders nothing sponsored when it is empty.
- A view is reported from real visibility, once per pin per render.
- The creative impression is fired once per served creative.
- Tap and click are wired to different gestures, and the click is not doubled with `fireClick`.
- `clickUrl` is used verbatim, and a null one is handled.
- A no-ad response leaves no sponsored pins on the map.

### Glossary

| term | meaning |
|---|---|
| **Advertiser Location** | One real place in the advertiser's inventory. The unit of attribution. |
| **Location Set** | A named group of Advertiser Locations, attached to campaigns as a unit. |
| **Distance Targeting** | The campaign's attached selection of Locations and Sets. Set by the advertiser, not by you. |
| **Matched Point** | One Advertiser Location that answered *your* distance search, with its distance and beacons. |
| **Max matched points** | The campaign's own cap on how many points it will return. Your `limit` narrows it. |
| **pin view** | One Advertiser Location seen by the user inside one served creative. Free. |
| **pin tap** | The user tapped that marker. Free. |
| **click** | The user activated the destination. Billable, attributed to that location. |

### Questions publishers ask

**Do I have to use a map?** No. Pins are places with coordinates, a name and a distance; a sorted
list of nearby shops is a perfectly good rendering. The measurement rules do not change — a row
the user scrolled past is a view, a row they never reached is not.

**How often should I request?** When the map settles, not while it moves. Each request is a fresh
decision; churning them changes the pins under the user and spends quota for nothing.

**What if the user denies location permission?** Send the centre of whatever region you are
showing. The search is about where you are looking, not where the user is — only `setLocationTargets`
carries that claim.

**Can I filter or re-sort the points?** Render fewer if you must, and report views only for the
ones you actually showed. Do not re-sort by your own idea of relevance and call the result
"nearest"; `distance` is there if you want to show it.

**Why is `matchedPoints` empty when I can see the campaign is live?** In order of likelihood:
`apiVersion` is not `2025-11-01`; the search is centred somewhere the advertiser has no locations;
the radius is too small; or the placement you asked for is not the one the campaign is booked
against.

**And why did I get no ad at all?** If you sent no distance search, that is the expected answer
rather than a fill problem — see above. Otherwise it is an ordinary no-fill: no campaign was
eligible for that placement.

**Does any of this fan out third-party trackers?** No. Third-party trackers stay at the creative
level and are not duplicated per pin.

## Admoai standard formats

Admoai defines eight standard ad formats. Each has a fixed set of content keys and a fixed set of
tracking events. The decision response tells your app what to show; your app draws it and reports
what the user did. **The SDK draws none of them**: it decodes the response and gives you the
tracking helpers.

| Format | Format key | What it is | Section |
|---|---|---|---|
| Native Display | `card` | One image with optional text and one destination. | [Native Display](#native-display) |
| Carousel | `carousel` | Two to ten slides, each with its own destination. | [Carousel](#carousel) |
| Tap-to-expand | `expandable_banner` | A small teaser that expands into a larger view. | [Tap-to-expand](#tap-to-expand) |
| Branded Assets | `branded_assets` | A transparent branded image, for example a vehicle marker on a map. | [Branded Assets](#branded-assets) |
| Standard Video | `standard_video` | A video with a poster image and playback tracking. | [Standard Video](#standard-video) |
| Sponsored Pin Locations | `sponsored_pin_location` | An advertiser's real places, shown as pins on your map. | [Sponsored Pin Locations](#sponsored-pin-locations) |
| Lead Generation | `lead_generation` | A creative whose tap opens a form hosted by Admoai, inline or full screen. | [Lead Generation forms](#lead-generation-forms) |
| Save to Wallet | `save_to_wallet` | A native creative whose tap leads to a pass the viewer can keep in their phone's wallet. Served only after your app declares it. | [Save to Wallet](#save-to-wallet) |

An operator can also create a template **based on** a standard and add fields of their own. See
[Templates based on a standard](#templates-based-on-a-standard).

### What you need

- **SDK 1.8.0 or newer.** Older versions decode the response but do not expose the format metadata
  or the Carousel slides, and have no slide, expand, close or asset-tap helpers.
- **`apiVersion = "2025-11-01"` in `SDKConfig`**, as in [Quick Start](#1-initialize-the-sdk). The SDK
  sends the version header only when `apiVersion` is set. Without it the engine answers with
  its default version, `2025-11-01` from 4 January 2027 (see [API version](#api-version)). On
  `2025-01-01` the engine skips standard-format campaigns (warning `10025`, so the placement returns
  no ad from them) and serves a template based on a standard without its format metadata.
- **The `text` and `open` helpers from [Reading content](#reading-content)**, used by every example
  below.

### Detecting the format

Every creative served as a standard format has these properties on `creative.metadata`
(`CreativeMetadata`). All are nullable.

| Property | Meaning |
|---|---|
| `effectiveStandardFormatKey` | The standard the creative follows: one of the format keys above. |
| `effectiveStandardFormatVersion` | The version of that standard, a whole number starting at 1. A published version never changes. |
| `templateSource` | `admoai_standard` (the standard itself) or `based_on_standard` (an operator's template built on it). |
| `assetContext` | Branded Assets only: what the asset is for, today `vehicle_marker`. |

Choose the renderer from the format key, and always have an `else`:

```kotlin
when (creative.metadata?.effectiveStandardFormatKey) {
    "card" -> renderNativeDisplay(creative)
    "carousel" -> renderCarousel(creative)
    "expandable_banner" -> renderTapToExpand(creative)
    "branded_assets" -> renderBrandedAsset(creative)
    "standard_video" -> renderStandardVideo(creative)
    "sponsored_pin_location" -> renderPins(creative)
    "lead_generation" -> renderLeadGeneration(creative)   // see Lead Generation forms
    "save_to_wallet" -> renderSaveToWallet(creative)      // see Save to Wallet
    else -> renderExistingWay(creative)   // absent, or a value this app does not know
}
```

The properties are `null` on ads that do not use a standard format, so your existing rendering does
not change. For a template based on a standard, the key and version are the standard's, not the
operator's template's: a derived Carousel still reports `carousel`. In the `else` branch do not
crash and do not throw; if your app cannot render the creative, show nothing for the slot and fire
no event. Do not branch on `templateSource` or the version to hide an ad.

### Optional content: absent means not set

Some content keys are optional. When an operator leaves one empty, Admoai leaves it out of the
response: it never sends an empty string, an empty image or a placeholder. So a missing key is
normal and never an error. `contents.text(key)` returns `null` for it; hide the view instead of
showing a blank label, an empty image or a default text, and lay the ad out so it looks right
without each optional key.

### Who does what

| Admoai | Your app |
|---|---|
| Decides which ad is served and which format it uses. | Draws the format. |
| Sends the content for each key, and only the keys that have a value. | Treats a missing key as "not set". |
| Signs every tracking URL and removes duplicate events on the server. | Calls the tracking helper at the right moment, and passes it the object it received. |
| | Opens the destination when the user taps, and fires the click only when it opened. |

Never build or edit a tracking URL. Fire impressions from your own visibility callback, only when
the ad is really on screen.

### Tolerant-reader rules

1. **Ignore unknown fields.** Admoai adds fields over time without a new API version.
2. **Strings with a fixed set of values are open sets**: format keys, template sources, content types, styles and tracking keys. A value you do not know must not crash your app.
3. **A `when` over a server string needs an `else`.**
4. **Absent is not an error.**
5. **Find a content entry by its `key`, never by its index.** The exception is Carousel slides, which you render in the order sent.
6. **One bad entry is not a bad ad.** The SDK drops a malformed entry and keeps the rest; do the same in your own parsing. A content type this SDK version does not know is `ContentType.UNKNOWN`, and `rawType` keeps what the engine sent.

### Tracking at a glance

| Format | Fire | Never fire |
|---|---|---|
| Native Display | `fireImpression`, `fireClick` | |
| Carousel | `fireImpression`, `trackSlideView` (first slide), `trackSlideChange` (every move, `SlideChange.USER` or `SlideChange.AUTOMATIC`), `trackSlideClick` | `fireClick`; `trackSlideView` and `trackSlideChange` for the same move |
| Tap-to-expand | `fireImpression`, `fireExpand`, `fireClose`, `fireClick` | `fireClick` on expand |
| Branded Assets | `fireImpression`, `fireAssetTap`, `fireClick` | `fireClick` for a tap that opens nothing |
| Standard Video | `fireImpression`, `fireVideoEvent`, `fireClick` | a skip event, `fireClick` without a destination |
| Sponsored Pin Locations | see [Sponsored Pin Locations](#sponsored-pin-locations) | |
| Lead Generation | `fireImpression`, `fireClick` (once, after `open()`) | `fireClick` for a form that will not open |
| Save to Wallet | `fireImpression`, `fireClick` | anything about the pass itself: Admoai counts the saves |

The SDK fires nothing on its own, with one exception: a Lead Generation form reports its own form
events (see [Request to tracking](#request-to-tracking)).

## Reading content

Every standard format below reads its values from `contents` by key. `getContent(key)` (in
`com.admoai.sdk.model.response`) returns the entry or `null`. Small helpers turn a text or URL
entry into a `String`, open a destination, and report each impression once; the examples below use them:

```kotlin
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.admoai.sdk.model.response.Content
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.getContent
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The text or URL for a key, or null when the key is absent or empty. */
fun List<Content>.text(key: String): String? =
    (getContent(key)?.value as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

/**
 * Opens a destination. Returns true only if an app handled it. Outside an Activity (for example
 * `applicationContext`), Android requires FLAG_ACTIVITY_NEW_TASK, so the helper adds it there.
 */
fun Context.open(url: String): Boolean = try {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    if (this !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
}

/**
 * Reports each served creative's impression once. A composable can leave and re-enter the
 * composition (a lazy list scrolling back, a configuration change), and `fireImpression` also
 * sends the third-party trackers on every call, so the "already reported" state must outlive the
 * composition. Each decision response has its own signed impression URL, so a new ad is new here.
 * Keep one per ad holder if you want its lifetime to match; this one lives as long as the process.
 */
object Impressions {
    private val reported = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun once(creative: Creative, send: () -> Unit) {
        val id = creative.tracking.impressions?.firstOrNull()?.url ?: return
        if (reported.add(id)) send()
    }
}
```

When an optional key is absent, hide its view: do not show a blank label, an empty image view or a
default text in its place. Standard formats need `2025-11-01`: set
`apiVersion = "2025-11-01"` in the SDK config, or leave it unset from 4 January 2027; on `2025-01-01`
standard-format ads are skipped.

## Native Display

Native Display is one image with optional text and one destination. The format key is `card`.
It needs `apiVersion = "2025-11-01"`.

### Content keys

| Key | Type | Required |
|---|---|---|
| `image` | image | Yes |
| `destination_url` | url | Yes |
| `brand_logo` | image | No |
| `headline` | text | No |
| `supporting_text` | text | No |
| `cta_text` | text | No |

The simplest valid ad is an image and a destination. Hide any optional element whose key is absent.

`creative.template?.style` is `compact`, `default` or `tall`; each response carries exactly one.
An operator can allow several styles on one ad and each decision picks one, so support all three.
`style` is nullable: fall back to `default`.

### Tracking

| Event | When | Call |
|---|---|---|
| Impression | The ad is on screen. | `fireImpression(creative.tracking)` |
| Click | The user taps and the destination opens. | `fireClick(creative.tracking)` |

Native Display has one click, with the key `default`; `fireClick` uses it when you pass no key.

The Compose example below loads images with Coil (`io.coil-kt:coil-compose`); use your own image
loader if you prefer. `LaunchedEffect(creative)` runs when the ad enters the composition, which
is the minimum visibility signal: in a lazy list an item can be composed before it is on screen, so
use your own visibility rule there. `Impressions.once` keeps the ad from reporting twice when it
leaves and re-enters the composition.

```kotlin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.admoai.sdk.Admoai
import com.admoai.sdk.model.response.Creative

@Composable
fun NativeDisplay(creative: Creative) {
    val sdk = Admoai.getInstance()
    val context = LocalContext.current
    val c = creative.contents
    val image = c.text("image") ?: return
    val destination = c.text("destination_url") ?: return
    val height = when (creative.template?.style) { "compact" -> 120.dp; "tall" -> 360.dp; else -> 220.dp }

    // When composed (add your own visibility rule in a list); once per served ad.
    LaunchedEffect(creative) { Impressions.once(creative) { sdk.fireImpression(creative.tracking) } }

    Column(
        Modifier.fillMaxWidth().clickable {
            if (context.open(destination)) sdk.fireClick(creative.tracking)   // only when it opened
        }
    ) {
        AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(height))
        c.text("headline")?.let { Text(it) }                  // hide when null
        c.text("supporting_text")?.let { Text(it) }
        c.text("cta_text")?.let { Text(it) }
    }
}
```

## Carousel

A Carousel is one ad with two to ten slides. Each slide has its own image, destination and
tracking. The format key is `carousel` (`creative.metadata?.effectiveStandardFormatKey`). Standard
formats need `2025-11-01`: set `apiVersion = "2025-11-01"`, or leave it unset from 4 January 2027;
`2025-01-01` skips them.

The SDK draws nothing. You render the slides with your own pager, and you tell the SDK four
things: the Carousel appeared, a slide was shown first, the Carousel moved to another slide (and
who moved it), and a slide was tapped. This section is the whole contract: read it in order the
first time.

### Reading the slides

`creative.slides` (import `com.admoai.sdk.model.response.slides`) is the list to render, in the
order to render it. It is the server's order: never re-sort it by `position`, which is the slide's
number and is for information only. The list is empty for any creative that is not a Carousel.

| `Slide` field | Type | Notes |
|---|---|---|
| `slideId` | `String` | stable across requests; use it as the identity of your list item |
| `position` | `Int` | 1-based, informational |
| `contents` | `List<Content>` | `image` and `destination_url` (required), `headline`, `supporting_text`, `cta_text` (optional) |
| `tracking` | `SlideTracking?` | this slide's own trackers; a slide without it still renders |

Shared keys such as `brand_logo` and `disclaimer` are on the creative (`creative.contents`). Show
them once for the whole Carousel, and hide any optional element whose key is absent.

The examples below use these helpers. `text` and `open` are the ones from
[Reading content](#reading-content); they are repeated here so this section compiles on its own.
`Content.value` is a `JsonElement`, so your app needs `kotlinx-serialization-json` to read it:

```kotlin
dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
}
```

```kotlin
package com.example.carousel

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.admoai.sdk.model.response.Content
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.getContent
import com.admoai.sdk.model.response.slides
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The text or URL for a key, or null when the key is absent: hide that element. */
fun List<Content>.text(key: String): String? =
    (getContent(key)?.value as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

/** Opens a destination. Returns true only if an app handled it. */
fun Context.open(url: String): Boolean = try {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    if (this !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
}

/** The Carousel's shared content, shown once for the whole Carousel. */
fun sharedText(key: String, creative: Creative): String? = creative.contents.text(key)

fun isCarousel(creative: Creative): Boolean =
    creative.metadata?.effectiveStandardFormatKey == "carousel" && creative.slides.isNotEmpty()
```

### What each tracker records

Every slide carries its own signed tracking URLs. You never read them: the SDK picks the right one
for each call.

| Tracker | What it records | Sent by | When | Billed |
|---|---|---|---|---|
| Impression | the Carousel was on screen | `fireImpression(creative.tracking)` | once, when the Carousel is visible | as the line item says |
| `slide_view` | the slide was seen | `trackSlideView(slide)`, and first by `trackSlideChange` and `trackSlideClick` | the first time the slide is on screen, once per response | never |
| `slide_swipe` | the **user** moved the Carousel to this slide (drag, arrow, dot) | `trackSlideChange(slide, SlideChange.USER)` | once per slide per response | never |
| `slide_auto_swipe` | **your app** moved the Carousel to this slide on its own (auto-play timer) | `trackSlideChange(slide, SlideChange.AUTOMATIC)` | once per slide per response | never |
| `default` click | the user tapped the slide and its destination opened | `trackSlideClick(slide, creative)` | on every tap that opens | as the line item says |

Ad Manager shows the swipes each slide received, manual and automatic added together, and how far
into the Carousel users get on average. No third-party tracker ever fires on a view or a swipe.

### Which call do I make when?

| What happened on screen | Call |
|---|---|
| The Carousel became visible (your visibility rule passed) | `sdk.fireImpression(creative.tracking)` once, then `sdk.trackSlideView(firstSlide)` |
| The user dragged to another slide and the pager came to rest | `sdk.trackSlideChange(slide, SlideChange.USER)` |
| The user tapped an arrow or a dot and the pager came to rest | `sdk.trackSlideChange(slide, SlideChange.USER)` |
| Your auto-play timer moved to the next slide | `sdk.trackSlideChange(slide, SlideChange.AUTOMATIC)` |
| The user dragged while auto-play was running | `sdk.trackSlideChange(slide, SlideChange.USER)` (the user moved it) |
| The Carousel looped back to a slide already reported | the same call as any move; the SDK sends nothing it already sent for this response |
| The user dragged a little and the pager snapped back to the same slide | nothing: the slide did not change |
| The user tapped a slide and its destination opened | `sdk.trackSlideClick(slide, creative)` |
| A new decision response replaced the Carousel | start again from the first row: a new response is counted again |

`trackSlideChange` sends the slide's `slide_view` first when it was not sent yet, then the swipe.
So a slide reached by a move needs no separate `trackSlideView`.

### The one rule for moves: report when the page settles, and say who moved it

- **Report once, after the pager comes to rest on a different slide.** Not on every scroll frame,
  not when the drag starts, not halfway. One settled move, one call.
- **Your app says who moved it.** No pager API tells you whether a page changed because of a finger
  or because of your own code. Remember it yourself: set `AUTOMATIC` just before your timer scrolls,
  and treat every other move as the user's.
- **Pass the `Slide` you rendered**, never an index and never the creative.

### Example: a manual Carousel (ViewPager2)

A `ViewPager2` with two arrows and dots. A drag, an arrow and a dot all end the same way: the pager
reports `SCROLL_STATE_IDLE`. `onPageSelected` can fire while the page is still moving, so the
example waits for idle and then compares the page on screen with the last one it reported. A pager
that came back to the slide it started from reports nothing. Arrows and dots scroll with
`setCurrentItem(index, true)` (animated), so idle always follows.

The pager needs `androidx.viewpager2:viewpager2`:

```kotlin
dependencies {
    implementation("androidx.viewpager2:viewpager2:1.1.0")
}
```

```kotlin
package com.example.carousel

import android.content.Context
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.admoai.sdk.Admoai
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.Slide
import com.admoai.sdk.model.response.SlideChange
import com.admoai.sdk.model.response.slides

/** A Carousel only the user moves: drag, arrows, dots. No timer. */
class ManualCarousel(
    private val context: Context,
    private val sdk: Admoai,
    private val creative: Creative,
    private val pager: ViewPager2
) {
    private val slides = creative.slides
    private var current = 0                 // the slide on screen now
    private var shown = false

    init {
        pager.adapter = SlideAdapter(slides, ::slideTapped)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrollStateChanged(state: Int) {
                // A drag, an arrow and a dot all come to rest here: the user's move.
                if (state == ViewPager2.SCROLL_STATE_IDLE) settle(SlideChange.USER)
            }
        })
    }

    // First show: call this when your visibility rule passes for the Carousel
    // (50% of it on screen for one continuous second). A view, not a move.
    fun carouselBecameVisible() {
        if (shown) return
        shown = true
        sdk.fireImpression(creative.tracking)
        sdk.trackSlideView(slides[current])
    }

    // Arrows and dots: the user asked for a page. The animated scroll ends in
    // SCROLL_STATE_IDLE, which reports it.
    fun next() = goTo(current + 1)
    fun previous() = goTo(current - 1)
    fun goTo(index: Int) {
        if (index in slides.indices) pager.setCurrentItem(index, true)
    }

    /** The one place a move is reported: once, after the page settled. */
    private fun settle(change: SlideChange) {
        val index = pager.currentItem
        if (index == current || index !in slides.indices) return
        current = index
        sdk.trackSlideChange(slides[index], change)
        // Update your dot indicator here.
    }

    // A tap on a slide: open its destination, then record the click.
    private fun slideTapped(slide: Slide) {
        val url = slide.contents.text("destination_url") ?: return
        if (context.open(url)) sdk.trackSlideClick(slide, creative)       // never fireClick
    }
}

/** One page per slide. Load `image` with your image loader; hide an element whose key is absent. */
class SlideAdapter(
    private val slides: List<Slide>,
    private val onTap: (Slide) -> Unit
) : RecyclerView.Adapter<SlideAdapter.Holder>() {

    class Holder(val headline: TextView) : RecyclerView.ViewHolder(headline)

    override fun getItemCount() = slides.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = TextView(parent.context)
        view.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val slide = slides[position]
        holder.headline.text = slide.contents.text("headline")
        holder.itemView.setOnClickListener { onTap(slide) }
    }
}
```

Wire `next()` and `previous()` to your arrow buttons, `goTo(index)` to your dots (for example a
`TabLayoutMediator`), and call `carouselBecameVisible()` from the visibility check you already use
for impressions.

**One Carousel object per decision response.** `current` and `shown` belong to the response the
object was built for. When a new response replaces the Carousel, build a new `ManualCarousel` (or
`AutoPlayCarousel`, after calling `carouselBecameHidden()` on the old one) for it: it starts at the
first slide and reports its own impression and first view. In Compose, wrap the call in
`key(requestCount) { CarouselPager(...) }` with a counter your app increments for each response, so
the pager state starts over too.

### Example: an automatic Carousel (ViewPager2)

The same pager, moved by a timer. The timer marks its move automatic **before** it scrolls; a drag
(`SCROLL_STATE_DRAGGING`) marks the move as the user's and pauses the timer until the page
settles. The timer stops when the Carousel leaves the screen, so nothing moves, and nothing is
reported, unseen.

```kotlin
package com.example.carousel

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.viewpager2.widget.ViewPager2
import com.admoai.sdk.Admoai
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.Slide
import com.admoai.sdk.model.response.SlideChange
import com.admoai.sdk.model.response.slides

/** A Carousel that plays by itself every few seconds, and that the user can still move. */
class AutoPlayCarousel(
    private val context: Context,
    private val sdk: Admoai,
    private val creative: Creative,
    private val pager: ViewPager2,
    private val intervalMillis: Long = 4_000
) : DefaultLifecycleObserver {
    private val slides = creative.slides
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { advance() }       // one instance, so removeCallbacks finds it
    private var current = 0
    private var shown = false
    private var visible = false

    /** Who started the scroll that is running now. A pager cannot tell you, so you remember it. */
    private var movedBy = SlideChange.USER

    init {
        pager.adapter = SlideAdapter(slides, ::slideTapped)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrollStateChanged(state: Int) {
                when (state) {
                    // The user grabs the Carousel during auto-play: that move is the user's.
                    // Pause while the finger is down, and restart the countdown when the page settles.
                    ViewPager2.SCROLL_STATE_DRAGGING -> {
                        movedBy = SlideChange.USER
                        stopTimer()
                    }

                    ViewPager2.SCROLL_STATE_IDLE -> {
                        settle()
                        startTimer()
                    }
                }
            }
        })
    }

    // First show: a view, not a move. Auto-play starts once the Carousel is visible.
    fun carouselBecameVisible() {
        visible = true
        if (!shown) {
            shown = true
            sdk.fireImpression(creative.tracking)
            sdk.trackSlideView(slides[current])
        }
        startTimer()
    }

    // Off screen: stop the timer, so nothing moves (and nothing is reported) unseen.
    fun carouselBecameHidden() {
        visible = false
        stopTimer()
    }

    // Also stop with the screen: attach with lifecycle.addObserver(carousel).
    override fun onPause(owner: LifecycleOwner) = carouselBecameHidden()

    override fun onResume(owner: LifecycleOwner) {
        if (shown) carouselBecameVisible()
    }

    // The timer advances: mark the move automatic BEFORE starting the scroll.
    // After the last slide it loops back to the first.
    private fun advance() {
        if (slides.size < 2) return
        movedBy = SlideChange.AUTOMATIC
        pager.setCurrentItem((current + 1) % slides.size, true)
    }

    private fun settle() {
        val change = movedBy
        movedBy = SlideChange.USER          // anything not started by the timer is the user's
        val index = pager.currentItem
        if (index == current || index !in slides.indices) return
        current = index
        sdk.trackSlideChange(slides[index], change)
    }

    private fun startTimer() {
        stopTimer()
        if (visible) handler.postDelayed(tick, intervalMillis)
    }

    private fun stopTimer() {
        handler.removeCallbacks(tick)
    }

    private fun slideTapped(slide: Slide) {
        val url = slide.contents.text("destination_url") ?: return
        stopTimer()                          // the user is leaving for the destination
        if (context.open(url)) sdk.trackSlideClick(slide, creative)
    }
}
```

Arrows and dots on an automatic Carousel are the user's: call `pager.setCurrentItem(index, true)`
with `movedBy` left at `SlideChange.USER` (the default), exactly as in the manual example.

### Example: Jetpack Compose (manual, or automatic with `autoPlayMillis`)

A `HorizontalPager`. Every settled page arrives through `snapshotFlow { pagerState.settledPage }`,
whatever caused it; the composable remembers whether the next change is its own timer's. A drag
that snaps back never changes `settledPage`, so it reports nothing. Pass `autoPlayMillis = 4_000`
for an automatic Carousel, or leave it out for a manual one. The timer waits while the user is
dragging and while the screen is not resumed.

```kotlin
package com.example.carousel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.admoai.sdk.Admoai
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.SlideChange
import com.admoai.sdk.model.response.slides
import kotlinx.coroutines.delay

/** Compose, manual and automatic in one composable: pass `autoPlayMillis` to let it advance by itself. */
@Composable
fun CarouselPager(
    sdk: Admoai,
    creative: Creative,
    modifier: Modifier = Modifier,
    autoPlayMillis: Long? = null          // e.g. 4_000; null = manual only
) {
    val slides = creative.slides
    val context = LocalContext.current
    val pagerState = rememberPagerState(pageCount = { slides.size })

    /** Who caused the next settled page. Anything else (a drag, a dot, an arrow) is the user's. */
    val nextChangeBy = remember { mutableStateOf(SlideChange.USER) }

    // First show: a view, not a move. Run it when your visibility rule passes.
    LaunchedEffect(creative) {
        sdk.fireImpression(creative.tracking)
        slides.getOrNull(pagerState.settledPage)?.let { sdk.trackSlideView(it) }
    }

    // Every move: reported once, after the page settled, with who moved it.
    LaunchedEffect(pagerState) {
        var reported = pagerState.settledPage
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (page == reported) return@collect
            reported = page
            sdk.trackSlideChange(slides[page], nextChangeBy.value)
            nextChangeBy.value = SlideChange.USER
        }
    }

    // Auto-play: wait, mark the move automatic BEFORE scrolling, then scroll. The effect restarts
    // after every settled page, and stops while the user drags or the screen is not resumed.
    val dragged by pagerState.interactionSource.collectIsDraggedAsState()
    // The user grabs the pager, even in the middle of the timer's scroll: that move is the user's.
    LaunchedEffect(dragged) {
        if (dragged) nextChangeBy.value = SlideChange.USER
    }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(pagerState.settledPage, dragged, resumed, autoPlayMillis) {
        if (autoPlayMillis == null || slides.size < 2 || dragged || !resumed) return@LaunchedEffect
        delay(autoPlayMillis)
        nextChangeBy.value = SlideChange.AUTOMATIC
        pagerState.animateScrollToPage((pagerState.settledPage + 1) % slides.size)
    }

    HorizontalPager(state = pagerState, modifier = modifier.fillMaxSize(), key = { slides[it].slideId }) { page ->
        val slide = slides[page]
        Box(
            Modifier.fillMaxSize().clickable {
                val url = slide.contents.text("destination_url") ?: return@clickable
                if (context.open(url)) sdk.trackSlideClick(slide, creative)       // never fireClick
            }
        ) {
            // Load `image` with your image loader; hide an element whose key is absent.
            slide.contents.text("headline")?.let { Text(it) }
        }
    }
}
```

The example needs Compose Foundation 1.5 or newer for `HorizontalPager` and `settledPage`, and
`androidx.lifecycle:lifecycle-runtime-compose` 2.8 or newer for `LocalLifecycleOwner` and
`currentStateAsState`.

### What not to do

- **Do not call `trackSlideChange` from `onPageScrolled`**, a drag callback, or any per-frame
  callback. Report the settled page only.
- **Do not call it before the page settles.** A drag that snaps back is not a move.
- **Do not call `trackSlideView` and `trackSlideChange` for the same move.** `trackSlideChange`
  already sends the view.
- **Do not report the first slide on first show as a move.** It is a view: `trackSlideView`.
- **Do not report a user's arrow or dot tap as `AUTOMATIC`**, and do not report your timer's move
  as `USER`. The two are recorded apart. Reporting one as the other makes the record wrong, and it
  cannot be corrected afterwards.
- **Do not keep the timer running while the Carousel is off screen.**
- **Do not call `fireClick` for a Carousel.** A Carousel has no creative-level click: it sends
  nothing. Use `trackSlideClick`.

### Clicks

`trackSlideClick` records the slide's view first if it was not sent yet, then the slide's `default`
click, then the creative's third-party click trackers once for that tap. Call it only when the
destination actually opened (see the examples). Each tap sends its own click, so a slide tapped
twice has one view and two clicks.

### Once per response, and what is billed

- **A slide's view, its `slide_swipe` and its `slide_auto_swipe` are each sent at most once for each
  decision response.** Moving back, looping, or redrawing sends nothing more. A slide the user
  reaches by hand and later again by the timer records one of each. A new response carries new
  signed URLs and counts again. `trackSlideViews(slides)` is the bulk form of `trackSlideView`,
  with the same rule.
- **Views and swipes are never billed** and never fire a third-party tracker. The impression and the
  slide clicks are billed as the line item says.

### Older engines

A response from an engine that does not send `slide_swipe` or `slide_auto_swipe` yet is handled for
you: `trackSlideChange` sends the slide's view and nothing else, and never fails. You do not need to
check the engine version or branch on it.

### Upgrading from an app that only calls `trackSlideView`

Nothing breaks: an app that calls `trackSlideView` on every slide keeps working and keeps recording
views, and records no swipes. To report swipes, replace the `trackSlideView` call you make when the
pager settles on a new slide with `trackSlideChange(slide, change)`, and keep `trackSlideView` for
the first slide on first show.

## Tap-to-expand

Tap-to-expand is a small teaser that the user can open into a larger view. The format key is
`expandable_banner`, the template style is `expandable`, and it needs `apiVersion = "2025-11-01"`.

### Content keys

| Key | Type | Required |
|---|---|---|
| `teaser_image` | image | Yes |
| `expanded_image` | image | Yes |
| `destination_url` | url | Yes |
| `teaser_headline` | text | No |
| `headline` | text | No |
| `supporting_text` | text | No |
| `cta_text` | text | No |
| `disclaimer` | text | No |

`teaser_image` and `teaser_headline` belong to the compact state. `expanded_image`, `headline`,
`supporting_text`, `cta_text` and `disclaimer` belong to the expanded state. Both states arrive in
the same creative.

### How to render it

1. Show the teaser in the compact state, with `teaser_image` and `teaser_headline` when present.
2. When the user taps the teaser, expand to the larger view with the expanded keys.
3. Give the user a way to close the expanded view.
4. Open `destination_url` only when the user taps the call to action or the expanded content, never
   when they expand.

You choose how the expansion looks and animates.

### Tracking

| Event | When | Call |
|---|---|---|
| Impression | The teaser is on screen. | `fireImpression(creative.tracking)` |
| Expand | The ad actually expanded. | `fireExpand(creative.tracking)` |
| Close | The expanded view actually closed. | `fireClose(creative.tracking)` |
| Click | The user taps through and the destination opens. | `fireClick(creative.tracking)` |

**Expanding is not a click.** `fireExpand` and `fireClose` are custom events (`expand`, `close`).
They send no click and are never billed as one. Only `fireClick` records a click, and only when the
destination opens. Call `fireExpand` and `fireClose` when the state has really changed, not when a
gesture starts that may be cancelled. Admoai counts at most one expand and one close for each
served ad, so a second call does no harm.

```kotlin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.admoai.sdk.Admoai
import com.admoai.sdk.model.response.Creative

@Composable
fun TapToExpand(
    creative: Creative,
    expandedExtra: @Composable () -> Unit = {},          // room for fields an operator adds
) {
    val sdk = Admoai.getInstance()
    val context = LocalContext.current
    val c = creative.contents
    val teaser = c.text("teaser_image") ?: return
    val expandedImage = c.text("expanded_image") ?: return
    val destination = c.text("destination_url") ?: return
    var expanded by remember(creative) { mutableStateOf(false) }

    // When composed (add your own visibility rule in a list); once per served ad.
    LaunchedEffect(creative) { Impressions.once(creative) { sdk.fireImpression(creative.tracking) } }

    if (!expanded) {
        Column(Modifier.fillMaxWidth().clickable {
            expanded = true
            sdk.fireExpand(creative.tracking)                // the view is now expanded
        }) {
            AsyncImage(model = teaser, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(100.dp))
            c.text("teaser_headline")?.let { Text(it) }
        }
    } else {
        Column(Modifier.fillMaxWidth()) {
            // The expanded content opens the destination, so it works without cta_text.
            Column(Modifier.fillMaxWidth().clickable {
                if (context.open(destination)) sdk.fireClick(creative.tracking)   // only when it opened
            }) {
                AsyncImage(model = expandedImage, contentDescription = null, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth())
                c.text("headline")?.let { Text(it) }
                c.text("supporting_text")?.let { Text(it) }
                expandedExtra()
                c.text("cta_text")?.let { Text(it) }
            }
            c.text("disclaimer")?.let { Text(it) }
            Button(onClick = {
                expanded = false
                sdk.fireClose(creative.tracking)             // the view is now closed
            }) { Text("Close") }
        }
    }
}
```

Fire the impression when the teaser is first on screen, not while you build the view. The expanded
content opens the destination too, so an ad without `cta_text` can still be opened.

## Branded Assets

Branded Assets is a transparent branded image that your app places in its own interface. The first
asset context is a vehicle marker on a map. The format key is `branded_assets`.

### Content keys

| Key | Type | Required | Read it with |
|---|---|---|---|
| `branded_image` | image | Yes | `creative.contents.getContent("branded_image")` |
| `accessible_label` | text | No | `creative.contents.getContent("accessible_label")` |
| `destination_url` | url | No | `creative.contents.getContent("destination_url")` |

`creative.metadata?.assetContext` says what the asset stands for; today it is `"vehicle_marker"`.
Use `accessible_label`, when present, as the image's accessibility label (`contentDescription`).

### How to render it

1. Draw `branded_image` where your interface needs it, for example as the vehicle marker on your map.
2. When the user taps the asset, call `fireAssetTap(creative.tracking)` and do what your interface
   does for a tap, for example show a detail view.
3. If the creative has a `destination_url` and the user opens it, call `fireClick(creative.tracking)`.

**An asset tap is not a click.** `fireAssetTap` is a custom event: it sends no click and is never
billed as one. When a tap opens the destination straight away, call `fireAssetTap` and then
`fireClick` once the destination opened. Without `destination_url` there is no click to send, so do
not show a button that opens nothing. Admoai counts at most one asset tap per served ad.

```kotlin
val sdk = Admoai.getInstance()

// Call this from your visibility callback, once the asset is on screen.
fun assetBecameVisible(creative: Creative) {
    sdk.fireImpression(creative.tracking)
}

// The user tapped the asset.
fun onAssetTapped(creative: Creative) {
    sdk.fireAssetTap(creative.tracking)                   // not a click
    showAssetDetail(creative)                             // what your interface does for a tap
}

// The user chose to open the destination, for example from the detail view.
fun onDestinationChosen(creative: Creative) {
    val url = creative.contents.text("destination_url") ?: return   // no destination, no click
    if (context.open(url)) sdk.fireClick(creative.tracking)
}
```

## Standard Video

Standard Video is a video with a poster image and optional text. The format key is
`standard_video`, it has one style (`default`), and it needs `apiVersion = "2025-11-01"`. It is
delivered as JSON video, so everything in [Video Ad Support](#video-ad-support) and
[Video Tracking Events](#video-tracking-events) applies; this section lists only what the standard
adds. There is no VAST.

- `creative.metadata?.format` is `video` and `creative.delivery` is `json`. The file URL is in `video_asset`.
- The ad is never skippable: the response has no skippable setting and no skip offset. Add no skip control and fire no skip event.

| Key | Type | Required |
|---|---|---|
| `video_asset` | video | Yes |
| `poster_image` | image | Yes |
| `brand_logo` | image | No |
| `headline` | text | No |
| `supporting_text` | text | No |
| `cta_text` | text | No |
| `destination_url` | url | No |
| `disclaimer` | text | No |

`creative.metadata?.duration` and `aspectRatio` can also be present. Show `poster_image` first. If the
video cannot load or play, keep showing it instead of a black view, and fire only the events that
really happened.

| Event | When | Call |
|---|---|---|
| Impression | The ad is on screen, before playback starts. | `fireImpression(creative.tracking)` |
| `start`, `first_quartile`, `midpoint`, `third_quartile` | Playback reaches 0%, 25%, 50%, 75%. | `fireVideoEvent(creative.tracking, "<key>")` |
| `complete` | 98% played. | `fireVideoEvent(creative.tracking, "complete")` |
| Click | The user taps and the destination opens. | `fireClick(creative.tracking)` |

**No click without a destination.** When `destination_url` is absent the creative has no click
tracker: show no tappable call to action, and `fireClick` sends nothing. Admoai stores the events as
you send them and adds no `start` or quartile for you.

The example plays the file with the platform `VideoView` and reads its progress. The view is
attached from the start (it needs a surface before it can prepare), the poster covers it until
playback starts, and an error brings the poster back.

```kotlin
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.admoai.sdk.Admoai
import com.admoai.sdk.model.response.Creative
import kotlinx.coroutines.delay

@Composable
fun StandardVideo(creative: Creative) {
    val sdk = Admoai.getInstance()
    val context = LocalContext.current
    val c = creative.contents
    val poster = c.text("poster_image") ?: return
    val video = c.text("video_asset") ?: return
    val destination = c.text("destination_url")             // null: no tap, no click
    val view = remember(creative) { VideoView(context) }
    var playing by remember(creative) { mutableStateOf(false) }
    var failed by remember(creative) { mutableStateOf(false) }
    val fired = remember(creative) { mutableSetOf<String>() }
    val steps = listOf("start" to 0.0, "first_quartile" to 0.25, "midpoint" to 0.5,
        "third_quartile" to 0.75, "complete" to 0.98)

    fun report(progress: Double) {                           // every point playback has reached, once
        for ((key, threshold) in steps) {
            if (progress >= threshold && fired.add(key)) sdk.fireVideoEvent(creative.tracking, key)
        }
    }

    LaunchedEffect(creative) {                               // when composed (use your own visibility rule in a list)
        Impressions.once(creative) { sdk.fireImpression(creative.tracking) }   // before playback
        view.setOnPreparedListener { view.start(); playing = true }
        view.setOnErrorListener { _, _, _ -> failed = true; playing = false; true }   // the poster comes back
        view.setOnCompletionListener { report(1.0) }         // the video ended between two polls
        view.setVideoURI(Uri.parse(video))
        while (!failed && "complete" !in fired) {
            delay(250)
            if (!view.isPlaying || view.duration <= 0) continue
            report(view.currentPosition.toDouble() / view.duration)
        }
    }
    DisposableEffect(creative) { onDispose { view.stopPlayback() } }   // leaving the screen stops it

    Box(Modifier.fillMaxWidth().clickable(enabled = destination != null) {
        if (destination != null && context.open(destination)) sdk.fireClick(creative.tracking)
    }) {
        if (!failed) AndroidView(factory = { view }, modifier = Modifier.matchParentSize())
        AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().alpha(if (playing) 0f else 1f))   // covers the player until it plays
    }
}
```

---

## Save to Wallet

A Save to Wallet ad is an ordinary native creative whose tap leads to a pass, such as a voucher, that
the viewer can keep in the wallet of their phone. The format key is `save_to_wallet`. It needs
`apiVersion = "2025-11-01"`, and your app must declare that it shows these ads.

**There is no wallet code in the SDK or in your app**: no wallet library and no permission. Your app
draws the creative and opens one link in the browser. Admoai prepares the pass, and counts who saved
it: your app reports nothing about it.

### Step 1: declare it

Call `Admoai.getInstance().enableSaveToWallet()` once, after `Admoai.initialize`.

- Without the declaration, this app is never served a Save to Wallet ad; the placement's other ads
  serve as usual. Updating the SDK alone never declares it.
- `saveToWalletEnabled` reads it back, and `disableSaveToWallet()` withdraws it.
- It is separate from the Lead Generation and survey declarations. Declare any of them, or all.
- The request then lists `save_to_wallet` in `interactiveExperience.supportedTypes`.

### Step 2: draw the creative

| Key | Type | Always sent |
|---|---|---|
| `image` | image | Yes |
| `destination_url` | url | Yes |
| `brand_logo` | image | No |
| `headline` | text | No |
| `supporting_text` | text | No |
| `cta_text` | text | No |

`creative.template?.style` is `default`. Hide any element whose key is absent.

### Step 3: open the link in the browser

| Event | When | Call |
|---|---|---|
| Impression | The ad is on screen. | `fireImpression(creative.tracking)` |
| Click | The user taps and the link opens. | `fireClick(creative.tracking)` |

`destination_url` is a private link, made for this viewer and this response:

- **Open it exactly as received, including the part after `#`.** Without that part no pass can be saved.
- **Open it in the browser** with `Intent.ACTION_VIEW`, never in a `WebView`.
- **Only when the user taps.** Do not load, preview or check it beforehand.
- **Do not log it, store it or send it anywhere**, and add nothing to it.
- **It expires.** Show the creative of a recent response; do not keep one to show another day.

The example loads images with Coil (`io.coil-kt:coil-compose`) through a function you pass, so you can
use your own image loader.

```kotlin
package com.example.wallet

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.admoai.sdk.Admoai
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.getContent
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Once, after `Admoai.initialize`. */
fun declareSaveToWallet() = Admoai.getInstance().enableSaveToWallet()

private fun Creative.text(key: String): String? =
    (contents.getContent(key)?.value as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

/** Opens the link in the browser. True only when it opened. */
private fun Context.openInBrowser(link: String): Boolean = try {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE)
    if (this !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
}

/** [Picture] draws an image from its URL, for example with Coil's `AsyncImage`. */
@Composable
fun SaveToWalletAd(creative: Creative, Picture: @Composable (url: String) -> Unit) {
    val sdk = Admoai.getInstance()
    val context = LocalContext.current
    val image = creative.text("image") ?: return
    val link = creative.text("destination_url") ?: return

    // Your visibility rule in a list; here, once per served ad when it is composed.
    val served = creative.tracking.impressions?.firstOrNull()?.url
    var reported by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(served) {
        if (reported != served) {
            reported = served
            sdk.fireImpression(creative.tracking)
        }
    }

    Column(
        Modifier.fillMaxWidth().clickable {
            if (context.openInBrowser(link)) sdk.fireClick(creative.tracking)   // only when it opened
        }
    ) {
        Picture(image)
        creative.text("brand_logo")?.let { Picture(it) }                        // hide when null
        creative.text("headline")?.let { Text(it) }
        creative.text("supporting_text")?.let { Text(it) }
        creative.text("cta_text")?.let { Text(it) }
    }
}
```

What the viewer sees after the tap: the browser opens a short Admoai page, and then the pass. If the
pass is no longer available, that page says so. Your app does nothing in either case.

In a [Journey](#journey-ads), this ad is a screen like any other: ask for the next one with the same
`sessionId` when your activity moves on, whether or not the viewer saved the pass.

---

## Templates based on a standard

An operator can create a template **based on** a standard and add fields of their own. The format
stays the standard's; the creative simply carries more keys. The response then has:

- every content key of the standard, in the standard's order, and
- the operator's extra keys, after them.

The format key and version are the standard's, and `templateSource` is `based_on_standard`: a
derived Carousel reports `carousel`, a derived Tap-to-expand reports `expandable_banner`. The
standard's own keys and tracking events behave exactly as in its section above, and an extra key
never replaces a standard key. (`creative.template?.key` is the operator's template key, not the
standard's, so never choose a renderer from it.)

So your app should:

1. **Pick the renderer from `effectiveStandardFormatKey`**, as in [Detecting the format](#detecting-the-format), and render the standard part with that format's renderer.
2. **Read the extra keys by name** (`creative.contents.text("expanded_headline")`) and show the ones you know how to show. Extra keys use the same `key`, `type` and `value` shape as every other key; read `type` (or `rawType`) to decide how to show a value.
3. **Treat extra keys as optional**, unless your own template contract says otherwise.
4. **Ignore extra keys you do not know.** Do not fail, do not show an error and do not drop the ad.
5. **Leave custom tracking events alone** unless your app has a reason to fire one. Operators can add their own; fire one with `sdk.fireCustomEvent(creative.tracking, "<key>")` when the user does the matching action.

A template based on Sponsored Pin Locations works the same way: it reports `sponsored_pin_location`
and `creative.matchedPoints` carries the pins (see [Sponsored Pin Locations](#sponsored-pin-locations)), with the operator's extra keys in `creative.contents`.

### Worked example

An operator built the template `promo_expandable` on Tap-to-expand and added a text field
`expanded_headline` that should appear in the expanded view. The response contains the eight
Tap-to-expand keys followed by `expanded_headline`, with `effectiveStandardFormatKey` =
`expandable_banner` and `templateSource` = `based_on_standard`. `TapToExpand` is the composable from
[Tap-to-expand](#tap-to-expand); the extra key goes in its `expandedExtra` slot.

```kotlin
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.admoai.sdk.model.response.Creative

@Composable
fun AdView(creative: Creative) {
    when (creative.metadata?.effectiveStandardFormatKey) {
        "expandable_banner" ->
            // Standard part: the standard renderer. Extra part: read by name, shown only when set.
            TapToExpand(creative) {
                creative.contents.text("expanded_headline")?.let { Text(it) }
            }
        else -> Unit                                         // nothing to render: no view, no event
    }
}
```

Because the format key is the standard's, the same branch renders the plain standard Tap-to-expand
(no `expanded_headline`, so the extra content is simply absent) and every operator template based
on it.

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
    implementation("com.admoai:admoai-android:1.12.1")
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

After any close of a Lead Generation form, **hide the creative or request a new ad**. Do not leave
the old creative tappable: its form instance has ended, and a tap would fire a click that opens
nothing. A survey is the exception: a survey that was opened can be reopened from the same loaded ad,
see [Expiry and recovery](#expiry-and-recovery).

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
same descriptors as any Lead Generation creative (`interactiveExperience` and `formExperience`) and is handled exactly like one,
with the same controller, steps, states and tracking. Keep your Journey integration as it is
([Journey Ads](#journey-ads)): the same `sessionId`, the same Journey beacons.

- **A Journey with Lead Generation screens is served only to an app that declares support.** Without
  the opt-in, or on a device that cannot host the form, that Journey is never started.
- **Form events never complete a Journey.** Sending the form is not the Journey's completion event.
- A request at a Lead Generation stage that does not declare support gets no Lead Generation
  screen. The Journey keeps its place and resumes there on a later request that does.
- Journey Lead Forms are not served in a playground yet.
- A Journey can also have survey screens: see [Journey surveys](#journey-surveys).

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

## Preference Collector surveys

A Preference Collector ad is a short survey: one to eight steps of questions (short text, single
choice, multiple choice), then an optional confirmation. Like a Lead Generation ad, it is a
**native creative that your app renders**, and on tap the survey opens in the same secure WebView
that the SDK owns. It runs on the same controller, view and host as a Lead Generation form, so
everything in [Lead Generation forms](#lead-generation-forms) applies, steps 3 to 8, except what
this section names.

The same section exists, with the same headings in the same order, in the iOS and Flutter SDK
READMEs.

### What it is and what you need

| Need | Value |
|---|---|
| SDK version | The version in the dependency line below, or newer (the first version with surveys) |
| API version | `SDKConfig(apiVersion = "2025-11-01")`, or later. **On `2025-01-01` the engine serves no survey**, and the SDK logs a warning when you declare surveys without one |
| Everything else | As for Lead Generation forms: Android API 24+, a WebView with `WEB_MESSAGE_LISTENER`, no permission, no manifest change, and the same dependencies for the examples |
| Values | None. A survey never asks your app for a value; you need no `LeadFormValueProvider` |

<!-- x-release-please-start-version -->
```kotlin
dependencies {
    implementation("com.admoai:admoai-android:1.12.1")
}
```
<!-- x-release-please-end-version -->

### Step 1: declare surveys

Call `Admoai.getInstance().enablePreferenceCollector()` once, after `Admoai.initialize`. It is
separate from the Lead Generation opt-in: declare either, or both.

- `preferenceCollectorEnabled` reads it back. It is `false` on a device that cannot host the form.
- `disablePreferenceCollector()` withdraws it and closes every open survey. Lead Generation forms stay open.
- `disableInteractiveExperiences()` withdraws the Lead Generation opt-in and closes every open Lead Generation form. Surveys stay open.
- A change of signed-in user, and `disposeAllLeadForms()`, close every form of both types.
- **Without the declaration, this app is never served a survey** and never opens one; the placement's other ads serve as usual.
- Updating the SDK alone never declares surveys.

What the request carries, `interactiveExperience.supportedTypes`:

| Lead Generation opt-in | Surveys declared | `supportedTypes` |
|---|---|---|
| off | off | no `interactiveExperience` at all |
| on | off | absent (Lead Generation only, as in 1.11.0) |
| off | on | `["preference_collector"]`, with an empty key list |
| on | on | `["lead_generation", "preference_collector"]` |

```kotlin
package com.example.surveys

import com.admoai.sdk.Admoai
import com.admoai.sdk.config.SDKConfig

/** Your app's one Admoai.initialize call: surveys are served on API version 2025-11-01 or later only. */
fun initializeAdmoai() {
    Admoai.initialize(SDKConfig(baseUrl = "https://api.admoai.com", apiVersion = "2025-11-01"))
}

/** Surveys only: no value provider, no Lead Generation opt-in. Call it after Admoai.initialize, once. */
fun declareSurveys(): Boolean {
    val sdk = Admoai.getInstance()
    sdk.enablePreferenceCollector()
    // False on a device that cannot host the form: no survey will be served.
    return sdk.preferenceCollectorEnabled
}
```

### Step 2: read the response

Read `creative.formExperience`, a `FormExperience?`. It is set for any creative with a form the
SDK can open, a survey or a Lead Generation form, whether or not you declared it:

- `type`: a `FormExperienceType`, `PREFERENCE_COLLECTOR` or `LEAD_GENERATION`, compared with `==`. It is open: a type a later SDK adds is a new value, never an error, so a `when` over it needs an `else`. Read `type.wireName` to log it.
- `formId`, `formInstanceId`, `preparedVersionId`, `expiresAtEpochMillis`, as for Lead Generation.
- `null` for an ordinary creative, and for a form this SDK cannot open. **Do not show a creative whose `formExperience` is `null` while it carries an `interactiveExperience`**: a tap would lead nowhere.

`creative.interactiveExperience` does not change: a survey reads there as an
`InteractiveExperience.Unsupported` with `type = "preference_collector"`, so code written for 1.11.0
keeps compiling and keeps leaving surveys alone.

```kotlin
package com.example.surveys

import com.admoai.sdk.interactive.FormExperienceType
import com.admoai.sdk.model.response.Creative

fun isSurvey(creative: Creative): Boolean =
    creative.formExperience?.type == FormExperienceType.PREFERENCE_COLLECTOR

/**
 * False for a creative never to show: one whose form this SDK cannot open. True does not promise a
 * form: a type you did not declare, or a device that cannot host it, still gets a `null` controller
 * in Step 3, and that creative is not shown either.
 */
fun showable(creative: Creative): Boolean =
    creative.interactiveExperience == null || creative.formExperience != null
```

### Step 3: the controller

`Admoai.getInstance().createFormController(context, creative, presentation, host)` opens any form
type, a survey or a Lead Generation form, and returns the same `LeadFormController` as
`createLeadFormController`. It returns `null`, never throws, when the creative's type was not
declared, the device cannot host the form, or the creative has no usable form. **Do not show that
creative.** `createLeadFormController` is unchanged and never opens a survey.

The `LeadForm*` types (`LeadFormController`, `LeadFormState`, `LeadFormHost`, `LeadFormPresentation`,
`LeadFormLinkPurpose`) drive every form type, surveys included, and `controller.formType` tells which
one a controller drives. Their names come from the first form type; there is no separate survey type.

From here a survey follows Lead Generation steps 3 to 8 (prewarm, the tap, states, closing, links)
with the same `view()`, `LeadFormHost` and states, and these differences:

- **No values.** Step 5 does not apply: the SDK asks your app for nothing and sends no prefill.
- **Completion.** `LeadFormState.Submitted.responseId` is the survey's receipt (`response_…`). It reads the same value as `leadId`; prefer `responseId` for surveys.
- **The Website button** is offered only when the advertiser turned it on in the survey's confirmation. It counts as in Lead Generation step 8.

The `LeadForms` helper of the [Quick start](#lead-generation-quick-start) opens surveys too once it
looks up the general descriptor and the general entry point. In `LeadForms.controllerFor`:

```diff
-        val experience = creative.interactiveExperience as? InteractiveExperience.LeadGeneration ?: return null
-        val id = experience.formInstanceId
+        val form = creative.formExperience ?: return null
+        val id = form.formInstanceId
```

```diff
-                Admoai.getInstance().createLeadFormController(app, creative, presentation, this) ?: return null
+                Admoai.getInstance().createFormController(app, creative, presentation, this) ?: return null
```

And in `showAd`, route on the general descriptor first:

```diff
-        when (creative.interactiveExperience) {
-            // An ordinary creative: draw it, fire its impression and its click as you always did.
-            null -> render(creative)
-            // A Lead Generation creative: its tap opens the form (full screen here; 4b shows inline).
-            is InteractiveExperience.LeadGeneration -> {
+        when {
+            // A creative with a form: a survey or a Lead Generation form (full screen here; 4b shows inline).
+            creative.formExperience != null -> {
                 render(creative)
                 creativeView.doOnceHalfVisible { bindFullScreenLeadCreative(screen, creativeView, creative) }
             }
-            // A form this SDK cannot open: do not show this creative, a tap would lead nowhere.
-            is InteractiveExperience.Unsupported -> creativeView.visibility = View.GONE
+            // An ordinary creative: draw it, fire its impression and its click as you always did.
+            creative.interactiveExperience == null -> render(creative)
+            // A form this SDK cannot open: do not show this creative, a tap would lead nowhere.
+            else -> creativeView.visibility = View.GONE
         }
```

With these three changes, the Quick start's form screens open surveys unchanged: 4a's
`bindFullScreenLeadCreative` and `LeadFormActivity` (full screen), or 4b's inline card. Use them as
they are rather than a screen of your own: they already keep the form across a rotation and close
it when the screen goes for good, report the form hidden in `onStop`, offer Try again (`retry()`)
after a failure that allows it, and hide the creative after a close (`LeadForms` remembers each
creative it opened). A survey may also stay on screen after a close: to let the viewer reopen it from
the same ad, create a new controller on the next tap, as the standalone helper below does.

What is survey-specific is the receipt. Read it from the state, for example to log it:

```kotlin
package com.example.surveys

import android.util.Log
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.admoai.sdk.interactive.FormExperienceType
import com.admoai.sdk.interactive.LeadFormController
import com.admoai.sdk.interactive.LeadFormState
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Logs a survey's receipt once its response was accepted, while [screen] lives. */
fun logSurveyReceipt(screen: LifecycleOwner, controller: LeadFormController) {
    if (controller.formType != FormExperienceType.PREFERENCE_COLLECTOR) return
    screen.lifecycleScope.launch {
        val submitted = controller.state.filterIsInstance<LeadFormState.Submitted>().first()
        Log.d("Survey", "response ${submitted.responseId}") // response_…; never fire an event for it
    }
}
```

A survey-only app that does not use the Lead Generation Quick start can start from this one helper. It
covers one survey creative on one Activity, shown full screen, with every outcome:

- **Completed:** `Submitted` is shown by the form itself; the viewer closes it.
- **Closed:** `onRequestClose`; the creative stays, and the next tap reopens the survey with a new controller, on its saved answers (see [Expiry and recovery](#expiry-and-recovery)).
- **Expired, or failed for good:** the creative is hidden.
- **Retryable failure:** your Try again calls `retry()`.
- **Website button:** `onOpenExternalLink` opens the link.

It does not keep the survey across a rotation, which recreates the Activity and closes it. Lock this
screen's orientation, or use the Quick start's screens, which keep it.

```kotlin
package com.example.surveys

import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.admoai.sdk.Admoai
import com.admoai.sdk.interactive.FormExperienceType
import com.admoai.sdk.interactive.LeadFormController
import com.admoai.sdk.interactive.LeadFormHost
import com.admoai.sdk.interactive.LeadFormLinkPurpose
import com.admoai.sdk.interactive.LeadFormPresentation
import com.admoai.sdk.interactive.LeadFormState
import com.admoai.sdk.model.response.Creative
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One survey creative on [activity], full screen. [creativeView] is your rendering of the creative;
 * [formFrame] is an empty full-screen FrameLayout above it, GONE until the tap. [tryAgain] is your
 * Try again button, laid over the form's area and GONE until a failure that can be retried. [openLink]
 * opens a URL outside the form (a Custom Tab), unchanged.
 */
class SurveyAd(
    private val activity: ComponentActivity,
    private val creativeView: View,
    private val formFrame: FrameLayout,
    private val tryAgain: View,
    private val creative: Creative,
    private val openLink: (url: String) -> Unit,
) : LeadFormHost {
    private val sdk = Admoai.getInstance()
    private var controller: LeadFormController? = null
    private var watching: Job? = null
    private var clicked = false

    // System back while the survey is shown: the survey goes back one step, or the press closes it.
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (controller?.handleBack() != true) close()
        }
    }

    /** Call it when the creative is on screen. False: do not show this creative. */
    fun bind(): Boolean {
        if (creative.formExperience?.type != FormExperienceType.PREFERENCE_COLLECTOR) return false
        val c = newController() ?: return false
        sdk.fireImpression(creative.tracking)
        c.prepare() // optional: the tap then opens it at once
        creativeView.setOnClickListener { tap() }
        tryAgain.setOnClickListener { retry() }
        activity.onBackPressedDispatcher.addCallback(activity, back)
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                if (formFrame.visibility == View.VISIBLE) controller?.setVisible(true)
            }

            override fun onStop(owner: LifecycleOwner) {
                controller?.setVisible(false)
            }

            override fun onDestroy(owner: LifecycleOwner) {
                controller?.let { if (it.state.value != LeadFormState.Submitting) it.dispose() }
            }
        })
        return true
    }

    /** A controller for this creative; after a close, a new one reopens the same survey. */
    private fun newController(): LeadFormController? {
        val c = sdk.createFormController(activity, creative, LeadFormPresentation.FULL_SCREEN, this) ?: return null
        controller = c
        watching = activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) { c.state.collect(::onState) }
        }
        return c
    }

    private fun tap() {
        // The viewer closed the survey before: a new controller reopens it on its saved answers.
        val c = controller ?: newController() ?: return end()
        c.open() // before the click: a survey that will not open fires none
        val state = c.state.value
        if (state is LeadFormState.Expired || state is LeadFormState.Disposed ||
            (state is LeadFormState.Failed && !state.retryable)
        ) {
            end()
            return
        }
        if (!clicked) {
            clicked = true
            sdk.fireClick(creative.tracking) // once per served creative, also across reopens
        }
        if (formFrame.childCount == 0) formFrame.addView(c.view())
        formFrame.visibility = View.VISIBLE // lay your loading UI and a Close over it until Visible
        back.isEnabled = true
        c.setVisible(true)
    }

    private fun onState(state: LeadFormState) {
        tryAgain.visibility = if (state is LeadFormState.Failed && state.retryable) View.VISIBLE else View.GONE
        when (state) {
            is LeadFormState.Expired, is LeadFormState.Disposed -> end()
            is LeadFormState.Failed -> if (!state.retryable) end() // retryable: tryAgain is shown
            else -> Unit // Submitted: the survey shows its confirmation; the viewer closes it
        }
    }

    /** What [tryAgain] does: shows the same survey again. A tap on the creative also retries. */
    fun retry() {
        controller?.retry()
    }

    /** Closes the survey and keeps the creative: the next tap reopens it. False while it is sending. */
    private fun close(): Boolean {
        val c = controller ?: return true
        if (c.state.value == LeadFormState.Submitting) return false // never close while sending
        controller = null
        watching?.cancel() // its own Disposed is not an end: the creative stays
        c.dispose()
        formFrame.removeAllViews()
        formFrame.visibility = View.GONE
        tryAgain.visibility = View.GONE
        back.isEnabled = false
        return true
    }

    /** The survey can never open again (expired, or failed for good): stop showing the creative. */
    private fun end() {
        if (close()) creativeView.visibility = View.GONE
    }

    override fun onRequestClose(controller: LeadFormController) {
        close()
    }

    override fun onOpenExternalLink(controller: LeadFormController, purpose: LeadFormLinkPurpose, url: String) =
        openLink(url) // WEBSITE_CTA: the SDK counts the Website click; PRIVACY_POLICY: just open it
}
```

### What the SDK reports

| Event | Who fires it | When |
|---|---|---|
| Impression, click | Your app | As for Lead Generation: impression when shown, the click once on a tap that will open |
| Form open, form start | The SDK | As for Lead Generation, once per survey instance |
| Step reached | The SDK | The first time each question step is visible, once per step and survey instance, even if the viewer goes back to it |
| Website click | The SDK | Only when the SDK hands the confirmation's website link to your app |
| Survey completed | Admoai, on the server | When the response is accepted; never fire it yourself |

Each step's address comes from the survey page, sealed by Admoai; the SDK fires it as given and
never adds the step to it. Never fire a survey's events yourself.

### Expiry and recovery

- **The 15-minute deadline** is the same as for Lead Generation, but a survey not opened in time moves to `LeadFormState.Expired` by itself, without a tap: collect `controller.state`. Stop showing the creative, never fire its click, and request a new ad; the survey does not prepare again. The deadline is real time: if it passes while the app is in the background, the survey moves to expired as soon as the app comes back. Call `open()` before you fire the click, as above, so a tap at the deadline fires none.
- **Offline, or the page answered HTTP 408, 429 or 5xx** before the survey opened: `LeadFormState.Failed("temporary_failure", retryable = true)`; `retry()` loads it again for the same survey.
- **The page answered any other HTTP 4xx** (such as 404) before the survey opened: `LeadFormState.Failed("form_not_available", retryable = false)`. Dispose the controller and stop showing the creative; retrying cannot help.
- **A submission whose answer was lost**: the survey page asks the form service and shows the result; your app only sees `LeadFormState.Submitted` when the response was accepted.
- **The web content stopped**: `LeadFormState.Failed("renderer_gone")`, retryable before the survey page activated and not after, as in the Lead Generation [error table](#errors). After activation, close it and remove the ad.
- **Answers are saved step by step** by the survey page, never by your app. Your app is not told whether the viewer answered any step: a close looks the same either way, and a partial response is the advertiser's, in their reporting.
- **Reopening the same ad.**
  - A served survey ad can be opened for the first time within 15 minutes of being served.
  - Once opened, reopening the same loaded ad restores that session's saved answers while the session is valid: 60 minutes from the first open. Reopen it with a new controller from `createFormController` for the same creative, as the controller you disposed cannot open again.
  - A newly loaded ad starts blank. The earlier answers stay with the advertiser as a partial response.
  - After the survey was completed, tapping the same ad shows the completed outcome, never a second response.

### Journey surveys

A Journey Takeover can have survey screens. Such a screen is a creative that carries both the survey
descriptor (`formExperience`, type Preference Collector) and Journey metadata (`isJourneyAd()` is
true). Open it exactly like a survey on a standard Ad, with the same controller, steps, states and
tracking. Keep your Journey integration as it is ([Journey Ads](#journey-ads)): the same `sessionId`,
the same `journeyOpt`, the same Journey beacons.

- **Recognise it by `formExperience`, never by `interactiveExperience`.** In this SDK a survey reads as
  unsupported in `interactiveExperience`, so code that routes on that field hides the screen and the
  viewer never sees that stage. A survey screen is never served without its descriptor. Do not rely
  on the template key, the content keys or a click destination (it has none) to recognise it.
- **Declare surveys, on API version 2025-11-01.**
  - Without `enablePreferenceCollector()`, a Journey that has any survey screen is never started for
    this app. The whole Journey is kept out, its other screens included, and the request is served
    ordinary ads, or no ad.
  - The response gives no warning or error about it.
  - The older API version, 2025-01-01, serves no Journey at all.
- **The viewer is past the survey stage as soon as its screen is served.**
  - Stages advance when the engine serves a screen, never on a tracking event. Whether the viewer
    opens the survey, answers it, answers part of it, closes it, or lets it expire, the next Journey
    request of the same session is offered the next stage.
  - Request the next screen as you always do.
- **Survey events never complete a Journey.**
  - A survey screen carries no completion beacon for a survey event, so there is nothing to fire.
  - A Journey that completes on its final stage completes when that stage's screen is served, also
    when it is the survey: `isJourneyCompletion()` is then true.
  - It means the final screen was served, not that the survey was answered.
  - Fire a `custom_event` completion only from `tracking.completions`, as for any Journey.
- **A request that cannot show the survey at its stage** (surveys not declared, or a playground
  request) gets ordinary ads, and the Journey keeps its place: nothing is closed, skipped or counted.
  The next request that can show surveys gets the survey screen.
- **A survey that can no longer serve ends the Journey.**
  - When the advertiser's survey stops being ready, is removed, or its Journey stops being eligible,
    the engine closes that Journey and serves ordinary ads. It never skips the survey stage.
  - Your app sees an ordinary creative, or no ad, on the next request.
- **After a Journey completes**, the next Journey request of the same session can start it again,
  with a new `journeyInstanceId()`. A survey screen then carries a new form instance of the same
  survey. Only the deal's frequency cap, which applies when the request carries a user id, limits
  that.
- **Every serve is a new form instance.** Two serves of the same screen have different
  `formInstanceId`s. Never reuse a controller across serves: create one per creative.
- Never fire a survey's events yourself; fire the Journey's impression and click as for any screen.

```kotlin
package com.example.surveys

import com.admoai.sdk.Admoai
import com.admoai.sdk.interactive.FormExperienceType
import com.admoai.sdk.model.common.JourneyOpt
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.utils.isJourneyAd
import kotlinx.coroutines.flow.first

/** A Journey screen that is a survey: open it like any survey, with a new controller per serve. */
fun isJourneySurvey(creative: Creative): Boolean =
    creative.isJourneyAd() && creative.formExperience?.type == FormExperienceType.PREFERENCE_COLLECTOR

/**
 * The next screen of the viewer's Journey on [placement]. Pass the same [sessionId] every time, and
 * [journeyOpt] from the viewer's current consent (`null` sends none). The stage after a survey comes on
 * the next request, whatever the viewer did with the survey.
 */
suspend fun nextJourneyScreen(placement: String, sessionId: String, journeyOpt: JourneyOpt?): Creative? {
    val sdk = Admoai.getInstance()
    val builder = sdk.createRequestBuilder()
        .addPlacement(key = placement)
        .setSessionId(sessionId)
    if (journeyOpt != null) builder.setJourneyOpt(journeyOpt)
    val request = builder.build()
    return sdk.requestAds(request).first().data?.firstOrNull()?.creatives?.firstOrNull()
}
```

### For AI coding agents

Do:
- Declare with `enablePreferenceCollector()` and send `apiVersion = "2025-11-01"`.
- Read `creative.formExperience`, open it with `createFormController`, and follow Lead Generation steps 3, 4, 6, 7 and 8.
- Read the receipt from `LeadFormState.Submitted.responseId`.
- In a Journey, recognise a survey screen by `formExperience` and `isJourneyAd()`, and request the next stage with the same session whatever the viewer did with the survey.

Do not:
- Add a `LeadFormValueProvider` for surveys, or expect `lookUpValues` to be called.
- Show a creative whose `formExperience` is `null` while it carries an `interactiveExperience`, or one `createFormController` refused.
- Fire step, form or completion events yourself, or add anything to a link.
- Wait for a survey's outcome to advance a Journey, or treat `isJourneyCompletion()` as "the survey was answered".

## Video Ad Support

The SDK supports three video delivery methods:

| Delivery | Response Field | Tracking |
|----------|----------------|----------|
| **JSON** | `video_asset` content key | SDK methods (`fireVideoEvent`) |
| **VAST Tag** | `vast.tagUrl` | IMA SDK automatic or manual HTTP |
| **VAST XML** | `vast.xmlBase64` | Manual HTTP GET |

### Detecting Video Ads

```kotlin
// Check delivery method
val isVideo = creative.delivery == "json" || 
              creative.delivery == "vast_tag" || 
              creative.delivery == "vast_xml"

// Get video URL (JSON delivery)
val videoUrl = creative.contents?.find { it.key == "video_asset" }?.value?.toString()

// Get VAST tag URL
val vastTagUrl = creative.vast?.tagUrl

// Get VAST XML (Base64 encoded)
val vastXmlBase64 = creative.vast?.xmlBase64
```

Helpers in `com.admoai.sdk.utils` read the same data more safely:

```kotlin
creative.isJsonDelivery()      // delivery == "json"
creative.isVastTagDelivery()   // delivery == "vast_tag"
creative.isVastXmlDelivery()   // delivery == "vast_xml"

creative.getVastTagUrl()       // optional mediaType / mediaDelivery filters
creative.getVastXmlBase64()

creative.isSkippable()         // Boolean
creative.getSkipOffset()       // String?, e.g. "5"
```

`isSkippable()` and `getSkipOffset()` read the engine-owned `creative.metadata` first
(`metadata?.isSkippable`, `metadata?.skipOffsetSeconds`), then fall back to the creative's content
fields — accepting either `is_skippable`/`skip_offset` or the camelCase spellings, because the
template field names are author-controlled. For a typed value read
`creative.metadata?.skipOffsetSeconds` (`Int?`) directly; `getSkipOffset()` returns a `String?` for
backwards compatibility.

### Video Tracking Events

**Important**: Always fire the **impression** event first when the ad is displayed, then fire video-specific events as playback progresses.

| Event | When to Fire | Key |
|-------|--------------|-----|
| **Impression** | Ad displayed (before playback) | `default` |
| Start | Video begins playing (0%) | `start` |
| First Quartile | 25% progress | `first_quartile` |
| Midpoint | 50% progress | `midpoint` |
| Third Quartile | 75% progress | `third_quartile` |
| Complete | Video ends (98%) | `complete` |
| Skip | User skips | `skip` |

**Manual tracking** works with any delivery method:

```kotlin
// 1. Fire impression first (when ad is displayed)
sdk.fireImpression(creative.tracking)

// 2. Fire video events as playback progresses
sdk.fireVideoEvent(creative.tracking, "start")
sdk.fireVideoEvent(creative.tracking, "first_quartile")
sdk.fireVideoEvent(creative.tracking, "midpoint")
sdk.fireVideoEvent(creative.tracking, "third_quartile")
sdk.fireVideoEvent(creative.tracking, "complete")
sdk.fireVideoEvent(creative.tracking, "skip")  // if user skips
```

- **JSON delivery**: Tracking URLs are in the response—easiest to use with SDK methods
- **VAST Tag/XML**: Requires fetching the tag URL or decoding Base64 XML to extract tracking URLs, then firing HTTP GET beacons manually

> **Note**: Admoai is OM-compatible and passes verification metadata through VAST `<AdVerifications>` tags. See the [Open Measurement Integration](#open-measurement-integration) section below for implementation guidance.

> **Tip**: For VAST-based ads you may optionally integrate a third-party VAST SDK (e.g. Google IMA) for
> automatic tracking and Open Measurement viewability. That is outside the scope of this SDK; the retired
> sample app (git tag `sample-app-archive`) shows one way to do it.

---

## Open Measurement Integration

Admoai is **OM-compatible** and passes Open Measurement verification metadata through VAST `<AdVerifications>` tags. This section explains how publishers can implement Open Measurement viewability and verification measurement in their apps.

### Roles and Responsibilities

**What Admoai does:**
- Acts as a strict ad server / decision engine
- Includes `<AdVerifications>` tags in VAST responses
- Provides verification metadata via SDK helper methods
- Documents OM integration patterns

**What Admoai does NOT do:**
- Ship an OM SDK or namespaced OM build
- Act as the "OM integration partner" in the trust chain
- Provide IAB OM certification

**What you (the Publisher) must do:**
- Own the OM integration in your app
- Obtain and use your own IAB namespace
- Integrate the IAB OM SDK or OM-compatible video player
- Manage OM session lifecycle (create, start, track events, finish)

> **Important**: Admoai stays out of the OM trust chain. Your app is the OM integration partner and uses your own IAB namespace for all measurements.

---

### Do I Need My Own IAB Namespace?

**Short answer:** No namespace = verification still works, but the SDK owns OM. Namespace = you own OM.

**Detailed explanation:**

You do **not** need your own IAB OM namespace if you use an OM-certified SDK like Google IMA (Path B). In that case, verification vendors (IAS, DoubleVerify, Moat, etc.) will still receive all required measurement data, but the OM integration partner will be the SDK provider (e.g., Google), not your app.

Creating your own IAB OM namespace is **only required** if you want to implement Open Measurement directly (e.g., using ExoPlayer as shown in Path A) and retain full control and ownership of the OM session lifecycle. This gives you complete flexibility over the video player UI and behavior.

**In summary:**
- **Path A (Native OM SDK)**: Requires your own IAB namespace → You own the OM integration
- **Path B (IMA Extension)**: No namespace needed → Google owns the OM integration
- **Path C (JW Player)**: No namespace needed → JW Player owns the OM integration

> If you choose Path A and want full control, proceed to Step 1 below. If you choose Path B or C, skip to their respective implementation sections.

---

### Step 1: Get Your IAB Namespace (Path A Only)

If you're implementing Path A (Native OM SDK), you need to obtain your own namespaced OM SDK from IAB Tech Lab:

1. **Visit the IAB Tech Lab website**: Go to [https://iabtechlab.com/standards/open-measurement-sdk/](https://iabtechlab.com/standards/open-measurement-sdk/)
2. **Click "Download OM SDK"**: This will take you to the compliance portal
3. **Sign in or register**: Create an account if you don't have one already
4. **Navigate to "Open Measurement SDK" section**: Find the SDK download area in your account dashboard
5. **Add a namespace**: Create a unique namespace identifier for your organization (e.g., `com.yourcompany-omid`)
   - Use a simple, recognizable name that represents your organization
   - This namespace identifies you as the OM integration partner
6. **Click "Build Android"**: Generate the Android SDK with your namespace
7. **Download from Android tab**: Download the `.aar` file (e.g., `omsdk-android-1.6.1-YourNamespace.aar`)
8. **Place in your project**: Add the `.aar` file to your app's `libs/` folder

> **Critical**: Your namespace will follow you throughout the OM trust chain. All verification vendors (IAS, DoubleVerify, Moat, etc.) will see your namespace as the OM integration partner, not Admoai.

---

### Step 2: Choose Your Implementation Path

Admoai is OM-compatible and works with any OM integration approach. We recommend the Native OM SDK for maximum flexibility, but you have multiple options:

| Approach | Pros | Cons | Best For |
|----------|------|------|----------|
| **Path A: Native OM SDK** (Recommended) | Full control, better UX, custom UI | More engineering effort | Publishers wanting complete control over video UX |
| **Path B: ExoPlayer + IMA Extension** | OM handled automatically, less code | Less control, IMA watermarks | Publishers prioritizing speed over customization |
| **Path C: JW Player** | Commercial support, OM built-in | License cost, vendor lock-in | Publishers wanting commercial-grade video player with support |

---

### Path A: Native OM SDK Integration (Recommended for Best UX)

Use this approach for full control over video playback and custom UI.

#### 1. Add the IAB OM SDK to your project

After downloading the namespaced OM SDK `.aar` from IAB:

```gradle
// In your app/build.gradle.kts
dependencies {
    implementation(files("libs/omsdk-android-1.4.x-YourNamespace.aar"))
    implementation("androidx.media3:media3-exoplayer:1.2.0")
    implementation("androidx.media3:media3-ui:1.2.0")
}
```

#### 2. Extract verification resources from Admoai

```kotlin
import com.admoai.sdk.utils.getVerificationResources
import com.admoai.sdk.utils.hasOMVerification
import com.iab.omid.library.yournamespace.* // Your IAB namespace

// Get creative from Admoai SDK
val creative = response.data?.firstOrNull()?.creatives?.firstOrNull()

// Check if OM verification is available
if (creative?.hasOMVerification() == true) {
    val verificationResources = creative.getVerificationResources()
    // Proceed with OM session creation
}
```

#### 3. Create and start OM session

```kotlin
import com.iab.omid.library.yournamespace.adsession.*
import com.iab.omid.library.yournamespace.ScriptInjector
import android.webkit.WebView

class VideoAdPlayer {
    
    private var omAdSession: AdSession? = null
    private var omAdEvents: AdEvents? = null
    private var omMediaEvents: MediaEvents? = null
    
    fun setupOMSession(creative: Creative, videoView: View) {
        if (!creative.hasOMVerification()) return
        
        // 1. Activate OM SDK (once per app lifecycle)
        Omid.activate(context)
        
        // 2. Create Partner (your company info)
        val partner = Partner.createPartner(
            "YourCompany",      // Your company name
            "1.0.0"             // Your app version
        )
        
        // 3. Extract verification scripts from Admoai
        val verificationResources = creative.getVerificationResources() ?: return
        val verificationScripts = verificationResources.map { resource ->
            // Create VerificationScriptResource for each vendor
            VerificationScriptResource.createVerificationScriptResourceWithParameters(
                resource.vendorKey,
                URL(resource.scriptUrl),
                resource.verificationParameters ?: ""
            )
        }
        
        // 4. Create AdSessionContext
        val adSessionContext = AdSessionContext.createNativeAdSessionContext(
            partner,
            ScriptInjector.injectScriptContentIntoHtml(
                Omid.getJsServiceContent(context),
                "<html><head></head><body></body></html>"
            ),
            verificationScripts,
            null,   // contentUrl (optional)
            null    // customReferenceData (optional)
        )
        
        // 5. Create AdSessionConfiguration
        val config = AdSessionConfiguration.createAdSessionConfiguration(
            CreativeType.VIDEO,
            ImpressionType.BEGIN_TO_RENDER,
            Owner.NATIVE,          // You own OM events
            Owner.NONE,            // No external video events owner
            false                  // Not isolated
        )
        
        // 6. Create AdSession
        omAdSession = AdSession.createAdSession(config, adSessionContext)
        
        // 7. Register video view
        omAdSession?.registerAdView(videoView)
        
        // 8. Create event trackers
        omAdEvents = AdEvents.createAdEvents(omAdSession)
        omMediaEvents = MediaEvents.createMediaEvents(omAdSession)
        
        // 9. Start session
        omAdSession?.start()
        
        // 10. Fire loaded event
        omAdEvents?.loaded(
            VastProperties.createVastPropertiesForNonSkippableMedia(
                isAutoPlay = true,
                Position.STANDALONE
            )
        )
    }
    
    fun onVideoStarted() {
        omMediaEvents?.start(duration = 30.0f, videoPlayerVolume = 1.0f)
        omAdEvents?.impressionOccurred()
    }
    
    fun onVideoProgress(currentTime: Float) {
        // Track quartiles
        val progress = currentTime / videoDuration
        when {
            progress >= 0.25 && !firstQuartileFired -> {
                omMediaEvents?.firstQuartile()
                firstQuartileFired = true
            }
            progress >= 0.5 && !midpointFired -> {
                omMediaEvents?.midpoint()
                midpointFired = true
            }
            progress >= 0.75 && !thirdQuartileFired -> {
                omMediaEvents?.thirdQuartile()
                thirdQuartileFired = true
            }
        }
    }
    
    fun onVideoCompleted() {
        omMediaEvents?.complete()
        omAdSession?.finish()
    }
    
    fun onVideoSkipped() {
        omMediaEvents?.skipped()
        omAdSession?.finish()
    }
    
    fun cleanup() {
        omAdSession?.finish()
        omAdSession = null
        omAdEvents = null
        omMediaEvents = null
    }
}
```

#### 4. Integrate with ExoPlayer

```kotlin
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class VideoAdActivity : AppCompatActivity() {
    
    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var videoAdPlayer: VideoAdPlayer
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Setup ExoPlayer
        player = ExoPlayer.Builder(this).build()
        playerView = findViewById(R.id.player_view)
        playerView.player = player
        
        // Get creative from Admoai SDK
        val creative = getCreativeFromAdmoai()
        
        // Setup OM session
        videoAdPlayer = VideoAdPlayer()
        videoAdPlayer.setupOMSession(creative, playerView.videoSurfaceView!!)
        
        // Setup video URL (VAST or JSON delivery)
        val videoUrl = when {
            creative.isVastTagDelivery() -> {
                // Fetch and parse VAST XML to get MediaFile URL
                fetchVastAndExtractMediaUrl(creative.vast?.tagUrl)
            }
            creative.isVastXmlDelivery() -> {
                // Decode Base64 VAST XML and extract MediaFile URL
                parseVastXmlAndExtractMediaUrl(creative.vast?.xmlBase64)
            }
            else -> {
                // JSON delivery: direct video URL
                creative.contents?.find { it.key == "video_asset" }?.value?.toString()
            }
        }
        
        // Load video
        val mediaItem = MediaItem.fromUri(videoUrl!!)
        player.setMediaItem(mediaItem)
        player.prepare()
        
        // Listen to playback events
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        if (player.isPlaying) {
                            videoAdPlayer.onVideoStarted()
                        }
                    }
                }
            }
            
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    startProgressTracking()
                }
            }
        })
        
        player.play()
    }
    
    private fun startProgressTracking() {
        // Update OM session with video progress
        handler.postDelayed(object : Runnable {
            override fun run() {
                val currentTime = player.currentPosition / 1000f
                videoAdPlayer.onVideoProgress(currentTime)
                handler.postDelayed(this, 250) // Check every 250ms
            }
        }, 250)
    }
    
    override fun onDestroy() {
        super.onDestroy()
        videoAdPlayer.cleanup()
        player.release()
    }
}
```

---

### Path B: ExoPlayer + IMA Extension (Convenience Path)

Use this approach if you want OM handled automatically with less code, at the cost of less UI control.

#### 1. Add dependencies

```gradle
dependencies {
    implementation("androidx.media3:media3-exoplayer:1.2.0")
    implementation("androidx.media3:media3-ui:1.2.0")
    implementation("androidx.media3:media3-exoplayer-ima:1.2.0")
}
```

#### 2. Setup IMA with OM support

```kotlin
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ima.ImaAdsLoader
import androidx.media3.ui.PlayerView
import com.google.ads.interactivemedia.v3.api.ImaSdkSettings

class VideoAdActivity : AppCompatActivity() {
    
    private lateinit var player: ExoPlayer
    private lateinit var adsLoader: ImaAdsLoader
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Get creative from Admoai SDK
        val creative = getCreativeFromAdmoai()
        
        // Setup IMA with OM enabled
        val imaSdkSettings = ImaSdkSettings().apply {
            enableOmid = true  // Enable OM in IMA
        }
        
        adsLoader = ImaAdsLoader.Builder(this)
            .setImaSdkSettings(imaSdkSettings)
            .build()
        
        // Setup ExoPlayer with IMA
        player = ExoPlayer.Builder(this)
            .build()
            .also { exoPlayer ->
                exoPlayer.setAdsLoader(adsLoader)
            }
        
        val playerView: PlayerView = findViewById(R.id.player_view)
        playerView.player = player
        
        // Get VAST tag URL from Admoai creative
        val vastTagUrl = creative.vast?.tagUrl
        
        // Create ad tag data source
        val adTagUri = Uri.parse(vastTagUrl)
        val adTagDataSpec = DataSpec(adTagUri)
        
        // Load VAST ad
        adsLoader.setAdTagDataSpec(adTagDataSpec)
        
        // Prepare player
        player.prepare()
        player.play()
    }
    
    override fun onDestroy() {
        super.onDestroy()
        adsLoader.release()
        player.release()
    }
}
```

> **Note on IMA**: Google IMA automatically handles OM session creation when `enableOmid = true` and VAST includes `<AdVerifications>` tags. However, you get less control over UI (IMA shows watermarks, "Learn More" buttons, and default skip buttons). For custom video UX, use Path A.

---

### Accessing Admoai's Verification Metadata

Regardless of which path you choose, Admoai provides helper methods to access OM verification data:

```kotlin
import com.admoai.sdk.utils.hasOMVerification
import com.admoai.sdk.utils.getVerificationResources

// Check if creative has OM verification
if (creative.hasOMVerification()) {
    val resources = creative.getVerificationResources()
    
    resources?.forEach { resource ->
        println("Vendor: ${resource.vendorKey}")           // e.g., "company.com-omid"
        println("Script URL: ${resource.scriptUrl}")       // e.g., "https://verification.ias.com/..."
        println("Parameters: ${resource.verificationParameters}")  // e.g., "anId=123&advId=789"
    }
}
```

#### VerificationScriptResource Properties

| Property | Type | Description |
|----------|------|-------------|
| `vendorKey` | String | Vendor identifier (e.g., "ias", "doubleverify", "moat") |
| `scriptUrl` | String | URL to verification JavaScript that OM SDK will load |
| `verificationParameters` | String? | Query parameters for verification session |

---

### VAST `<AdVerifications>` Handling

When you use VAST Tag or VAST XML delivery, Admoai includes `<AdVerifications>` in the VAST response:

```xml
<VAST version="4.2">
  <Ad>
    <InLine>
      <AdVerifications>
        <Verification vendor="company.com-omid">
          <JavaScriptResource apiFramework="omid" browserOptional="true">
            <![CDATA[https://verification.ias.com/omid_verification.js]]>
          </JavaScriptResource>
          <VerificationParameters>
            <![CDATA[anId=123&advId=789&creativeId=456]]>
          </VerificationParameters>
        </Verification>
      </AdVerifications>
      <!-- Linear creative, tracking, media files, etc. -->
    </InLine>
  </Ad>
</VAST>
```

- **Path A (Native OM SDK)**: Parse VAST yourself, extract `<AdVerifications>`, map to OM SDK `VerificationScriptResource` objects
- **Path B (IMA Extension)**: IMA automatically parses `<AdVerifications>` and creates OM sessions

---

### Testing Your OM Integration

**Use OM SDK validation**: The IAB OM SDK includes validation modes to verify your integration

---

### Summary

- **Admoai is OM-compatible**: We pass verification metadata via VAST `<AdVerifications>` and SDK helpers
- **Publishers own OM integration**: Publisher's app is the OM integration partner with your own IAB namespace
- **Two paths available**: Native OM SDK (full control) or ExoPlayer + IMA (convenience)
- **Admoai stays out of the trust chain**: We're a strict ad server; you're responsible for OM implementation

> [!WARNING]
> **OM Certification Notice**: The Admoai SDK provides Open Measurement verification data as received from the
> ad server, but **the SDK itself is not OM certified**. Publishers must ensure their implementation with
> third-party verification providers (such as IAS or DoubleVerify) complies with Open Measurement standards and
> requirements. Admoai acts as a strict ad server only; publishers are responsible for the proper
> implementation of their OM integration.

---

## Default Configuration Helpers

Auto-populate device and app information:

```kotlin
// Device info (model, OS, manufacturer, etc.)
sdk.setDeviceConfig(DeviceConfig.systemDefault())

// App info (name, version, identifier, etc.)
sdk.setAppConfig(AppConfig.systemDefault())
```

---

## Configuration Reference

### SDKConfig

| Parameter | Type | Default | Description |
|-----------|------|---------|-------------|
| `baseUrl` | String | Required | Decision Engine API endpoint |
| `apiVersion` | String? | `null` | Engine API version. `"2025-11-01"` gates Journey Ads, video ads, POI / destination targeting, mid-flight campaign changes, Open Measurement and the format filter |
| `enableLogging` | Boolean | `false` | Enable debug logging |
| `defaultLanguage` | String? | `null` | Default language for requests |
| `networkRequestTimeoutMs` | Long | `10000` | HTTP request timeout (ms) |
| `networkConnectTimeoutMs` | Long | `10000` | Connection timeout (ms) |
| `networkSocketTimeoutMs` | Long | `10000` | Socket timeout (ms) |

### PlacementFormat

| Value | Description |
|-------|-------------|
| `PlacementFormat.NATIVE` | Request native ads only |
| `PlacementFormat.VIDEO` | Request video ads only |
| `null` | Request any format (default, recommended) |

> **Note**: Format filter requires `apiVersion = "2025-11-01"` or later.

---

## Thread Safety

The SDK is designed for concurrent use:

- Singleton pattern with thread-safe initialization
- Configuration changes are mutex-protected
- All network calls are non-blocking (Kotlin Flow)

---

## Proguard / R8

If using code shrinking, add these rules:

```proguard
-keep class com.admoai.sdk.** { *; }
-keepclassmembers class com.admoai.sdk.model.** { *; }
```

---

## Support

- **Email**: support@admoai.com

---

## License

Copyright 2025 Admoai Inc. All rights reserved.
