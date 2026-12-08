## ADDED Requirements

### Requirement: Reproducible session preparation

The service SHALL read session starts and completion time from the same clock. For the same ordered cards, limit and generator state, the fetched and preloaded entry points SHALL select the same cards without modifying the caller's list.

#### Scenario: Controlled practice session

- **WHEN** the application supplies a fixed clock and a seeded generator
- **THEN** the resulting session has the specified start instant and reproducible order
