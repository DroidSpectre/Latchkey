#!/usr/bin/env node
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const SIGNATURE_NAME = 'RELEASE.sig';

export function buildReleaseManifest(dir) {
  const resolved = path.resolve(dir);
  return fs.readdirSync(resolved)
    .filter(function (name) {
      return name !== SIGNATURE_NAME && fs.statSync(path.join(resolved, name)).isFile();
    })
    .sort()
    .map(function (name) {
      const bytes = fs.readFileSync(path.join(resolved, name));
      return {
        path: name,
        sha256: crypto.createHash('sha256').update(bytes).digest('hex'),
      };
    });
}

export function verifyRelease(dir, publicKeyPem) {
  const resolved = path.resolve(dir);
  const manifest = buildReleaseManifest(resolved);
  const actual = new Map();
  for (const entry of manifest) actual.set(entry.path, entry.sha256);

  const sumsPath = path.join(resolved, 'SHA256SUMS');
  if (!fs.existsSync(sumsPath)) {
    return { ok: false, files: manifest, error: 'SHA256SUMS is missing' };
  }
  const listed = new Set();
  for (const line of fs.readFileSync(sumsPath, 'utf8').split(/\r?\n/)) {
    if (line.length === 0) continue;
    const match = /^([a-f0-9]{64})\s+\*?(.+)$/.exec(line.trim());
    if (!match) {
      return { ok: false, files: manifest, error: 'SHA256SUMS has an invalid line' };
    }
    const name = match[2];
    listed.add(name);
    if (!actual.has(name)) {
      return { ok: false, files: manifest, error: 'checksum lists missing file: ' + name };
    }
    if (actual.get(name) !== match[1]) {
      return { ok: false, files: manifest, error: 'checksum mismatch: ' + name };
    }
  }
  for (const entry of manifest) {
    if (entry.path === 'SHA256SUMS' || entry.path === 'INSTALL.txt') continue;
    if (!listed.has(entry.path)) {
      return { ok: false, files: manifest, error: 'file not in SHA256SUMS: ' + entry.path };
    }
  }

  const signaturePath = path.join(resolved, SIGNATURE_NAME);
  if (!fs.existsSync(signaturePath)) {
    return { ok: false, files: manifest, error: 'RELEASE.sig is missing' };
  }
  const signature = Buffer.from(
    fs.readFileSync(signaturePath, 'utf8').trim(), 'base64');
  const body = Buffer.from(JSON.stringify(manifest), 'utf8');
  const valid = crypto.verify(null, body,
    crypto.createPublicKey(publicKeyPem), signature);
  if (!valid) {
    return { ok: false, files: manifest, error: 'signature mismatch' };
  }
  return { ok: true, files: manifest, error: null };
}

function main() {
  const args = process.argv.slice(2);
  if (args.length !== 1) {
    throw new Error('usage: verify-release.mjs <release-dir>');
  }
  const here = path.dirname(fileURLToPath(import.meta.url));
  const publicKeyPath = process.env.LATCHKEY_RELEASE_PUBLIC_KEY
    || path.join(here, '..', 'docs', 'release-public-key.pem');
  const publicKey = fs.readFileSync(publicKeyPath, 'utf8');
  const result = verifyRelease(args[0], publicKey);
  if (!result.ok) {
    throw new Error(result.error);
  }
  process.stdout.write('verified ' + result.files.length
    + ' files in ' + path.resolve(args[0]) + '\n');
}

const invokedPath = process.argv[1] ? path.resolve(process.argv[1]) : '';
if (invokedPath && invokedPath === path.resolve(fileURLToPath(import.meta.url))) {
  try {
    main();
  } catch (error) {
    process.stderr.write('verify-release: '
      + (error && error.message ? error.message : String(error)) + '\n');
    process.exit(1);
  }
}
