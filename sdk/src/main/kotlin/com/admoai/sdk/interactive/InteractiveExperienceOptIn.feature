Feature: An app declares what it can show: Lead Generation with the standard values it holds, Preference Collector surveys, Save to Wallet ads, or any of them
  As a publisher's tech team
  I want each type to be declared only when my app explicitly opts in to that type
  So that an SDK upgrade never serves an ad my app cannot show, and no user value leaves the device with the ad request

  The request declares key names only. Values are asked for later, after the viewer taps and
  the form's configuration is fixed. Surveys and Save to Wallet ask the app for no value. A Save to
  Wallet ad is an ordinary creative whose link opens in the browser. Every type is served on
  apiVersion "2025-11-01"; "2025-01-01" accepts and ignores the declaration.
  An app that declares Lead Generation only sends exactly what earlier SDK versions sent; once it
  declares anything else the request lists every type it declared, and only those.

  Scenario: an SDK update alone declares nothing
    Given an app that has not opted in to Lead Generation
    When it requests a decision
    Then the request body is byte-for-byte what earlier SDK versions sent

  Scenario: an opted-in app declares the standard values it holds, by key only
    Given an app that opted in with a provider holding full name, email and phone
    When it requests a decision
    Then the request declares Lead Generation support
    And it lists the keys fullName, email and phone
    And it carries no value of any of them

  Scenario: an opted-in app that holds no standard value still declares support
    Given an app that opted in with a provider holding no key
    When it requests a decision
    Then the request declares Lead Generation support with an empty key list

  Scenario: keys are declared once each, in catalog order
    Given an app that opted in with a provider holding gender, email and first name
    When it requests a decision
    Then the keys are listed as firstName, email, gender

  Scenario: a provider that fails declares no key and the request still goes out
    Given an app that opted in with a provider that fails when asked which keys it holds
    When it requests a decision
    Then the request declares Lead Generation support with an empty key list
    And the log names the failure without any message from the provider

  Scenario: a device without a secure form view does not declare support
    Given an app that opted in on a device whose WebView has no origin-scoped message listener
    When it requests a decision
    Then the request body is byte-for-byte what earlier SDK versions sent

  Scenario: an app that turns the opt-in off stops declaring support
    Given an app that opted in and then turned the opt-in off
    When it requests a decision
    Then the request body is byte-for-byte what earlier SDK versions sent

  Scenario: a declaration a request cannot set by hand
    Given an app that has not opted in
    When it builds a request object that already carries a Lead Generation declaration
    Then the request sent carries no declaration

  Scenario: an opted-in app on an older API version is warned that Lead Generation will not serve
    Given an app that opted in without apiVersion "2025-11-01"
    When it requests a decision
    Then a warning says Lead Generation ads are served on apiVersion "2025-11-01" only

  Scenario: an app compiled against the previous release still builds and copies its requests
    Given an app compiled against the release before Lead Generation that constructs and copies a decision request
    When it runs with this SDK
    Then those calls still link and the request carries no declaration

  Scenario: the app can read back whether it opted in
    Given an app that has not opted in
    Then it reads that it is not opted in
    When it opts in, it reads that it is opted in
    And when it turns the opt-in off, it reads that it is not opted in

  @PC-BR-303 @PC-BR-305 @PC-BR-325
  Scenario: an app that opted in to Lead Generation only sends what earlier SDK versions sent
    Given an app that opted in to Lead Generation with a provider holding full name, email and phone
    And it has not declared surveys
    When it requests a decision
    Then the request body is byte-for-byte the Lead Generation request of earlier SDK versions
    And it lists no form types

  @PC-BR-303 @PC-BR-307
  Scenario: an app that declares surveys only asks for surveys and no attribute key
    Given an app that declared surveys and did not opt in to Lead Generation
    When it requests a decision
    Then the request declares form support with an empty key list
    And it lists the form types preference_collector only

  @PC-BR-307
  Scenario: an app that declares both lists both types and its lead keys
    Given an app that opted in to Lead Generation with a provider holding email
    And it declared surveys
    When it requests a decision
    Then the request lists the keys email
    And it lists the form types lead_generation, preference_collector in that order

  @PC-BR-310
  Scenario: a device without a secure form view does not declare surveys
    Given an app that declared surveys on a device whose WebView has no origin-scoped message listener
    When it requests a decision
    Then the request body is byte-for-byte what earlier SDK versions sent

  @PC-BR-303
  Scenario: an app that turns surveys off stops declaring them
    Given an app that opted in to Lead Generation, declared surveys, then turned surveys off
    When it requests a decision
    Then the request body is byte-for-byte the Lead Generation request of earlier SDK versions

  Scenario: a survey declaration a request cannot set by hand
    Given an app that has not declared surveys
    When it builds a request object that already lists the form type preference_collector
    Then the request sent carries no declaration

  @PC-BR-308
  Scenario: an app that declared surveys on an older API version is warned that surveys will not serve
    Given an app that declared surveys without apiVersion "2025-11-01"
    When it requests a decision
    Then a warning says Preference Collector surveys are served on apiVersion "2025-11-01" only
    And no warning speaks of Lead Generation

  @PC-BR-302
  Scenario: an app compiled against the release before surveys still builds and copies its declaration
    Given an app compiled against the release before surveys that constructs and copies a form declaration with two fields
    When it runs with this SDK
    Then those calls still link and the declaration lists no form types

  @PC-BR-303
  Scenario: the app can read back whether it declared surveys
    Given an app that has not declared surveys
    Then it reads that surveys are not enabled
    When it declares surveys, it reads that surveys are enabled
    And on a device without a secure form view it reads that surveys are not enabled
    And when it turns surveys off, it reads that surveys are not enabled

  Scenario: an app that declares Save to Wallet only asks for it and no attribute key
    Given an app that declared Save to Wallet and nothing else
    When it requests a decision
    Then the request declares support with an empty key list
    And it lists the type save_to_wallet only

  Scenario: a device without a secure form view still declares Save to Wallet
    Given an app that declared Lead Generation, surveys and Save to Wallet on a device whose WebView has no origin-scoped message listener
    When it requests a decision
    Then it lists the type save_to_wallet only, with an empty key list

  Scenario: an app that also shows lead forms keeps receiving them
    Given an app that opted in to Lead Generation with a provider holding email
    And it declared Save to Wallet
    When it requests a decision
    Then the request lists the keys email
    And it lists the types lead_generation, save_to_wallet in that order

  Scenario: an app that declares everything lists everything
    Given an app that declared Lead Generation, surveys and Save to Wallet
    When it requests a decision
    Then it lists the types lead_generation, preference_collector, save_to_wallet in that order

  Scenario: an app that turns Save to Wallet off stops declaring it
    Given an app that opted in to Lead Generation, declared Save to Wallet, then turned it off
    When it requests a decision
    Then the request body is byte-for-byte the Lead Generation request of earlier SDK versions

  Scenario: an app that declared Save to Wallet on an older API version is warned that it will not serve
    Given an app that declared Save to Wallet without apiVersion "2025-11-01"
    When it requests a decision
    Then a warning says Save to Wallet ads are served on apiVersion "2025-11-01" only
    And no warning speaks of Lead Generation or surveys

  Scenario: the app can read back whether it declared Save to Wallet
    Given an app that has not declared Save to Wallet
    Then it reads that Save to Wallet is not enabled
    When it declares it, it reads that it is enabled, also on a device without a secure form view
    And when it turns it off, it reads that it is not enabled

  Scenario: the link of a Save to Wallet ad reaches the app whole
    Given a decision with a Save to Wallet creative whose link has a part after "#"
    When the app reads the creative
    Then the link is the one the engine sent, including that part
    And the creative carries no form
