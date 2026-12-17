# practice-statistics Specification

## Purpose

Calculate practice statistics using the injected clock and the business time zone.

## Requirements

### Requirement: Dashboard aggregates use the service clock's current business date
The service SHALL pass the current date from its injected clock, evaluated in the system default time zone, when requesting deck aggregates. This SHALL preserve the existing business-zone rule and allow a controlled clock to determine the date.

#### Scenario: Aggregate read crosses the server-local date boundary
- **WHEN** the injected clock represents a moment shortly after midnight in the system default time zone while its own zone still has the previous calendar date
- **THEN** the aggregate repository receives the date in the system default time zone
- **AND** the date SHALL come from the injected clock rather than the wall clock
