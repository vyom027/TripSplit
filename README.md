# TripSplit

Split group-trip expenses with friends and settle up over UPI. An Android app for Indian friend
groups: every amount is a whole number of rupees, it works offline, and nobody has to sign up.

Kotlin · Jetpack Compose · Room · Firebase (Firestore + anonymous auth) · WorkManager · Glance

## Features

- **No sign-up.** The trip manager adds people and shares a personal invite link with each of them.
  Opening the link joins the trip as that person. Each link works for one device only.
- **Whole rupees everywhere.** Amounts are typed and shown as whole rupees (₹1,23,456 grouping).
  Splits use largest-remainder rounding, so shares always add up exactly to the total.
- **Flexible splits.** Equal, exact amounts, percentages, shares, and itemized bills (each item
  shared by the people who had it, with tax, tip or service charge shared in proportion).
  Personal expenses are tracked but never split.
- **Kitty.** An optional shared pool: members put money in, and the kitty can pay for expenses.
- **Settle up.** Debts are simplified to at most n-1 payments. Pay over UPI from the app, confirm the
  payment, and send friendly reminders.
- **Manager and members.** Only the manager adds or edits expenses, payments and trip settings.
  Members send requests ("add this expense", "I paid Ravi") that the manager approves or declines.
- **Comments and activity log** on every trip.
- **Budgets** for the whole trip and per category, with alerts at 80% and 100%.
- **Notifications** for new activity in your trips, checked by a background sync about every 30 minutes.
- **Home-screen widget** showing what you owe or get back on your current trip, with an Add expense
  shortcut for the manager.
- **Export** a trip summary as PDF, CSV or an image.
- **Friend balances across trips**, matched by the device that claimed each invite, never by name.
- **Liquid Glass design** inspired by iOS 26: refractive glass for navigation and controls, with
  full light and dark mode.

Out of scope by design: Google sign-in, multiple currencies, receipt scanning, and translations.

## Architecture

```
ui/            Compose screens, one ViewModel and one immutable UiState per screen
  design/      Liquid Glass design system (tokens, glass surfaces, components)
domain/        Pure Kotlin: Money, SettlementEngine, SpendTotals, TripSummaryBuilder, InviteLinks
data/          Room database, TripRepository, UserPreferences (which member am I in each trip)
sync/          SyncEngine: outbox upload, Firestore listeners, joining with invite tokens
background/    SyncWorker (WorkManager)
notifications/ Trip-update notifications and budget alerts
widget/        Home-screen widget (Glance)
```

- **Offline first.** Room is the source of truth. `TripRepository` writes every change and a matching
  outbox row (`pending_sync`) in one transaction, so the app works fully offline.
- **Per-document sync.** `SyncEngine` uploads each changed document on its own, never a whole trip,
  so a phone with stale data can't overwrite or delete someone else's changes. Remote updates never
  replace local documents that still have changes waiting to upload.
- **Listeners and background sync.** Firestore snapshot listeners keep trips live while the app is
  open. `SyncWorker` uploads and downloads every 30 minutes when online, and retries as soon as the
  phone reconnects after a failed upload. After each run it refreshes the widget and posts notifications.

## Security model

Rules live in [`firestore.rules`](firestore.rules).

- Every device signs in with Firebase anonymous auth.
- A device can read a trip only after it registers itself at `/trips/{tripId}/access/{uid}`. The rules
  accept that registration only with a valid invite token, or when the device creates the trip in the
  same batch.
- Invite tokens live in `/invites/{token}`. Knowing a token is the permission to join. Anyone signed in
  can read a single invite, but only the trip's manager can list them. A member invite is claimed by
  the first device that uses it.
- Only the manager writes expenses, payments, members, invites and trip settings. Members can create
  requests and comments as themselves, and change their own UPI ID.
- Resetting someone's invite link deletes the old invite and removes the device access that came with it.
- The manager also has a private recovery link for moving the trip to a new phone.

## Building

You need a recent Android Studio (the project uses AGP 9.1 and compileSdk 36), JDK 17 or newer, and a
Firebase project with Firestore and Anonymous Authentication turned on.

1. Register an Android app with package name `com.ljku.tripsplit` and put its `google-services.json` in `app/`.
2. Build and run the tests:

   ```bash
   ./gradlew assembleDebug
   ./gradlew testDebugUnitTest
   ```

3. For a release build, sign with your own key, then put that key's SHA-256 fingerprint in
   [`public/.well-known/assetlinks.json`](public/.well-known/assetlinks.json) so invite links open the
   app directly.

Invite links look like `https://trip-split-f7805.web.app/join-trip/{token}` (also `/invite/`, `/join/`
and `/j/`), with `tripsplit://join-trip/{token}` as a fallback. When the app isn't installed, the link
opens [`public/index.html`](public/index.html), which shows the invite code to paste into the app.

## Deploying

The order matters, because older app versions stop syncing once the new rules are live.

1. Build and sign the new app version.
2. Install it on every member's phone.
3. The manager opens the new version once. This uploads trips created by the previous version,
   moves invite tokens into `/invites` and registers the manager's access. Members' phones register
   themselves on their next sync.
4. Deploy the rules and the invite page:

   ```bash
   firebase deploy --only firestore:rules,hosting
   ```

   `firebase.json` must point Firestore at the rules file:

   ```json
   "firestore": { "rules": "firestore.rules" }
   ```

The `functions/` folder holds a Cloud Function used by the first version of the app. The current app
doesn't call it and `firebase.json` doesn't deploy it.

## License

MIT. See [LICENSE](LICENSE).

## Third-party code

The liquid glass rendering in `app/src/main/java/com/ljku/tripsplit/ui/design` includes code adapted from
[Backdrop (AndroidLiquidGlass)](https://github.com/Kyant0/AndroidLiquidGlass), Copyright 2025 Kyant,
licensed under the [Apache License, Version 2.0](https://www.apache.org/licenses/LICENSE-2.0). The adapted
files say so at the top and describe what was changed. See [NOTICE](NOTICE).
