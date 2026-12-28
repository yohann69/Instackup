<p align="center">
  <img src="docs/screenshots/hero.png" alt="Instackup: your Instagram memories, offline and yours">
</p>

<p align="center">
  <b>Instagram gives you a giant <code>.zip</code>. Instackup gives you your memories back.</b>
</p>

<p align="center">
  <a href="https://github.com/yohann69/Instackup/releases/latest"><b>⬇️ Download the APK</b></a>
  &nbsp;·&nbsp; Android 9+ &nbsp;·&nbsp; 5 MB &nbsp;·&nbsp; No account &nbsp;·&nbsp; No Internet
</p>

---

You asked Instagram for your data. You got thousands of files in dozens of folders, and years of conversations buried in raw web pages.

**Instackup turns that archive back into an app.** Pick the `.zip`, wait for the import, then scroll your posts, replay your stories and reread your chats in an interface you already know.

## See it

| Your feed | Your stories | Your chats |
| :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" width="250" alt="Home feed with stories"> | <img src="docs/screenshots/story.png" width="250" alt="A story with its statistics"> | <img src="docs/screenshots/chat.png" width="250" alt="A conversation with a photo, a voice message and reactions"> |
| **Search everything** | **Your profile** | **Your activity** |
| <img src="docs/screenshots/search.png" width="250" alt="Search results across messages and activity"> | <img src="docs/screenshots/profile.png" width="250" alt="Profile grid"> | <img src="docs/screenshots/activity.png" width="250" alt="Likes, comments and saved posts"> |

### Two looks, one tap

Prefer something more Android? Tap the palette icon to switch from the Instagram-like theme to **Material 3 Expressive**. Both come in light and dark.

| Material: home | Material: chat | Material: profile |
| :---: | :---: | :---: |
| <img src="docs/screenshots/material-home.png" width="250" alt="Home in Material 3 Expressive"> | <img src="docs/screenshots/material-chat.png" width="250" alt="Chat in Material 3 Expressive"> | <img src="docs/screenshots/material-profile.png" width="250" alt="Profile in Material 3 Expressive"> |
| **Material: dark** | **Instagram-like: dark chat** | **Instagram-like: dark profile** |
| <img src="docs/screenshots/material-dark.png" width="250" alt="Dark home in Material 3 Expressive"> | <img src="docs/screenshots/chat-dark.png" width="250" alt="Dark chat"> | <img src="docs/screenshots/profile-dark.png" width="250" alt="Dark profile"> |

<sub>These are screenshots of the real app showing a made-up account. Every person, message, number and picture in them is fictional.</sub>

## Why you'll like it

- 💬 **Conversations that feel alive.** Private and group chats with photos, videos, voice messages, reactions and shared posts. Jump to any date.
- 🔎 **One search for everything.** Messages, accounts, captions, comments, likes and saves. Tap a message to land on it in its conversation.
- 📸 **Posts and stories, as they were.** Carousels, captions and places, plus the story statistics Instagram includes in the export.
- ❤️ **Your whole activity.** Likes, comments, saved posts and collections, followers, and who doesn't follow you back.
- 🗑️ **Import once, delete the `.zip`.** Everything is copied into the app's private storage.
- 🌗 **Two themes, light and dark.**

## Private by design

Your messages are nobody else's business, so the app **does not have Android's Internet permission**. It can't upload anything. There is no login, no analytics and no ads, and app data is excluded from Android backups.

You can check this yourself in the [manifest](app/src/main/AndroidManifest.xml).

## Get started

1. **Request your export.** In Instagram: *Settings › Accounts Center › Your information and permissions › Export your information*. Choose **All time** and **high** media quality.
2. **Install Instackup** from the [latest release](https://github.com/yohann69/Instackup/releases/latest). Android will ask you to allow installs from your browser or file manager.
3. **Pick the `.zip`**, or all of them if Instagram split your export.

You need free space roughly equal to the size of your export, plus 200 MB, on top of the `.zip` itself.

## Good to know

- **Uninstalling the app deletes the imported data.** Keep a copy of your `.zip` somewhere safe.
- The interface is in **French** for now.
- HTML exports are the best tested. JSON exports are supported, but have only been tested on small samples.
- The app can only show what Instagram exports. Other people's profile pictures aren't included, so you'll see their initials. Liked and saved posts appear as links, without their images.
- The APK is signed with a debug key, not a Play Store key.

## Build it

You need JDK 17 or later and the Android SDK (platform 37).

```bash
./gradlew :app:assembleRelease
```

The APK lands in `app/build/outputs/apk/release/`. Run the tests with:

```bash
./gradlew :app:testDebugUnitTest
```

Set `EXPORT_DIR=/path/to/unzipped-export` to also run the parsers over a real export.

<details>
<summary>How the code is organised</summary>

Kotlin, Jetpack Compose, SQLite full-text search, Coil and Media3.

| Path | Role |
| --- | --- |
| `data/Records.kt` | Parses the export's HTML and JSON files |
| `data/Importer.kt` | Copies the `.zip` and builds the database |
| `data/Db.kt` | Schema, queries and search |
| `data/Catalog.kt` | French names for the export's categories |
| `ui/` | Compose screens and themes |

HTML exports write dates in a fixed UTC−8 offset. Instackup converts them to the phone's time zone.

</details>

---

<sub>Instackup is an independent project. It is not affiliated with, endorsed by or sponsored by Instagram or Meta. Instagram is a trademark of Meta Platforms, Inc.</sub>
