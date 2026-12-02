Feature: A form's deadline follows the server's clock, not the device's
  As an ad-viewer
  I want a fresh form to open and an old one to close, whatever my phone's clock says
  So that a wrong date on my device never hides a form I can use or keeps one the advertiser has ended

  As a publisher's tech team
  I want the deadline measured from the moment the decision response arrived
  So that the form's expiry is predictable without any clock handling in my app

  The time left is the descriptor's expiry minus the response's Date header, counted from the
  arrival on the monotonic clock.

  Scenario: a form's deadline is measured on the server's clock
    Given a decision response with a Lead Generation form that expires 15 minutes after the server's time
    When the SDK receives it
    Then the form's deadline is 15 minutes after the moment it arrived

  Scenario: a device clock set wrong does not change the deadline
    Given the same response received on a device whose clock is a day off
    When the SDK receives it
    Then the form's deadline is the same

  Scenario: without the server's time the device clock decides
    Given a response without a Date header, or with one that cannot be read
    When the SDK receives it
    Then the time left is read on the device clock at arrival and the deadline is still set on the monotonic clock
    And only on a device without a monotonic clock is no deadline set

  Scenario: a response without a Lead Generation form is left as it is
    Given a decision response whose creatives carry no Lead Generation form
    When the SDK receives it
    Then nothing is changed and nothing fails

  Scenario: a decision response's Date header sets the deadline of its forms
    Given the engine answers a decision with a Lead Generation form and a Date header
    When the SDK receives the decision
    Then the form's deadline is the time left by the server's clock, from the moment it arrived
