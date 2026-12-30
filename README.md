# Séance

[Français](README.fr.md)

A video player for Android tablets and Android TV: IPTV on one side, add-on streaming on the other, in a poster-based interface that works by touch or with a remote.

**Séance provides no content, no playlists and no add-ons.** You use your own sources and must have the right to watch them.

The interface is available in English, French and Arabic, with a right-to-left layout for Arabic.

![Streaming section](docs/captures/accueil-streaming.jpg)

| Details | Grid |
|---|---|
| ![Details](docs/captures/fiche.jpg) | ![Grid](docs/captures/grille.jpg) |

*Fictional titles and posters from the project's test server.*

## Features

- **IPTV**: Xtream Codes login or M3U link; live channels, programme guide, movies and series.
- **Streaming**: a separate section powered by Stremio-format add-ons. Séance plays direct links (HTTP, HLS). It does not play torrents.
- **Viewing**: resume playback, personal list, search, audio and subtitle selection, next episode, a skip intro button, and countries and categories you can hide.
- **Optional sync** between devices through Google Drive.

## Install

Android 8 or later.

- **With F-Droid** (offers updates automatically): in F-Droid, open Settings, then Repositories, and add:
  `https://nox-atlas.github.io/seance/fdroid/repo?fingerprint=9A15E0437E1156695D478CC96E68B553828CAB6632FB873A2C129A531F002107`
- **Manually**: download the APK from the [latest release](https://github.com/nox-atlas/seance/releases/latest).

Only download Séance from this page. SHA-256 fingerprint of the app certificate:

```
365b0f9e8a1b9f9d94faa276362a523d1deb2a0836c587e73ff863d6f4b052a4
```

## Privacy

- No ads and no analytics.
- IPTV credentials are encrypted, are sent to your provider and, only if you link Google, saved in the sync file in your own Drive.
- Sync is off until you link a Google account. It uses a single file, `seance-synchro.json`, in your Drive. Séance cannot access any other file.
- Add-on links are stored in that file. If they contain a personal key, the key is there too.
- Linking uses the device's Google services. If they refuse, as on some TVs, Séance shows a QR code that opens Google's page. Only approve a code that is displayed in Séance, on your own device.

Details: [privacy policy](https://nox-atlas.github.io/seance/confidentialite.html).

## Build

You need JDK 17 and Android SDK 35.

```
./gradlew testDebugUnitTest assembleDebug
```

Sync requires your own registration with Google: see [docs/google-sync.md](docs/google-sync.md). Without it, the rest of the app works.

`node fake-server/server.js` starts a test server with a fictional catalogue.

## License

[GPL-3.0-or-later](LICENSE). You may use, modify and redistribute Séance; if you distribute a modified version, you must publish its source code under the same license.

Séance is not affiliated with Stremio, Google or any IPTV provider.
