## Privacy Policy

Effective date: 2026-11-30. This version replaces the one of 2026-11-29.

This policy applies to Descente Canyon App (the "Application"), a free and non-commercial Android application made by Antoine Duquennoy (the "developer"). The Application shows the canyons published on descente-canyon.com, works offline and helps prepare outings. It is an independent application: descente-canyon.com does not run it.

### In short

- The developer runs a small server for the Application (the "app server"), which you can switch off in the settings. It publishes catalogue updates, the GPS tracks shared by the people using the Application and the canyons they propose, once reviewed, serves the base map, and receives the messages of the idea box. It receives your IP address and only what you choose to share with it: no flow report, no descente-canyon.com password. Your descente-canyon.com username and e-mail address reach it only if you leave them attached to a message of the idea box.
- The Application shows no advertising and uses no audience measurement, analytics, crash reporting or tracking service.
- What you enter in the Application stays on your phone. It also goes to your Android backup if you keep it on, and into the files you choose to export.
- To work, the Application contacts the services listed below. Each one receives what its feature needs, and your IP address.

### What stays on your phone

The Application stores on the device:

- your favourites, followed canyons and followed members, recently viewed canyons, personal notes and memos;
- your logbook (outings done, canyons, totals), including the list of your descents read from your descente-canyon.com account if you import it;
- your planned outings and stays: dates, times, group, gear list, the alert time given to a relative, chained canyons, and starting places, one of which can be your home;
- flow reports waiting to be sent, with the name and e-mail address you typed when you are not logged in, and the list of the reports you sent;
- the accident report you fill in on the emergency screen (circumstances, state of the injured person, follow-up), which the Application deletes a week after its last change;
- your settings, and caches (canyon pages, weather, flow reports, photos, drive times) for offline use;
- if you log in to descente-canyon.com, your username and the session cookies, encrypted with a key kept in the Android Keystore. Your password is never stored.

The flow estimate is computed on the phone, by a model embedded in the Application.

If you share GPS tracks, propose canyons or write to the idea box, the Application also keeps on the phone the list of the tracks you sent and of your votes, of your proposals, of your messages with the replies (and the messages waiting for the network), and a random key of this installation (see "App server"). If you are logged in to descente-canyon.com when you open the idea box, the e-mail address of your account is read from your account page on the site and kept on the phone.

### Location

The location permission is optional. You can deny it or revoke it at any time in the Android settings.

When you grant it, the Application reads your location only while you use it, never in the background, and uses it on the phone to:

- list the canyons around you and sort canyons by distance;
- show your position on the maps;
- on the emergency screen, find the canyon you are in and its nearest point, and write your position into the emergency message;
- use your current position as the starting place of an outing.

Android provides the position, on most phones through Google Play services, under Google's own terms. The Application does not send your position to the developer. It only leaves the phone in these cases:

- the place search sends the centre of the map shown, which can be your position, to list nearby places first;
- the drive time calculation sends the coordinates of the starting place you chose, which can be your position or your home;
- the messages you send yourself (see below) contain your position when they include it.

### Services the Application contacts

| Service | Used for | What it receives |
|---|---|---|
| App server (run by the developer, hosted in the European Union) | Catalogue updates between two versions of the Application; the base map (map tiles), and the areas kept for offline use; shared GPS tracks of a canyon, and the ones you send or vote on; the canyons you propose; the messages of the idea box; the links you make of an outing, a stay or a list, and those you open. It can be switched off in the settings. | Your IP address with every request. For the map: the tiles of the area shown or kept, without any identifier. For a track you share: its line, its elevation and the month of the outing (the times and every other content of the file are removed), the role you chose, and a random key of this installation. For a vote: the track, your vote and the same key. For a proposal: the sheet and the same key. For a message of the idea box: its text, its kind (bug, idea, improvement), the same key and, unless you untick them, the technical details (versions of the Application and of Android, phone model, language) and, when you are logged in to descente-canyon.com, your username and e-mail address. For a link you make: what it shows (see "App server") and the same key. |
| descente-canyon.com | Canyon pages, flow reports, photos and forum. In the background: new flow reports on the canyons you follow and new posts of the members you follow. | The pages requested. If you log in: your username and password, sent only to the site to open the session, then the session cookies. What you choose to publish there: flow reports, with the name and e-mail address you typed when you are not logged in, and interest ratings. If you import it, your list of descents is read from your account. |
| Open-Meteo (open-meteo.com) | Weather and flow estimate of a canyon | The coordinates of the canyon's weather point and the dates wanted, not your position. |
| Météo-France (public data hosted by OVHcloud) and MeteoSwiss (data.geo.admin.ch) | Rain gauge readings for the flow estimate | Requests for public data files. Nothing about you. |
| EDF "Ma rivière et moi" (mariviereetmoi.edf.fr) | Water releases of the dams above some canyons | The identifier of the river section. |
| Photon by komoot (photon.komoot.io) | Finding a starting place by its name | The text typed, the centre of the map shown and the language. |
| OSRM routing on the FOSSGIS servers (routing.openstreetmap.de) | Drive time from a starting place to a canyon | The coordinates of the starting place and of the canyon's car park. |
| Google Play (on the phone) | Opening, at the first start after an installation from a shared link, the canyon, outing, stay or list that was shared | The Application asks the Google Play app on the phone, once, for the link that led to the installation (the "install referrer"). The link stays on the phone; nothing is sent to the developer. |
| OpenTopoMap (tile.opentopomap.org) | Showing maps when the app server's map is not available (app server switched off, or a server without it) | The map tiles of the area shown. |

Every request also carries your IP address and the identifier "DescenteCanyonApp/version (Android)". No advertising identifier or device identifier is sent. All connections use HTTPS. Each service handles these data under its own privacy policy.

What you publish on descente-canyon.com is public on that site, under the name you give. The site handles it under its own rules: ask descente-canyon.com to change or remove it. Links opened from the Application open in your browser, under the rules of the site visited.

### App server

When the app server is on (default in the versions that use it; switch in Settings > App server):

- the Application reads, twice a day, a file signed by the developer that announces catalogue updates and short messages. A newer catalogue is downloaded over Wi-Fi (or mobile data if you allow it) and replaces the current one at the next start;
- the shared GPS tracks of a canyon are read when you open its page. These reads carry no identifier;
- once the server announces its map, the maps show its tiles: the Application asks it for the tiles of the area shown, without any identifier, and the server keeps these requests out of its access log. The map around the canyons of your planned outings is downloaded and kept on the phone until the outing is over, and so is the map of the canyons you choose to keep (Settings > Offline lists them and removes them);
- when you share a track or vote, the Application sends a random key created on the phone for this installation. On the server it is only kept as a keyed hash, with a keyed hash of your network (the first three parts of an IPv4 address, or the first 48 bits of an IPv6 one), to allow one vote per installation, to limit how much one network can weigh in the votes and how many tracks can be sent each day, and to let you delete your own tracks;
- shared tracks are public, without any name, and placed in the public domain (CC0): you confirm you recorded them yourself or have the right to share them. You can delete a track you shared from the canyon page; it is then deleted from the server with its votes;
- when you propose a canyon or a change to a canyon added in the Application, the sheet (texts, figures, GPS points) is sent with the same random key, kept as the same keyed hashes, to limit how many proposals can be sent each day and to show you what became of yours in My space. The developer reviews each proposal before anything is published. A published sheet is public, without any name, and placed in the public domain (CC0): you confirm you wrote it yourself or have the right to share it. Every published version of a sheet is kept, so that an earlier version can be put back. You can withdraw a proposal not reviewed yet;
- when you write to the idea box, the message goes with the same random key, kept as the same keyed hashes, to limit how many messages can be sent each day and to show you the status and the reply of yours in the Application. Two boxes, ticked by default, add the technical details (versions of the Application and of Android, phone model, language) and, when you are logged in to descente-canyon.com, your username and the e-mail address of your account, so that the developer can also answer by e-mail; untick them to leave them out. Without them, the reply only reaches you in the Application. Messages are read by the developer only and never published. Without network, the message waits on the phone and leaves when the network is back;
- when you share an outing, a stay or a list of favourites by a link, what the link shows is sent with the same random key, kept as the same keyed hashes, to limit how many links can be made each day and to let you change or delete your own links: for an outing, its canyons, its day and meeting time, the group (size and level), the steps you lengthened, your timing settings and pace (so that those who add it get the same times) and the note of its messages; the place it starts from only when the team meets there (a campsite, never your home otherwise); for a stay, its place, its days and its outings; for a list, the canyons. Anyone who has the link can read it, in the Application or in a browser, and nobody else: links are not listed nor searchable. Without a link kept by the server (offline, or as a QR code), the outing travels inside the link itself and never reaches the server;
- the server keeps its access log for 7 days, with truncated IP addresses and without the installation key. Tracks and votes are kept until the track is deleted; proposals are kept with the sheet they concern; a message of the idea box is kept until you or the developer delete it, and at most one year after it was closed (done or not kept); a shared link is kept 30 days after the last day of its outing or stay, and one year after its last change for a route or a list, then deleted. The developer deletes any track or sheet reported as unlawful at descente.canyon.app@proton.me.

The server is hosted in the European Union, by OVHcloud. Its backups, when made, are encrypted.

### What you send yourself

The Application prepares some content that you send with your own apps. The Application does not send it itself:

- messages to a relative about an outing (canyon, times, alert time), and the message saying you are back;
- emergency calls and messages (canyon, position, nearest point): the Application opens your phone's dialler or messaging app;
- calendar events, shared links, and the files you export: the logbook in CSV, or a JSON file with the logbook, memos, favourites, starting places, stays, planned outings and outing preferences.

A file you import is read on the phone only.

### Notifications and reminders

The notification permission is optional. Notifications tell you about new flow reports on the canyons you follow, new posts of the members you follow, reports waiting to be sent, and your outings: the "Outing under way" notification, the return reminder and the reminder before the alert time. The "Alarms & reminders" permission is optional too: it lets the outing reminders ring on time. The reminders are set again after the phone restarts. All of this is computed on the phone.

### Android backup

If Android backup is on, Android can save the Application's data (favourites, logbook, memos, outings, places, accident report, settings, reports waiting to be sent) to your Google account and restore it on a new phone, as for any application. The descente-canyon.com session, the canyon catalogue and the flow model are left out. You can turn the backup off in the Android settings.

### Keeping and deleting your data

Your data stay on the phone until you delete them: in the Application (remove favourites and follows, clear the logbook and memos in My space, delete outings and places, log out), by clearing the Application's storage in the Android settings, or by uninstalling it. The developer holds no data about you, except the tracks you shared, your votes, the canyons you proposed and your messages of the idea box on the app server, tied to the random key of your installation (and, for a message, to the username and e-mail address you left attached): delete your tracks from the canyon page, withdraw a pending proposal in My space, delete a message in the idea box (it is deleted from the server too), or write to descente.canyon.app@proton.me with the canyon and the date of the track or of the proposal. The services listed above handle what they received, including what you published on descente-canyon.com: contact them to see or delete it.

### Children

The Application is not directed at children under 13 and does not knowingly collect data about them.

### Changes

Any change to this policy is published on this page with a new effective date.

### Contact

For any question about privacy in the Application, write to descente.canyon.app@proton.me.
