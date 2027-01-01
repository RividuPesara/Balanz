<p align="center">
  <img src="docs/icon.svg" width="96" alt="Balanz icon">
</p>

<h1 align="center">Balanz</h1>

<p align="center">A private Android budget tracker that builds itself from the SMS alerts your bank already sends.</p>

<p align="center">
  <img src="docs/store/1-turn-sms-into-a-budget.png" width="24%" alt="Turn bank SMS into a budget, with Home next to a bank message">
  <img src="docs/store/2-no-bank-login.png" width="24%" alt="No bank login, just the SMS you already get">
  <img src="docs/store/3-left-to-spend.png" width="24%" alt="Know what's left to spend, with the budget for this month">
  <img src="docs/store/4-where-it-went.png" width="24%" alt="See where every rupee went, with spending split by category">
</p>

<p align="center">
  <img src="docs/store/5-sort-in-one-tap.png" width="24%" alt="Sort it in one tap, with new payments waiting in the Inbox">
  <img src="docs/store/6-own-transfers.png" width="24%" alt="Moving money isn't spending, with a transfer between own accounts">
  <img src="docs/store/7-savings.png" width="24%" alt="See what you save each month, with the last months listed">
  <img src="docs/store/8-stays-on-your-phone.png" width="24%" alt="Your money stays on your phone, with the Balanz logo">
</p>

## What it is

Most banks text you for every card payment, transfer or deposit. Balanz reads those messages on your phone, turns each one into a transaction, keeps your account balances up to date and tracks your spending against monthly budgets. Amounts are in Sri Lankan rupees (LKR).

## Download

Get the latest APK from the [releases page](https://github.com/RividuPesara/Balanz/releases/latest) and open it on your phone. Android asks you to allow installs from your browser the first time.

## Features

- **Reads bank SMS automatically.** New alerts become transactions as they arrive, and past messages can be imported during setup.
- **Rules for any bank.** Built-in rules cover Bank of Ceylon, Dialog Finance, Nations Trust Bank, HNB and People's Bank. For other banks, you can teach Balanz from a real message, edit the pattern and test it before saving. A taught rule keeps its payments waiting in the Inbox until you have confirmed three of them, and a skipped part of a message can never hide another amount. "Find all types" reads every message from a sender, groups them by wording with the changing values left open, and drafts a rule for each kind. Rules can be exported to a file and imported on another phone.
- **Home.** Shows the total balance (hidden until you tap the eye, and you choose which accounts count) and this cycle's money in, money out and savings. A chart compares spending so far with the same point last cycle.
- **Inbox.** Opened from the bell on Home. New payments wait there for a category, or can be marked as a transfer between your own accounts. Older payments can be cleared in one go, and messages no rule understood are kept for review. Payment messages from a bank you haven't added yet are kept with an offer to add the account, and a warning appears when a bank you track changes its wording. Bank adverts stay out, and a message that looks like a repeat is flagged so you can check it.
- **Transfers between your own accounts.** When money leaves one of your accounts and arrives in another, Balanz offers to link the two and leaves both out of your spending. A small bank charge on top is split off and saved as its own expense. Likely transfers are also listed under the Transfers filter in History.
- **Credit card bills.** Paying a card bill would count your card purchases twice. When a payment looks like one and the card is in Balanz, the Inbox asks once whether to leave it out and remembers the answer for that payee.
- **Monthly payments.** Rent, salary and other amounts that come around every month are spotted in the Inbox, and one tap files them and the ones that follow.
- **Upcoming payments.** Rent, bills and subscriptions seen three months in a row are listed with the day they should come next, and a reminder arrives the day before. New ones and credit card bills can be added by hand, and the bank message moves them on to the next month. Anything that is not really monthly can be hidden.
- **Category rules.** File payments automatically with conditions on amount (=, >, ≥, <, ≤, between), account, day of the month, SMS text or shop name, combined with "all of these" or "any of these". Two examples come switched off, and Balanz offers a rule when you keep filing the same payment the same way.
- **Budgets.** Balanz suggests a budget for each category from what you usually spend, and shows how much of your income that leaves to save. Suggestions are drafts you accept, edit or remove. Choose the day your cycle starts, optionally carry leftover budget into the next cycle, see what's left per day, and see where the money went by category, weekday, account or shop. Tap a category to see its payments, its last six months and what is due next.
- **Pots.** Set money aside for an upcoming payment or anything you are saving for. The money stays in your account, and Home shows how much is free. A pot for an upcoming payment is emptied when that payment comes in or you mark it as paid. Other pots can have a date, and Balanz says how much to save each month to get there. You can also send payments to a pot from the transaction screen. Each cycle's savings are listed too. They follow your account balances, so money your bank sent no message about still counts.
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
git clone https://github.com/RividuPesara/Balanz.git
cd Balanz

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
git tag v1.2.3
git push origin v1.2.3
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
