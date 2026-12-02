Feature: An app prepares and opens a Lead Generation form through one controller
  As a publisher's tech team
  I want one controller per served Lead Generation creative that prepares the form in the background and opens it on tap
  So that the viewer gets the form quickly, once, inline or full-screen as my app chose

  The app still renders the creative and fires its impression and its one click. The controller
  never fires a click, never fetches another ad and never shows a stale form.

  Background:
    Given an app that opted in to Lead Generation
    And a served creative with a usable Lead Generation descriptor

  Scenario: an app that has not opted in gets no controller
    Given an app that has not opted in
    When it asks for a controller for the creative
    Then it gets none

  Scenario: a creative without a usable descriptor gets no controller
    When the app asks for a controller for a creative whose experience is unsupported
    Then it gets none
    And a creative whose form instance the bridge cannot carry gets none either

  Scenario: preparing loads the form hidden and stops before activation
    When the app prepares the controller
    And the form reports it is ready
    Then the controller is prepared
    And the form was told the app's presentation and the preparation token
    And nothing was activated

  Scenario: opening a prepared form activates it, prefills and makes it ready to show
    Given a prepared controller
    When the app opens it
    Then the form is activated
    And it receives a prefill
    And once the prefill is applied the controller is ready to show

  Scenario: a form becomes visible only when the app says it is on screen
    Given a controller ready to show
    When the app reports the form visible
    Then the controller is visible
    And the form was told it became visible once

  Scenario: tapping before preparation finished opens the form once it is ready
    Given a controller still preparing
    When the app opens it
    And the form reports it is ready
    Then the form is activated without a second load

  Scenario: preparing or opening twice never creates a second form
    When the app prepares the controller twice and opens it twice
    Then one form view was loaded
    And the form was activated once

  Scenario: hiding and showing again keeps the same form
    Given a visible controller
    When the app reports it hidden and then visible
    Then the same form view is kept
    And the form was told it became hidden and visible again

  Scenario: a preparation that expired never opens
    Given a controller whose preparation expired
    When the app opens it
    Then the controller is expired
    And nothing was sent to the form

  Scenario: a retryable preparation failure can be retried in the same view
    Given a controller whose preparation failed with a retryable error
    When the app retries
    Then the form is asked to prepare again in the same view

  Scenario: a retryable activation failure retries activation
    Given a controller whose activation failed with a retryable error
    When the app retries
    Then the form is asked to activate again

  Scenario: a failure that cannot be retried ends the controller
    When the form reports a fatal error
    Then the controller has failed without retry
    When the form reports a preparation failure the contract marks final, even if the page calls it retryable
    Then the controller has failed without retry

  Scenario: the form reports a submission in progress and its outcome
    Given a visible controller
    When the form reports it is submitting and then submitted
    Then the controller goes through submitting to submitted with the lead id

  Scenario: a failed submission keeps the same form for a retry
    Given a visible controller that is submitting
    When the form reports the submission failed and can be retried
    Then the controller is visible again with the same form view

  Scenario: the form asks to close
    Given a visible controller
    When the form asks to close
    Then the app's close callback is called with the controller

  Scenario: the privacy policy link goes to the app, never inside the form
    Given a visible controller
    When the form asks to open its privacy policy
    Then the app's link callback gets the privacy policy purpose and its URL

  Scenario: the website link is refused before a submission
    Given a visible controller
    When the form asks to open the website before submitting
    Then the app's link callback is not called

  Scenario: the website link goes to the app after a submission
    Given a submitted controller
    When the form asks to open the website
    Then the app's link callback gets the website purpose and its URL

  Scenario: an app that disposes the form while its page reloads leaves it disposed
    Given a prepared controller whose page reloads before activation
    When the app disposes the controller as it goes back to preparing
    Then the controller stays disposed
    And the reloaded page is not initialized

  Scenario: a page that reloads after activation fails the controller
    Given a visible controller
    When the form reports it is ready again
    Then the controller has failed without retry

  Scenario: a form that tries to leave its page fails
    Given a visible controller
    When the form view refuses a navigation the form tried
    Then the controller has failed without retry
    And the view is released

  Scenario: a form page that is not available fails and cannot be retried
    Given a controller that is preparing or was opened by a tap
    When the form's page is not available (the server answers 404, or any other 4xx except 408 and 429)
    Then the controller has failed with form_not_available and cannot be retried
    And the view is released

  Scenario: a form page that fails for now can be loaded again in the same view
    Given a controller that is preparing or was opened by a tap
    When the form's page answers a server error (5xx), rate limiting (429) or a timeout (408), or cannot be reached
    Then the controller has failed with temporary_failure and can be retried
    And a retry loads the form's page again in the same view

  Scenario: a page failure reported after the form's bridge is up does not end the form
    Given a prepared controller
    When a page load failure is reported
    Then the controller stays prepared

  Scenario: a page failure reported after the app disposed the controller changes nothing
    Given a disposed controller
    When a page load failure is reported
    Then the controller stays disposed

  Scenario: a tap that was queued while preparing opens the form once, even if the app opens it at the same moment
    Given a controller whose tap was queued while preparing
    When the form reports it is prepared and the app opens it right then
    Then the form is activated once

  Scenario: a tap queued before the preparation expired does not activate it afterwards
    Given a controller whose tap was queued while preparing
    When the form reports it is prepared after the preparation expired
    Then the controller is expired
    And the form was never asked to activate

  Scenario: retrying an activation after the preparation expired does not activate it
    Given a controller whose activation failed with a retryable error
    When the preparation expires and the app retries
    Then the controller is expired
    And the form is not asked to activate again

  Scenario: a prefill that cannot be sent fails the form instead of leaving it opening forever
    Given a controller that was opened and activated
    When the prefill cannot be delivered to the form
    Then the controller has failed with bridge_error and cannot be retried

  Scenario: a form shown at the moment it is ready is told it is visible once
    Given a controller whose app shows the form as soon as it is ready to show
    When the form reports its prefill was applied
    Then the form was told it became visible once

  Scenario: disposing ends the form and ignores everything after
    Given a visible controller
    When the app disposes it
    And the form sends any message afterwards
    Then the form was told to dispose
    And the controller stays disposed
    And no app callback is called

  Scenario: the controller's description never shows the preparation token
    Given a prepared controller
    When the app prints the controller or its state
    Then the preparation token does not appear

  Scenario: each form event activation authorized is reported once
    Given a controller activated with tracking URLs for form open, form start and website click
    When the form reports form open twice and form start once
    Then the form open URL and the form start URL were each fired once through the SDK's tracking transport

  Scenario: an event activation did not authorize is not reported
    Given a controller activated with a tracking URL for form open only
    When the form reports form start
    Then no tracking URL is fired

  Scenario: the creative's click is never fired by the form
    Given a visible controller
    When the form goes through open, start, submit and the website link
    Then the creative's impression and click URLs were never fired by the controller

  Scenario: the system back button goes back inside a visible form
    Given a visible controller
    When the app passes the system back button to the controller
    Then the press is consumed
    And the form was told to go back
    When the form asks to close
    Then the app's host is asked to close the form

  Scenario: the system back button belongs to the app while the form is not on screen
    Given a controller that is not on screen yet, one that was hidden again and one that was disposed
    When the app passes the system back button to each of them
    Then none consumes the press
    And the form was told nothing

  Scenario: the system back button is consumed even when the form cannot be told
    Given a visible controller whose bridge cannot send
    When the app passes the system back button to the controller
    Then the press is consumed

  Scenario: the system back button does nothing during a submission
    Given a visible controller whose form is submitting
    When the app passes the system back button to the controller
    Then the press is consumed
    And the form was told nothing

  Scenario: the system back button on the confirmation lets the form close itself
    Given a submitted controller
    When the app passes the system back button to the controller
    Then the press is consumed
    And the form was told to go back

  Scenario: a page that never says it is ready fails for now and a retry loads it again
    Given the app prepared the controller
    When the form page does not report ready within the contract's time
    Then the controller failed with a failure that can be retried
    And a retry loads the form again in the same view

  Scenario: a form that never answers a step fails for now and keeps the viewer's tap
    Given a prepared controller the viewer tapped
    When the form does not answer the activation within the contract's time
    Then the controller failed with a failure that can be retried
    And after a retry and the form's preparation the form is activated without another tap

  Scenario: a prefill the form never applies fails for now
    Given an opened controller whose prefill was sent
    When the form does not apply it within the contract's time
    Then the controller failed with a failure that can be retried

  Scenario: a tap after a failure that can be retried retries and opens the form
    Given a controller whose preparation failed with a failure that can be retried
    When the viewer taps
    Then the preparation is retried
    And the form is activated once it is prepared

  Scenario: a form that recovers by itself after a failure is followed
    Given a controller whose activation failed with a failure that can be retried
    When the form activates by itself
    Then the controller prefills it and makes it ready to show
    And a form that prepares by itself after a failed preparation is prepared

  Scenario: a page whose bridge the SDK cannot speak ends the form
    When the form page reports a bridge version this SDK does not know
    Then the controller failed with a bridge error that cannot be retried
    And its view was released

  Scenario: a renderer lost before activation can be retried in a fresh view and keeps the tap
    Given a prepared controller the viewer tapped
    When the system ends the form's renderer before the form was activated
    Then the controller failed with a failure that can be retried
    And a retry renews the view and loads the form again
    And the form is activated once it is prepared, without another tap

  Scenario: a form view that cannot be created ends the form without crashing the app
    When the device cannot create the form's view
    Then preparing does not throw
    And the controller failed with an unavailable surface that cannot be retried
    And the app still gets a view to remove

  Scenario: the website click is reported only when the website link was handed to the app
    Given a visible controller whose form was not submitted in this session
    When the form asks to open the website and reports a website click
    Then no link is handed to the app and no website click is reported
    And after a submission the website link goes to the app and its click is reported once

  Scenario: a device clock set wrong neither expires a fresh form nor keeps an old one
    Given a descriptor whose deadline was measured on the server's clock
    When the device clock is far ahead of the server
    Then the form still prepares
    And once the server's deadline passed on the monotonic clock the form expires

  Scenario: a form that expires releases its view
    Given a prepared controller
    When the viewer taps after the preparation expired
    Then the controller expired
    And its view was released

  Scenario: a form event is tried again when the network fails
    Given an opted-in SDK whose tracking server fails
    When the form reports its opening
    Then the event is tried three times, waiting one then two seconds
    And an event the server refuses is not tried again

  Scenario: a page that becomes ready after its deadline is followed
    Given a controller whose page did not report ready in time
    When the page reports ready and prepared after all
    Then the controller is prepared without a retry

  Scenario: a page that restarts after a failed preparation keeps the viewer's tap
    Given a controller the viewer tapped whose preparation failed with a failure that can be retried
    When the page starts again and reports it is prepared
    Then the form is activated without another tap

  Scenario: the form keeps handing out the same view after it ended
    Given a controller whose view the app holds
    When the form ends for good
    Then the controller still hands out that same view until it is disposed

  Scenario: a website click reported before its link is counted once the link is handed over
    Given a submitted controller
    When the form reports the website click before it asks to open the website
    Then nothing is counted until the link is handed to the app
    And then the website click is counted once

  Scenario: a deadline does not run while the app is in the background
    Given the app prepared the controller
    When the app goes to the background before the form page reports ready
    Then no time passes on the deadline while the app is away
    And on return the deadline runs on with the time it had left

  Scenario: a refused message the form waits for ends the form
    Given a controller waiting for the form to report it is prepared
    When the form sends a prepared message the SDK refuses
    Then the controller failed with a bridge error that cannot be retried, at once

  Scenario: a ready form the app never shows fails for now and a retry shows it again
    Given a controller ready to show
    When the app does not report the form on screen within 30 seconds
    Then the controller failed with a failure that can be retried
    And a retry shows the same page again without reloading it

  Scenario: a form the app shows while it loads becomes visible as soon as it is ready
    Given the app put the form's view on screen under its loading UI right after the tap
    When the form is ready
    Then the controller is visible at once

  Scenario: a form that never answers its preparation fails for now
    Given the form page reported ready
    When the form does not report it is prepared within the contract's time
    Then the controller failed with a failure that can be retried

  Scenario: a deadline does nothing once its step answered or the form was disposed
    Given a controller whose form reported it is prepared, and another the app disposed while it loaded
    When more than every deadline passes
    Then the first is still prepared and the second still disposed

  Scenario: a form view that cannot be created again on a retry ends the form
    Given a controller whose page failed to load for now
    When the retry cannot create a fresh form view
    Then the controller failed with an unavailable surface that cannot be retried, without throwing

  Scenario: a controller from the SDK counts only foreground time
    Given an opted-in SDK whose app goes to the background
    When the SDK hands out a controller that prepares its form
    Then its deadline does not run while the app is away

  Scenario: a device that cannot create the form view turns Lead Generation off and says so
    Given an opted-in SDK on a device whose WebView cannot be created on the main thread
    When a controller prepares its form
    Then the form ends with an unavailable surface
    And the SDK warns once that Lead Generation forms are off until the app restarts
    And requests stop declaring support and no further controller is handed out

  Scenario: a form view created off the main thread ends only that form
    Given a controller prepared off the main thread, where a WebView cannot be created
    Then that form ends with an unavailable surface
    And the device is not marked as unable to host forms

  Scenario: a ready form whose visibility cannot be told to it is still bounded
    Given a controller the app reported on screen, whose transport cannot send the visibility
    When the form is ready
    Then the controller fails for now after 30 seconds instead of staying ready for ever

  Scenario: a tap on a ready form that timed out unseen shows it, even after the preparation deadline
    Given a ready form that the app did not show within 30 seconds
    When the viewer taps it after the 15-minute preparation deadline
    Then the same form is shown again, as a retry would

  Scenario: a ready form that waits off screen is shown when it comes back, not failed
    Given a controller ready to show whose view the viewer scrolled off screen
    When far more than 30 seconds pass with the view off screen
    Then the form is still ready, with no failure to retry
    And once the view is back on screen the 30 seconds run on with the time they had left
    And a form that failed for a real reason still offers its retry when its view comes back
