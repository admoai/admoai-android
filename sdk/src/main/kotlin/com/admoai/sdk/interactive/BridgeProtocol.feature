Feature: The SDK and the hosted form trust only well-formed bridge messages of their own form
  As a publisher's tech team
  I want the SDK to accept only the messages the shared contract allows, from this form, in order
  So that a page cannot drive my app with a message that only looks familiar

  The rules come from the shared contract pack's bridge-messages.json, read as data: size,
  envelope, instance, channel, type, payload bounds and the order in which messages may arrive.

  Scenario: every valid runtime message of the contract is accepted in its order
    Given a bridge for the contract's instance and channel
    When each valid runtime fixture arrives after the messages it depends on
    Then every one is accepted

  Scenario: every invalid runtime message of the contract is refused
    Given a bridge for the contract's instance and channel
    When each invalid runtime fixture arrives
    Then every one is refused

  Scenario: a message for another instance or channel is refused
    Given a bridge for the contract's instance and channel
    When a valid message arrives for another instance, or on another channel
    Then it is refused

  Scenario: a message that arrives before the message it depends on is refused
    Given a bridge that has not exchanged initialize
    When prepared arrives
    Then it is refused
    And the SDK never sends back before the form became visible

  Scenario: each submission outcome answers one submission the form announced
    Given a visible form that announced a submission
    When the submission fails and the outcome arrives again without a new announcement
    Then the second outcome is refused
    And after the form announces the retry, its outcome is accepted

  Scenario: a message that repeats a key is refused
    Given a bridge that has exchanged the whole conversation
    When a message repeats a key in its envelope, its payload or an object nested in a list, even written with escapes
    Then it is refused without naming the key
    And the same key in sibling objects of a list is not a repeat

  Scenario: a failure the contract marks final is never retryable
    Given the contract's error catalog
    When the form reports a failure and says it can be retried
    Then it can be retried only if the catalog does not mark that code final

  Scenario: a message over the size limit is refused before it is parsed
    Given a bridge for the contract's instance and channel
    When a message larger than the contract's limit arrives
    Then it is refused

  Scenario: a page that speaks an unknown bridge version is refused
    Given a bridge for the contract's instance and channel
    When bridge_ready arrives with a bridge version this SDK does not know
    Then it is refused

  Scenario: messages the SDK sends match the contract byte for byte in meaning
    Given a bridge for the contract's instance and channel
    When the SDK encodes each app message of the contract
    Then each equals its contract fixture as JSON

  Scenario: text with quotes, newlines and Unicode crosses the bridge as data
    Given a bridge for the contract's instance and channel
    When the SDK encodes a value with quotes, a newline, an emoji and a script tag
    Then the receiver decodes exactly that value

  Scenario: a refused message is never echoed
    Given a bridge for the contract's instance and channel
    When a malformed message carrying a personal value is refused
    Then the refusal names its reason without any part of the message

  Scenario: an identifier with anything after it is refused
    Given a bridge that has exchanged initialize
    When prepared arrives with a version identifier followed by a newline
    Then it is refused
    And the exact identifier is accepted

  Scenario: a message with a raw control character inside a string is refused
    Given a bridge for the contract's instance and channel
    When bridge_ready arrives with a newline written raw inside a string
    Then it is refused as not JSON
    And the same newline written as an escape is accepted

  Scenario: a message nested far deeper than any the contract defines is refused
    Given a bridge for the contract's instance and channel
    When a message arrives whose arrays nest thousands of levels deep
    Then it is refused without being parsed
    And the app keeps running

  Scenario: a bridge needs an instance and channel the contract allows
    Given an instance or channel that breaks the contract's rules
    When a bridge is created for it
    Then it is refused without naming the value
    And a minted channel and the contract's instance work

  Scenario: a message that would exceed the size limit once serialized is never sent
    Given a bridge for the contract's instance and channel
    When initialize carries a token that escapes to more bytes than the limit
    Then it is refused and not counted as sent
    And a valid initialize is accepted afterwards

  Scenario: the handshake deadlines are the contract's
    Given the contract's handshake deadline fixture
    Then the SDK waits for each step exactly as long as the vendored contract says
    And a missed deadline ends in the contract's error code, which can be retried
