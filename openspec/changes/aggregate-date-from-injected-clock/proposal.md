# Use the injected clock for dashboard aggregation dates

## Why

Dashboard aggregates classify activity as today using the system date directly. That can disagree with the date supplied by the service's injected clock, especially around midnight, and makes controlled-clock behavior inconsistent with session recording.

## What changes

Calculate the aggregation date from the injected clock in the system default time zone. Keep the existing system-zone business rule and preserve production behavior when the service uses the normal system clock.

## Scope

This change covers only the date passed to aggregate reads and a regression test at a date boundary. It does not change aggregation SQL, date semantics, or the already merged practice-response-time work.
