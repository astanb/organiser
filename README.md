<img src="assets/icon.svg" width="64" height="64" alt="">

# Family Organiser

A family organiser for an Android tablet, designed to stay on a wall or kitchen counter. It shows a shared calendar, to-do lists for each person, a shopping list, a weekly meal plan and the weather.

It runs on Android 8 or newer, including Amazon Fire tablets.

## Install it

1. On the tablet, open this repository's **Releases** page in the browser and download the latest `organiser.apk`. The repository is private, so sign in to GitHub first.
2. Open the downloaded file. The tablet will ask you to allow installing apps from the browser; allow it, then tap **Install**.
3. Open **Family Organiser**.

To update later, download the newer `organiser.apk` and install it over the top. Your data stays.

## Set it up

The app opens on an example household so you can look around. To make it yours:

1. **Add your family.** The first launch asks for the names of the people in your household. You can change them later under **Options → Family members**. "Family" is always there for things you do together.
2. **Leave the example.** Tap the options button (top right), then **Use my household**.
3. **Choose your town** under **Options → Weather location**.
4. **Pick colours** for each person under **Options → Family colours**.

### Calendar

The organiser shows calendars that already sync to the tablet. Add your calendar account in the tablet's own settings first (Google, or iCloud through a CalDAV sync app such as DAVx⁵), then link them under **Options → Calendars**.

You can link calendars to General (things that aren't one person's) and to each person, and a person can have several (for example iCloud and Google). A person's calendars show in their colour, and you choose which one receives new events for them. Events for anyone without their own calendar go in the General calendar with their name at the start of the title, for example `Sam: Swimming`, which is also how the organiser colours them.

Events in a linked calendar can repeat daily, weekly, fortnightly, monthly or yearly. Editing or deleting a repeating event changes every occurrence; to change a single occurrence, use a phone.

Without a synced calendar you can still add events; they are kept on the tablet only.

### Screen sleep

Under **Options → Screen sleep** the organiser can darken the screen when nobody is about. It wakes on a tap, and optionally on movement seen by the front camera or on sound heard by the microphone. Pictures and sound are only checked for change on the tablet; nothing is saved or sent.

### Voice

Tap **Speak items** on the Shopping tab and say what you need, pausing between items. Say "delete" to remove the last one and "stop" to finish. This works offline.

A free Groq key adds three things: much better recognition, natural read-back voices, and **Speak an event** and **Speak a to-do**, which turn a sentence such as "Sam has swimming on Thursday at half four" into an entry after you confirm it.

1. Create a key at <https://console.groq.com/keys>.
2. In the Groq console, open the playground for the `canopylabs/orpheus-v1-english` model once and accept its terms.
3. Enter the key under **Options → Speech key**.

With a key, the phrases you speak after tapping a Speak button are sent to Groq. The free tier allows about 100 spoken replies a day.

### Shopping list on an iPhone

**Send to phone** on the Shopping tab shows a QR code. Scanning it with an iPhone runs a Shortcut named `Shopping list`, which you create once in the Shortcuts app:

1. Receive **Text** as input.
2. **Split Text** by New Lines.
3. **Repeat with Each** item: **Add New Reminder** to a list of your choice.

The dialog can also show a plain-text code that any phone can copy.

## Build it yourself

You need a JDK and the Android SDK.

```sh
cd native
./gradlew assembleDebug
```

The APK is written to `native/build/outputs/apk/debug/OrganiserNative-debug.apk`. Install it with `adb install -r`.

To bundle your own Groq key into a build, add `groqApiKey=...` to `native/local.properties`, which git ignores. An APK built that way contains the key, so do not share it. Build one that is safe to share with:

```sh
./gradlew assembleDebug -Pshareable
```

Run the unit tests with `./gradlew testDebugUnitTest`.

Created in [T3 Code](https://t3.codes).
