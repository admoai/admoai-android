# AdMoai Android SDK

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)
[![Android API](https://img.shields.io/badge/API-24%2B-brightgreen.svg?style=flat)](https://android-arsenal.com/api?level=24)
[![Kotlin](https://img.shields.io/badge/kotlin-1.8+-blue.svg?logo=kotlin)](http://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Ready-green)](https://developer.android.com/jetpack/compose)
[![Conventional Commits](https://img.shields.io/badge/Conventional%20Commits-1.0.0-yellow.svg)](https://conventionalcommits.org)

AdMoai Android SDK provides a comprehensive native advertising solution for Android applications. Built with modern Android development practices, it offers seamless integration of ads with advanced targeting capabilities and full Jetpack Compose support.

## Features

- **Native Ad Formats** - Seamlessly integrated native advertising
- **Journey Ads** - Multi-stage, single-advertiser takeovers across one user activity
- **Lead Generation forms** - A native creative whose tap opens a form inside your app.
  Read [Lead Generation forms](#lead-generation-forms) before integrating: your app fires the
  creative's impression and its one click, and the SDK drives the form
- **Sponsored Pin Locations** - Promote an advertiser's real places as pins on your map.
  Read [Sponsored Pin Locations](./sdk/README.md#sponsored-pin-locations) before integrating:
  the SDK renders nothing and never infers that a pin was seen, so the measurement contract
  is yours to honour
- **Audience Signals** - Send Standard audience keys and your own segment codes so advertisers
  can target your users the same way across publishers.
  Read [Audience Signals](./sdk/README.md#audience-signals): you compute the values, the SDK
  only sends them
- **Admoai Standard Formats** - Native Display, Carousel, Tap-to-expand, Branded Assets, Standard Video and
  templates based on a standard. Read [Admoai standard formats](./sdk/README.md#admoai-standard-formats):
  the SDK draws none of them, so the guide shows the rendering and the tracking calls for each
- **Advanced Targeting** - Geo, location, destination, and custom targeting options
- **Jetpack Compose** - First-class Compose support with `rememberAdState`
- **GDPR Compliance** - Built-in user consent management
- **Event Tracking** - Comprehensive impression and click tracking
- **Flexible Templates** - Customizable ad layouts and formats
- **Kotlin-First** - Built for modern Android development

## Requirements

- **Android API 24+** (Android 7.0)
- **Kotlin 1.8+**
- **Jetpack Compose** (optional, for Compose integration)

## Installation

The AdMoai Android SDK is available on Maven Central for easy integration.

### Maven Central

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

## Quick Start

```kotlin
// 1. Initialize the SDK (no Context required)
Admoai.initialize(
    SDKConfig(
        baseUrl = "https://api.admoai.com",
        apiVersion = "2025-11-01"   // gates Journey Ads, video, POI targeting, mid-flight changes, Open Measurement
    )
)
val sdk = Admoai.getInstance()

// 2. Build an ad request
val request = sdk.createRequestBuilder()
    .addPlacement(key = "home_feed", count = 1)
    .build()

// 3. Request ads — requestAds returns a Flow<DecisionResponse> that emits once
sdk.requestAds(request).collect { response ->
    val creative = response.data?.firstOrNull()?.creatives?.firstOrNull() ?: return@collect
    sdk.fireImpression(creative.tracking)
}
```

### Jetpack Compose Integration

```kotlin
@Composable
fun MyAdScreen() {
    val adState by rememberAdState(decisionRequest)
    
    when (adState) {
        is AdState.Success -> {
            // Display your ads
        }
        is AdState.Loading -> {
            CircularProgressIndicator()
        }
        // Handle other states...
    }
}
```

## API version

`apiVersion` is optional. From 4 January 2027 an app that sets none is served by `2025-11-01`, the
engine's new default; setting `"2025-11-01"` keeps the same answers whatever the default is, and
`"2025-01-01"` keeps working until that version is retired. What changes for an app that sets no
`apiVersion`, with an example, is in [API version](sdk/README.md#api-version).

## Journey Ads

Journey Ads are single-brand, multi-stage experiences that follow a user across one activity, sold
as a single deal. All Journey logic — eligibility, stage progression, takeover protection,
completion and billing — is owned by the Decision Engine; the SDK forwards your `sessionId` and
`journeyOpt`, exposes read-only journey metadata, and fires only the beacons you ask it to.

**Journey Ads put a new obligation on your app: the same `sessionId` on every request of a user's
activity.** Get it wrong and journeys silently never progress — no error, no warning.

> 📖 **The full integration guide lives in [`sdk/README.md` → Journey Ads](./sdk/README.md#journey-ads).**
> It is the single source of truth and covers the commercial model, what a session actually is, the
> `sessionId` contract, opt-in/opt-out, completion, no-ad handling, idle expiry, frequency capping,
> a pre-launch checklist, a glossary and an FAQ. This page deliberately does not summarise it —
> a partial copy would drift out of date and mislead.


## Sponsored Pin Locations

Sponsored Pin Locations promote an advertiser's real places — shops, branches, pickup points —
as pins on your map. The advertiser maintains the places in the Ad Manager; your request says
where the viewer is looking and how far, and the Decision Engine answers with the nearest of
that advertiser's pins, each carrying its own image, headline, call to action and destination.

**Sponsored Pin Locations put two obligations on your app.** First, the API version must be
`2025-11-01` (set `apiVersion = "2025-11-01"`, or leave it unset from 4 January 2027) — on `2025-01-01`
no pins come back at all, and the response is a perfectly ordinary ad
with no error and no warning. Second, the SDK renders nothing and never infers that a pin was
seen: which pin became visible, and whether an action was a look or a decision, are yours to
report. A tap that opens a card is free; a click that opens the shop is billable.

> 📖 **The full integration guide lives in [`sdk/README.md` → Sponsored Pin Locations](./sdk/README.md#sponsored-pin-locations).**
> It is the single source of truth and covers the distance search, the `matchedPoints` contract,
> which beacon to fire for a view, a tap and a destination click, and why attribution is per
> location. This page deliberately does not summarise it — a partial copy would drift out of
> date and mislead.


## Lead Generation forms

A Lead Generation creative is a native creative whose tap opens a form that Admoai hosts. The form
runs inside your app, inline in the creative's card or full screen. The viewer fills it in without
leaving your app, prefilled with the Standard values you hold (name, email, phone and four more;
there are no Custom keys), and the lead goes to the advertiser.

**Lead Generation forms put four obligations on your app.**
1. Opt in with `enableInteractiveExperiences` on `apiVersion = "2025-11-01"`.
2. Fire the creative's impression and its **one** click yourself. Call `open()` first, and fire the
   click only when the form will open.
3. Show your own loading and retry UI, and answer every `LeadFormState`.
4. Open the form's links in a Custom Tab, and close forms when the signed-in user changes.

The SDK prepares the form hidden, prefills it after the tap, reports its form events and recovers
from failures. It never fires the click and never shows a form the viewer did not ask for.
SDK 1.10.0 or newer is required.

> 📖 **The full integration guide lives in [`sdk/README.md` → Lead Generation forms](./sdk/README.md#lead-generation-forms).**
> It is written so a developer, or the AI coding agent they point at it, can implement from it alone:
> requirements and imports, a compile-ready quick start (full screen and inline), the seven Standard
> keys, the descriptor and its 15-minute deadline, prewarm, the tap order, values, every state, every
> close path, the Website button, a request-to-tracking table, every error code, Journey Lead Forms,
> rotation and process death, and testing. This page deliberately does not summarise it: a partial
> copy would drift out of date and mislead.


## Audience Signals

Audience Signals let advertisers target your users by the same eight Standard keys on every
publisher: age group, gender, account type, subscription status, account tenure, activity in 30 days,
last activity, and your own segment codes. You work out which bucket applies from your own
first-party data; the SDK only sends what you give it, and never infers or calculates a value.

**Audience Signals put two obligations on your app.** First, the values and segment codes are
yours to compute and, for segments, to register in the Ad Manager before sending. Second,
`apiVersion` must be `2025-11-01` for the keys to be reported as audience dimensions; on older
versions they still target, but are not reported that way.

A request with Standard keys, publisher segments and device carrier and category:

```kotlin
// Opt-in: only systemDefault(context) collects carrier and category.
sdk.setDeviceConfig(DeviceConfig.systemDefault(context))

val request = sdk.createRequestBuilder()
    .addPlacement(key = "home")
    .setAgeGroup(AgeGroup.AGE_25_34)                      // targeting.custom: age_group = "25_34"
    .setPublisherSegments(listOf("vip", "commuter"))      // ≤ 20 codes, each ≤ 32 chars, [a-zA-Z0-9_]
    .build()
// device carries "carrier" and "category" (e.g. "Movistar", "phone"); each is left out on its own
// when it cannot be read (a Wi-Fi-only tablet sends "category": "tablet" and no carrier)
```

> 📖 **The full integration guide lives in [`sdk/README.md` → Audience Signals](./sdk/README.md#audience-signals).**
> It covers each helper and its values, publisher segment rules (set, clear, reset, limits), device
> carrier and category (opt-in, manual values, absence), a worked request and a pre-launch checklist.

## Documentation

- **[SDK Documentation](./sdk/README.md)** - Complete API reference and integration guide

## Project Structure

```
admoai-android/
├── README.md ← You are here
└── sdk/
    └── README.md ← SDK-specific setup & API
```

## Development

### Building the Project

```bash
# Clone the repository
git clone https://github.com/admoai/admoai-android.git
cd admoai-android

# Build the SDK
./gradlew clean build

# Run tests
./gradlew test
```

### Sample App

The sample app was removed on 2026-10-21: it had fallen behind the SDK's features. The
[SDK documentation](./sdk/README.md) is the reference integration. Its last version is kept
under the git tag `sample-app-archive`; to bring it back:

```bash
git fetch origin tag sample-app-archive
git checkout sample-app-archive -- sample
# then re-add include(":sample") and project(":sample").projectDir = file("sample") to settings.gradle.kts
```

## Contributing

We welcome contributions! Please see our [Contributing Guidelines](CONTRIBUTING.md) for details on:

- How to submit Pull Requests
- Commit message conventions (Conventional Commits)
- Code style and testing requirements
- Development workflow

## License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

## Support

- **Documentation**: [SDK README](./sdk/README.md)
- **Issues**: [GitHub Issues](https://github.com/admoai/admoai-android/issues)
- **Email**: support@admoai.com

---

**Built with ❤️ by the Admoai Team**
