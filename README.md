# Incident Alert

A personal Android app that reads your incoming message notifications
(WhatsApp, SMS, Telegram, Gmail, anything that shows a notification) and,
for each message that matches one of your rules, either:

- adds a row to a Google Sheet, or
- sounds a loud, high-pitched buzzer, or
- both.

Kotlin + Jetpack Compose, minSdk 26 (Android 8.0), targetSdk 35.

## Install

1. Download the APK from the latest **Build** run under the repository's
   Actions tab (artifact `incident-alert-debug-apk`), or build it yourself
   with `./gradlew assembleDebug` in Android Studio.
2. Install it on your phone (allow "install unknown apps" for your browser
   or file manager).
3. Open the app, go to **Setup**, and tap **Allow** on each row:
   - **Notification access** (required): lets it read incoming messages.
   - **Volume keys stop the buzzer** (optional): an Accessibility switch.
   - **Show notifications**: for the buzzer's Stop button.
4. On Android 13+, if the Notification access switch is greyed out with
   "Restricted setting", open Android Settings › Apps › Incident Alert ›
   ⋮ › **Allow restricted settings**, then try again. Sideloaded apps hit this.
5. Turn off battery optimisation for the app (Settings › Apps › Incident Alert ›
   Battery › Unrestricted) so the phone does not kill the listener.

## Rules

Each rule has optional filters, and every filter you fill in must match:

| Filter | Example | Notes |
|---|---|---|
| App | WhatsApp | Pick from your installed apps, or "Any app" |
| Sender or chat name contains | `Ops Team` | Case-insensitive. Group chats look like `Group name: Person` |
| Message contains any of | `down, outage, P1` | Comma separated, any one is enough |

Then choose the action (Sheet, Buzzer, Both), the buzzer sound, and how long
it rings before stopping by itself (0 = until you stop it).

If several rules match one message, every Sheet rule adds a row and the first
Buzzer rule rings. The **Recent** tab shows the last 50 messages the app saw
and which rule fired; tap **Make rule** on any of them to start a rule from it.

## Buzzer sounds

Built in (generated on the phone, all high-pitched): 3 kHz beep, 4 kHz fast
pulse, 1.5–3.5 kHz siren sweep, 2.5 kHz double chirp. You can also pick the
phone's default alarm or any ringtone, alarm or notification sound on the phone.

The buzzer plays on the **alarm** stream, so it rings in silent and vibrate
mode. By default it raises alarm volume to maximum while ringing and puts it
back afterwards (switch in Setup).

## Stopping the buzzer

| How | Works when |
|---|---|
| Volume up / down | Accessibility switch is on |
| Power button | Always. Android does not let apps see the power key itself, so the app treats "screen turned on" or "screen turned off" as a power press. Ignored for the first 2 seconds in case the incoming message lights the screen up |
| Stop button in the notification, or the red bar in the app | Always |
| Timer on the rule | When set above 0 |

## Google Sheet setup

Rows look like: `Time | App | Sender | Message | Rule`.

**Option A: Apps Script link (easiest).**
1. Open your sheet › Extensions › Apps Script.
2. In the app, Setup › **Copy the script**, paste it over the editor contents, save.
3. Deploy › New deployment › type **Web app**, Execute as **Me**,
   Who has access **Anyone**. Authorise it.
4. Copy the `.../exec` URL into the app and tap **Send test row**.

The URL is a secret: anyone who has it can add rows to that sheet (but cannot read it).

**Option B: Sheets API with a service account.**
1. In Google Cloud Console, create a project, enable the **Google Sheets API**,
   create a **service account**, and download a JSON key for it.
2. Share your sheet with the service account's `client_email` as **Editor**.
3. In the app, choose the service-account option, paste the spreadsheet ID
   (the long id in the sheet URL), the tab name, and the whole JSON key.

Rows are queued with WorkManager, so they wait for a connection and retry
if you are offline.

## Privacy

Everything stays on the phone (rules, recent messages, the key). The only
network traffic is the rows you send to your own sheet.

## Known limits

- The power button is detected through the screen turning on/off, not the
  key itself. If the screen is already off and you press volume, some phones
  do not pass the key to accessibility services; press power instead.
- Apps that hide message text in their notifications (e.g. "1 new message",
  or when you have hidden notification content on the lock screen for that
  app) give the app nothing to match on.
- Some phone makers (Xiaomi, Oppo, Vivo, Samsung "deep sleep") kill
  background listeners aggressively; whitelist the app in battery settings.
