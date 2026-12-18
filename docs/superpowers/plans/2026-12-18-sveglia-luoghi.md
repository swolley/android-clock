# Sveglia per luoghi Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A native Android alarm clock app, usable as the phone's only alarm app, that also proposes place-linked alarms by notification based on the phone's location.

**Architecture:** Single Gradle module `app`. Pure-Kotlin domain logic (scheduling, proposal rules, conflicts) in `domain/` with plain JVM unit tests. Android glue around it: Room for storage, `AlarmManager.setAlarmClock` for ringing, a foreground service plus full-screen activity for the ringing UI, WorkManager plus geofences for background location checks, Jetpack Compose with Material 3 for the UI.

**Tech Stack:** Kotlin, Jetpack Compose (Material 3, dynamic color), Room + KSP, DataStore Preferences, WorkManager, Google Play services location (fused location, geofencing), osmdroid for the map, JUnit 4, Robolectric, kotlinx-coroutines-test.

**Spec:** `docs/superpowers/specs/2026-12-17-sveglia-luoghi-design.md` (Italian). Read it before starting any task.

## Global Constraints

- Package and applicationId: `it.sveglialuoghi`. Launcher label: `Sveglia`.
- minSdk 26, compileSdk 36, targetSdk 36. JDK 21 (installed).
- Gradle wrapper 8.14.3. Android Gradle Plugin 8.13.2. Versions verified on 2026-12-18 to exist: AGP 8.13.2, Compose BOM 2026.12.00, Room 2.8.5, KSP 2.3.16, WorkManager 2.12.0, navigation-compose 2.10.2, core-ktx 1.20.0, activity-compose 1.13.0, play-services-location 21.4.0, osmdroid-android 6.1.20, Robolectric 4.18.1, kotlinx-coroutines-test 1.11.0, androidx.test core 1.7.0. Pick a Kotlin version that Task 1 proves builds with these; record every version in `gradle/libs.versions.toml`. Do not invent versions: check Maven metadata before changing one.
- Languages: the app follows the phone language. English is the base in `res/values/strings.xml`. Italian is in `res/values-it/strings.xml`. Every user-visible text is a string resource, never a literal in Kotlin. The copy in this plan is the Italian text. Write a natural English equivalent for the base file.
- Day names, dates and 12/24-hour format come from the phone locale (`DateFormat.is24HourFormat`, `DateTimeFormatter.ofLocalizedTime`, `DayOfWeek.getDisplayName`).
- Pure functions that produce user text return `@StringRes Int` (plus format args), not strings, so tests stay locale-independent.
- All data stays on the device. No network calls except osmdroid map tiles.
- Ringing must work with: screen locked, Doze, silent mode, Do Not Disturb, proposals switched off, location permission denied. Audio uses `AudioAttributes.USAGE_ALARM`.
- Every alarm that will ring is registered with `AlarmManager.setAlarmClock` so Android shows the status-bar alarm icon and the next alarm on the lock screen and quick settings.
- Exact alarms: declare `USE_EXACT_ALARM` and `SCHEDULE_EXACT_ALARM` with `android:maxSdkVersion="32"`.
- UI: Material 3 with dynamic color on Android 12+, dark theme supported. Designed from scratch. Do not copy icons or resources from Google's Clock app.
- Conflict window: 3 hours either side. Proposal lead: 12 hours default. Check interval: 1 hour default. Quiet hours for proposal notifications: 23:00 to 07:00. Location timeout: 30 seconds. Last known location accepted if at most 2 hours old. Default place radius: 300 m. Default snooze: 10 minutes. Ringing stops by itself after 10 minutes.
- Time math uses `java.time` with the device `ZoneId`, never fixed millisecond offsets for days.

## Review Focus

1. Daylight saving change: an alarm at 02:30 on the spring-forward day must still ring once, at the shifted time, and a repeating alarm must not ring twice on the fall-back day. Tests in Task 2.
2. Switching proposals off while a place alarm is armed for one ring: the armed ring must still happen, and from then on the alarm follows its days like a normal alarm. Tests in Task 2.
3. Location unavailable, permission revoked, or Play services error during a background check: no crash, no proposal, worker reports success. Test in Task 8.
4. The phone is inside two overlapping places: alarms of both places are proposed. Test in Task 3.
5. The user edits or deletes an alarm while its proposal notification is still showing, then taps a button: the stale action does nothing. The notification is removed. Test in Task 9.

---

### Task 1: Toolchain and project skeleton

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties`, `gradlew` + wrapper files, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/java/it/sveglialuoghi/MainActivity.kt`, `app/src/main/java/it/sveglialuoghi/ui/theme/Theme.kt`, `app/src/main/res/values/strings.xml`, `.gitignore`, `scripts/setup-android-sdk.sh`
- Test: `app/src/test/java/it/sveglialuoghi/SmokeTest.kt`

**Interfaces:**
- Produces: `SvegliaTheme(content: @Composable () -> Unit)` using dynamic color on API 31+ and a Material 3 fallback scheme below.

- [ ] **Step 1:** Write `scripts/setup-android-sdk.sh`. It downloads `commandlinetools-linux-9862592_latest.zip` from `https://dl.google.com/android/repository/` into `$HOME/android-sdk`, accepts licenses, and installs `platform-tools`, `platforms;android-36`, `build-tools;36.0.0`. It writes `local.properties` with `sdk.dir`. It is idempotent. Run it.
- [ ] **Step 2:** Run `gradle wrapper --gradle-version 8.14.3` in the repo root. Create the Gradle files and the version catalog with the versions in Global Constraints. Enable Compose, KSP and Room schema export to `app/schemas`. `.gitignore` excludes `local.properties`, `build/`, `.gradle/`, `*.jks`.
- [ ] **Step 3:** Write `SmokeTest` (Robolectric): launches `MainActivity` and asserts it reaches RESUMED.
- [ ] **Step 4:** Implement `MainActivity` showing a placeholder `Text(stringResource(R.string.app_name))` inside `SvegliaTheme`.
- [ ] **Step 5:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: BUILD SUCCESSFUL, `app/build/outputs/apk/debug/app-debug.apk` exists. If the chosen Kotlin version fails with AGP 8.13.2, try the next lower stable Kotlin and record the one that works.
- [ ] **Step 6:** Commit.

### Task 2: Domain model and ring scheduling

**Files:**
- Create: `app/src/main/java/it/sveglialuoghi/domain/Alarm.kt`, `domain/Repeat.kt`, `domain/Schedule.kt`
- Test: `app/src/test/java/it/sveglialuoghi/domain/ScheduleTest.kt`

**Interfaces:**
- Produces:
  - `sealed interface Repeat { object Once; object Daily; object Weekdays; data class Days(val days: Set<DayOfWeek>); object OnDemand }`
  - `data class Alarm(val id: Long, val hour: Int, val minute: Int, val label: String, val repeat: Repeat, val enabled: Boolean, val placeId: Long?, val armedRing: Instant?, val skippedRing: Instant?, val ringtoneUri: String?, val vibrate: Boolean, val gradualVolume: Boolean, val snoozeMinutes: Int)`
  - `fun Alarm.displayName(default: String): String` returns `label` if not blank, else `default` (the caller passes `R.string.alarm_default_name`).
  - `fun scheduledRings(alarm: Alarm, from: ZonedDateTime, until: ZonedDateTime): List<ZonedDateTime>`: the times the alarm's days produce in `(from, until]`, ignoring `enabled`, `armedRing`, `skippedRing`. `Once` yields the first `hour:minute` after `from`. `OnDemand` yields `hour:minute` on every day.
  - `fun nextRing(alarm: Alarm, now: ZonedDateTime, proposalsOn: Boolean): ZonedDateTime?`: the next time the alarm will actually ring.

Rules for `nextRing`, in order:
1. `armedRing` in the future is always a candidate, whatever `proposalsOn` is.
2. If `placeId != null && proposalsOn`, or `repeat == OnDemand`: only `armedRing` counts.
3. Otherwise, if `enabled`: the first of `scheduledRings(now, now + 8 days)` that is not equal to `skippedRing`.
4. The result is the earliest candidate, or null.

- [ ] **Step 1: Write failing tests in `ScheduleTest`** with zone `Europe/Rome`:
  - `once_today_if_future_else_tomorrow`: now 2026-12-18T06:00, alarm 07:00 Once → 2026-12-18T07:00; now 08:00 → 2026-12-19T07:00.
  - `weekdays_skip_weekend`: now Friday 2026-12-18T08:00, alarm 07:00 Weekdays → Monday 2026-12-21T07:00.
  - `disabled_normal_alarm_never_rings`: enabled=false, no armedRing → null.
  - `skipped_ring_is_jumped`: Daily 07:00, skippedRing = 2026-12-19T07:00, now 2026-12-18T20:00 → 2026-12-20T07:00.
  - `place_alarm_with_proposals_on_rings_only_when_armed`: placeId=1, Daily, enabled=true, armedRing=null → null; armedRing=2026-12-19T07:00 → that time.
  - `place_alarm_with_proposals_off_behaves_normally`: same alarm, proposalsOn=false, armedRing=null → next 07:00.
  - `armed_ring_survives_proposals_off`: placeId=1, Days(MONDAY), armedRing=Saturday 2026-12-19T07:00, proposalsOn=false, now Friday 20:00 → 2026-12-19T07:00.
  - `on_demand_rings_only_when_armed`.
  - `dst_spring_forward_rings_once`: Daily 02:30, now 2027-03-27T20:00 (Europe/Rome jumps 02:00→03:00 on 2027-03-28) → 2027-03-28T03:30+02:00.
  - `dst_fall_back_no_double_ring`: Daily 02:30, now 2027-10-31T00:00 → exactly one ring on 2027-10-31 from `scheduledRings(now, now+1 day)`.
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests '*ScheduleTest*'`. Expected: FAIL, unresolved references.
- [ ] **Step 3:** Implement. Build each day's ring with `ZonedDateTime.of(date, LocalTime.of(hour, minute), zone)`, which resolves DST gaps forward and overlaps to the earlier offset.
- [ ] **Step 4:** Run the tests. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 3: Proposal rules and conflicts

**Files:**
- Create: `app/src/main/java/it/sveglialuoghi/domain/Place.kt`, `domain/Proposals.kt`, `domain/Conflicts.kt`
- Test: `app/src/test/java/it/sveglialuoghi/domain/ProposalsTest.kt`, `domain/ConflictsTest.kt`

**Interfaces:**
- Consumes: `Alarm`, `scheduledRings`, `nextRing` from Task 2.
- Produces:
  - `data class Place(val id: Long, val name: String, val lat: Double, val lon: Double, val radiusMeters: Int)`
  - `data class GeoPoint(val lat: Double, val lon: Double)`
  - `fun distanceMeters(a: GeoPoint, b: GeoPoint): Double` (haversine)
  - `fun placesAt(point: GeoPoint, places: List<Place>): List<Place>`: places whose circle contains the point.
  - `data class ProposalKey(val alarmId: Long, val ring: Instant)`
  - `data class Proposal(val alarm: Alarm, val place: Place, val ring: ZonedDateTime, val conflicts: List<Conflict>)`
  - `fun computeProposals(now: ZonedDateTime, point: GeoPoint, alarms: List<Alarm>, places: List<Place>, alreadyProposed: Set<ProposalKey>, leadHours: Int, systemNextAlarm: SystemAlarm?): List<Proposal>`
  - `sealed interface Conflict { data class OwnAlarm(val alarm: Alarm, val ring: ZonedDateTime); data class SystemClock(val ring: ZonedDateTime, val creatorPackage: String?) }`
  - `data class SystemAlarm(val ring: ZonedDateTime, val creatorPackage: String?)`: already filtered to other apps by the caller.
  - `fun findConflicts(proposedRing: ZonedDateTime, proposedAlarmId: Long, alarms: List<Alarm>, now: ZonedDateTime, systemNextAlarm: SystemAlarm?): List<Conflict>`: own alarms other than the proposed one whose `nextRing(…, proposalsOn = true)` is within 3 hours of `proposedRing`, plus the system alarm if within 3 hours.
  - `fun isQuietHours(time: LocalTime): Boolean`: true from 23:00 inclusive to 07:00 exclusive.

A proposal is made for each `(alarm, ring)` where: the alarm's `placeId` is in `placesAt(point)`; `ring` is in `scheduledRings(alarm, now, now + leadHours)`; `ring != alarm.armedRing`; `ProposalKey(alarm.id, ring.toInstant())` is not in `alreadyProposed`.

- [ ] **Step 1: Write failing tests:**
  - `proposes_tomorrow_morning_in_the_evening`: now 20:00, place alarm Daily 08:00, inside place → one proposal for tomorrow 08:00.
  - `does_not_propose_tomorrow_in_the_morning`: now 08:00, same alarm → empty. Lead 12 h means tomorrow 08:00 is 24 h away.
  - `does_not_propose_past_rings`: now 13:00, alarm 08:00 → only tomorrow's ring, and only if within lead.
  - `respects_days`: Days(MONDAY, WEDNESDAY), now Monday 20:00 → empty. Now Tuesday 20:00 → Wednesday.
  - `on_demand_proposed_every_day`.
  - `not_proposed_when_already_armed`.
  - `not_proposed_twice`: key in `alreadyProposed` → empty.
  - `outside_any_place_no_proposal`.
  - `overlapping_places_propose_both`: point inside place A and place B, one alarm each → two proposals.
  - `normal_alarm_never_proposed`: placeId=null.
  - `conflict_with_own_alarm_within_3h`: normal Daily 07:00 enabled, proposed 07:30 → one `OwnAlarm`. At 11:00 → none.
  - `conflict_with_system_clock`: SystemAlarm 07:00, proposed 07:30 → one `SystemClock`.
  - `quiet_hours_edges`: 22:59 false, 23:00 true, 06:59 true, 07:00 false.
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests '*Proposals*' --tests '*Conflicts*'`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 4: Storage and settings

**Files:**
- Create: `app/src/main/java/it/sveglialuoghi/data/AppDatabase.kt`, `data/AlarmEntity.kt`, `data/PlaceEntity.kt`, `data/ProposalLogEntity.kt`, `data/Daos.kt`, `data/Converters.kt`, `data/AlarmRepository.kt`, `data/SettingsStore.kt`, `ServiceLocator.kt`
- Test: `app/src/test/java/it/sveglialuoghi/data/AlarmRepositoryTest.kt`, `data/SettingsStoreTest.kt`

**Interfaces:**
- Consumes: `Alarm`, `Repeat`, `Place`, `ProposalKey`.
- Produces:
  - `class AlarmRepository(db: AppDatabase)` with `fun alarms(): Flow<List<Alarm>>`, `suspend fun allAlarms(): List<Alarm>`, `suspend fun get(id: Long): Alarm?`, `suspend fun upsert(alarm: Alarm): Long`, `suspend fun delete(id: Long)`, `fun places(): Flow<List<Place>>`, `suspend fun allPlaces(): List<Place>`, `suspend fun upsertPlace(p: Place): Long`, `suspend fun deletePlace(id: Long)` (sets `placeId = null` on its alarms), `suspend fun proposedKeys(): Set<ProposalKey>`, `suspend fun markProposed(key: ProposalKey)`, `suspend fun pruneProposals(before: Instant)`.
  - `data class Settings(val proposalsOn: Boolean = false, val leadHours: Int = 12, val checkIntervalHours: Int = 1, val defaultSnoozeMinutes: Int = 10, val onboardingDone: Boolean = false)`
  - `class SettingsStore(context: Context)` with `val settings: Flow<Settings>`, `suspend fun current(): Settings`, `suspend fun update(transform: (Settings) -> Settings)`.
  - `object ServiceLocator { fun repository(context: Context): AlarmRepository; fun settings(context: Context): SettingsStore; fun scheduler(context: Context): AlarmScheduler }`. `scheduler` is filled in by Task 5.
- `Repeat` is stored as a string: `ONCE`, `DAILY`, `WEEKDAYS`, `ON_DEMAND`, or `DAYS:MON,WED`.

- [ ] **Step 1:** Write failing Robolectric tests with an in-memory database: round trip of every `Repeat` variant; deleting a place unlinks its alarms; `markProposed` then `proposedKeys` contains it; `pruneProposals` removes older entries; settings defaults match the data class.
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests '*data*'`. Expected: FAIL.
- [ ] **Step 3:** Implement. Database version 1, schema exported.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 5: Scheduling and ringing

**Files:**
- Create: `app/src/main/java/it/sveglialuoghi/alarm/AlarmScheduler.kt`, `alarm/AlarmReceiver.kt`, `alarm/RingingService.kt`, `alarm/RingingActivity.kt`, `alarm/RescheduleReceiver.kt`, `alarm/AlarmActions.kt`
- Modify: `AndroidManifest.xml`, `ServiceLocator.kt`
- Test: `app/src/test/java/it/sveglialuoghi/alarm/AlarmSchedulerTest.kt`, `alarm/AlarmActionsTest.kt`

**Interfaces:**
- Consumes: `AlarmRepository`, `SettingsStore`, `nextRing`.
- Produces:
  - `class AlarmScheduler(context: Context, repo: AlarmRepository, settings: SettingsStore)` with `suspend fun rescheduleAll()`. It computes `nextRing` for every alarm, sets one `setAlarmClock` per alarm with request code = alarm id, cancels the others, and uses a `showIntent` that opens `MainActivity`.
  - `object AlarmActions` with `suspend fun onRang(context, alarmId: Long, ring: Instant)`, `suspend fun snooze(context, alarmId: Long, minutes: Int)`, `suspend fun stop(context, alarmId: Long)`.
  - `onRang`: clears `armedRing` if it equals `ring`, clears `skippedRing` if it is in the past, and sets `enabled = false` for a normal `Once` alarm. Then `rescheduleAll()`.
  - Snooze schedules a single `setAlarmClock` at now + minutes with request code `-alarmId`.
- `RingingService`: foreground service, type `mediaPlayback`. It plays the ringtone with `USAGE_ALARM` looping. Gradual volume ramps from 10% to 100% over 60 seconds. It vibrates if set, and stops after 10 minutes. It posts a high-priority notification with a full-screen intent to `RingingActivity`, plus "Ferma" and "Posticipa" actions.
- `RingingActivity`: shows over the lock screen and turns the screen on. It shows the time, the label, and big "Ferma" and "Posticipa" buttons.
- `RescheduleReceiver` handles `BOOT_COMPLETED`, `LOCKED_BOOT_COMPLETED`, `TIME_SET`, `TIMEZONE_CHANGED`, `MY_PACKAGE_REPLACED`, and `AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`. It calls `rescheduleAll()`.

- [ ] **Step 1:** Write failing Robolectric tests:
  - `rescheduleAll_sets_next_alarm_clock`: one Daily 07:00 alarm → `alarmManager.nextAlarmClock.triggerTime` equals the expected next 07:00.
  - `disabled_alarm_not_scheduled`.
  - `onRang_disables_once_alarm`.
  - `onRang_clears_armed_ring`.
  - `snooze_schedules_in_minutes`.
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests '*alarm*'`. Expected: FAIL.
- [ ] **Step 3:** Implement scheduler, receivers, service, activity and manifest entries (`USE_EXACT_ALARM`, `SCHEDULE_EXACT_ALARM` maxSdk 32, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `USE_FULL_SCREEN_INTENT`, `POST_NOTIFICATIONS`, `VIBRATE`, `WAKE_LOCK`).
- [ ] **Step 4:** Run. Expected: PASS. Run `./gradlew assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit.

### Task 5b: Alarms survive a reboot before the first unlock

Added after Task 5: after a reboot, Android only lets the app read its normal storage once the user has unlocked the phone. If the phone restarts overnight, for example for an update, no alarm would be set until the user unlocks it.

**Files:**
- Create: `app/src/main/java/it/sveglialuoghi/alarm/RingCache.kt`
- Modify: `alarm/AlarmScheduler.kt`, `alarm/RescheduleReceiver.kt`, `alarm/AlarmReceiver.kt`, `alarm/RingingService.kt`, `alarm/RingingActivity.kt`, `alarm/AlarmActions.kt`, `AndroidManifest.xml`
- Test: `app/src/test/java/it/sveglialuoghi/alarm/RingCacheTest.kt`, `alarm/DirectBootTest.kt`

**Interfaces:**
- Consumes: `AlarmScheduler.rescheduleAll()`, `AlarmActions`.
- Produces:
  - `data class CachedRing(val alarmId: Long, val ringMillis: Long, val label: String, val ringtoneUri: String?, val vibrate: Boolean, val gradualVolume: Boolean, val snoozeMinutes: Int)`
  - `class RingCache(context: Context)` storing its data in device-protected storage (`context.createDeviceProtectedStorageContext()`), with `fun write(rings: List<CachedRing>)`, `fun read(): List<CachedRing>`, `fun get(alarmId: Long): CachedRing?`. JSON in a small file or SharedPreferences.

Rules:
- `rescheduleAll()` writes one `CachedRing` per alarm it schedules. Snoozes are also written, with the snooze ring time.
- `RescheduleReceiver`, `AlarmReceiver`, `RingingService` and `RingingActivity` are `android:directBootAware="true"`.
- On `LOCKED_BOOT_COMPLETED`, or whenever the user is still locked (`UserManager.isUserUnlocked() == false`), the receiver schedules the future rings from `RingCache` with `setAlarmClock` and the same request codes. It does not touch Room.
- If ringing starts while the user is locked, the service and activity read label, ringtone, vibration and snooze from `RingCache`.
- If stop or snooze happens while locked, update `RingCache` only. Mark that state as pending, and apply it to Room on `BOOT_COMPLETED` or `USER_UNLOCKED` by calling the normal `AlarmActions` path, then `rescheduleAll()`.
- On `BOOT_COMPLETED` the normal `rescheduleAll()` runs and rewrites the cache.

- [ ] **Step 1:** Write failing tests:
  - `cache_round_trip`.
  - `rescheduleAll_writes_cache`.
  - `locked_boot_schedules_from_cache`: Robolectric with a locked user state (`ShadowUserManager.setUserUnlocked(false)`), cache holding one future ring, `LOCKED_BOOT_COMPLETED` broadcast → `nextAlarmClock.triggerTime` equals that ring.
  - `past_cached_rings_ignored`.
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests '*alarm*'`. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS, BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit.

### Task 6: Alarm screens and system alarm requests

**Files:**
- Create: `app/src/main/java/it/sveglialuoghi/ui/AlarmListScreen.kt`, `ui/AlarmEditScreen.kt`, `ui/AppNavigation.kt`, `ui/AlarmListViewModel.kt`, `alarm/SetAlarmActivity.kt`, `alarm/SetAlarmRequest.kt`
- Modify: `MainActivity.kt`, `AndroidManifest.xml`
- Test: `app/src/test/java/it/sveglialuoghi/alarm/SetAlarmRequestTest.kt`, `ui/AlarmToggleTest.kt`

**Interfaces:**
- Consumes: repository, scheduler, settings.
- Produces:
  - `fun toggleAlarm(alarm: Alarm, on: Boolean, now: ZonedDateTime, proposalsOn: Boolean): Alarm`, a pure function in `ui/AlarmListViewModel.kt`. For a place alarm with proposals on, or an `OnDemand` alarm, `on` sets `armedRing` to the first of `scheduledRings(now, now + 8 days)` and `off` clears it. Otherwise it sets `enabled`. Either way it clears `skippedRing`.
  - `fun parseSetAlarm(intent: Intent): Alarm?`, a pure function for `AlarmClock.ACTION_SET_ALARM`. It reads `EXTRA_HOUR`, `EXTRA_MINUTES`, `EXTRA_MESSAGE` and `EXTRA_DAYS`, where `Calendar` day constants map to `Repeat.Days`. With no days it is `Once`.

List screen:
- Header: "Prossima sveglia: <giorno> <HH:mm>" or "Nessuna sveglia attiva".
- One card per alarm: big time, label, repeat summary in Italian ("Una volta", "Ogni giorno", "Lun-Ven", "Lun, Mer", "Solo su richiesta"), a place pin with the place name if linked, and a switch.
- Floating "+" button. Top bar menu: "Luoghi", "Impostazioni".
- "Proposte per luogo" switch at the top of the list. When on: a "Proponi ora" button.
- Swipe or long-press to delete, with "Annulla" in a snackbar.

Deleting an alarm calls `scheduler.cancel(alarmId)` (added in Task 5). Every save, toggle and delete ends with `scheduler.rescheduleAll()`.

Edit screen: time picker (Material 3 `TimePicker`), label, repeat chips (Una volta / Ogni giorno / Lun-Ven / Giorni / Solo su richiesta, plus day chips L M M G V S D), ringtone picker (`RingtoneManager.ACTION_RINGTONE_PICKER`, type alarm), vibration switch, gradual volume switch, snooze minutes (5, 10, 15, 20, 30), place dropdown ("Nessun luogo" plus places). Saving calls `scheduler.rescheduleAll()`.

`SetAlarmActivity` handles `ACTION_SET_ALARM` and `ACTION_SHOW_ALARMS`. With `EXTRA_SKIP_UI=true` it saves and finishes, showing a toast "Sveglia impostata per le HH:mm". Otherwise it opens the edit screen prefilled. `ACTION_SHOW_ALARMS` opens the list.

- [ ] **Step 1:** Write failing tests: `parseSetAlarm` with hour, minutes, message and days MONDAY+FRIDAY → `Days({MONDAY, FRIDAY})`; with no days → `Once`; missing hour → null. Then `toggleAlarm` cases: normal on/off sets `enabled`; place alarm with proposals on arms the next scheduled ring; `OnDemand` arms the next `hour:minute`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement the functions, screens, navigation and manifest intent filters.
- [ ] **Step 4:** Run tests. Expected: PASS. Run `./gradlew assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit.

### Task 7: Places screens

**Files:**
- Create: `app/src/main/java/it/sveglialuoghi/ui/PlacesScreen.kt`, `ui/PlaceEditScreen.kt`, `ui/MapPicker.kt`
- Modify: `ui/AppNavigation.kt`, `AndroidManifest.xml` (`INTERNET` for tiles)
- Test: `app/src/test/java/it/sveglialuoghi/ui/PlaceValidationTest.kt`

**Interfaces:**
- Consumes: repository, `Place`. After any place change, call `GeofenceRegistrar.sync()` from Task 8. Until Task 8 exists, leave a call site marked for it.
- Produces: `fun validatePlace(name: String, lat: Double?, lon: Double?, radius: Int): Int?`. It returns the string resource of the error, or null. Italian copy: "Inserisci un nome", "Scegli un punto sulla mappa", "Il raggio deve essere tra 100 e 2000 m".

Places list shows name, radius and linked alarm count. Edit screen: name field, osmdroid map (set `Configuration.getInstance().userAgentValue = BuildConfig.APPLICATION_ID`) where a tap places the pin, a "Usa posizione attuale" button, a radius slider from 100 to 2000 m with default 300 drawn as a circle, and "Elimina" with confirmation.

- [ ] **Step 1:** Write failing tests for `validatePlace`: each error and the valid case.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run tests and `assembleDebug`. Expected: PASS, BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit.

### Task 8: Location checks in background

**Files:**
- Create: `app/src/main/java/it/sveglialuoghi/location/LocationSource.kt`, `location/GeofenceRegistrar.kt`, `location/GeofenceReceiver.kt`, `location/ProposalWorker.kt`, `location/ProposalChecks.kt`
- Modify: `AndroidManifest.xml` (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`), `alarm/RescheduleReceiver.kt` (also calls `GeofenceRegistrar.sync()` and `ProposalChecks.schedule()`)
- Test: `app/src/test/java/it/sveglialuoghi/location/ProposalWorkerTest.kt`

**Interfaces:**
- Consumes: `computeProposals`, repository, settings.
- Produces:
  - `interface LocationSource { suspend fun current(): GeoPoint? }`. `FusedLocationSource` calls `getCurrentLocation(PRIORITY_HIGH_ACCURACY)` with a 30 s timeout, then falls back to `lastLocation` if at most 2 hours old. It returns null on missing permission, timeout or any exception.
  - `object GeofenceRegistrar { suspend fun sync(context: Context) }`: when proposals are on and background location is granted, it registers one ENTER geofence per place (id = place id), otherwise it removes all.
  - `object ProposalChecks { fun schedule(context: Context, intervalHours: Int); fun cancel(context: Context); fun runNow(context: Context) }`: unique periodic work `proposal-check` (KEEP, replaced when the interval changes) and a one-time `proposal-check-now`.
  - `class ProposalWorker` (CoroutineWorker) gets its `LocationSource` and `ProposalNotifier` through `ServiceLocator` so tests can swap them.
- Worker flow: if proposals are off → success. Otherwise get location; null → success. Compute proposals with `systemNextAlarm` from `AlarmManager.nextAlarmClock`, kept only if its `showIntent?.creatorPackage` is not ours. For each proposal: `markProposed`, then `ProposalNotifier.show`. Prune log entries older than 2 days. Always `Result.success()`.
- `GeofenceReceiver` enqueues `runNow`.

- [ ] **Step 1:** Write failing Robolectric tests with a fake `LocationSource` and a recording notifier:
  - `null_location_no_proposals_success`.
  - `location_source_throws_success`: the fake throws, still success and nothing shown.
  - `proposals_off_does_nothing`.
  - `shows_and_logs_proposal_once`: running the worker twice shows one notification.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement. Wire the "Proposte per luogo" switch: on → request fine location, then background location ("Consenti sempre") with an Italian explanation screen first, then `sync()` and `schedule()`. Off → `sync()` (removes geofences), `cancel()`, `rescheduleAll()`. "Proponi ora" → `runNow`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 9: Proposal notification, actions and conflict dialog

**Files:**
- Create: `app/src/main/java/it/sveglialuoghi/proposal/ProposalNotifier.kt`, `proposal/ProposalActionReceiver.kt`, `proposal/ConflictActivity.kt`, `proposal/ProposalActions.kt`
- Test: `app/src/test/java/it/sveglialuoghi/proposal/ProposalActionsTest.kt`, `proposal/ProposalNotifierTest.kt`

**Interfaces:**
- Consumes: `Proposal`, `Conflict`, repository, scheduler, `isQuietHours`.
- Produces:
  - `interface ProposalNotifier { fun show(p: Proposal) }`. `AndroidProposalNotifier` posts on channel `proposte`, or `proposte_silenziose` (no sound, no vibration) when `isQuietHours(now)`. Notification id = alarm id. `setTimeoutAfter(ring - now)`.
  - `object ProposalActions` with `suspend fun arm(context, alarmId: Long, ring: Instant): Boolean`, which returns false and does nothing if the alarm is missing or `ring` is not among its `scheduledRings` any more. Also `suspend fun dismiss(context, alarmId: Long, ring: Instant)` and `suspend fun disableOther(context, conflict: Conflict.OwnAlarm)`. For a repeating alarm `disableOther` sets `skippedRing = conflict.ring`. For a `Once` alarm it sets `enabled = false`. For an armed alarm it clears `armedRing`. Then reschedule.

Notification copy:
- Title: "Sei a <luogo>"
- Text: "Sveglia proposta: <nome> <HH:mm>, <oggi|domani>"
- With a conflict, a second line: "C'è già <nome> <HH:mm>", or "C'è già una sveglia dell'Orologio alle <HH:mm>".
- Actions:
  1. "Annulla per oggi" → broadcast → `dismiss`, cancel the notification.
  2. "Imposta <nome> <HH:mm>": with no conflict → broadcast → `arm`, cancel the notification. With a conflict → `PendingIntent.getActivity` to `ConflictActivity`. This must be an activity intent, because Android 12+ blocks starting activities from a notification broadcast.
  3. "Imposta un'altra" → activity intent to `MainActivity` on the list.
- `ConflictActivity` (dialog theme): arms the proposal first. Then for each conflict it asks "Disattivare <nome> <HH:mm>?" with "Disattiva" and "Lascia attiva". For `SystemClock` the question is "Disattivare la sveglia dell'Orologio delle <HH:mm>?" with "Apri Orologio" and "Lascia attiva". "Apri Orologio" launches `creatorPackage`'s launch intent, or `AlarmClock.ACTION_SHOW_ALARMS` excluding our own package with a chooser fallback.

- [ ] **Step 1:** Write failing tests:
  - `arm_sets_armed_ring_and_schedules`.
  - `arm_stale_alarm_deleted_returns_false`.
  - `arm_stale_time_changed_returns_false`: the alarm was edited from 07:00 to 08:00 after the proposal.
  - `disableOther_repeating_skips_one_ring`.
  - `disableOther_once_disables`.
  - `notifier_uses_silent_channel_at_night`: 23:30 → channel `proposte_silenziose`. 20:00 → `proposte`.
  - `notifier_conflict_line_present`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement. Create both channels at app start in an `Application` subclass `SvegliaApp`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit.

### Task 10: First run, reliability warnings and settings

**Files:**
- Create: `app/src/main/java/it/sveglialuoghi/ui/OnboardingScreen.kt`, `ui/SettingsScreen.kt`, `ui/ReliabilityBanner.kt`, `ui/Reliability.kt`
- Test: `app/src/test/java/it/sveglialuoghi/ui/ReliabilityTest.kt`

**Interfaces:**
- Produces: `data class ReliabilityState(val notificationsAllowed: Boolean, val exactAlarmsAllowed: Boolean, val fullScreenAllowed: Boolean, val batteryUnrestricted: Boolean)` and `fun problems(s: ReliabilityState): List<Int>`, which returns string resources in this priority order. Italian copy:
  - "Le notifiche sono disattivate: le sveglie potrebbero non apparire."
  - "Permesso sveglie esatte mancante."
  - "La sveglia non può aprirsi a schermo intero."
  - "Ottimizzazione batteria attiva: OnePlus potrebbe bloccare le sveglie."
  - "Il volume della sveglia è a zero." (`AudioManager.getStreamVolume(STREAM_ALARM) == 0`; add `alarmVolumeZero: Boolean` to `ReliabilityState`, last in priority)

Onboarding, shown once:
1. Notifications permission.
2. Full-screen intent check (`NotificationManager.canUseFullScreenIntent()` on API 34+), with a button to `Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT`.
3. Battery: `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, plus the text "Su OnePlus apri anche Impostazioni app > Batteria e consenti l'attività in background."
4. The message: "Questa app sostituisce l'Orologio. Ricrea qui le tue sveglie e spegni quelle dell'Orologio, così non suonano due app."

Banner: red, at the top of the list, persistent, showing the first problem. Tapping it opens the fix. Re-checked on every resume.

Settings: lead hours (6 to 24), check interval (1, 2, 3, 4 hours, which reschedules the work), default snooze, and a "Prova sveglia tra 1 minuto" button that schedules a test ring through the normal path.

- [ ] **Step 1:** Write failing tests for `problems()`: all good → empty; each single problem → its message; multiple problems → priority order.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run the full suite `./gradlew testDebugUnitTest assembleDebug`. Expected: all PASS, BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit.

### Task 11: Signed build and phone test checklist

**Files:**
- Create: `docs/PROVA-SUL-TELEFONO.md`, `scripts/build-release.sh`
- Modify: `app/build.gradle.kts` (release signing reads `keystore.properties`, which is git-ignored)

- [ ] **Step 1:** `scripts/build-release.sh` creates `release.jks` with `keytool` if missing, writes `keystore.properties`, and runs `./gradlew assembleRelease`. Expected: `app/build/outputs/apk/release/app-release.apk`.
- [ ] **Step 2:** Write `docs/PROVA-SUL-TELEFONO.md` in Italian. Add a check that switching the phone language to English switches the app. It covers installing the APK, granting permissions, and these checks, each with the expected result:
  - test alarm in 1 minute with the screen locked;
  - alarm in silent mode and Do Not Disturb;
  - alarm after a reboot;
  - overnight test next to the old alarm;
  - status-bar icon visible;
  - "Hey Google, metti una sveglia alle 7" creates it here;
  - place proposal on arrival;
  - conflict dialog.
- [ ] **Step 3:** Run the full test suite and `scripts/build-release.sh`. Expected: PASS, APK built.
- [ ] **Step 4:** Commit. The keystore is not committed. Hand the APK and the keystore to the user, with a warning that losing the keystore means updates need an uninstall.
