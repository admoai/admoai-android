Feature: Each decision request is timed and its first-party beacons say how long it took
  As the AdMoAI operator reading ad-request latency
  I want every first-party beacon the SDK fires for an answer to carry that answer's network time and a random id
  So that the time publishers wait for an ad can be read next to the events that answer produced

  The time is the SDK's own measurement on the device's monotonic clock; the id is created by the SDK
  for that one answer. Nothing is sent to a third party and no extra network call is made.

  # BR-1
  Scenario: the network time stops when the whole body is in memory
    Given the engine takes 300 ms to send the body of its answer
    When the app requests ads
    Then the measured network time is at least 300 ms and counts nothing of decoding the answer

  # BR-2
  Scenario: an answer that fails measures nothing
    Given the engine answers 4xx, 5xx, a broken body, or nothing at all
    When the app requests ads
    Then no beacon of that call is remembered and none carries a timing value

  # BR-3
  Scenario: each answer has its own id
    Given two answers that decoded
    Then each has a lowercase hyphenated UUID v4 and the two ids differ

  # BR-4
  Scenario: every first-party beacon of an answer carries the pair
    Given a decoded answer with impressions, clicks, custom and video events, completions, pins and slides
    When the app fires each of them through the SDK's typed helpers
    Then every beacon has sdk_decision_latency_ms and sdk_decision_request_id, the same pair on all of them
    And the original characters of the URL, the opaque token included, are unchanged

  # BR-4
  Scenario: a question mark inside the query is not the query delimiter
    Given a tracking URL whose query ends with a question mark
    When the SDK appends the pair
    Then the pair follows the original characters after an ampersand

  # BR-4
  Scenario: a beacon that already holds a timing value is sent unchanged
    Given a tracking URL that already names sdk_decision_latency_ms, sdk_decision_request_id or sdk_form_load_latency_ms
    When the SDK fires it
    Then it is sent exactly as it is

  # BR-4
  Scenario: pin and slide views are still reported once
    Given a pin and a slide whose views were already reported
    When the app reports them again
    Then nothing is sent, because the view ledgers keep the original URL as their key

  # BR-5
  Scenario: a lead form event carries the pair and the form load time
    Given a lead form from an answer that was timed, and a page that took 250 ms to prepare
    When the form reports an event
    Then the event carries the pair of the answer and sdk_form_load_latency_ms of 250

  # BR-5
  Scenario: a page that reloads itself before activation reports no form load time
    Given a lead form whose page was prepared and then reloaded by itself before activation
    When the form reports an event
    Then the event carries the pair and no form load time, never a duration from the earlier load

  # BR-5
  Scenario: a form that never reached prepared sends the pair only
    Given a lead form whose page never answered prepared
    When the form reports an event
    Then the event carries the pair and no form load time

  # BR-5
  Scenario: a form event is sent with the same address on every retry
    Given a lead form event whose first send fails with a server error
    When the SDK tries again
    Then every attempt requests the identical address

  # BR-5
  Scenario: a lead form without a pair fires its events unchanged
    Given a lead form that was not built from a timed answer
    When the form reports an event
    Then the event is sent as it is, without a form load time either

  # BR-6
  Scenario: fireTracking carries the pair of the one answer that served the URL
    Given a URL served by exactly one recent answer, and a URL no answer served
    When the app fires both through fireTracking
    Then the first carries that answer's pair and the second is sent as it is

  # BR-6
  Scenario: a URL served by two answers is sent unchanged
    Given two answers that serve the same URL
    When the app fires it through fireTracking
    Then it is sent as it is

  # BR-6
  Scenario: each answer's association expires on its own
    Given a URL served by an answer at minute 0 and by another at minute 20
    When the app fires it at minute 25, at minute 31 and at minute 51
    Then it is sent as it is at minutes 25 and 51, and carries the second answer's pair at minute 31

  # BR-6
  Scenario: the memory of answers is bounded and expires
    Given the SDK remembers at most 1,000 URLs for at most 30 minutes
    Then the oldest URL is forgotten first, an old URL is forgotten, and re-initializing forgets everything

  # BR-7
  Scenario: third-party trackers and exported requests never carry the pair
    Given an answer with third-party trackers
    When the app fires the impression and exports the request
    Then the third-party URLs and the exported request hold no timing value

  # BR-7
  Scenario: the request on the wire is the one the SDK always sent
    Given the same decision request
    Then its bytes and Content-Type are exactly what they were before the timing was added

  # BR-13
  Scenario: nothing is logged and the models do not print the pair
    Given a full session of requests and beacons
    Then no log line holds a timing value or a tracking URL, and printing a model shows no pair

  # Public API
  Scenario: the pair is never part of a model's identity
    Given two decodes of the same answer, one of them timed
    Then they are equal and have the same hash code
