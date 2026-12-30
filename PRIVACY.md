# Privacy Policy — Aedo

**Effective date:** 2026-12-29

Aedo is an open-source Android audiobook player (a GPL-3 fork of VoicePlus, itself a fork of Voice). It has no account, no store, no DRM and no telemetry. This policy describes what data the app handles, when data leaves your device, and what permissions it uses and why.

---

## What data we collect

Aedo is local-first: it plays audiobooks offline and does not send usage data to Aedo servers (none exist).

On your device the app stores:

- Your audiobook library (titles, authors, chapter positions, cover art)
- Listening history and statistics (when you started/stopped listening and for how long)
- Character lists, bookmarks and clips you create
- App preferences: playback speed, skip distance, sleep timer settings, media button mappings, library layout, profiles
- Remote server definitions (address, username, paths) and, encrypted separately, the WebDAV password
- Optional diagnostic log (see below)

By default this data lives in the local Room database (`autoBookDB`), Android DataStore and app-private files.

## WebDAV, direct URLs and sync sidecars

You may add your own WebDAV server (for example a home server or a Tailscale-only server). Aedo connects directly to the address you enter; no Aedo server sits in between.

- **Library and downloads:** Aedo lists the books on your server and downloads audio and cover files you request. Playback of remote files may stream/range-request from that server.
- **Credentials:** the WebDAV password is encrypted at rest with AES-GCM using a key from Android Keystore, in `noBackupFilesDir` (excluded from backups and logs). The username and server address are stored with the server definition in the database. The password is sent to your server using HTTP Basic authentication. An old plaintext credential file is migrated and deleted on first run. If the Keystore key is lost (for example after a reinstall) the stored password is treated as absent and must be entered again.
- **Sync sidecars:** to sync between phones, Aedo writes small JSON files with position, playback speed, edited book titles, bookmarks/clips (including notes), listening sessions, profile name and device label. They go into the `.voice/` folder inside a folder you granted, or, for WebDAV, to `<baseUrl>/<syncPath>/<profile>/sync-<device>.json`. Anyone with access to that folder or server can read them; they are not additionally encrypted by Aedo.
- **HTTP policy:** HTTPS is allowed to any host. Plain HTTP is allowed only to private LAN/CGNAT/tailnet addresses, localhost and LAN-only hostnames; public addresses require HTTPS. URLs with an embedded username/password are rejected (use the credential fields).
- **Cleartext caveat:** if you use plain HTTP on your LAN or tailnet, the password, book metadata and audio travel unencrypted on that network. Android's network configuration still permits cleartext because your server address is user-supplied; the app's validation restricts it to private/local hosts. Prefer HTTPS when your server supports it or when the network is not trusted.

**Direct URLs:** you can paste an `http(s)` link to a single audiobook file or zip. Aedo downloads it directly from that host (no credentials attached) and stores it in app-specific external storage under `Android/data/mx.whitedot.aedo/…/files/library`. The host sees your IP address and request. Resource limits cap download size, zip entry count/uncompressed size/compression ratio and metadata response sizes.

---

## Other data that leaves your device

- **Cover search (optional):** when you open "Search for cover online" and search, the book title and author are sent to DuckDuckGo's image search (`https://duckduckgo.com/`). Opening a result downloads the image from its host. No device identifiers or tokens are attached; those services see your IP address. Cover files are cached locally.
- **External folder backups:** if you configure a backup folder, Aedo writes a ZIP there (library data, settings, edited titles and cover images). These archives are not encrypted by Aedo; store them in a trusted location. Older JSON-only backups remain readable.
- **Android system backup:** see below.

Aedo has no analytics, remote crash-reporting, advertising or remote-config SDKs, and no advertising ID (`AD_ID` is explicitly removed).

## Android system backup

If Android system backup is enabled, Android may back up the Room database and ordinary DataStore preferences (encrypted by the system when client-side encryption is available), including progress, bookmarks, listening history, character lists, chapter-name corrections, hidden books and settings. Backups exclude audiobook files, SAF folder permissions, WebDAV credentials (stored in `noBackupFilesDir`), internal snapshot files, backup-folder state and open listening-session checkpoints. Device-to-device transfer may include cached cover images (`bookCovers/`) but never audio or folder permissions. Because credentials are not backed up, a reinstall restores the server definition but not its password.

## Diagnostic log and sharing

Aedo keeps a size-capped diagnostic log in app-private storage (`files/diagnostic.log`) with Info/Warn/Error events and uncaught exceptions, so a user can attach it to a bug report from Settings → Diagnostic log. It is never sent automatically. Before anything is written to disk the app redacts it: URLs keep only scheme and host (no userinfo, path, query or fragment), SAF/file paths become placeholders, book titles/authors and voice search queries are removed, and credential-like values (`password=`, `token=`, `user=`, authorization headers) are masked. The same redaction is applied again when the log is displayed, copied or shared. The log is not included in system backups by the explicit backup rules.

## Permissions and why

| Permission | Why the app needs it |
|------------|---------------------|
| `INTERNET` | WebDAV library/download/sync, direct URL imports, optional cover search and cover downloads. |
| `ACCESS_NETWORK_STATE` | Check connectivity and honor "download only on Wi-Fi". |
| `FOREGROUND_SERVICE` | Keep playback/download services running in the background. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Declare the media playback foreground service (Android 14+). |
| `FOREGROUND_SERVICE_DATA_SYNC` | Declare the foreground service used by WorkManager to download books / import direct URLs. |
| `POST_NOTIFICATIONS` | Show playback and download notifications. |
| `WAKE_LOCK` | Prevent the CPU from sleeping while audio plays. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Let you exempt Aedo from battery optimization so long playback is not interrupted; prompted, not assumed. |
| `RECORD_AUDIO` | Optional, off by default: "knock to extend" sleep timer listens for two/three knocks for a few minutes after the timer fires. Only loudness windows are measured on-device; nothing is recorded, stored, transcribed or sent. |
| `FOREGROUND_SERVICE_MICROPHONE` | Required on Android 14+ for that short background listening window; a notification is visible. |

**Storage:** handled through Android's Storage Access Framework (SAF). Aedo requests no broad storage permissions (`READ_EXTERNAL_STORAGE`) and only accesses folders/files you explicitly grant. App-specific external storage is used for downloads under `Android/data/mx.whitedot.aedo/`. FileProvider sharing is limited to the app-private `bookCovers/` directory.

**Location:** not used, requested or declared.

## Retention and deletion

Aedo keeps local library records, listening history, bookmarks, clips and settings until you delete them in the app or clear/remove the app. Uninstalling removes local data subject to any Android system backup or external backup you enabled. You control external backup copies and your WebDAV server's data; Aedo operates neither. The diagnostic log can be cleared from Settings.

## Changes and contact

Changes are committed to the public repository alongside the code. Current policy and issues:
https://github.com/WhiteDotz/aedo

---

*Aedo is a GPL-3 fork of VoicePlus by Mistermo, itself a fork of the [Voice Audiobook Player](https://github.com/PaulWoitaschek/Voice) by Paul Woitaschek.*
