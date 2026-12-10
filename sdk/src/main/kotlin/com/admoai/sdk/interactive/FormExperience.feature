Feature: An app reads and opens the form a creative carries, Lead Generation or a Preference Collector survey, without its existing code changing
  As a publisher's tech team
  I want surveys to reach my app through a new general form accessor and entry point
  So that code written for Lead Generation keeps compiling and behaving as before, and a survey or a form type this SDK does not know never crashes my app

  The closed `InteractiveExperience` type gains no case: through it a survey reads as
  `Unsupported("preference_collector")`, which existing code already hides. `Creative.formExperience`
  is the general view: present for every form this SDK can open, null for none.
  `createFormController` is the general entry point: it opens any form type the app declared, on
  the same controller and view as Lead Generation; `createLeadFormController` keeps opening lead
  forms only.

  @PC-BR-302 @PC-BR-306
  Scenario: a survey reads as unsupported through the closed type and as a survey through the general accessor
    Given a decision response with a well-formed Preference Collector creative
    When the app decodes it
    Then its interactive experience is unsupported with type preference_collector
    And its form experience is a preference_collector form with the descriptor's form, session and version ids and expiry

  @PC-BR-325
  Scenario: a Lead Generation creative reads exactly as before, and the same through the general accessor
    Given a decision response with the contract's Lead Generation creative
    When the app decodes it
    Then its interactive experience is the same Lead Generation experience as before
    And its form experience is a lead_generation form with the same ids and expiry

  @PC-BR-309
  Scenario Outline: a malformed survey is unusable and the rest of the response still decodes
    Given a decision response whose Preference Collector creative <defect>, next to an ordinary creative
    When the app decodes it
    Then the survey creative is unsupported with type preference_collector and has no form experience
    And the ordinary creative decodes as before

    Examples:
      | defect                                 |
      | has no preparation token               |
      | has a launch URL that is not HTTPS     |
      | has an expiry that is not a timestamp  |
      | has a blank form session id            |

  @PC-BR-309
  Scenario: a form type this SDK does not know never throws and opens nothing
    Given a decision response whose creative carries the interactive experience type quiz_v9
    When the app decodes it
    Then the creative is unsupported with type quiz_v9 and has no form experience

  @PC-BR-138 @PC-BR-150
  Scenario: a survey carries no prefill keys even when the response lists some
    Given a decision response with a Preference Collector creative that lists prefill keys
    When the app decodes it
    Then its form experience is a preference_collector form and asks the app for no value

  @PC-BR-137
  Scenario: two survey creatives in one response keep their own survey sessions
    Given a decision response with two Preference Collector creatives
    When the app decodes it
    Then each creative's form experience carries its own form session id

  Scenario: a survey creative the app stores and reads back is the same survey
    Given a decoded Preference Collector creative
    When the app encodes it and decodes it again
    Then it reads the same survey, with the same form experience

  @PC-BR-143
  Scenario: a survey's opening deadline is put on the monotonic clock when the response arrives
    Given a decision response with a Preference Collector creative that expires in 15 minutes by the server's Date header
    When it arrives
    Then the survey's deadline is 15 minutes after the moment of arrival on the monotonic clock

  @PC-BR-306 @PC-BR-302
  Scenario: the Lead Generation entry point never opens a survey
    Given an app that opted in to Lead Generation and declared surveys
    When it asks the Lead Generation entry point for a controller for a Preference Collector creative
    Then it gets none

  @PC-BR-314
  Scenario: a form experience never shows its preparation token in text
    Given a decoded Preference Collector creative
    When the app prints its form experience
    Then the text carries no preparation token

  @PC-BR-302
  Scenario: a form type is open, so a type added later never breaks an app's code
    Given the form types this SDK knows
    Then they are lead_generation and preference_collector, compared by wire name
    And a type with any other wire name is a valid value that equals neither

  @PC-BR-306
  Scenario: an app that declared surveys opens a survey through the general entry point
    Given an app that declared surveys
    When it asks the general entry point for a controller for a Preference Collector creative
    Then it gets a controller for a preference_collector form
    And preparing it loads the survey's page in the secure form view

  @PC-BR-303 @PC-BR-305
  Scenario: an app that did not declare surveys gets no survey controller
    Given an app that opted in to Lead Generation and did not declare surveys
    When it asks the general entry point for a controller for a Preference Collector creative
    Then it gets none

  @PC-BR-325
  Scenario: a Lead Generation creative opens through the general entry point as a lead form
    Given an app that opted in to Lead Generation
    When it asks the general entry point for a controller for a Lead Generation creative
    Then it gets a controller for a lead_generation form
    And when the viewer opens it, the app is asked for the values the form requests

  @PC-BR-150 @PC-BR-307
  Scenario: a survey never asks the app for a value, even when its page names keys
    Given an app that opted in to Lead Generation with a value provider and declared surveys
    And a survey controller the viewer opened
    When the survey's page names attribute keys on activation
    Then the app's value provider is never asked
    And no prefill is exchanged: the survey is ready to show

  @PC-BR-310
  Scenario: a device without a secure form view gets no survey controller
    Given an app that declared surveys on a device whose WebView has no origin-scoped message listener
    When it asks the general entry point for a controller for a Preference Collector creative
    Then it gets none

  @PC-BR-313
  Scenario: turning surveys off disposes every survey controller and keeps lead forms
    Given an app that opted in to Lead Generation, declared surveys, and holds a lead controller and a survey controller
    When it turns surveys off
    Then the survey controller is disposed
    And the lead controller is not

  @PC-BR-313
  Scenario: turning lead forms off disposes every lead controller and keeps surveys
    Given an app that opted in to Lead Generation, declared surveys, and holds a lead controller and a survey controller
    When it turns the Lead Generation opt-in off
    Then the lead controller is disposed
    And the survey controller is not

  @PC-BR-164 @PC-BR-313
  Scenario: signing out disposes every form of every type
    Given an app that holds a lead controller and a survey controller
    When the signed-in person changes or the app disposes all forms on sign-out
    Then both controllers are disposed, so no one sees another person's saved answers

  @PC-BR-313
  Scenario: a survey requested while surveys are being turned off is never handed out
    Given an app that declared surveys asks for a survey controller
    When it turns surveys off on another thread while that controller is being created
    Then it gets no controller, and the survey can never prepare or open after the opt-out

  @PC-BR-314
  Scenario: a completed form's receipt is read the same way whatever its type
    Given a controller whose form was completed
    Then its state carries the response's receipt as its response id, and no answer

  # K3: step events, lifecycle, expired preparation and recovery (contract pack F2 §3–§4).

  @PC-BR-232 @PC-BR-235
  Scenario: a survey step is reported once per form instance with the URL its page gave
    Given a survey whose page sent the step URL of its first step after activation
    When the page reports that step reached, twice, and again after the form reloads and reactivates
    Then the SDK fires that step's URL exactly once, as given, with the SDK's timing values only

  @PC-BR-185 @PC-BR-246
  Scenario: a step the page never gave a URL for is dropped without failing the survey
    Given a survey that was activated
    When the page reports a step reached for which no step URL arrived
    Then nothing is fired and the survey stays as it was

  @PC-BR-246
  Scenario: a repeated step URL keeps the first one
    Given a survey whose page sent a step URL
    When the page sends a different URL for the same step
    Then the step reached is reported with the first URL

  @PC-BR-246
  Scenario: a new activation replaces the step URLs of steps not yet reached
    Given a visible survey whose page sent a step URL for a step not yet reached
    When the page activates again and sends a different URL for that step
    Then reaching the step reports the URL sent after the new activation

  @PC-BR-143
  Scenario: an expired survey preparation never opens and releases its view
    Given a survey prepared before its preparation expired
    When the viewer taps it after it expired
    Then the survey reads expired, so the app hides the ad or asks for a new one
    And nothing is activated and its view is released

  @PC-BR-143
  Scenario: a survey never tapped expires by itself at its deadline
    Given a survey prepared and on screen that the viewer has not tapped
    When its preparation deadline passes
    Then the survey reads expired without a tap and its view is released, so the app stops showing it
    And a survey the viewer already tapped, and a Lead Generation form, are not expired by the clock alone

  @PC-BR-143
  Scenario: a survey whose deadline passed in the background reads expired as soon as the app is back
    Given a survey prepared and never tapped, in an app sent to the background
    When its deadline passes in real time while the device sleeps
    Then the survey reads expired as soon as the app returns to the foreground

  @PC-BR-143
  Scenario: a survey the app dropped is not kept alive by its deadline watch
    Given a survey never tapped, whose deadline is still ahead
    When the app drops its controller without disposing it
    Then the survey can be reclaimed before its deadline, and its watch stops on the next foreground change

  @PC-BR-162
  Scenario: a survey page that cannot load for now can be retried in the same view
    Given a survey whose page failed to load because the device is offline or the server failed
    When the app retries
    Then the same page is loaded again and the tap still opens it

  @PC-BR-184
  Scenario: a survey whose completion answer was lost stays on screen for the page to recover
    Given a survey the viewer is completing
    When the page reports that the completion failed
    Then the survey is on screen again, in the same view, and its next attempt is followed

  @PC-BR-311
  Scenario: a survey whose renderer was killed can be retried before it opens and ends after
    Given a survey whose renderer was lost before it was activated
    Then the app can retry it in a fresh view and the tap is kept
    And a survey whose renderer is lost on screen fails for good and releases its view

