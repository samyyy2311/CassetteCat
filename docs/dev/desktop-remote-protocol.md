# Desktop Remote protocol

This is the HTTPS API that CassetteCat Desktop serves and the Android app calls. The desktop implements it in `src/remote_control.cpp`; the phone side is `DeviceControlApiClient` and `DesktopRemoteRepository`.

## Discovery

The phone broadcasts the UDP datagram `CASSETTECAT_DISCOVER` to port 47800. Each desktop with Phone Remote turned on replies:

```json
{"name": "DESKTOP-1234", "port": 47800}
```

`port` is the HTTPS port to use. The desktop only answers private, link-local or loopback addresses.

## Requests

* Requests and responses are JSON over TLS 1.2 or later. The desktop makes a self-signed certificate on first use and
  keeps it. The phone trusts the certificate it sees when it first pairs and pins it by its SHA-256 fingerprint, for
  any address the computer later has. A different certificate afterwards makes the phone ask to pair again.
* Plain HTTP is refused.
* The desktop accepts requests only from private, link-local or loopback addresses; anything else gets `403`.
* Every request except pairing needs `Authorization: Bearer <code>`, where `<code>` is the six-character pairing code. `GET /api/artwork` and `GET /api/stream` can pass it as `?code=` instead, because image loaders and media players cannot set headers.
* `X-Device-Name` names the phone. The desktop shows it as the device in control.
* Ten wrong codes in a row lock the server for one minute; during that time every request gets `429`.
* Unless noted, a successful request returns `{"ok":true}` and a failed one `{"ok":false}`.

## Pairing

| Request | Body | Response |
| --- | --- | --- |
| `POST /api/pair-request` | `{"name": "Pixel 8", "commit": "..."}` | `{"id": "...", "nonce": "..."}`. `409` if another request is already waiting. |
| `POST /api/pair-request` | `{"id": "...", "reveal": "..."}` | `200`, and the desktop shows an Allow / Deny prompt with the number to compare. `400` if `reveal` doesn't match `commit`. |
| `GET /api/pair-request?id=...` | | `{"status":"waiting"}`, `{"status":"denied"}`, or `{"status":"allowed","code":"ABC234"}`. `404` once the request has expired. |

An unanswered request expires after 60 seconds.

### Checking it's the right computer

Anyone on the Wi-Fi can answer in the computer's place, so the phone checks before it sends a code. In both, `fp` is the SHA-256 of the computer's certificate in DER form, as 32 bytes.

* **Typed code.** The desktop shows `ABC234-B2JT`: the pairing code, then four characters of `SHA-256("CassetteCat code 1" + 0x00 + code + fp)`, each byte `& 31` picking from `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`. The phone works them out from the certificate it sees, and sends nothing if they differ. The desktop takes the code with or without them, as older phones send back what was typed.
* **Allow on the computer.** `commit` is the SHA-256 of 16 random bytes, `nonce` is 16 random bytes from the desktop, and `reveal` is the phone's 16 bytes, all in lower-case hex. Both show the first four bytes of `SHA-256("CassetteCat number 1" + 0x00 + fp + phone bytes + desktop bytes)`, big-endian, modulo 1,000,000, as six digits. Fixing the phone's bytes before it sees the desktop's stops someone in the middle searching for a match.

A desktop without these answers without `nonce`, and shows a code without a check. The phone says so and asks before going on. A phone without them sends no `commit`, and the desktop shows its prompt at once. Party guests don't send `commit`.

## Playback

| Request | Body | Notes |
| --- | --- | --- |
| `GET /api/playback` | | Current state, below. |
| `POST /api/playback` | `{"action": "..."}` | `play`, `pause`, `next`, `previous`, `toggle_shuffle` or `cycle_repeat`. |
| `POST /api/seek` | `{"positionMs": 61000}` | |
| `POST /api/volume` | `{"percent": 70}` | Clamped to 0 to 100. |
| `GET /api/artwork?key=...` | | The cover for the current or a queued track, as JPEG or PNG. `key` comes from `artworkKey`. |

`GET /api/playback` returns:

```json
{
  "isPlaying": true,
  "trackTitle": "Training Season",
  "trackArtist": "Dua Lipa",
  "positionMs": 15000,
  "durationMs": 209000,
  "volumePercent": 100,
  "shuffleEnabled": false,
  "repeatMode": 0,
  "artworkKey": "...",
  "deviceName": "DESKTOP-1234",
  "handoffRequested": false,
  "disconnectRequested": false,
  "syncRequested": false
}
```

`repeatMode` is 0 for off, 1 for repeat all and 2 for repeat one. Each of the last three is `true` once, then `false` again:

* `handoffRequested`: the desktop asked the phone to take over playback.
* `disconnectRequested`: the desktop clicked Disconnect for this phone. The phone stops controlling and reporting to the computer and stays paired. Only the phone that was disconnected, by `X-Device-Name`, sees it, and only for 75 seconds.
* `syncRequested`: the desktop asked the phone to sync likes and listens.

## Queue

| Request | Body | Notes |
| --- | --- | --- |
| `GET /api/queue` | | `{"tracks": [{"index", "title", "artist", "durationMs", "artworkKey"}]}`: the next tracks in the desktop's queue. |
| `POST /api/queue` | `{"index": 4}` | Play the queued track at `index`. |
| `POST /api/queue/move` | `{"from": 5, "to": 3}` | |
| `POST /api/queue/remove` | `{"index": 6}` | |
| `POST /api/queue/next` | `{"title": "...", "artist": "..."}` | Play this track next, if the desktop library has it. |
| `POST /api/handoff` | `{"tracks": [{"title", "artist"}], "index": 0, "positionMs": 0, "playing": true}` | Continue the phone's queue on the desktop. |

## The computer's library

| Request | Body | Notes |
| --- | --- | --- |
| `GET /api/library?q=...&offset=0&limit=100` | | `{"total": 1064, "tracks": [{"id", "title", "artist", "album", "durationMs"}]}`. `q` matches title, artist or album. `limit` is 1 to 500. |
| `POST /api/library/play` | `{"ids": ["..."], "index": 0}` | Plays these library songs on the computer, starting at `index`. `400` if none of the ids is in the library. |
| `GET /api/stream?id=...` | | The song's audio file. Honours a single `Range: bytes=start-end`, answering `206` with `Content-Range`, so the phone can seek. `404` for an id that isn't in the library. |
| `GET /api/artwork?id=...` | | The cover of a library song. |

`id` is the first 16 hex characters of the SHA-1 of the song's path on the computer. It stays the same while the file doesn't move, and the path itself is never sent. Only files in the library can be streamed.

## Phone playback

While the phone plays music itself, it reports what is playing so the desktop can show it and send commands back:

`POST /api/phone-state` with:

```json
{"title": "...", "artist": "...", "isPlaying": true, "positionMs": 15000, "durationMs": 209000, "volumePercent": 60, "artwork": "<base64 JPEG>"}
```

Only `title` and `artist` are required. An empty `title` means the phone stopped, or disconnected, and takes it off the computer at once. `artwork` is sent only after the desktop asks for it. The response carries commands for the phone:

```json
{"ok": true, "commands": ["pause"], "playNext": [{"title": "...", "artist": "..."}], "likesRevision": 3, "needsArtwork": false}
```

`commands` can contain `play`, `pause`, `next`, `previous`, `handoff`, `sync`, `disconnect`, `seek:<ms>` and `volume:<percent>`. `needsArtwork` asks the phone to send the current song's cover with its next check-in.

## Sync

The two libraries are matched by title and artist, ignoring case. A match key is the lowercase title, the character U+001F, then the lowercase artist.

| Request | Body | Response |
| --- | --- | --- |
| `GET /api/likes` | | `{"library": [keys], "liked": [keys], "revision": 3}` |
| `POST /api/likes` | `{"like": [keys], "unlike": [keys]}` | |
| `GET /api/playlists` | | `{"playlists": [{"name", "tracks": [{"title", "artist"}]}]}` |
| `POST /api/playlists` | `{"name": "...", "tracks": [{"title", "artist"}]}` | `{"ok": true, "matched": 12, "total": 14}`. Replaces a desktop playlist with the same name. |
| `GET /api/listens?since=...` | | `{"listens": [...], "imports": N}`: listens recorded on the desktop after `since`; with `since=0`, also the plays imported on the desktop, each with `"imported": true`. `imports` changes whenever the desktop imports plays; when it differs from the value last seen, fetch with `since=0`. |
| `POST /api/listens` | `{"listens": [{"at", "title", "artist", "album", "genre", "ms"}]}` | `at` is Unix time in milliseconds; `ms` is how long the track played. A play read from a download has `"imported": true` and is timed when it began. |
| `GET /api/backup` | | The last backup the phone uploaded. `404` if there is none. |
| `POST /api/backup` | The app's backup JSON | The desktop keeps the previous backup beside the new one. |

`likesRevision` in the phone-state response changes whenever the desktop's likes or library change, so the phone knows when to sync again.

## Limits

* Request bodies: 64 KB, or 16 MB for `/api/likes`, `/api/playlists` and `/api/listens`, and 64 MB for `/api/backup`, which holds the phone's whole listening record. Larger bodies get `413`. The phone sends listens 5,000 at a time.
* Only a paired phone may send a body over 64 KB.
* A connection that has not finished its request after 5 seconds is closed.
