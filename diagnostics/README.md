# Full diagnostic

LatchKey ships a complete offline diagnostic in the toolbox. It performs no network access beyond local loopback checks and does not upload results.

## In-app half

On the Android device:

1. Open **Audit**.
2. Expand **Full diagnostic**.
3. Tap **Run diagnostic**.
4. Read the red/yellow/green pill and summary.
5. Find the exported JSON/Markdown reports in `/sdcard/Download/Latchkey/diagnostics/`.

The in-app half checks everything the app can verify from its own process: version, permissions, keys, pairing state, loopback server, crypto, direct RPC, file API guards, explorer preferences, log chain, peers, and bundled assets. Checks that require Node or the JVM are marked `AGENT-ONLY`.

## Agent half

After extracting `toolbox.zip`:

```sh
node latchkey-toolbox/client/latchkey.mjs full-diagnostic --list
node latchkey-toolbox/client/latchkey.mjs full-diagnostic --out /sdcard/Download/Latchkey/diagnostics --merge-inapp
```

`--list` prints the check catalog without executing anything. The default command runs every selftest checkpoint, `btproxy`, `doctor`, the MCP CLI surface, and release-signature verification. `--merge-inapp` attaches the newest in-app report as an `inApp` section.

## Status

- `GREEN` — all executed checks passed and no agent-only checks remain.
- `YELLOW` — warnings, skips, or agent-only checks remain.
- `RED` — at least one executed check failed.

The canonical report format is in `report-schema.md`. Reports never contain tokens, keys, credentials, file contents, or base64 payloads.
