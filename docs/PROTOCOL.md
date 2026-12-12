# Latchkey Protocol v1

## Transport

- Server: first free loopback port from `39401, 39402, 39408, 39409, 39410` (loopback only, IPv4).
- `GET /health` — plaintext JSON, no key.
- `GET /` — static HTML discovery guide, no key.
- `GET /?format=md` — the same guide as Markdown, no key.
- `GET /?format=json` — machine-readable discovery manifest, no key.
- `GET /client-kit.zip` — public starter kit (client + guide). Full toolbox via encrypted RPC op `toolbox` after pairing; direct GET refused (403).
- `POST /pair` — plaintext pairing exchange for loopback clients.
- `POST /rpc` — encrypted request and response.
- `Content-Length` is required on `/rpc` and `/pair`. RPC requests larger than
  8 MiB and pairing requests larger than 16 KiB are rejected with HTTP 413.
- Every connection is closed after one request (`Connection: close`).
- The server rejects non-loopback `Host` headers (403), `Transfer-Encoding`,
  duplicate headers, and requires no `Expect` header; it enforces a
  30 s read timeout and a 60 s absolute connection deadline.

## Envelope

```
request/response = nonce[12] || ciphertext[n] || tag[16]
```

- Cipher: AES-256-GCM
- AAD for the legacy key: ASCII `LATCHKEY/1`
- AAD for a paired client: ASCII `LATCHKEY/1|client:<clientId>`
- Nonce: 12 random bytes
- Tag: 16 bytes, appended after the ciphertext
- Key: 32 random bytes, encoded as 43 base64url characters without padding

The same key and AAD encrypt the response. A response that cannot be decrypted
means the key is wrong, the client id is wrong, or the response was tampered
with.

The encoded form must round-trip exactly: a decoded `base64url` string must be
its own canonical encoding; trailing or extra characters are rejected.

## Paired-client authentication

A paired client sends its random client id in an HTTP header:

```
X-Latchkey-Client: <16-64 lowercase hex characters>
```

The server looks up the wrapped per-client key in `latchkey-pairing`
SharedPreferences, unwraps it with the Android Keystore key
`latchkey_client_kek_v1` (AAD = the client id), and uses
`LATCHKEY/1|client:<clientId>` as the envelope AAD. Revocation removes the
record; the next request with that header returns HTTP 401. The legacy key
continues to use `LATCHKEY/1` and needs no header.

Client ids are chosen by the client (16 random bytes, lowercase hex). They are
identifiers, not secrets.

Each paired record carries a policy: `full` (default for legacy records),
`read-only`, `no-delete`, or `no-proxy`. The server enforces the policy after
decryption and before dispatch; a denied op returns `FORBIDDEN`. The pairing
request may include `client.policy`; absent or unknown values map to `full`.

## Pairing

`POST /pair` is a plaintext JSON exchange available only on the loopback
listener. It is used once to obtain a per-client key. The request is:

```json
{
  "v": 1,
  "token": "<43 base64url characters>",
  "client": {
    "id": "<32 lowercase hex characters>",
    "name": "Assistant name",
    "platform": "linux"
  }
}
```

The token comes from a link created by the app's **Pair assistant** button:

```
latchkey://pair?scope=loopback&v=1&id=<hostId>&name=<device>&host=127.0.0.1
  &port=39401&fp=<app-cert-fingerprint>&tok=<token>&exp=<unix-ms>
```

- The token is 32 random bytes, valid for 120 seconds, single-use, and stored
  in memory only as a SHA-256 hash.
- Five bad attempts lock pairing for 60 seconds and invalidate the token.
- Request bodies are capped at 16 KiB.
- The link itself is a bearer secret until it is consumed or expires. The app
  copies it to the clipboard as a sensitive clip; it is never logged.
- Pairing has an explicit open/closed state in `latchkey-pairing`/`pairing_enabled`.
  When closed, `POST /pair` returns HTTP 403 with `PAIR_CLOSED`, and any active
  link is invalidated.

Success returns:

```json
{
  "ok": true,
  "v": 1,
  "clientId": "<32 lowercase hex characters>",
  "clientName": "Assistant name",
  "key": "<base64url nonce||ciphertext||tag>",
  "fingerprint": "0123456789ABCDEF",
  "serverTime": 1762345679000
}
```

`key` decrypts to the raw 32-byte client key. It is encrypted with
`SHA-256(token)` as the AES-256-GCM key and
`LATCHKEY/PAIR/1|<clientId>` as AAD. The client verifies `clientId` and the
short fingerprint before storing the key in
`~/.config/latchkey/credentials.json` (mode 0600). Later RPC calls load that
file automatically.

Pairing errors use HTTP 400, 403 (`NO_LINK`, `EXPIRED`, `BAD_TOKEN`), 409
(`ALREADY_PAIRED`), or 429 (`PAIR_LOCKED`). Error bodies are plaintext JSON and
never contain the token or key.

## Request JSON

```json
{
  "v": 1,
  "id": "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx",
  "ts": 1762345678901,
  "op": "list",
  "path": "/sdcard/Download"
}
```

- `v` must be `1`.
- `id` must be 8–64 characters and unique within the replay window.
- `ts` is milliseconds since the Unix epoch. The server allows ±5 minutes.
- The server remembers IDs for 5 minutes. A duplicate returns `REPLAY`.
- `op` selects the operation. Additional fields are operation parameters.
- Paired clients include `X-Latchkey-Client`; legacy clients do not.

## Response JSON

Success:

```json
{
  "ok": true,
  "id": "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx",
  "serverTime": 1762345679000,
  "...": "operation-specific fields"
}
```

**Responses also bind to the request:** the `id` field must match the
request's `id`, and `serverTime` must be within ±5 minutes of `ts`. A mismatch
is treated as an authentication failure (HTTP 401).

RPC-level failure (still HTTP 200, still encrypted):

```json
{
  "ok": false,
  "id": "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx",
  "code": "NOT_FOUND",
  "error": "no such path: /sdcard/nope",
  "serverTime": 1762345679000
}
```

HTTP 401 is returned when the request body cannot be decrypted. It has a
plaintext JSON body `{"ok":false,"error":"unauthorized"}`.

## Health

`GET /health` returns:

```json
{
  "app": "latchkey",
  "ok": true,
  "version": "2.4.0",
  "port": 39401,
  "uptimeMs": 123456,
  "requests": 42,
  "agent": "discovery-site",
  "website": "/",
  "info": "/?format=json",
  "toolbox": "/toolbox.zip"
}
```

The request counter is incremented for health calls as well; the value shown is
the count before the current health call is recorded.

`agent`, `website`, `info`, and `toolbox` are discovery hints for a fresh
agent. The discovery GET routes (`/`, `/toolbox.zip`, `/health`) are
loopback-only, unauthenticated, expose only the static site/toolbox from the
signed APK, and never return a key, token, credential, or file content. A fresh
agent can bootstrap with:

```sh
curl -fsS 'http://127.0.0.1:39401/?format=json'
curl -fsS http://127.0.0.1:39401/client-kit.zip -o /tmp/client-kit.zip
unzip -q /tmp/client-kit.zip -d /root
```

The site and toolbox are published to `/sdcard/Download/Latchkey/` when the
server starts (best-effort; requires All-files access), together with a
generated `pairing.json` containing static discovery metadata (app, version,
versionCode, loopback URL, `website`/`info`/`toolbox`). `pairing.json` is not
served over HTTP; it is an untrusted convenience copy and never contains a
token, key, or credential. The old per-document routes are absent.

## Operations

### `ping`

No parameters.

Response adds: `app`, `version`, `time`, `port`, `uptimeMs`,
`keyFingerprint`.

### `info`

No parameters.

Response adds:

- `versionName`, `versionCode`
- `device`: `manufacturer`, `model`, `release`, `sdk`
- `storage`: `path`, `totalBytes`, `freeBytes`, `availableBytes`
- `roots`: array of `{label, path, canonical, readable, writable}`
- `access`: `allFiles`, `read`, `write`
- `server`: `uptimeMs`, `requests`, `bytesIn`, `bytesOut`, `authFailures`,
  `keyFingerprint`

### `list`

Parameters: `path`, optional `offset` (default 0), optional `limit` (default
2000, max 20000).

Response: `path`, `total`, `offset`, `limit`, `truncated`, `entries`.

Each entry: `name`, `path`, `type` (`dir`/`file`/`link`/`other`), `symlink`,
`size`, `mtime`, `hidden`, `canRead`, `canWrite`, `canExecute`, `canonical`.
Symlinks also include `target` and `targetType`. Directories sort before files,
then case-insensitive name.

### `stat`

Parameters: `path`.

Response: the same fields as a list entry, plus `created`, `accessed`,
`modified` when available.

### `hash`

Parameters: `path`, optional `recursive` (default true), `hidden` (default
true), `vcs` (default false), `maxFiles` (default 5000, max 50000), `maxBytes`
(default 8 GiB, max 64 GiB), `maxMs` (default 300000, max 1800000).

Response: `path`, `algorithm` (`sha256`), `recursive`, `files`, `dirs`,
`bytes`, `maxFiles`, `maxBytes`, `maxMs`, `truncated`, `timedOut`,
`elapsedMs`, `entries`, `errors`.

Each entry: `path`, `size`, `mtime`, `sha256`. Entries are sorted by path.
Hashing runs on the phone; only hashes and metadata cross the transport, so a
large file can be verified after a Bluetooth or LAN transfer without pulling
the bytes back. Hashing a directory without `recursive=true` returns
`IS_DIRECTORY`; a file larger than `maxBytes` returns `TOO_LARGE`; a non-regular
file returns `NOT_FILE`. Hidden entries are skipped when `hidden=false`, and
`.git`, `.hg`, and `.svn` trees are skipped unless `vcs=true`. The operation
stops with `truncated` when `maxFiles`, `maxBytes`, or `maxMs` is reached.

The client form is:

```sh
node /root/latchkey.mjs hash /sdcard/Download/file.bin
node /root/latchkey.mjs hash /sdcard/Download/project -o project.sha256.tsv
```

`hash` requires `CAP_READ`, so LAN and Bluetooth peers can use it wherever
`read` is allowed.

### `read`

Parameters: `path`, optional `offset` (default 0), optional `length` (default
1 MiB, max 4 MiB).

Response: `path`, `offset`, `nextOffset`, `eof`, `size`, `mtime`, `data`
(base64 of the requested slice).

An offset beyond EOF returns an empty `data` with `eof: true`. Reading a
directory returns `IS_DIRECTORY`.

### `write`

Parameters: `path`, `data` (base64), optional `offset` (default 0), `append`,
`truncate`, `mkdirs`, `fsync`.

Semantics:

- `truncate=true` sets the file length to zero before writing.
- `append=true` writes at the current end of file.
- Otherwise writes at `offset`.
- A write without `truncate` or `append` overwrites in place and leaves any
  trailing bytes.

Response: `path`, `offset`, `written`, `size`, `mtime`.

### `mkdir`

Parameters: `path`.

Creates the directory and missing parents. Response: `path`, `created`.

### `delete`

Parameters: `path`, optional `recursive`, optional `force`.

- Non-empty directories require `recursive=true`.
- Immutable protected roots (`/`, `/sdcard`, `/storage`, `/data`, `/system`,
  `/vendor`, `/product`, `/apex`, `/proc`, `/sys`, `/dev`, `/mnt`, `/metadata`)
  and app-private prefixes refuse any destructive operation unless
  `force=true`.
- Force-only protected roots (`/sdcard/Android`, `/sdcard/Android/data`,
  `/sdcard/Android/obb`, `/sdcard/emulated`) require `force=true`.

Response: `path`, `deleted` (number of paths removed).

### `move`

Parameters: `from`, `to`, optional `overwrite`, `mkdirs` (default true),
`force`.

Uses an atomic rename when possible and falls back to copy + delete across
filesystems. Rejects a destination that is the source or inside the source.
Protected source and destination roots require `force=true`.

Response: `from`, `to`.

### `copy`

Parameters: `from`, `to`, optional `overwrite`, `mkdirs` (default true),
`force`.

Recursively copies directories. Rejects a destination that is the source or
inside the source. Force is required to write into force-only protected roots.

Response: `from`, `to`, `copied` (number of files copied).

### `search`

Parameters: `path`, optional `name` (case-insensitive substring), `glob`,
`caseSensitive`, `dirs` (default true), `files` (default true), `hidden`
(default true), `maxDepth` (default 16, max 64), `limit` (default 200, max
5000).

Response: `root`, `matches`, `truncated`, `timedOut`, `limit`.

Search does not follow symlinks. It honors `--maxDepth` (`maxDepth` 1–64) and
hijacks the 15 s time budget; if exceeded it reports `timedOut` and stops.

### `logs`

Parameters: `tail` (integer 1–5000, default 500), optional `since`
(millisecond timestamp), `minLevel` (DEBUG/INFO/WARN/ERROR, default all),
`cat` (category filter). Optional positional `-o <file>` writes raw JSONL to a
file instead of printing formatted lines.

Response: `entries` (array of `{t, level, cat, event, msg, v, data}`), `count`,
`matched`, `tail`, `since`, `nextSince`, `truncated`, `files` (files
participating in the log), and the current log file inventory.

Each entry carries its event time (`t`), `level`, `category` (`cat`), event
name (`event`), free text message (`msg`), and up to `data` metadata only.
Entries written by 1.0.5+ also carry the app version tag (`v`, for example
`1.0.5+11`). Entries written by 2.9.0+ also carry `prev` (previous chain hash)
and `h` (SHA-256 of the canonical entry plus `prev`). No file contents or keys
are logged. Each app process start records an `app/session` entry with
versionName, versionCode, package, device model/manufacturer, Android release,
and SDK; the first start after an update also records an `app/update` entry
with the from/to versions.

### `logs-verify`

No parameters. Response: `ok`, `entries`, `firstBad` (zero-based index or -1),
and `lastHash`. The server recomputes the hash chain from all log files oldest
first; a tampered or truncated entry sets `ok` to false. CLI: `logs --verify`.

## Peer capabilities

LAN and Bluetooth peers carry a capability bitmask: `READ=1`, `WRITE=2`,
`DELETE=4`, `LOGS=8`, `PROXY=16`, `ALL=31`. Legacy records with `caps=15` migrate
to `ALL`. `RpcHandler` checks the mask for LAN/BT requests before dispatch and
returns `FORBIDDEN` for an operation outside the mask. The peer cards cycle
`All → Read only → Read + write → All`.

## Proxy operations and Bluetooth framing

These operations are accepted only on the loopback transport and only for the
legacy key or a paired loopback client:

- `lan-list`, `lan-rpc`, `lan-revoke` — route to a paired LAN peer.
- `bt-list`, `bt-rpc`, `bt-revoke` — route to a paired Bluetooth peer.

`bt-rpc` and `lan-rpc` carry the inner request in `req`:

```json
{
  "v": 1,
  "id": "<outer request id>",
  "ts": 1762345678901,
  "op": "bt-rpc",
  "peer": "bt-b4ce40781637",
  "req": {
    "v": 1,
    "id": "<inner request id>",
    "ts": 1762345678901,
    "op": "write",
    "path": "/sdcard/Download/file.bin",
    "...": "operation parameters"
  }
}
```

The outer response uses the outer `id` and the host's `serverTime`, and merges
the peer's result fields (`ok`, `data`, `offset`, `written`, ...). The peer
re-encrypts the inner request/response with the peer key; the host never
forwards its loopback key. Inner operations cannot start with `lan-` or `bt-`.
The same rule applies to the remote side: proxy operations are rejected when
the request arrives over LAN or Bluetooth.

Bluetooth RFCOMM frames are length-prefixed:

```
length[4, big-endian] || kind[1] || payload[length - 1]
```

- Kinds: 1 pair request, 2 pair response, 3 RPC request, 4 RPC response, 5 error.
- Maximum frame: 8 MiB (`BtFrames.MAX_FRAME`).
- An RPC payload starts with a 2-byte client-id length, the UTF-8 client id,
  then the AES-256-GCM envelope. AAD is `LATCHKEY/1|client:<clientId>`.
- File reads and writes are chunked by the client: default 1 MiB, clamped to
  64 KiB..4 MiB. A 4 MiB raw chunk expands to about 5.33 MiB of base64, so the
  inner JSON stays below the 8 MiB frame limit (measured: 5,592,594 bytes).
- The Node client uses a 110 s timeout for Bluetooth RPCs and a 30 s default
  for other RPCs; the host waits up to 120 s for a peer response, and the
  loopback proxy connection has a 115 s absolute deadline. A 4 MiB chunk took
  about 36 s on the tested RFCOMM link and now fits; 1 MiB remains the default
  for finer progress and retry granularity.

## Error Codes

| Code | Meaning |
|---|---|
| `BAD_VERSION` | `v` is not 1 |
| `BAD_REQUEST` | missing/invalid `id` |
| `BAD_CLOCK` | missing timestamp or outside ±5 minutes |
| `REPLAY` | duplicate `id` inside the replay window |
| `BAD_OP` | unknown operation |
| `BAD_ARGUMENT` | missing or invalid parameter |
| `NOT_FOUND` | path does not exist |
| `NOT_DIRECTORY` | expected a directory |
| `IS_DIRECTORY` | expected a file |
| `NOT_FILE` | expected a regular file |
| `TOO_LARGE` | file or request exceeds the configured limit |
| `FORBIDDEN` | operation not allowed for this transport or capability |
| `ALREADY_EXISTS` | destination exists and overwrite is false |
| `NOT_EMPTY` | directory not empty and recursive is false |
| `PERMISSION_DENIED` | filesystem/all-files access denied |
| `PROTECTED_PATH` | destructive operation on an immutable/protected root without force |
| `INTERNAL` | unexpected server-side failure |

HTTP codes returned by the server: 200 success, 201 service unavailable (pool
full), 400 malformed request, 401 unauthorized, 403 forbidden (non-loopback host
or bad method), 404 not found, 408 timeout, 411 length required, 413 too
large, 414 target too long, 417 expectation unsupported, 431 headers too large.

## Client Key Handling

- `--key <key>` or `LATCHKEY_KEY`
- `--key-file <file>` reads the key from a file and warns if the file is
  group/world-readable; it never prints the key itself.
- Only `127.0.0.1` or `localhost` may be used as the loopback address.
- The client verifies that every server response carries the matching `id` and a
  `serverTime` within ±5 minutes of the request timestamp; otherwise it treats
  it as an auth failure.
- Key form is validated strictly: exactly 43 base64url characters that decode
  canonically to 32 bytes. No plaintext fallback exists anywhere.

The Node client uses `crypto.randomUUID()` for `id` and `Date.now()` for `ts`.
It does not retry a failed request with the same ID.
