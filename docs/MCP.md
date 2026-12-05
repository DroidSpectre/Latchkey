# LatchKey MCP adapter

LatchKey can expose a small MCP (Model Context Protocol) tool surface over stdio. The adapter is additive: it does not replace the Node CLI, the encrypted RPC envelope, pairing, or server-side policy.

## Start

```sh
node client/latchkey.mjs mcp-serve
node client/latchkey.mjs mcp-serve --tools all
```

Default mode is `read-only`. Configure your MCP client to launch the command and communicate over stdin/stdout using JSON-RPC 2.0 lines.

## Methods

- `initialize` returns protocol and server information.
- `tools/list` lists available tools.
- `tools/call` invokes a tool.

## Tools

Read-only mode exposes:

- `latchkey_info`
- `latchkey_list`
- `latchkey_stat`
- `latchkey_read`
- `latchkey_find`
- `latchkey_hash`
- `latchkey_logs`

`--tools all` additionally exposes:

- `latchkey_write`
- `latchkey_mkdir`
- `latchkey_delete`

Write tools are still subject to the paired client's server-side policy (`Full`, `Read only`, `No delete`, `No proxy`). A denied operation returns the normal RPC error.

## Security notes

- The adapter uses the existing paired credentials in `~/.config/latchkey/credentials.json`.
- It never stores another key and never bypasses LatchKey's Keystore or policy layer.
- The loopback-only server model is unchanged.
- Treat `--tools all` as granting the MCP client the same write powers as the paired CLI client.
