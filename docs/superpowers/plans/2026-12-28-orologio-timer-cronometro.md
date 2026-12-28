# Clock, Timer, Stopwatch and Options Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add world clock, timers, stopwatch and the missing native options to the alarm app.

**Architecture:** Pure state in `domain/`, stored as JSON in device-protected preferences by `data/ClockStore`. `clock/` holds the Android glue: controllers, receivers, notifications, the timer ringing service and its screen. Sound and vibration move out of `RingingService` into `alarm/RingPlayer`, shared by both.

**Tech Stack:** as the app today, nothing added.

**Spec:** `docs/superpowers/specs/2026-12-28-orologio-timer-cronometro-design.md`

## Global Constraints
- minSdk 26. No new libraries. Every user text in `values` and `values-it`.
- Elapsed time uses `Moment(elapsed, wall, boot)`: monotonic within one boot, wall clock across boots.
- Timer code must never delay or break an alarm: its calls in shared receivers are wrapped in try/catch.
- `clock/` receivers, service and ringing activity are direct-boot aware and read only `ClockStore`.

## Review Focus
- Phone time changed while a timer runs: the remaining time does not change.
- Reboot while a timer runs: it still rings, before unlock too.
- Timer ends while an alarm rings: the alarm keeps its sound and screen.
- Unreadable saved data: treated as empty, no crash at boot.
- Zone with a half hour offset, or a different day: difference and day are right.

### Task 1: Domain
**Files:** `domain/Moment.kt`, `ClockTimer.kt`, `Stopwatch.kt`, `TimerInput.kt`, `WorldClock.kt`; tests with the same names.
- [ ] Tests, then code: pause and resume, +1 minute in each state, expiry, rebase after boot and time change, laps, fastest and slowest, keypad, zone difference.

### Task 2: Storage and cities
**Files:** `data/ClockStore.kt`, `clock/Cities.kt`, `res/values/cities.xml`, `res/values-it/cities.xml`; tests.
- [ ] Round trip, corrupted data, accent-free search, both languages name the same cities.

### Task 3: Shared ring player and alarm options
**Files:** `alarm/RingPlayer.kt`, `RingingService.kt`, `RingingActivity.kt`, `AlarmEditScreen.kt`, `Format.kt`.
- [ ] Move sound code unchanged. Read "silence after" and volume button action. Week start in the day chips and summary.

### Task 4: Timer engine
**Files:** `clock/TimerController.kt`, `TimerReceiver.kt`, `TimerNotifications.kt`, `TimerRingingService.kt`, `TimerRingingActivity.kt`, manifest, `RescheduleReceiver.kt`, `MainActivity.kt`, `SetAlarmActivity.kt`; tests.
- [ ] Alarm registered, moved, cancelled. Expiry starts the service. Missed timers stay silent. SET_TIMER parsing.

### Task 5: Stopwatch engine
**Files:** `clock/StopwatchController.kt`; tests.
- [ ] State, notification, reboot.

### Task 6: Screens
**Files:** `ui/HomeScreen.kt`, `WorldClockScreen.kt`, `CityPickerScreen.kt`, `TimerScreen.kt`, `StopwatchScreen.kt`, `SettingsScreen.kt`, `AppNavigation.kt`, icons, strings; smoke tests.

### Task 7: Docs and check
- [ ] README, phone checklist, known limits. Full unit tests and lint. One fresh review of the branch.
