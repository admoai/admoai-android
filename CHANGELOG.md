# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.13.0](https://github.com/admoai/admoai-android/compare/v1.12.1...v1.13.0) (2026-12-25)


### Added

* **save-to-wallet-ads:** an app declares that it shows Save to Wallet ads ([#212](https://github.com/admoai/admoai-android/issues/212)) ([5f14c7b](https://github.com/admoai/admoai-android/commit/5f14c7b3228566240dfe9054d44efaa3f041c693))

## [1.12.1](https://github.com/admoai/admoai-android/compare/v1.12.0...v1.12.1) (2026-12-17)


### Fixed

* **interactive:** a survey the viewer opened reopens from the same creative after the serve deadline ([#205](https://github.com/admoai/admoai-android/issues/205)) ([c6e37d2](https://github.com/admoai/admoai-android/commit/c6e37d260f5f19a996f126c0819c0e3339e8728b))


### Documentation

* **readme:** journey surveys, and four survey guide gaps from the developer audit ([#203](https://github.com/admoai/admoai-android/issues/203)) ([cc0774c](https://github.com/admoai/admoai-android/commit/cc0774c655c1d294b92978d876850508fd2a24f3))

## [1.12.0](https://github.com/admoai/admoai-android/compare/v1.11.0...v1.12.0) (2026-12-12)


### Added

* **interactive:** a general form entry point opens surveys on the existing controller ([#188](https://github.com/admoai/admoai-android/issues/188)) ([1f18f6c](https://github.com/admoai/admoai-android/commit/1f18f6cf40221668abb00c5aec08afd1f56236b1))
* **interactive:** a survey reports each step reached once, and recovers like a lead form ([#190](https://github.com/admoai/admoai-android/issues/190)) ([001490a](https://github.com/admoai/admoai-android/commit/001490aa99c9e9f28fbf21ca1dadc6a0ff15ec43))
* **interactive:** an app declares Preference Collector surveys and reads a survey creative ([#186](https://github.com/admoai/admoai-android/issues/186)) ([4a63cc6](https://github.com/admoai/admoai-android/commit/4a63cc6bcb78f67d0b0538a26fc68af02330b83d))
* trackSlideChange reports a carousel move as the user's or automatic ([593401e](https://github.com/admoai/admoai-android/commit/593401e33336077fce05634c29d8f9d649962dbd))


### Documentation

* **readme:** a how-to for Preference Collector surveys, compiled with the previous release's listing ([#192](https://github.com/admoai/admoai-android/issues/192)) ([8871f49](https://github.com/admoai/admoai-android/commit/8871f492a345c8851e57ef50a37b4879f52344e7))
* **readme:** a survey page that answers a 4xx other than 408 or 429 is not retryable ([#195](https://github.com/admoai/admoai-android/issues/195)) ([6a35d35](https://github.com/admoai/admoai-android/commit/6a35d35180fb31ca7ea0988bde9527b92a8ed150))

## [1.11.0](https://github.com/admoai/admoai-android/compare/v1.10.0...v1.11.0) (2026-12-07)


### Added

* time each decision request and add the timing values to its first-party tracking events ([#179](https://github.com/admoai/admoai-android/issues/179)) ([4f3ebd4](https://github.com/admoai/admoai-android/commit/4f3ebd4d5fe9ae09f83247362a9dd17618ceb8d4))


### Documentation

* **readme:** the engine reads the non-binary gender spellings as other ([#183](https://github.com/admoai/admoai-android/issues/183)) ([d6f34b9](https://github.com/admoai/admoai-android/commit/d6f34b9ae614fb3f19cdb83952d75f2dcba44f64))

## [1.10.0](https://github.com/admoai/admoai-android/compare/v1.9.0...v1.10.0) (2026-12-03)


### Added

* lead generation bridge protocol read from the shared contract pack ([#161](https://github.com/admoai/admoai-android/issues/161)) ([9ae783e](https://github.com/admoai/admoai-android/commit/9ae783e5862f17bb368407b1ff96c6141c2ed2da)), closes [#160](https://github.com/admoai/admoai-android/issues/160)
* lead generation form controller and secure form view ([#159](https://github.com/admoai/admoai-android/issues/159)) ([c5b7849](https://github.com/admoai/admoai-android/commit/c5b7849cc0beeebaf49f19a23b86757eac53efba)), closes [#158](https://github.com/admoai/admoai-android/issues/158)
* lead generation forms README how-to and a stable public API ([#165](https://github.com/admoai/admoai-android/issues/165)) ([cb88792](https://github.com/admoai/admoai-android/commit/cb88792b2a890f1e604425ff7cdedb4c14b38998))
* lead generation opt-in, keys-only availability and per-creative descriptor ([#157](https://github.com/admoai/admoai-android/issues/157)) ([5cf09af](https://github.com/admoai/admoai-android/commit/5cf09af8d76049e212c20ad98ab48532f53d21a0))
* lead generation prefill, form events, hidden-form bound and user-change disposal ([#163](https://github.com/admoai/admoai-android/issues/163)) ([5a6defd](https://github.com/admoai/admoai-android/commit/5a6defd87e417009f5d2545d2ba0edbbc3f715b5)), closes [#162](https://github.com/admoai/admoai-android/issues/162)


### Fixed

* lead generation controller recovers from every failure the audit found ([#171](https://github.com/admoai/admoai-android/issues/171)) ([0447da8](https://github.com/admoai/admoai-android/commit/0447da83b5893213fdede78d2c44bd358f11e7b6)), closes [#169](https://github.com/admoai/admoai-android/issues/169)
* the lead generation visible bound counts only the time the form is on screen ([#174](https://github.com/admoai/admoai-android/issues/174)) ([7557997](https://github.com/admoai/admoai-android/commit/75579973a37135cc33ff39c1b2b0ee3f3d78cd3f)), closes [#173](https://github.com/admoai/admoai-android/issues/173)


### Documentation

* guide every standard format and templates based on a standard ([#153](https://github.com/admoai/admoai-android/issues/153)) ([7c4b4fc](https://github.com/admoai/admoai-android/commit/7c4b4fc4c1e43f3dc2e7f3759b8ce0b2e297a3c0))
* lead generation forms guide an ai agent can implement from alone ([#172](https://github.com/admoai/admoai-android/issues/172)) ([12fe418](https://github.com/admoai/admoai-android/commit/12fe4189b95b8cf7bc17a4006c538bf3664b0002))
* lead generation step 1 says the opt-in decides serving and the key list never does ([#177](https://github.com/admoai/admoai-android/issues/177)) ([310758c](https://github.com/admoai/admoai-android/commit/310758cedb394a1179a89ef142f7d20f8b23b369)), closes [#176](https://github.com/admoai/admoai-android/issues/176)

## [1.9.0](https://github.com/admoai/admoai-android/compare/v1.8.0...v1.9.0) (2026-11-19)


### Added

* carrier and category collection ([#138](https://github.com/admoai/admoai-android/issues/138)) ([49ea261](https://github.com/admoai/admoai-android/commit/49ea261a41d30280bf42c1b713b3f835ebb5898c))
* scenarios runner executes device and segment scenarios, and the audience signals guide ([#142](https://github.com/admoai/admoai-android/issues/142)) ([bd84d1a](https://github.com/admoai/admoai-android/commit/bd84d1ac4397e085bc3c84cdb11488f2b6e697ef))
* the activity presets activity_frequency_30d and last_activity_recency replace the trip ones ([b671b46](https://github.com/admoai/admoai-android/commit/b671b46773ca9fca0d028a4903139a2bd647d07c))
* typed audience targeting helpers and device model ([#136](https://github.com/admoai/admoai-android/issues/136)) ([7572cf3](https://github.com/admoai/admoai-android/commit/7572cf340718f219cdb2d54e5cd54db3efc1c85f))


### Fixed

* 4xx errors carry the engine's error codes in AdMoaiNetworkException.errors ([63af895](https://github.com/admoai/admoai-android/commit/63af89551b878fcffd34b3d86930ee8f203dead5))
* Java callers can call DeviceConfig.systemDefault(null) again ([63af895](https://github.com/admoai/admoai-android/commit/63af89551b878fcffd34b3d86930ee8f203dead5))
* the request and its device reads are built off the caller's thread ([63af895](https://github.com/admoai/admoai-android/commit/63af89551b878fcffd34b3d86930ee8f203dead5))


### Documentation

* README sections for Carousel and Branded Assets ([b671b46](https://github.com/admoai/admoai-android/commit/b671b46773ca9fca0d028a4903139a2bd647d07c))
* the Standard keys and publisher segments need Audience Signals enabled for the workspace ([#145](https://github.com/admoai/admoai-android/issues/145)) ([1d3a63e](https://github.com/admoai/admoai-android/commit/1d3a63e989da3edf83299db470d7bbcc331a5687))
* what each audience value means, reading the error code, and setCustomTargets dropping the Standard keys ([63af895](https://github.com/admoai/admoai-android/commit/63af89551b878fcffd34b3d86930ee8f203dead5))

## [1.8.0](https://github.com/admoai/admoai-android/compare/v1.7.2...v1.8.0) (2026-11-10)


### Added

* expose standard format metadata and carousel slides. Compatibility: apps and libraries compiled against 1.7.2 keep working; Java code that calls `new CreativeMetadata(...)` with the 1.7.2 arguments must now pass the four new ones (`effectiveStandardFormatKey`, `effectiveStandardFormatVersion`, `templateSource`, `assetContext`; `null` keeps the old behaviour), and `CreativeMetadata.copy(...)` gains those four parameters ([fbc8a50](https://github.com/admoai/admoai-android/commit/fbc8a506af1657bb26c4e7607a221d76f76012e6))
* expose the creative's asset context and run the live standard-format and Carousel scenarios ([#130](https://github.com/admoai/admoai-android/issues/130)) ([17decaf](https://github.com/admoai/admoai-android/commit/17decaf83593e7d4aad0463a14a90ae26f0bc85e))
* slide view and click helpers with per-response dedup ([#124](https://github.com/admoai/admoai-android/issues/124)) ([86d16e8](https://github.com/admoai/admoai-android/commit/86d16e862bbeaba0dac2afea238d9b907da7a1ba))


### Fixed

* a slide tap sends only its default click, and a view only its slide_view ([#131](https://github.com/admoai/admoai-android/issues/131)) ([f31199a](https://github.com/admoai/admoai-android/commit/f31199a6859dcb81700c4903cfc9df4ed6810543))

## [1.7.2](https://github.com/admoai/admoai-android/compare/v1.7.1...v1.7.2) (2026-10-22)


### Changed

* remove the sample app; it is archived under the tag sample-app-archive ([#115](https://github.com/admoai/admoai-android/issues/115)) ([a99412f](https://github.com/admoai/admoai-android/commit/a99412f6718f614d40fd426eb2a2b9dcad8e34c1))
* review each PR once with CodeRabbit, not on every push ([#121](https://github.com/admoai/admoai-android/issues/121)) ([d73b3bc](https://github.com/admoai/admoai-android/commit/d73b3bcc9f0d40c93eacdf4edc1d1f882d0361b8))
* review on demand with CodeRabbit, and skip the automation bot's PRs ([#120](https://github.com/admoai/admoai-android/issues/120)) ([7da37ef](https://github.com/admoai/admoai-android/commit/7da37eff86c74d8877ffde653e9e8fefea27f1ee))


### Documentation

* **e2e:** point at make sdk-live, the one command that runs all three SDKs' live suites ([#103](https://github.com/admoai/admoai-android/issues/103)) ([15fc7c8](https://github.com/admoai/admoai-android/commit/15fc7c8a4f929e8295112bea369d646dfe363a77))

## [1.7.1](https://github.com/admoai/admoai-android/compare/v1.7.0...v1.7.1) (2026-10-20)


### Fixed

* a re-rendered pin no longer re-sends its view beacon; reported pin_view counts are unchanged ([#95](https://github.com/admoai/admoai-android/issues/95)) ([a2ee1d6](https://github.com/admoai/admoai-android/commit/a2ee1d61d49b0f35c1174cba15cab5465af9feef))


### Documentation

* **readme:** surface Sponsored Pin Locations on the project README ([#93](https://github.com/admoai/admoai-android/issues/93)) ([af1ff55](https://github.com/admoai/admoai-android/commit/af1ff55412b75a8f31bae8286c698333ea5ea6d3))

## [1.7.0](https://github.com/admoai/admoai-android/compare/v1.6.1...v1.7.0) (2026-10-13)


### Added

* sponsored pin distance search, matched points and point-level tracking ([#88](https://github.com/admoai/admoai-android/issues/88)) ([c604dba](https://github.com/admoai/admoai-android/commit/c604dba4563a0788ec6bb30288d585663e2121c7))


### Fixed

* the click beacon no longer follows the tracking redirect ([#91](https://github.com/admoai/admoai-android/issues/91)) ([64de18c](https://github.com/admoai/admoai-android/commit/64de18c4b6fc3a017b4693aaea31e24eff08dc88)), closes [#83](https://github.com/admoai/admoai-android/issues/83)
* the Sponsored Pin search reached the builder but never the wire ([#90](https://github.com/admoai/admoai-android/issues/90)) ([a7a566a](https://github.com/admoai/admoai-android/commit/a7a566a7e8c4bde33c21bf0f4c8dc4e12822f765))


### Documentation

* say that a Sponsored Pin campaign needs a distance search to serve ([#89](https://github.com/admoai/admoai-android/issues/89)) ([cd6cd10](https://github.com/admoai/admoai-android/commit/cd6cd10cb40123a3520cd34e5122abcb671896f1))

## [1.6.1](https://github.com/admoai/admoai-android/compare/v1.6.0...v1.6.1) (2026-09-22)


### Fixed

* reject tracker URLs with embedded credentials or fragments ([#86](https://github.com/admoai/admoai-android/issues/86)) ([72ff6bc](https://github.com/admoai/admoai-android/commit/72ff6bc8f476a960b4d91a6630f15d2df62c069a))

## [1.6.0](https://github.com/admoai/admoai-android/compare/v1.5.0...v1.6.0) (2026-09-21)


### Added

* fan out third-party event trackers from fireImpression and fireClick ([#85](https://github.com/admoai/admoai-android/issues/85)) ([52355d3](https://github.com/admoai/admoai-android/commit/52355d3a4883026a492e40cb0ff3fa2abb9f1f88))


### Documentation

* **sdk:** make the Journey Ads guide a self-service publisher contract ([#81](https://github.com/admoai/admoai-android/issues/81)) ([8e7ddd3](https://github.com/admoai/admoai-android/commit/8e7ddd3ba2a11227f93852b14ddb2b2fd02e0309))

## [1.5.0](https://github.com/admoai/admoai-android/compare/v1.4.0...v1.5.0) (2026-08-05)


### Fixed

* resolve compile failures — fire-and-forget API not propagated to sample and test call sites ([#59](https://github.com/admoai/admoai-android/issues/59)) ([39b2b6e](https://github.com/admoai/admoai-android/commit/39b2b6ed16bdcc777befc5c1c8d34e626d774d2c))
* **sdk:** wave 3 — P2 cross-SDK parity sweep ([#76](https://github.com/admoai/admoai-android/issues/76)) ([3513252](https://github.com/admoai/admoai-android/commit/3513252be8830d407eea07b84f3e212c69d4d3cf))


### Changed

* release as 1.5.0 ([#77](https://github.com/admoai/admoai-android/issues/77)) ([f5f1504](https://github.com/admoai/admoai-android/commit/f5f1504601f10b6fc143874114c8b4ea6dacc00f))

## [1.4.0](https://github.com/admoai/admoai-android/admoai/admoai-android/compare/v1.3.0...v1.4.0) (2026-05-27)


### Added

* **builder:** add clear* methods to DecisionRequestBuilder ([#41](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/41)) ([24fbbc5](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/24fbbc5d52b7f30b29b59ae18877eb7dd79e1017))
* **builder:** add targeting deduplication and minConfidence validation ([#46](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/46)) ([0422443](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/04224432488f54ffd9be2fe2cd142d7662a05033))
* **config:** complete systemDefault() for DeviceConfig and AppConfig ([#47](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/47)) ([e882f32](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/e882f32f3f961a7edff01a7bc5df8d88f6c377ba))
* **network:** send Accept-Language header on tracking requests ([#45](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/45)) ([b9f8d85](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/b9f8d8572e1b7f17bed3ad10b656616c2a5a915c))
* **network:** send User-Agent: AdMoaiSDK/{version} on all requests ([#40](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/40)) ([2ec1fa5](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/2ec1fa51372203176fa576149e251ab39e41fd14))
* **response:** add getContent/hasContents/isType helpers to List&lt;Content&gt; ([#43](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/43)) ([8841e7b](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/8841e7b2c6fecad8e8dea9e3d6f10724eb101953))
* **response:** add TrackingType enum and safe URL helpers to TrackingInfo ([#42](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/42)) ([747353d](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/747353d1c85ee0869fa26d487934b91ac19e1f1d))
* **sdk:** make tracking fire-and-forget and expose public fireTracking(url) ([#44](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/44)) ([8e890b7](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/8e890b7eb3d68af79a7f7389642ac1a3a45b34e0))


### Fixed

* **response:** add UNKNOWN fallback to MetadataPriority — prevent SerializationException on future server values ([#54](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/54)) ([d0aacd7](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/d0aacd775f229f188682c1afb85cc1541c10061f))
* **response:** make Advertiser.id nullable (String? instead of String = "") ([#39](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/39)) ([655a6c4](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/655a6c49b4997ccce83bb8e8f5d6d6796312e9e5))
* send X-Decision-Version header on tracking requests ([#27](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/27)) ([ac6fa85](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/ac6fa8573172480eb4b9617ddb8c70095dc8798b)), closes [#26](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/26)
* **test:** resolve nullable metadata access in Ktor3IntegrationTest ([#48](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/48)) ([c04cdb2](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/c04cdb222c01408c61873d474ff0930d9c8cf248))


### Changed

* bump version to 1.4.0 ([#55](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/55)) ([dadd88e](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/dadd88e842d1ab2d0a6eb66435ea3892cb6e4380))
* release 1.1.2 ([#24](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/24)) ([164aea7](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/164aea7129c86e622d65ce92f44e4f57363e8d32))

## [1.3.0](https://github.com/admoai/admoai-android/admoai/admoai-android/compare/v1.2.0...v1.3.0) (2026-02-17)


### Added

* om integration ([#16](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/16)) ([4b1557b](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/4b1557b57580747904ccaab958a9045f0b8fddcc))
* **sdk:** upgrade Ktor from 2.x to 3.x for compatibility with modern Android apps ([#18](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/18)) ([e75806a](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/e75806a596c0c8c9180d5ae90817544aef3b0842))

## [1.2.0](https://github.com/admoai/admoai-android/admoai/admoai-android/compare/v1.1.1...v1.2.0) (2026-01-08)


### Added

* **android-sdk:** Verification models and helper functions added. Re… ([#8](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/8)) ([23d73e7](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/23d73e7546ad3114b637a899500f2ccbbd1c707c))
* destination targeting ([#13](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/13)) ([97e7c3f](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/97e7c3f5791b7b77a1049812ebcd7d49eb8d5194))


### Changed

* update version metadata 1.1.1 ([#11](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/11)) ([6bb6cae](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/6bb6caef81bf4be8e185e6739c7d9d8fcc0053e1))

## [1.1.1](https://github.com/admoai/admoai-android/admoai/admoai-android/compare/v1.1.0...v1.1.1) (2025-12-12)


### Fixed

* handle missing metadata in creative objects ([#9](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/9)) ([6ec9893](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/6ec98937e6859ac629c4b2f253c94d3da40938d7))

## [1.1.0](https://github.com/admoai/admoai-android/admoai/admoai-android/compare/v1.0.0...v1.1.0) (2025-11-27)


### Added

* add contributing guidelines and release configuration ([#1](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/1)) ([ab0fc86](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/ab0fc86d0841398c9819dfdbb1187b5ba03fe968))
* **sdk:** add video ad support with VAST Tag, VAST XML, and JSON delivery ([#2](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/2)) ([d1f5945](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/d1f5945f756fedcb9a553f2839629156c9901801))


### Changed

* Refactor release-please configuration and update GitHub Actions workflow ([#6](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/6)) ([528dc07](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/528dc072ad9e7224858006dd1f7e8b58689c412d))
* Update release-please configuration to use generic file types for extra files ([#3](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/3)) ([977056d](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/977056d5cf79f0b9602ae554b3700022b90b42ac))
* Update release-please workflow to include config and manifest file parameters ([#4](https://github.com/admoai/admoai-android/admoai/admoai-android/issues/4)) ([9e9f86b](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/9e9f86b425e127394e72ab4870dba376a5659528))


### Documentation

* Update README for Maven Central availability ([1d6b1bd](https://github.com/admoai/admoai-android/admoai/admoai-android/commit/1d6b1bd26dad65909b5fe8b005cfedeb2b830d29))

## [1.0.0] - 2025-06-24

### Added
- Initial release of AdMoai Android SDK
- Ad request and decision API with `DecisionRequestBuilder`
- Support for targeting (location, demographics, interests, custom attributes)
- Real-time ad tracking (impressions, clicks, custom events)
- Flow-based async API with coroutines support
- Compose UI integration helpers
- Configuration management (user, app, and SDK configs)
- Error handling with structured exception types
- Network optimization with request/response caching
- Sample application demonstrating SDK integration
- Comprehensive BDD test suite
- Production-ready documentation and README

### Technical Details
- **Minimum Android API**: 24 (Android 7.0)
- **Target Android API**: 35 (Android 15)
- **Kotlin Version**: 1.8+
- **Gradle Version**: 8.9
- **Architecture**: Clean Architecture with MVVM pattern
- **Dependencies**: AndroidX, Compose, Kotlin Coroutines, Serialization
- **Testing**: JUnit 5, MockK, Robolectric, BDD test patterns

### API Overview
- `Admoai.initialize(sdkConfig)` - SDK initialization
- `Admoai.createRequestBuilder()` - Create ad request builders
- `Admoai.requestAds(request)` - Request ads with targeting
- `Admoai.fireImpression/fireClick/fireCustomEvent` - Event tracking
- `SDKConfig`, `UserConfig`, `AppConfig` - Configuration classes
- Extension functions for content access and tracking URL retrieval

[1.0.0]: https://github.com/admoai/admoai-android/releases/tag/v1.0.0
