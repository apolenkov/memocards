## Why

Practice starts and completion metrics read the system clock independently. Duplicate selection paths make it hard to reproduce a session order in a test.

## What Changes

Use the application clock and an injectable generator for practice order. Share the shuffle and limit operations for fetched and preloaded cards.

## Impact

Normal sessions still use UTC instants and randomly shuffled cards. Callers supplying preloaded cards retain their original list.
