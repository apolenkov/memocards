## Why

The practice screen loses the instant at which it displays a question. Users who spend ten seconds on a card can see a one-second average and zero recorded delay. Removing fractions from the start and finish before subtracting them also overcounts some sessions by a minute.

## What Changes

Keep the timestamp returned by the session manager. Count elapsed time before rounding to whole minutes. Preserve the existing one-minute minimum for the completion screen.

## Impact

Practice screen state and completion metrics. The statistics schema and public APIs stay compatible.
