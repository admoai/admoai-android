Feature: A Lead Generation form's time limits count only the time the app is in the foreground
  As an ad-viewer
  I want a form that was loading when I switched apps to still be loading when I come back
  So that leaving the app for a moment never turns into a failure

  Scenario: the app is in the foreground while one of its screens is started
    Given the app's process lifecycle
    Then it is foreground once a screen is started, and background once every screen stopped

  Scenario: a lifecycle that never moved counts as foreground
    Given an app whose process lifecycle was never set up
    Then the form's time limits still run, as in the foreground

  Scenario: the form hears the app leave and return
    Given a form that listens to the app's process lifecycle
    When the app goes to the background and comes back
    Then the form is told once each way
    And after it stops listening it is told nothing more

  Scenario: a lifecycle that cannot be read counts as foreground
    Given an app whose process lifecycle cannot be read
    Then the form's time limits still run, and listening does nothing
