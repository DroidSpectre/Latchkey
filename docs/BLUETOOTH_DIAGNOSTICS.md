# Bluetooth diagnostics

This document records the Bluetooth failure modes found in 2.12.x and the fixes that landed.

## Permission model

Bluetooth requires the Android **Nearby devices** permission (`BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN`) on modern Android. It is shown in Settings → Access & permissions.

It is not equivalent to All-files access, and LatchKey does not use root, ADB, or Shizuku for Bluetooth.

If the log shows `bt_accept`, permission is granted and an RFCOMM socket was accepted; permission is not the current failure.

## Pairing phase logs

Introduced in 2.12.7/2.12.9:

- `bluetooth/pair_connect_ok` — RFCOMM socket connected.
- `bluetooth/pair_request_sent` — PAIR_REQUEST frame written.
- `bluetooth/pair_frame` — response frame kind received.
- `bluetooth/pair_response_ok` — pairing response accepted.
- `bluetooth/pair_io` — IOException after connect, with exception text.
- `bluetooth/bt_accept` — server accepted an RFCOMM socket.
- `bluetooth/bt_read_failed` — server failed to read a frame, with exception text.

`Pairing failed: io_error` means the client connected but failed before a valid response frame was read. It is not `bt_off`, `bt_permission`, `bt_not_bonded`, `remote_offline`, or `pairing_timeout`; those have distinct codes.

## Probe flood

Symptom: continuous `bt_accept`, overlapping sockets, `bad decrypt`, and `auth decrypt-failed`.

Root cause: `refresh()` runs every second, rebuilt Bluetooth peer rows, and each row called `PeerStatus.probeAsync`, creating a `bt-status` RPC socket every second.

Fix: `PeerStatus.fresh()` and `probeAsyncIfStale()` cache peer status for five minutes. `btPeerRow()` uses the stale-only probe.

Also fixed in FilesPage: `openPeer()` uses `probeAsyncIfStale()` instead of a fresh uncached probe, so a transient 2.5 s status failure no longer surfaces as “the Bluetooth peer is offline”.

## Status wording

- `(online)` / `(offline)` in the rail and peer cards are probe results, not transport guarantees.
- `Error: the Bluetooth peer is offline` in FilesPage came from a failed `bt-rpc` status probe, not necessarily from a file-list failure.

## File open

Introduced in 2.12.12:

- Local files open via `ACTION_VIEW` and the app-owned `LatchkeyFileProvider`.
- Remote files show a **Copy > Open / Cancel** dialog.
- `Copy > Open` streams the remote file to `/sdcard/Download/Latchkey/opened/` with the existing chunked reader, then opens it.
- Double-tap on a file behaves like Open.

## Diagnostic checks

The in-app Full diagnostic reports:

- `bluetooth.sharing`
- `bluetooth.status_cache`
- `bluetooth.open_dir`
- `bluetooth.provider`
- generic `peer.bt` and `peer.caps`

The CLI/Agent diagnostic names the source-level regression checks for scan guard, card scroll, pairing phase logs, probe flood guard, cached remote status, and file provider path.

## Verification

Relevant releases:

- 2.12.5 — scan restart guard.
- 2.12.6 — bounded Bluetooth card ScrollView.
- 2.12.7/2.12.9 — pairing phase and read-side logs.
- 2.12.10 — peer status probe flood fix.
- 2.12.11 — cached FilesPage peer status.
- 2.12.12 — local/remote file open.
- 2.12.13 — diagnostic coverage and documentation.
