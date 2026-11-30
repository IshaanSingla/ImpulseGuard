# ImpulseGuard — Bug-fix design (Nov 2026)

Reported symptoms:

1. After **battery saver / Doze**, or opening the app **after several days**, the tracker goes haywire: opens, times and ₹ figures are wrong.
2. **Closing (swiping away) Blinkit** produces a stream of wrong behaviour ("too many errors").
3. The pause screen **doesn't block well enough for ADHD**: it's too easy to skip.

Below, each root cause, why it happens, and the fix.

---

## A. Foreground detection was "last app that ever came to the front"

**Root cause.** `AppMonitorService` only looked at `MOVE_TO_FOREGROUND` (ACTIVITY_RESUMED) events and took the newest one.
It never looked at `ACTIVITY_PAUSED` / `ACTIVITY_STOPPED` or screen-off/keyguard events, so it could not tell
"Blinkit is in front" from "Blinkit was the last app before something without a usage event (lock screen, some OEM recents screens)".

Consequences:

- **Screen-off → screen-on created ghost opens.** On screen off, `lastPollAt` was reset to `null`, so the first poll after unlocking used the 60-minute
  initial lookback and found the app you were in before locking — e.g. Blinkit — and opened a **new** session, even if you were on the lock screen or launcher.
  Every unlock after more than a minute = +1 "open", sometimes a pause screen over the wrong app.
- **Swiping Blinkit away from recents** on launchers that don't emit a resume event for the recents screen left Blinkit "in front", so its session never
  closed: inflated time, and any later payment notification got attributed to Blinkit.
- Ghost sessions count as **"no-purchase wins"**, so *₹ saved* and the streak were inflated.

**Fix.**

- New pure function `resolveForeground(previous, events)` in `domain/ForegroundDetection.kt` replays RESUMED / PAUSED / STOPPED / SCREEN_NON_INTERACTIVE / KEYGUARD_SHOWN
  events on top of the last known state. If the front app pauses and nothing else resumes, the result is `null` ("nothing we track is in front") and the session closes.
  It tracks resumed activity classes per package so an in-app activity transition (A paused → B resumed) isn't mistaken for leaving.
- On screen off, `lastPollAt` is set to the screen-off time (not `null`), so the next poll only sees what happened **after** the screen came back. The lookback is capped at 60 min.
- When detection goes to `null`, the pause overlay is dismissed as well.

## B. Doze / battery saver: clocks that stop, and a service that gets killed

**Root cause 1 — frozen "today".** The repository's `perDay` / `perMonth` flows and the ViewModel's `now` ticker use coroutine `delay()`. On Android, `delay`
runs on the monotonic uptime clock, which **does not advance while the CPU is in deep sleep**. The foreground service keeps the process alive for days, so
a 1-hour delay can take days of wall-clock time. Opening the app after several days showed "today" / "this month" / "last 7 days" / "x min ago" computed for an old date.

**Fix.**

- `ImpulseRepository.onClockMaybeChanged()` restarts every period ticker immediately so it re-reads the wall clock.
- Called on: activity resume, screen on (from the service), and the system's `TIME_SET`, `TIMEZONE_CHANGED`, `DATE_CHANGED` broadcasts (registered in `ImpulseGuardApplication`).
- The purchase list's "x min ago" label is now computed from the ViewModel's `now` (refreshed on resume) instead of a getter that only ran when the list last changed.

**Root cause 2 — the service dies and nothing brings it back.** OEM battery savers (MIUI, ColorOS, OneUI…) kill foreground services. `START_STICKY` is not honoured reliably there, and the only
restart paths were boot and opening the app.

**Fix.**

- `MonitorWatchdogWorker`: a 15-minute periodic WorkManager job that restarts the service if it should be running (onboarding done + usage access).
- New permission row **"Unrestricted battery"** (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) so the user can exempt the app — this also makes background service restarts legal on Android 12+.

## C. Money ("₹ saved") and streak

- **Recovered orphan sessions** (left open by a process death / reboot) were counted as wins. They now get a `recovered` flag (DB migration v2 → v3)
  and are excluded from wins/streak, while still counting as opens.
- Ghost sessions from section A are gone, which removes the bulk of the inflated savings.
- **Promo notifications** like "Get ₹100 off on your next purchase" (Blinkit, Zepto, Swiggy send lots of these) matched the payment parser via "purchase".
  The parser now rejects offer/discount/coupon/"off"/"upto"/"save"/"win"/"free" language.

## D. ADHD-strength pause screen

Before: a fixed 3 s countdown, **back button skipped it even during the countdown**, and the only buttons were two ways *into* the app — there was no "leave" path at all.

Now:

- A **"Close {app}"** button is available immediately; it dismisses the pause and sends you to the home screen. That's the win path.
- Back now means **leave** (go home), never "continue".
- The countdown before "let me through" **escalates**: 5 s at your threshold, +5 s for every extra open today, +10 s if you're past a weekly limit, capped at 30 s.

## E. Smaller items

- Blinkit, Zepto, Flipkart added to the default catalogue (new installs; existing installs keep their list — add them from the Apps tab).

## Not changed (deliberately)

- The pause screen is still dismissible (it's friction, not a hard lock); a hard block would need an Accessibility Service, which Play restricts heavily.

## Verification

- Unit tests for `resolveForeground`, payment-parser promo rejections, and pause-length escalation.
- `./gradlew :app:testDebugUnitTest` and `:app:assembleDebug` (instrumented tests need a device/emulator: `./gradlew :app:connectedDebugAndroidTest`).

---

# Round 2 — production review (30 Nov 2026)

## Removed

| Feature | Why |
|---|---|
| Category weekly limits (Food / Shopping sliders in Settings) | Duplicated the per-app weekly limit: every open was checked against two different limits, and "Other" apps had none. Per-app limits (Apps tab) remain. |
| "See the pause screen" preview list on Home | Demo-only; replaced by a **Today** list showing opens per app and whether it's pausing on every open yet. |

## Fixed

- **₹ saved was inflated:** it credited ₹450-ish for every visit without a purchase, including quick order-status checks. It now counts only visits where the **pause screen appeared** and no purchase followed.
- **Wrong purchases were permanent:** tap a purchase on Home to retag it or delete it (with confirmation). Totals, streak and saved figures recompute.
- **Onboarding let you through without granting anything**, leaving tracking silently dead. Each permission step now waits for the grant (or an explicit "Not now"), a 4th step asks for unrestricted battery, and Home shows a **"Tracking isn't fully working"** banner with a Fix button while any required permission is missing.
- Confirmation banners now clear themselves after 5 s.
- "Log a purchase" defaults to the watched app you opened most recently, not the first one alphabetically.
- Add-app dialog has a search box; the weekly-limit slider covers ₹100–₹20,000 and can't display a value outside its range.
- Notification icons were the full-colour launcher art, which Android renders as a blank square; now a proper monochrome shield.
- Release builds now run R8 code and resource shrinking (≈1.8 MB APK). Smoke-tested on an emulator.
- Copy updated everywhere the old behaviour was described ("3–5 seconds", "no blocking", category limits, "1 opens/day").
- Test fix: `PermissionsHelperTest` didn't wait for its shell commands to finish, so it failed intermittently under load.

## Verified on a Pixel 9 emulator (Android 17), shrunk release build

Onboarding with and without grants → Home → add Chrome via the Apps tab → threshold 1 → open Chrome shows the pause screen → back leaves to the home screen → lock for 70 s and unlock on the home screen adds **no** open → Streak shows 1/10 and ₹450 saved → log ₹1,200 → retag/delete it → totals back to ₹0. No crashes in logcat.

## Still open (needs your decision)

- ~~Package name `com.example.impulseguard`~~ — renamed to `io.github.ishaansingla.impulseguard` (app ID, namespace and Kotlin packages). Installs under the old ID are a separate app: uninstall it after installing the new one.
- "Smarter tracking" (reading payment notifications) is unit-tested, but it hasn't been checked against real UPI and bank notifications on your phone.
