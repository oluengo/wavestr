# Changelog

## [Unreleased]

- **The beta channel is retired.** There's no more test version: it stayed at 0.17.0 and will no longer tell you about new versions. If you have it, move your favourites to the regular Wavestr with Nostr (favourites on Nostr) or by exporting and importing them, and then uninstall it.

## [0.17.1]

- **Web design:** the "LIVE" badge stays on one line with stronger contrast (4.5:1 or more in light and dark), and the player no longer repeats the title above and below. Streams without an image get a lower card in the colour of their initial, and the viewer count has a person icon. Countries show in your language ("Reino Unido", not "The United Kingdom Of Great Britain…"). The player's "Volume" chip is now "Boost" (also on Android and desktop). More space between the Settings title and the first card.
- **Landing and shared pages:** "Android · PC · Web", feature cards of similar length, and a broken /live/ or /s/ link now offers "Open Wavestr".
- **Web:** two open tabs no longer overwrite each other's favourites; a slow old search no longer replaces the latest results; the country for "Near you" comes from the device language (e.g. Japanese → Japan); the ⋮ buttons and the volume control have accessible names; the small player's play button works with the keyboard.
- **Landing:** the release date is no longer an empty link while it loads or if GitHub doesn't answer, and the screenshots can be browsed with the keyboard.
- **Stream page (/live/):** checks the id and signature of each event and that it is the one asked for (author, kind and "d"); anything else is dropped.
- **Web wallet (NWC):** new option "Remember in this browser" (Yes / No). With No, the connection only lasts while the tab is open. It's better to create the connection in your wallet with a low spending limit.
- **Android backups:** the wallet connection (NWC) and the remote signer (bunker) are left out of Android's cloud backups and device transfers.
- **Web:** Content Security Policy (only its own scripts), letting through radios, HLS, images, relays and zaps.
- **Security (Android and desktop):** every event from the relays is checked (id and signature) and anything that doesn't validate is dropped: profiles, follows, relays, chat and zaps.
- **Zaps:** a zap receipt only counts if it is signed by the Lightning server of whoever is paid (its `nostrPubkey`); if that can't be known, it isn't added. Same on the web.
- **Web zaps:** if the wallet doesn't answer in time, it now says to check in your wallet whether it was paid before trying again.
- **Update inside the app:** the signature check also reads the older signature field when the new one comes back empty, and "Update" can be closed or retried if Android doesn't answer.
- **Favourites on Nostr, without losing anything:** before uploading a change, Wavestr now always downloads the copy on Nostr first; if another device changed it, both are combined and the result is uploaded (before, a change on one device could overwrite what another had just added). Deletions are compared with the last synced version, so something you deleted doesn't come back. On the web, the sync data is now tied to the account and cleared when you sign out or switch account, so switching from one account to another no longer skips the other account's favourites. Same on Android, desktop and web.
- **Web, offline:** the web app's service worker now only removes its own old copies ("wavestr-…"), so it no longer deletes the offline copies of other apps on the same site (Usus, Tansu). It also saves the app's scripts and styles when it installs, so Wavestr opens without a connection.

## [0.17.0]

- **If you have 0.16.x, update by hand this time. From 0.17.0 on, Wavestr updates from inside the app.**
- **Si tienes la 0.16.x, esta vez actualiza a mano. Desde la 0.17.0, Wavestr se actualiza desde dentro de la app.**
- **Update inside the app (Android), like Mimamori:** the new-version notice and "Check now" lead to "Update to X". Before starting, Wavestr shows what's new (link to the release), the APK size and the four steps: download from GitHub (better on Wi-Fi), check the signature, the "Install unknown apps" permission (only the first time: Android opens its settings, you turn it on and come back) and confirm in Android (your data is kept). It works even if you installed Wavestr from Zapstore or Obtainium: same APK, same signature. "Not now" / "Update", with a progress bar.
- **Only installs if the signature matches** the installed app (and the APK's SHA-256 published by GitHub). If not: "The signature does not match. It is not installed." and the file is deleted. The APK is downloaded to the app's cache and deleted when it finishes or fails. The beta downloads betas; the stable version, stable versions. It never installs by itself: Android always asks you to confirm.
- **Permissions:** notifications are only asked for when you turn on the notice (or set a reminder), no longer when the app starts; "Install unknown apps" only when you tap "Update". Both are explained in Settings › Privacy.
- Desktop still opens the release page; the web updates itself.

## [0.16.1]

- **Settings:** Wavestr's own block at the top now starts folded, with one line saying what's inside ("▸ Wavestr · Playback · Zaps"; on desktop also Window, on the web Zaps and Install app). Tap it to open; Wavestr remembers if you left it open (on each device).

## [0.16.0]

- **New-version notice (optional, off by default):** Settings › Updates has "Notify me of new versions" (Yes/No). With Yes, Wavestr checks GitHub (api.github.com) at most once a day, when you open it — never in the background, and it sends none of your data. On Android it shows a notification ("Wavestr X available"), once per version, that opens the release page; it doesn't download or install anything. On desktop it shows a strip inside the app. "Check now" works even with No. Stable checks stable releases; the beta checks the beta.
- **First-run question:** after installing or updating, Wavestr asks once whether to notify you of new versions.
- **Settings reorganised** in the same order as the other apps (Usus, Tansu, Mimamori): Wavestr's own settings at the top (Playback, Zaps; Window on desktop), then General (language, theme), Nostr (account, relays, backups), Updates, Privacy ("What Wavestr connects to") and About (version and what's new, code and licence, support). On Android, desktop and web; the web's Updates just says it updates itself.

## [0.15.0]

- **Share a stream:** the text reads "discovering a new #stream on #nostr via #wavestr" (in the app's language, same hashtags), with a link to the stream's new Wavestr page and, after two line breaks, the streamer: on Nostr just the mention (nostr:npub…, the client shows the name); in Share › Text, the name and an njump link. Also in Share › Text on desktop and web.
- **New stream page** (oluengo.github.io/wavestr/live/, in English): shows the stream and links to open it in Wavestr (Android), watch it on the web app, open it in a Nostr app or view the Nostr event. On Android, /wavestr/live/ links open the app and play the stream.
- **Share a radio station:** "listening <station> via #wavestr : listen here: <link>" (in the app's language, same hashtag), in the Nostr note and in Share › Text on Android, desktop and web.

## [0.14.0]

- **Favourites first:** the app now opens on Favourites (Android, desktop and web), with a clear message and shortcuts to Radios and Streams when you have none yet, instead of a blank screen while streams load.
- **Favourites ≠ Nostr follows:** the Favourites screen now says they're saved in Wavestr, separate from who you follow on Nostr.
- **Updates in About**, as in Usus: Wavestr doesn't check for new versions by itself; links to Zapstore, Obtainium (with the link to copy) and the GitHub releases, and how to check the APK is genuine.

## [0.13.1]

- **Remove a streamer from favourites while they're offline:** the item options now show Share, View profile and Remove from favourites at the top, with the folders below. The streamer's profile also has a favourite button next to Follow.

## [0.13.0]

- **Post on Nostr when sharing:** if you're signed in with Amber or a bunker, sharing a station, a folder or your favourites can write the note directly from your account, in the app's language, with the link (and a mention if it's a streamer). You can edit it before posting.
- **Player bar:** previous, play and next stay centred whether or not there is a zap button.

## [0.12.0]

- **More compact player:** a slim bar at the bottom with zap, previous, play, next and favourite, and the full-width chat box below it, leaving more room for the chat.
- **Follow and unfollow** the streamer from the player and from their profile (NIP-02, with Amber or a bunker). The rest of your follow list is kept; if it isn't found on your relays, the app asks before creating a new one.
- **Fixed:** if Android closed the app in the background (for example, when opening YouTube), coming back showed the player with "Nothing playing". It now goes back and leaves the last station ready to play.

## Web (new)

- **Web app and PWA** at <https://oluengo.github.io/wavestr/app/>: radio (https stations only), streams with video, chat, reactions and zaps (NWC, WebLN or QR), favourites with folders and encrypted sync, sharing and import, upcoming with reminders, volume boost and sleep timer.
- **Sign in** with a NIP-07 extension, a NIP-46 bunker or a read-only npub.
- **Shared links:** the link page also offers "Open on the web".

## Desktop (beta)

- **Desktop downloads in the beta:** Linux (`.deb`, `.tar.gz`) and Windows (`.msi`). Needs VLC.
- **On par with Android:** sign in with a bunker (NIP-46), chat with reactions and zaps to messages and to the stream (NWC or QR), encrypted favourites on Nostr (the same as on the phone), upcoming with reminders (system notification), sharing (link, M3U, text) and importing links with a preview, per-station volume boost, unified player with pinned video and full screen.

## [0.11.1]

- **Favourites:** the note no longer says Nostr sync is coming later; if you don't sync, it tells you where to turn it on.
- **Player:** a little more space between the status bar and the now-playing bar.
- **Sign in:** the read-only text mentions Amber and bunker for chatting, reacting and sending zaps.

## [0.11.0]

- **Unified player (radio and streams):** what's playing is always at the top (thumbnail, title and song or host), with the video below if there is one; the scrolling part in the middle (artwork, details, chat or similar stations); the same controls for everything at the bottom and, in live streams, the chat box.
- **Upcoming:** scheduled streams (NIP-53) and timed calendar events (NIP-52) from people you follow and your favourite streamers, in Streams and on each profile. With the time in your zone and, if the organiser is in another, theirs too.
- **Reminders:** alert when it starts or 5, 15 or 60 minutes before; tapping the alert plays the stream (or opens the profile if it hasn't started yet). They survive phone restarts.
- **Streams with video:** the video stays pinned at the top while you read or type in the chat. **Full screen** in landscape.
- **Reactions and zaps from the chat:** tap a message to react (NIP-25) or zap its author; you can also react to the stream. Counts are shown on each message.
- **Sign in with a bunker (NIP-46):** nsecBunker, nsec.app and other remote signers with a `bunker://` link. Signs chat, reactions, zaps and encrypted favourites, like Amber.
- **Volume boost** per station (+3 to +12 dB) for those that play quietly; remembered for each one.
- **Chat:** when typing, the keyboard no longer covers the text box; the player shrinks and keeps it in view.
- **Favourites:** tapping a streamer who is live plays their stream right away (previous/next goes through the other live favourites). If they're not live, their profile opens; the profile is also in their ⋮ menu.
- **Share** a station or streamer (from the player or its menu in Favourites), a folder with its subfolders, or all favourites (share button in Favourites: shares what you're viewing). Three formats:
  - **Link:** opens Wavestr and shows a preview to choose what to add; without the app, a web page with the list, the M3U download and how to install it. Everything is inside the link: it goes through no server.
  - **M3U playlist** for VLC and other players (radios only).
  - **Text** with the station names and addresses.
- When importing, a folder arrives as a folder; "all favourites" go into a new "… (shared)" folder. What's already in your favourites isn't duplicated.

## [0.10.0]

- **New icon:** the ring with the wave, refreshed, with an amber → coral → magenta gradient on a dark background; also in the Android 13+ themed icon and the widgets.
- **Android Auto:** Wavestr shows up in the car with Favourites (and their folders), Streams that are live, Radios (popular and near you) and the last one played; voice search for stations and previous/next. Outside Google Play you need to turn on "Unknown sources" in Android Auto's developer settings (steps in the README).
- **Stream chat:** you can now write (signed with Amber).
- **Widgets:** previous/next on the bar and the player.
- **Settings reorganised:** a main screen with categories (Account, Zaps and wallet, Playback, Appearance and language, Favourites and backups, Relays, About) and a summary of each.

## [0.9.0]

- **Previous / next** also for Nostr streams (through the Streams list) and when reopening the app with a radio playing. The buttons are always visible; they're dimmed when there's nowhere to go.
- **Desktop:** the Linux and Windows version is removed from the downloads while it's being finished.
- **Relays:** the lists in Settings → Relays collapse and expand (closed by default, with the number of relays visible).
- **Previous / next station** (phone and desktop): if the radio is in favourites, it jumps between the favourites in its folder (or all of them); if not, through the list you picked it from (popular, near you, style, search, similar). On Android also from the notification, lock screen, headphones and car; on desktop, from the tray.
- **Buffer against dropouts** (Settings → Playback, phone and desktop): Auto, Live, 10, 20 or 30 s. More buffer means fewer dropouts with bad coverage, at the cost of being a few seconds behind live; the radio shows "Loading 12/20 s" while it fills. Auto: live on wifi and 20 s on mobile data. Default: 10 s.
- **Favourites:** Nostr streamers show whether they're live ("LIVE") or not ("Offline"), on phone and desktop. In the favourites widget, a red dot marks those who are live. Checked when opening Favourites and every minute.

## [0.8.0]

- **Home screen widgets (Android):** Bar (4×1), Player (4×2), Favourites (4×2, with the folder you choose) and Square (2×2). Play/pause, surprise and favourites without opening the app; if nothing is playing, play starts the last station. They follow the phone's theme and your accent colour.

## [0.7.0]

- **Sleep timer** (Android and desktop): 15, 30, 45, 60 or 90 minutes, with the volume fading in the last 30 seconds; "+10 min" and cancel. With a Nostr stream, also "when the stream ends".
- **"Directos" is renamed "Streams"** in Spanish and Catalan: radio is live too; streams are the Nostr ones.

## [0.6.0]

- **Wavestr for Linux and Windows** (beta): `.deb`, `.tar.gz` and `.msi`. Adaptive window (phone layout, side navigation or three columns with the player pinned), tray icon to keep listening with the window closed, size and position remembered. Live streams, radios (with PLS/M3U import), favourites with folders, surprise, relays, backups to move favourites from the phone. Plays with VLC. Sign in with npub (read-only) for now.

## [0.5.0]

- **Tablets and phone in landscape:** side navigation; on wide screens the player stays pinned on the right with the chat and zaps.
- **Similar stations** below the radio player, by style.
- **Surprise button** (the die, at the top of Live, Radios and Favourites): radio, stream or both; from your favourites or from everything. Remembers your choice.
- **Editable Wavestr relays** in Settings → Relays: add the ones you want (e.g. those of a streaming platform), remove them or go back to the defaults. Your NIP-65 list is shown but not touched.

## [0.4.0]

- **Radiostr is renamed Wavestr** (the name was already taken). New logo: a ring crossed by a wave. It's a different Android app: install Wavestr and, if you had Radiostr, export your favourites first (Settings → Data and backups) and import them in Wavestr.
- **Favourites on Nostr:** after signing in with Amber, the app asks whether to store them on Nostr, encrypted so only you can read them. They sync automatically and can be restored on another phone with your account (Settings → Favourites on Nostr).
- **Violet** as the default accent colour (also in the icon).

## [0.3.0]

- **Zaps with NWC:** connect your wallet (Nostr Wallet Connect) in Settings → Zaps and send zaps to live streams from the player. With Amber, the zap is signed by you; without a session, it's anonymous. With no wallet connected, your Lightning app opens or the invoice is copied.
- **Monthly zap limit** and default amount. The NWC connection is stored encrypted with the Android keystore and never goes into backups.
- **Stream chat and zaps** visible in the player (read-only for now), with the sats total.
- **Station artwork:** if the directory has no logo, it's looked up on the station's website (icon, apple-touch-icon, og:image) and saved.
- **Export and import favourites:** full JSON backup (folders included) or M3U playlist; on import, it's merged with what you already have.
- **Accent colour** to choose: green, violet, coral, blue or raspberry.

## [0.2.0]

- **Your Nostr profile:** your avatar at the top of each tab; tap it for your name, NIP-05, follows, relays, npub and Lightning address. Wavestr reads it, it doesn't change it.
- **Online radio** with the free Radio Browser directory: popular, by country (the phone's by default), by style and search.
- Stations with several URLs are grouped and their **quality** is chosen in the player (Auto: the best on wifi, the lightest on mobile data).
- **Now-playing song** (ICY metadata) and a warning when a station doesn't respond, with the option to try another format.
- **Import PLS/M3U:** paste a URL, a link to the playlist or its contents, or pick a file.
- **Favourites in folders and subfolders:** radios and Nostr streamers; move, rename and delete (contents move up to the parent folder). Stored on the phone.

## [0.1.0]

- Nostr live streams (NIP-53) from people you follow or from all of Nostr.
- Audio-only or video without interrupting the stream; automatic audio with the screen off and on mobile data.
- Selectable video quality.
- Streamer profile with their recordings.
- Sign in with Amber or with your npub (read-only).
- Catalan, Spanish and English; light, dark or automatic theme.
- About: license, project links and ways to support it.
