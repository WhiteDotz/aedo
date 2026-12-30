# Architecture

## Overview

Aedo is a modular, layered Android audiobook player (Kotlin + Compose), forked from VoicePlus and [Voice](https://github.com/PaulWoitaschek/Voice). It keeps the upstream separation between infrastructure, core domain logic and feature screens, and adds a WebDAV/remote-library stack, folder sync sidecars and a redacted diagnostic log.

At a high level:

* **Infrastructure modules** provide the app entry point, build tooling and navigation.
* **Core modules** encapsulate reusable domain and service logic (playback, scanning, data, remote access, folder sync, logging).
* **Feature modules** implement user-facing screens composed from core logic and UI components.
* Feature flags live in `:core:featureflag`; there is no remote config.

## Layers

### Infrastructure

* `:app` – Application entry point, manifest, DI graph, FileProvider and backup XML rules.
* `:navigation` – Navigation abstractions and route definitions.
* `:plugins` – Gradle convention plugins.
* `:scripts` – Build and utility scripts.

### Core (shared logic)

* **UI & theming:** `:core:ui`, `:core:strings` (UI text in `values` + `values-es`).
* **Data & storage:** `:core:data:api` (repositories/stores), `:core:data:impl` (Room, DataStore, snapshots/backups, encrypted credential store), `:core:documentfile` (SAF abstractions).
* **Playback & media:** `:core:playback` (ExoPlayer/Media3 playback, MediaLibraryService session, controller trust, gain clamp), `:core:sleepTimer:api`/`impl`.
* **Remote & sync:** `:core:remote` (WebDAV client, remote library crawler/cache, downloads, direct URL importer, cover search/download), `:core:foldersync` (per-device sync sidecars, position/bookmark/clip merge), `:core:documentfile`, `:core:scanner`, `:core:search`.
* **Cross-cutting:** `:core:common`, `:core:initializer` (app startup), `:core:logging:api` / `:core:logging:debug` / `:core:logging:diagnostic` (redacted persistent log), `:core:featureflag`.

### Features

Screen/flow modules own Compose UI and presentation logic:

* `:features:playbackScreen` – Player UI, gain dialog, sleep timer UI.
* `:features:bookOverview` – Library, shelves, series, book deletion.
* `:features:remoteLibrary` – Add/list WebDAV servers, probe, URL validation, remote downloads.
* `:features:settings` – Settings, diagnostic log screen.
* `:features:backup` – Snapshot backup/restore UI.
* `:features:cover`, `:features:bookmark`, `:features:characterList`, `:features:chapterEditor`, `:features:hiddenBooks`, `:features:listeningLog`, `:features:listeningStats`, `:features:sleepTimer`, `:features:folderPicker`, `:features:onboarding`, `:features:widget`, `:features:review:*`.

## Dependency flow

Features depend only on `:core` and infrastructure abstractions; `:core` modules never depend on features; `:app` and `:navigation` wire everything at runtime.

```
Infrastructure → Features → Core
```

## Key flows and security decisions

* **Playback session:** `PlaybackService` exports a `MediaLibraryService` for Android Auto/Automotive/system UI/notification control. `ControllerTrust` rejects sessions and custom commands from unknown packages at `onGetSession`, `onConnect` and `onCustomCommand`; trusted controllers are our package, media-notification/car controllers, known system packages and same-signature packages. Custom commands cannot bypass gain bounds: `VoicePlayer.setGain` and `VolumeGain` clamp boost to 0..9 dB.
* **WebDAV:** `WebDavClient` handles PROPFIND/GET/PUT/MKCOL and caps metadata/text response bodies. `AddRemoteSourceViewModel` validates the address with `RemoteSourceUrlPolicy`: HTTPS any host; plain HTTP only private IPv4/IPv6/CGNAT/tailnet/localhost/LAN hostnames; embedded userinfo rejected; scheme-less input defaults to HTTP for private hosts and HTTPS for public hosts. Response downloads are streamed and capped by `FileDownloader`; zip imports cap entries, uncompressed total and compression ratio.
* **Direct URLs:** `DirectUrlImporter` downloads a user-supplied `http(s)` file (or zip) into app-specific external storage and triggers a scan. No credentials are sent. Partial downloads are `.part` files and are removed when a size cap is exceeded.
* **Credentials:** `RemoteCredentials` stores username/password pairs in an `EncryptedMapDataStore` (`core:data:impl`): AES-GCM (`AndroidKeystoreKeyProvider`, alias `aedo.remote_credentials.v1`) over JSON, in `noBackupFilesDir`. The legacy plaintext DataStore file is read once, re-encrypted and deleted. Corrupt payloads or a lost key degrade to an empty map instead of crashing. Passwords never enter backups or logs.
* **Sync sidecars:** `FolderSync` writes per-device JSON under `.voice/` in a granted folder (`SafSyncStore`) or under `<baseUrl>/<syncPath>/<profile>/` on WebDAV (`WebDavSyncStore`). Each sidecar contains positions, speed, edited titles, bookmarks/clips, listening sessions, profile and device label; they are not app-encrypted. Sidecar reads are capped.
* **Diagnostic log:** `DiagnosticLog` receives Info/Warn/Error and crashes, applies `DiagnosticRedaction` before persisting (URLs → scheme+host, SAF/file paths, book metadata, voice search queries, credential-like key/values) and again on read/copy/share. `DiagnosticsLogScreen` only exposes the redacted content.
* **File sharing:** `ImageFileProvider` / `FileProvider` share only `filesDir/bookCovers/` through `cover_paths.xml`; `ImageFileProvider` also enforces the canonical path in code.
* **Backups:** Room DB / DataStore eligible settings use Android system backup (client-side encryption required in cloud); cover images are device-transfer only. External snapshot/backup ZIPs are written to a user-granted SAF folder and are not encrypted by Aedo. Legacy JSON-only backups are read with a byte cap.

## Tech decisions

* Compose + Material 3; Metro DI; Navigation3; ExoPlayer/Media3; Room; Kotlin Serialization; Coil; OkHttp for WebDAV/direct URLs; WorkManager for background downloads/imports.
* Local-first: no analytics, remote crash reporting, ads or remote config. Network I/O is limited to the user's WebDAV server, user-supplied direct URLs, optional DuckDuckGo cover search and cover image hosts.

## Module lifecycle

1. Add new functionality as a feature module.
2. Extract reusable logic into `:core` once multiple features need it.
3. Keep infrastructure minimal — wiring and build configuration only.
