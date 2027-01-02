# Changelog

[Français](CHANGELOG.fr.md)

## 0.10.1 (2027-01-02)
- Fixed: the app closed when "See all" appeared at the end of Resume.

## 0.10.0 (2027-01-02)
- Resume is shorter: 8 cards, then "See all". A title watched to 90% counts as finished.
- TV launcher: synopsis and wide image for titles in progress, favourite channels, and direct access to a title page or live TV.

## 0.9.2 (2026-12-31)
- TV: the page no longer shakes while the selected card zooms in.

## 0.9.1 (2026-12-31)
- Fixed: the app could close when the selected card left its row, for example while browsing with the remote.
- Top rated and "For tonight" rows no longer reshuffle while new ratings come in.

## 0.9.0 (2026-12-30)
- Movies and series: browse by genre, sort by newest, top rated or A–Z, with rows for Resume, My list, new releases and top rated at the top. Categories are still there.
- A language screen is offered once, to hide the countries and languages you do not watch. You can change it at any time.
- Resume on the home screen now includes the channels you watched recently. Press and hold a card to drop it.
- Home: My list and recent additions come first. With an OMDb key, a "For tonight" row changes every day.

## 0.8.0 (2026-12-30)
- A new device can sign in with Google on first launch: your subscription, OMDb key and language come back with the rest, with nothing to type.
- "Change my subscription details" in Settings, without signing out. On the same server, favourites and playback positions are kept.
- Your IPTV login details are now stored in the sync file in your own Drive, only if you link Google. That file is not additionally encrypted.

## 0.7.0 (2026-12-30)
- IMDb and Rotten Tomatoes ratings on films and series, through OMDb with your own free key (to be entered in Settings). Without a key, nothing is sent.
- Home: "Top rated movies" and "Top rated series" rows, filled as ratings come in.

## 0.6.1 (2026-12-27)
- Fixed: a movie or an episode could stay on loading when resumed, until you skipped forward or back. When the server sends the video too slowly, Séance now replaces the connection by itself and carries on from the same place.

## 0.6.0 (2026-12-27)
- An Android TV launcher signed with the same key as Séance can show what you were watching and open it directly at the right place, or open a recent channel.
- This sharing is read-only and never includes your address, username, password or add-on links. Any other app is refused.

## 0.5.0 (2026-12-27)
- Separate search for live channels, movies and series, available from each tab.
- Live: categories are chosen by country, then by theme. Countries and categories you already watch come first.
- Home: Netflix, MBC Shahid and Disney+ rows come first, when the provider offers them.
- Fixed: the app could close by itself on TV when a home row disappeared.

## 0.4.0 (2026-12-26)
- The interface is now available in English, French and Arabic, with a right-to-left layout for Arabic.
- Séance follows the device language. On Android 13 or later, another language can be chosen in Settings.

## 0.3.0 (2026-12-26)
- Linking now uses the device's Google services: you pick your account, with no code to copy.
- If those services refuse, as on some TVs, Séance shows a QR code to scan with your phone, with the code next to it.
- Devices that are already linked stay linked.

## 0.2.2 (2026-12-26)
- Fixed: on TV, the home screen could open too far down and hide the resume row and personal list.

## 0.2.1 (2026-12-26)
- New signing key. Versions 0.2.0 and earlier must be uninstalled before installing this one.
- Torrent add-ons and add-ons without a catalogue are now clearly flagged.
- Fixed: invisible selection on white buttons, and selection lost when a poster disappears.

## 0.2.0 (2026-12-26)
- New Streaming section, powered by Stremio-format add-ons.
- Optional sync between devices through Google Drive: add-ons, lists, playback positions, hidden categories and intros.

## 0.1.0 (2026-12-26)
- First version: live TV, programme guide, movies and series through Xtream Codes or M3U.
- Resume playback, personal list, search, audio and subtitles, next episode.
- Skip intro button, remembered for each season.
