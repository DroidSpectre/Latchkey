#!/usr/bin/env node
import readline from 'node:readline';
import { rpcCall } from './latchkey.mjs';

const TOOLS = [
  { name: 'latchkey_info', op: 'info', write: false, params: function () { return {}; } },
  { name: 'latchkey_list', op: 'ls', write: false, params: function (a) { return { path: a.path || '/' }; } },
  { name: 'latchkey_stat', op: 'stat', write: false, params: function (a) { return { path: a.path || '/' }; } },
  {
    name: 'latchkey_read', op: 'read', write: false,
    params: function (a) {
      return { path: a.path || '', offset: a.offset || 0, length: a.length || 0 };
    },
  },
  {
    name: 'latchkey_find', op: 'search', write: false,
    params: function (a) {
      return {
        path: a.path || '/', name: a.name || '', glob: a.glob || '',
        maxDepth: a.maxDepth || 16, limit: a.limit || 200,
        hidden: Boolean(a.hidden), caseSensitive: Boolean(a.caseSensitive),
      };
    },
  },
  { name: 'latchkey_hash', op: 'hash', write: false, params: function (a) { return { path: a.path || '/' }; } },
  {
    name: 'latchkey_logs', op: 'logs', write: false,
    params: function (a) {
      return {
        tail: a.tail || 500, since: a.since || 0,
        minLevel: a.minLevel || '', cat: a.cat || '',
      };
    },
  },
  {
    name: 'latchkey_write', op: 'write', write: true,
    params: function (a) { return { path: a.path || '', data: a.content || '' }; },
  },
  {
    name: 'latchkey_mkdir', op: 'mkdir', write: true,
    params: function (a) { return { path: a.path || '' }; },
  },
  {
    name: 'latchkey_delete', op: 'delete', write: true,
    params: function (a) {
      return { path: a.path || '', recursive: Boolean(a.recursive) };
    },
  },
];

function schemaFor(tool) {
  const required = [];
  if (tool.name !== 'latchkey_info' && tool.name !== 'latchkey_logs') required.push('path');
  return {
    name: tool.name,
    description: 'Call LatchKey RPC op ' + tool.op,
    inputSchema: {
      type: 'object',
      properties: {
        path: { type: 'string' },
        content: { type: 'string' },
        name: { type: 'string' },
        glob: { type: 'string' },
        offset: { type: 'number' },
        length: { type: 'number' },
        maxDepth: { type: 'number' },
        limit: { type: 'number' },
        tail: { type: 'number' },
        since: { type: 'number' },
        minLevel: { type: 'string' },
        cat: { type: 'string' },
        recursive: { type: 'boolean' },
        hidden: { type: 'boolean' },
        caseSensitive: { type: 'boolean' },
      },
      required: required,
    },
  };
}

export async function startMcpAdapter(options) {
  const stdin = options.stdin;
  const stdout = options.stdout;
  const ctx = options.ctx;
  const allowWrite = options.allowTools === 'all';
  const lines = readline.createInterface({ input: stdin, crlfDelay: Infinity });

  function send(id, result, error) {
    const message = { jsonrpc: '2.0', id: id === undefined ? null : id };
    if (error) message.error = error;
    else message.result = result;
    stdout.write(JSON.stringify(message) + '\n');
  }

  async function handle(message) {
    const id = message && message.id;
    try {
      if (message.method === 'initialize') {
        send(id, {
          protocolVersion: '2025-06-18',
          serverInfo: { name: 'latchkey', version: '2.10.0' },
          capabilities: { tools: {} },
        });
        return;
      }
      if (message.method === 'tools/list') {
        send(id, { tools: TOOLS.filter(function (t) {
          return allowWrite || !t.write;
        }).map(schemaFor) });
        return;
      }
      if (message.method === 'tools/call') {
        const params = message.params || {};
        const tool = TOOLS.find(function (t) { return t.name === params.name; });
        if (!tool) {
          send(id, null, { code: -32601, message: 'Unknown tool: ' + params.name });
          return;
        }
        if (tool.write && !allowWrite) {
          send(id, null, { code: -32601, message: 'Tool not allowed in read-only mode' });
          return;
        }
        const result = await rpcCall(ctx, tool.op, tool.params(params.arguments || {}));
        send(id, { content: [{ type: 'text', text: JSON.stringify(result) }] });
        return;
      }
      send(id, null, { code: -32601, message: 'Method not found' });
    } catch (error) {
      send(id, null, {
        code: -32000,
        message: error && error.message ? error.message : String(error),
      });
    }
  }

  for await (const line of lines) {
    if (!line.trim()) continue;
    let message;
    try {
      message = JSON.parse(line);
    } catch (error) {
      send(null, null, { code: -32700, message: 'Parse error' });
      continue;
    }
    await handle(message);
  }
}
