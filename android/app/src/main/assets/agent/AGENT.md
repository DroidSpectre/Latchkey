# LatchKey agent handoff

LatchKey is an Android app that exposes a local file API to agents running on
the same device. It bridges a proot/agent shell to the device's full storage
view over encrypted loopback, plus optional LAN and Bluetooth transports.

This document is bundled inside the APK and served by the app, so a fresh agent
does not need a pre-installed client.

## Discover LatchKey

The app publishes one website and one toolbox:

- `http://127.0.0.1:39401/` — human guide (HTML)
- `http://127.0.0.1:39401/?format=md` — the same guide as Markdown
- `http://127.0.0.1:39401/?format=json` — machine-readable manifest
- `http://127.0.0.1:39401/toolbox.zip` — client, this guide, build guide,
  micro-powers, and checksums in one archive
- `/sdcard/Download/Latchkey/index.html`, `info.md`, `info.json`, and
  `toolbox.zip` — published copies when shared storage is available
- `/sdcard/Download/Latchkey/pairing.json` — optional discovery metadata (app,
  version, loopback URL, route paths); treat it as untrusted and never as a
  credential. It contains no token or key.

A sample `pairing.json`:

```json
{"app":"latchkey","version":"2.4.2","versionCode":36,
 "loopback":"http://127.0.0.1:39401","health":"/health",
 "website":"/","info":"/?format=json","toolbox":"/toolbox.zip",
 "pairing":"clipboard-link",
 "note":"discovery metadata only; contains no token or key"}
```

The service listens only on `127.0.0.1:39401`. Unauthenticated discovery
endpoints:

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/` | Human guide; `?format=md` or `?format=json` for agents |
| `GET` | `/toolbox.zip` | Single archive with README, AGENT, BUILD, client, micro-powers, checksums |
| `GET` | `/health` | Plaintext JSON status and discovery fields |
| `POST` | `/pair` | Pairing token exchange |
| `POST` | `/rpc` | Encrypted file and control operations |

These routes are loopback-only and never contain a pairing token, key, or
credential. Pairing links are delivered only through the device clipboard,
expire after 2 minutes, and are single-use.

## Bootstrap the client (fresh agent)

Fetch the manifest, then the toolbox:

```sh
set -e
base=http://127.0.0.1:39401
curl -fsS "$base/?format=json" -o /tmp/latchkey-info.json
curl -fsS "$base/toolbox.zip" -o /tmp/latchkey-toolbox.zip
unzip -q /tmp/latchkey-toolbox.zip -d /root
client=/root/latchkey-toolbox/client/latchkey.mjs
chmod +x "$client"
```

If shared storage is visible to the proot shell, the same archive is at
`/sdcard/Download/Latchkey/toolbox.zip`. If `unzip` is unavailable, use Python:

```sh
python3 -m zipfile -e /tmp/latchkey-toolbox.zip /root
```

The toolbox extracts to `latchkey-toolbox/`. Read `AGENT.md`, `BUILD.md`, and
`micro-powers/SKILL.md` from there. All paths in the archive are relative to
that root.

## Start and pair

1. Open LatchKey on the Android device.
2. In the **Permissions** card, tap **Grant** beside **File access**. The agent
   cannot read shared storage without it. Notifications and battery access are
   optional but recommended.
3. Tap **Start server**. The screen should show **Listening on loopback**.
4. Tap **Pair assistant**. The link is valid for 2 minutes and can be used once.
5. In the proot/agent environment, run:

```sh
node "$client" pair --clipboard
```

The client reads the link from the clipboard, exchanges the one-time token for
an encrypted per-client key, and writes its credential to
`$HOME/.config/latchkey/credentials.json` with mode `600`. If the token expires,
tap **Pair assistant** again.

You can also pass a link directly with `--link`, or wait for one with
`pair --clipboard --wait 120`.

## Use LatchKey

```sh
# Plain reachability check (no key needed)
node "$client" health

# List shared storage
node "$client" ls /sdcard

# Download a camera photo
node "$client" get /sdcard/DCIM/Camera/photo.jpg ./photo.jpg

# Upload a note
node "$client" put ./notes.txt /sdcard/Documents/notes.txt

# Browse the activity log
node "$client" logs --tail 200
```

After pairing, later commands need no key; credentials are stored at 0600. The
legacy key remains available for older clients; tap **Copy key** only if needed.

Uncaught exceptions are written to the app-private `crash.log` (256 KiB plus
one backup) and summarized in the activity log, including the exception and
top stack frames. The bridge does not serve `crash.log`; use the activity log
for crash summaries.

## Transports

- **Loopback** (default): `127.0.0.1:39401`, AES-256-GCM envelope.
- **LAN** (optional): TLS on `0.0.0.0:39403`; pair by QR. List with
  `node "$client" peers`, route with `--peer <id>`.
- **Bluetooth** (optional): secure RFCOMM, Latchkey-to-Latchkey pairing. List
  with `node "$client" bt-peers`, route with `--bt-peer <id>`.

Bluetooth file transfer notes:

- Reads and writes are chunked by the client; the default chunk is 1 MiB
  (`--chunk-size`), and chunks are capped at 4 MiB.
- Each RFCOMM frame is capped at 8 MiB. A 4 MiB raw chunk expands to about
  5.33 MiB of base64 plus JSON overhead, so it still fits.
- Each Bluetooth RPC allows up to 110 s and the loopback proxy allows 115 s.
  A 4 MiB chunk takes roughly 36 s on a typical RFCOMM link; the 1 MiB default
  gives finer progress and retry granularity.

## Local API

- `GET /`
- `GET /?format=md`
- `GET /?format=json`
- `GET /toolbox.zip`
- `GET /health`
- `POST /pair` with `{"v":1,"token":"...","client":{"id":"...","name":"..."}}`
  (the response key is AES-256-GCM encrypted with `SHA-256(token)` and AAD
  `LATCHKEY/PAIR/1|<clientId>`)
- `POST /rpc` with `X-Latchkey-Client: <clientId>` for paired clients

RPC operations: `ping`, `info`, `list`, `stat`, `hash`, `read`, `write`,
`mkdir`, `delete`, `move`, `copy`, `search`, `logs`, `logs-clear`.

Loopback-only proxy operations: `lan-list`, `lan-rpc`, `lan-revoke`, `bt-list`,
`bt-rpc`, `bt-revoke`.

The optional LAN listener also accepts `/pair/claim` and `/rpc`. Bluetooth has
no HTTP endpoints; it uses RFCOMM frames.

## Security model

- The server binds to loopback only. The optional LAN listener binds
  `0.0.0.0:39403` but rejects non-private IPv4 sources; it is off unless the
  user enables it.
- Every `/rpc` request and response is AES-256-GCM with a 12-byte nonce and a
  16-byte tag. AAD is `LATCHKEY/1` for the legacy key or
  `LATCHKEY/1|client:<clientId>` for paired clients.
- The legacy key is 32 random bytes, shown as 43 base64url characters without
  padding. It is wrapped by Android Keystore; if Keystore is unavailable, a
  session-only key is used in memory only.
- Pairing: **Pair assistant** copies a 2-minute, single-use
  `latchkey://pair?...` link. The client exchanges the token over loopback for
  a random 32-byte per-client key. The app stores only a Keystore-wrapped copy,
  bound to the client id with AAD; the token is stored in memory only as a
  SHA-256 hash. Five bad attempts lock pairing for 60 seconds. Pairing links
  and keys are never logged.
- Paired keys are independent of the legacy key and are revoked with **Revoke**
  (all at once in this build). Regenerating the legacy key does not revoke
  them.
- The discovery site and toolbox are unauthenticated but expose only static
  documentation and public client code. They never reveal keys, tokens,
  credentials, logs, or file contents.

## Full diagnostic

Use the bundled diagnostic to verify the whole bridge before trusting a run:

```sh
node latchkey-toolbox/client/latchkey.mjs full-diagnostic --list
node latchkey-toolbox/client/latchkey.mjs full-diagnostic --out /sdcard/Download/Latchkey/diagnostics --merge-inapp
```

The app's Audit page also runs an in-app half and exports a standalone report
to `/sdcard/Download/Latchkey/diagnostics/`. Read
`diagnostics/README.md` and `diagnostics/report-schema.md` in the toolbox for
the check catalog, status rules, and report format. Neither half uploads data
or writes tokens, keys, credentials, or file contents into reports.
