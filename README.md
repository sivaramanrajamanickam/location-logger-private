# Location Logger

A plain, visibly-named Android app that reports this phone's location to one or more
Telegram chats you choose (e.g. your own phone and a parent's), automatically every
15 minutes, and on request via a few chat commands.

**This is a transparent tool, not spyware.** It:
- Appears in the launcher as "Location Logger" with its own icon — never disguised as a game or anything else.
- Shows a permanent, truthful notification the entire time it's running ("Location Logger is active"), because Android requires this for any app using background location, and because the point is that whoever holds the phone can always see it, open it, and stop it.
- Only ever talks to Telegram's own servers using a bot token you create yourself — no third-party server is involved.
- Opening the app always shows a plain, honest status screen (tracking on/off, how many recipients are linked). **Only the device owner can change anything**: the bot token, the linked recipients, and the Start/Stop controls are all hidden behind a "🔒 Unlock settings" button that requires this phone's fingerprint, face unlock, or screen-lock credential. Anyone else who opens the app sees exactly what it is and that it's running, but can't reconfigure or disable it.

## How it works

1. You create a Telegram bot (free, takes 2 minutes, instructions below) and get a **bot token**.
2. You paste that token into the app and tap **Save token**.
3. The app shows a **one-time link code** (e.g. `/link 482913`). In Telegram, you open your new bot and send that command. Your chat is now linked.
4. To also send updates to a parent (or anyone else), share your bot's Telegram username and the **same code** with them — they open the bot and send `/link 482913` too. Now both of you receive updates. You can tap **Generate a new code** afterward so no one else can link later without a fresh one.
5. Tap **Start location logging**. The phone will:
   - Take a GPS/network location fix every 15 minutes and send it to every linked chat, with the time and accuracy.
   - Save every fix to a local on-device log, even if offline — unsent entries are queued and flushed automatically once the phone reconnects.
   - Respond to on-demand commands sent by any linked chat, anytime:
     - `/last` — current/most recent location
     - `/history 50` — a CSV file of the last 50 logged fixes
     - `/status` — whether tracking is active, the interval, and how many chats are linked
     - `/unlink` — stop receiving updates (sent from the chat that wants to leave)

## Creating your Telegram bot (one-time, ~2 minutes)

1. In Telegram, open a chat with **@BotFather**.
2. Send `/newbot` and follow the prompts (pick any name and a unique username ending in `bot`).
3. BotFather replies with your **bot token** — a string like `123456789:AAExampleToken...`. Copy it into the app.
4. That's it — no server, no hosting, nothing else to configure. The phone talks directly to `api.telegram.org`.

## Building the app — two ways to get an installable APK

This project was put together in a sandboxed environment with no access to
Google's/Gradle's servers, so the APK couldn't be compiled or test-built here. Either
option below finishes the build on a machine with normal internet access and takes just
a few minutes.

### Option A: Android Studio (no GitHub needed)

1. Install [Android Studio](https://developer.android.com/studio) if you don't have it.
2. File → Open → select the `LocationLogger` folder.
3. Android Studio will offer to generate the missing Gradle wrapper automatically —
   accept that, let it sync (first sync downloads the Android SDK/build tools, a few
   minutes).
4. Build → Build App Bundle(s) / APK(s) → Build APK(s). The finished file appears
   under `app/build/outputs/apk/debug/app-debug.apk` — Android Studio shows a
   notification with a "locate" link to it.
5. Copy that `.apk` to your phone (email, USB, Drive, etc.) and install it. You'll need
   to allow "install unknown apps" for whichever app you used to open the file, since
   it isn't from the Play Store.

### Option B: GitHub Actions (builds it in the cloud, no Android Studio needed)

A workflow file is already included at `.github/workflows/build-apk.yml`.

1. Create a new **private** GitHub repository and push this project to it:
   ```bash
   cd LocationLogger
   git init
   git add .
   git commit -m "Location Logger"
   git branch -M main
   git remote add origin https://github.com/<your-username>/<your-repo>.git
   git push -u origin main
   ```
2. On GitHub, open the repo's **Actions** tab — the "Build debug APK" workflow runs
   automatically on push (takes 2–3 minutes).
3. Once it finishes, click the completed run → under **Artifacts**, download
   `location-logger-debug-apk` — that's a zip containing `app-debug.apk`.
4. Transfer the APK to your phone and install it (same "allow unknown apps" step as
   above).

Keep the repo **private** since, while no secrets are committed to the code itself, you
likely don't want your tracking setup publicly discoverable.

### Required permissions

On first "Start location logging" tap, the app will ask for:
- **Location (while using the app)**, then **Location (all the time)** — Android requires a second, separate prompt for background access.
- **Notifications** (Android 13+) — needed to show the ongoing status notification.

No permission is requested silently or worked around; if you decline background
location, the app can only log while its screen is open.

## Security notes

- The bot token and linked chat ids are stored using `EncryptedSharedPreferences`
  (Android Keystore-backed AES-256), not plain text.
- Linking a **new** recipient always requires the current link code shown in the app —
  a leaked bot token alone is not enough to add an unwanted recipient, and you can
  invalidate a code at any time by regenerating it.
- Telegram chat history is tied to your **Telegram account**, not to one device — it
  will appear on every device logged into that account. Turn on Telegram's two-step
  verification (a password, under Settings → Privacy and Security) so account takeover
  isn't the weak link in this chain.
- Anyone currently linked can `/unlink` themselves, and you can remove a recipient by
  regenerating the link code (existing links stay until removed in a future update;
  for now, uninstalling/reinstalling or clearing app data resets all links).

## Limitations, honestly

- A factory reset or simply uninstalling the app will stop it completely — this is not
  designed to survive deliberate removal, and it shouldn't be: the notification is
  visible specifically so that is always possible.
- Location accuracy depends on GPS/network signal; indoors or with poor signal, fixes
  may be approximate or occasionally missed (they'll just resume on the next cycle).
