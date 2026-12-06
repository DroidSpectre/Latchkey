# Diagnostic report schema

Schema: `latchkey-diagnostic/1`

Both the in-app diagnostic and the CLI diagnostic use this shape. The JSON file is authoritative; Markdown is a human-readable rendering.

```json
{
  "schema": "latchkey-diagnostic/1",
  "generatedAt": 1796500000000,
  "tag": "v2.12.0+74",
  "version": "2.12.0",
  "versionCode": 74,
  "source": "in-app|cli|merged",
  "status": "GREEN|YELLOW|RED",
  "summary": {
    "PASS": 0,
    "WARN": 0,
    "FAIL": 0,
    "SKIP": 0,
    "AGENT-ONLY": 0
  },
  "checks": [
    {
      "id": "build.version",
      "title": "Build version",
      "state": "PASS",
      "detail": "2.12.0 (74)"
    }
  ],
  "inApp": {}
}
```

## States

- `PASS` — the check succeeded.
- `WARN` — the check completed but a condition needs review.
- `FAIL` — the check failed.
- `SKIP` — the check was not applicable in this environment.
- `AGENT-ONLY` — the check requires the CLI/JVM half and must be run outside the app.

## Status derivation

- Any `FAIL` produces `RED`.
- Otherwise any `WARN`, `SKIP`, or `AGENT-ONLY` produces `YELLOW`.
- Otherwise the status is `GREEN`.

## Redaction

Details must mask `tok`, `token`, `key`, `password`, `secret`, and long base64-like runs. Reports must never include raw pairing links, keys, credentials, file contents, or base64 payloads.

## File names

- In-app: `diagnostic-<tag>-<timestamp>.json` and `.md`
- CLI: `latchkey-cli-diagnostic-<timestamp>.json` and `.md`

All reports are written under `/sdcard/Download/Latchkey/diagnostics/` when that path is available.
