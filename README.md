<p align="center">
  <img src="docs/icon.svg" width="96" alt="Balanz icon">
</p>

<h1 align="center">Balanz</h1>

<p align="center">A private Android budget tracker that builds itself from the SMS alerts your bank already sends.</p>

<p align="center">
  <img src="docs/screenshots/home.png" width="24%" alt="Home with the total balance, this month's money in and out and a spending chart">
  <img src="docs/screenshots/inbox.png" width="24%" alt="Inbox with new payments waiting for a category">
  <img src="docs/screenshots/budget.png" width="24%" alt="Budget with what is left this month and the bills already paid">
  <img src="docs/screenshots/teach-a-rule.png" width="24%" alt="Teaching Balanz to read a bank message by marking the amount, balance and account">
</p>


## What it is

Most banks text you for every card payment, transfer or deposit. Balanz reads those messages on your phone, turns each one into a transaction, keeps your account balances up to date and tracks your spending against monthly budgets. Amounts are in Sri Lankan rupees (LKR).

## Features

- **Reads bank SMS automatically.** New alerts become transactions as they arrive, and past messages can be imported during setup.
- **Rules for any bank.** Built-in rules cover Bank of Ceylon and Dialog Finance. For other banks, you can teach Balanz from a real message, edit the pattern and test it before saving. A taught rule keeps its payments waiting in the Inbox until you have confirmed three of them, and a skipped part of a message can never hide another amount. "Find all types" reads every message from a sender, groups them by wording with the changing values left open, and drafts a rule for each kind. Rules can be exported to a file and imported on another phone.
- **Home.** Shows the total balance (hidden until you tap the eye, and you choose which accounts count) and this cycle's money in, money out and savings. A chart compares spending so far with the same point last cycle.
- **Inbox.** Opened from the bell on Home. New payments wait there for a category, or can be marked as a transfer between your own accounts. Older payments can be cleared in one go, and messages no rule understood are kept for review. Payment messages from a bank you haven't added yet are kept with an offer to add the account, and a warning appears when a bank you track changes its wording.
- **Category rules.** File payments automatically with conditions on amount (=, >, ≥, <, ≤, between), account, day of the month, SMS text or shop name, combined with "all of these" or "any of these". Two examples come switched off, and Balanz offers a rule when you keep filing the same payment the same way.
- **Budgets.** Balanz suggests a budget for each category from your income and past spending, following the 50/30/20 guide. Suggestions are drafts you accept, edit or remove. Choose the day your cycle starts, optionally carry leftover budget into the next cycle, see what's left per day, and see where the money went by category, weekday, account or shop.
- **Savings goals.** Set a target, note what you've already put aside and send payments to a goal from the transaction screen. Each cycle's savings (money in minus money out) are listed too.
- **Tags and widget.** Tag transactions and filter History by tag. A home screen widget shows what's left to spend this cycle.
- **Notifications.** Each new payment comes with quick category buttons, and an alert fires when a budget reaches 80% or runs out.
- **History and accounts.** Browse transactions cycle by cycle and filter them by money in, money out, transfers or account. Open an account to see its activity, and add or edit transactions by hand, including transfers between two of your accounts.
- **Your data.** Export transactions to CSV and block messages by keyword (OTPs and PINs are blocked by default). If the database ever fails to open, a recovery screen lets you save a backup or restore one.

## Tech

Kotlin, Jetpack Compose with Material 3, Room, DataStore, Hilt, Kotlin coroutines and kotlinx.serialization. The charts are drawn with Compose Canvas rather than a chart library.

- Minimum Android version: 8.0 (API 26)
- Target: API 35

## How to run

### Requirements

- JDK 17
- Android SDK, with `ANDROID_HOME` set or a `local.properties` file pointing to it
- An Android phone or emulator on Android 8.0 or newer

### Build and install

```bash
git clone <repo-url> balanz
cd balanz

# build a debug APK
./gradlew assembleDebug

# or build and install straight onto a connected phone or running emulator
./gradlew installDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. You can also install it with `adb install app/build/outputs/apk/debug/app-debug.apk`.

A release APK is built with the command below. On your machine it is signed with the debug key, so it installs directly but cannot update a copy downloaded from the releases page.

```bash
./gradlew assembleRelease
```

You can also open the project in Android Studio and press Run.

### First launch

Balanz asks for permission to read and receive SMS, and to show notifications. On setup it offers to import past bank messages, so your history is filled in from day one. To try it on an emulator, send an SMS from the emulator's extended controls (Phone, then SMS) using one of your bank's alert formats.

### Tests

```bash
# unit and Robolectric tests
./gradlew testDebugUnitTest

# database migration tests, needs a connected device or emulator
./gradlew connectedDebugAndroidTest
```

GitHub Actions runs both on every pull request and on `main` (see `.github/workflows/build.yml`), along with a release build and a check that the APK asks for no new permissions.

## Updates

**Settings > Check for updates** looks for a newer version, shows what's new, downloads it and opens Android's installer. Your data stays on the phone.

This is the only time Balanz goes online. It never checks by itself, it only contacts GitHub, and it never sends your messages, payments or anything else about you. The code for it is in `core/update`. Before installing, Balanz checks that the file matches the fingerprint GitHub publishes and that it is signed with the same key as the app you have.

Releases up to `v0.2.6` cannot update themselves. They were each signed with a different key, so they have to be uninstalled once before installing a newer one.

## Versions and releases

The app version lives in `gradle.properties` as `appVersion` and follows `major.minor.patch`. The Android `versionCode` is worked out from it (`1.2.3` becomes `10203`), so each new version installs as an update.

To publish a release, put the new version and its changes in `app/src/main/assets/whats_new.txt`, one change per line. People see that list before they update and once afterwards. Then push a tag:

```bash
git tag v0.2.0
git push origin v0.2.0
```

Release tags are signed with a permanent key kept in the `BALANZ_KEYSTORE_BASE64` and `BALANZ_KEYSTORE_PASSWORD` repository secrets, and the build stops if any other key was used.

## Project layout

```
app/src/main/kotlin/com/balanz/
├── core/
│   ├── data/            repositories, CSV export, backups
│   ├── database/        Room entities, DAOs and migrations
│   ├── datastore/       settings
│   ├── designsystem/    theme, components and charts
│   ├── domain/          budget, cycle and matching logic
│   ├── model/           plain data classes
│   ├── notifications/   payment and budget notifications
│   ├── rules/           SMS rule engine and rule files
│   ├── sms/             SMS receiving, parsing pipeline and import
│   └── ui/              shared UI pieces
└── feature/             one package per screen (home, inbox, budget, history, ...)
```

## License

Balanz is free software under the [GNU General Public License v3.0](LICENSE). The bundled Inter Tight font has its own licence in `app/src/main/assets/licenses`.
