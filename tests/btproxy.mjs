#!/usr/bin/env node
// Bluetooth proxy file-transfer test: exercises the client's bt-rpc chunking
// against a loopback mock of the host's proxy, without Android or RFCOMM.
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';

import {
  decodeKey,
  decryptPayload,
  encryptPayload,
  rpcCall,
  RpcFailure,
} from '../client/latchkey.mjs';

const AAD = 'LATCHKEY/1';
const MAX_FRAME = 8 * 1024 * 1024;
const MAX_BODY = 8 * 1024 * 1024;
const run = promisify(execFile);
const keyText = crypto.randomBytes(32).toString('base64url');
const key = decodeKey(keyText);
const files = new Map();
let maxOuterBody = 0;
let maxInnerJson = 0;
let maxChunk = 0;
let outerCalls = 0;

function seal(value) {
  return encryptPayload(key, value, AAD);
}

function fail(code, message) {
  return { ok: false, code, error: message };
}

function handleInner(inner) {
  if (!inner || typeof inner !== 'object') return fail('BAD_REQUEST', 'missing req');
  if (inner.v !== 1) return fail('BAD_VERSION', 'unsupported protocol version');
  if (typeof inner.id !== 'string' || inner.id.length < 8 || inner.id.length > 64) {
    return fail('BAD_REQUEST', 'missing or invalid id');
  }
  if (typeof inner.ts !== 'number' || Math.abs(Date.now() - inner.ts) > 120000) {
    return fail('BAD_CLOCK', 'timestamp outside allowed window');
  }
  if (typeof inner.op !== 'string' || inner.op.length === 0) {
    return fail('BAD_OP', 'missing op');
  }
  if (inner.op.startsWith('lan-') || inner.op.startsWith('bt-')) {
    return fail('FORBIDDEN', 'proxy operations cannot be forwarded');
  }
  const target = String(inner.path || '');
  if (!target.startsWith('/sdcard/')) return fail('FORBIDDEN', 'path outside shared storage');

  if (inner.op === 'stat') {
    if (!files.has(target)) return fail('NOT_FOUND', 'no such file');
    return { ok: true, size: files.get(target).length };
  }

  if (inner.op === 'write') {
    const data = Buffer.from(inner.data || '', 'base64');
    let buffer = files.get(target) || Buffer.alloc(0);
    if (inner.truncate) buffer = Buffer.alloc(0);
    let offset;
    if (inner.append) {
      offset = buffer.length;
    } else if (Number.isInteger(inner.offset)) {
      offset = inner.offset;
    } else {
      offset = buffer.length;
    }
    if (offset < 0 || offset > buffer.length) {
      return fail('BAD_OFFSET', 'offset outside the file');
    }
    const next = Buffer.alloc(Math.max(buffer.length, offset + data.length));
    buffer.copy(next, 0, 0, buffer.length);
    data.copy(next, offset);
    files.set(target, next);
    return { ok: true, offset, written: data.length, size: next.length };
  }

  if (inner.op === 'read') {
    if (!files.has(target)) return fail('NOT_FOUND', 'no such file');
    const buffer = files.get(target);
    const offset = Number.isInteger(inner.offset) ? inner.offset : 0;
    if (offset < 0 || offset > buffer.length) {
      return fail('BAD_OFFSET', 'offset outside the file');
    }
    const requested = Number.isInteger(inner.length) ? inner.length : 1024 * 1024;
    const length = Math.min(Math.max(requested, 0), 4 * 1024 * 1024,
      buffer.length - offset);
    maxChunk = Math.max(maxChunk, length);
    const nextOffset = offset + length;
    return {
      ok: true,
      path: target,
      offset,
      nextOffset,
      eof: nextOffset >= buffer.length,
      size: buffer.length,
      mtime: Date.now(),
      data: buffer.subarray(offset, nextOffset).toString('base64'),
    };
  }

  return fail('BAD_OP', 'unsupported operation in mock');
}

const server = http.createServer((req, res) => {
  const chunks = [];
  let size = 0;
  req.on('data', (chunk) => {
    size += chunk.length;
    assert.ok(size <= MAX_BODY, 'outer request exceeded the loopback body limit');
    chunks.push(chunk);
  });
  req.on('end', () => {
    const body = Buffer.concat(chunks);
    maxOuterBody = Math.max(maxOuterBody, body.length);
    let outer;
    try {
      outer = JSON.parse(decryptPayload(key, body, AAD).toString('utf8'));
    } catch {
      res.writeHead(400);
      res.end();
      return;
    }
    assert.equal(outer.v, 1);
    assert.equal(outer.op, 'bt-rpc');
    assert.equal(outer.peer, 'phone-b');
    assert.ok(outer.id.length >= 8);
    assert.ok(Math.abs(Date.now() - outer.ts) <= 120000);
    const inner = outer.req;
    assert.ok(inner && typeof inner === 'object');
    assert.equal(inner.id.length >= 8, true);
    const innerJson = JSON.stringify(inner);
    maxInnerJson = Math.max(maxInnerJson, Buffer.byteLength(innerJson));
    outerCalls += 1;

    const response = handleInner(inner);
    response.id = outer.id;
    response.serverTime = Date.now();
    const encrypted = seal(response);
    res.writeHead(200, { 'content-type': 'application/octet-stream' });
    res.end(encrypted);
  });
});

await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
const port = server.address().port;
const ctx = {
  key,
  host: '127.0.0.1',
  port,
  aad: AAD,
  btPeer: 'phone-b',
};

async function writeChunk(path, data, options = {}) {
  const buffer = Buffer.isBuffer(data) ? data : Buffer.from(data);
  const params = { path, data: buffer.toString('base64') };
  if (options.truncate) {
    params.truncate = true;
    params.offset = 0;
  } else if (options.append) {
    params.append = true;
  } else {
    params.offset = options.offset;
  }
  params.fsync = Boolean(options.fsync);
  const result = await rpcCall(ctx, 'write', params);
  if (options.truncate) assert.equal(result.offset, 0);
  if (options.offset !== undefined) assert.equal(result.offset, options.offset);
  assert.equal(result.written, buffer.length);
  return result;
}

async function readFile(path, chunkSize) {
  const output = [];
  let offset = 0;
  for (;;) {
    const result = await rpcCall(ctx, 'read', { path, offset, length: chunkSize });
    const data = Buffer.from(result.data || '', 'base64');
    if (data.length === 0) break;
    output.push(data);
    offset += data.length;
    if (offset >= result.size) break;
  }
  return Buffer.concat(output);
}

async function roundTrip(size, chunkSize, label) {
  const path = `/sdcard/Download/latchkey-bt-${label}.bin`;
  const content = crypto.randomBytes(size);
  let offset = 0;
  let first = true;
  while (offset < content.length) {
    const end = Math.min(offset + chunkSize, content.length);
    const chunk = content.subarray(offset, end);
    const result = await writeChunk(path, chunk, first
      ? { truncate: true }
      : { offset });
    offset = result.offset + result.written;
    first = false;
  }
  const final = await writeChunk(path, Buffer.alloc(0), { offset, fsync: true });
  assert.equal(final.size, content.length);

  const downloaded = await readFile(path, chunkSize);
  assert.equal(downloaded.length, content.length, `${label}: length mismatch`);
  assert.equal(
    crypto.createHash('sha256').update(downloaded).digest('hex'),
    crypto.createHash('sha256').update(content).digest('hex'),
    `${label}: hash mismatch`,
  );
  console.log(`${label}: ${content.length} bytes over bt-rpc ok`);
}

await roundTrip(2 * 1024 * 1024 + 333, 1024 * 1024, 'default-chunk');
await roundTrip(5 * 1024 * 1024 + 777, 4 * 1024 * 1024, 'max-chunk');

const cli = path.join(path.dirname(new URL(import.meta.url).pathname),
  '..', 'client', 'latchkey.mjs');
const work = fs.mkdtempSync(path.join(os.tmpdir(), 'latchkey-bt-cli-'));
const cliUp = path.join(work, 'up.bin');
const cliDown = path.join(work, 'down.bin');
const cliContent = crypto.randomBytes(2 * 1024 * 1024 + 123);
fs.writeFileSync(cliUp, cliContent);
const cliBase = [cli, '--key', keyText, '--url', `http://127.0.0.1:${port}`,
  '--bt-peer', 'phone-b'];
await run(process.execPath, [...cliBase, 'put', cliUp, '/sdcard/Download/cli-bt.bin'],
  { stdio: 'pipe' });
await run(process.execPath, [...cliBase, 'get', '/sdcard/Download/cli-bt.bin', cliDown],
  { stdio: 'pipe' });
assert.equal(
  crypto.createHash('sha256').update(fs.readFileSync(cliDown)).digest('hex'),
  crypto.createHash('sha256').update(cliContent).digest('hex'),
  'cli put/get hash mismatch',
);
console.log('cli put/get over bt-rpc ok');

await assert.rejects(
  rpcCall(ctx, 'read', { path: '/sdcard/Download/missing.bin', offset: 0, length: 16 }),
  (error) => error instanceof RpcFailure && error.code === 'NOT_FOUND',
);
await assert.rejects(
  rpcCall(ctx, 'bt-list'),
  /proxy operations cannot be forwarded/,
);

assert.ok(maxInnerJson < MAX_FRAME, 'inner RPC JSON exceeded the frame limit');
assert.ok(maxOuterBody < MAX_BODY, 'outer request exceeded the body limit');
assert.ok(maxChunk <= 4 * 1024 * 1024, 'read chunk exceeded the client cap');
assert.ok(outerCalls >= 6, 'expected at least six proxied calls');
server.close();
console.log(`bt proxy ok (${outerCalls} bt-rpc calls, max inner ${maxInnerJson} bytes, `
  + `max outer ${maxOuterBody} bytes)`);
