## ADDED Requirements

### Requirement: Account for time spent on a question

The practice screen SHALL retain each question's display instant until the answer is revealed and use the resulting delay for both the completion average and recorded session statistics.

#### Scenario: User answers after ten seconds

- **WHEN** a user reveals the only card after ten seconds and marks the answer
- **THEN** the completion average is ten seconds and statistics record 10000 milliseconds of answer delay

### Requirement: Count whole elapsed practice minutes

The completion display SHALL calculate whole minutes from elapsed time at the precision of the supplied clock, subject to its one-minute minimum.

#### Scenario: Fractional seconds cross two minute boundaries

- **WHEN** practice starts at 10:00:00.900 and completes at 10:02:00.100
- **THEN** the completion display reports one minute
