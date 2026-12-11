#!/usr/bin/env node
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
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

export function signRelease(dir, privateKeyPath) {
  const resolved = path.resolve(dir);
  const manifest = buildReleaseManifest(resolved);
  const privateKey = fs.readFileSync(privateKeyPath, 'utf8');
  const body = Buffer.from(JSON.stringify(manifest), 'utf8');
  const signature = crypto.sign(null, body, crypto.createPrivateKey(privateKey));
  fs.writeFileSync(path.join(resolved, SIGNATURE_NAME),
    signature.toString('base64') + '\n');
  return { ok: true, manifest: manifest, signature: signature.toString('base64') };
}

function defaultKeyPath() {
  return process.env.LATCHKEY_RELEASE_KEY
    || path.join(os.homedir(), '.config', 'latchkey', 'release-signing.key');
}

// Two-key signing (Dec 2026): FRONT public key signs the client-kit manifest
// (anyone may verify, no pairing needed); BEHIND secure key (default above)
// signs the full toolbox + release manifest. Keys are env-selectable:
//   LATCHKEY_CLIENTKIT_KEY   -> front private key file
//   LATCHKEY_CLIENTKIT_PUBLIC -> front public key file (verify side)
function clientkitKeyPath() {
  return process.env.LATCHKEY_CLIENTKIT_KEY
    || path.join(os.homedir(), '.config', 'latchkey', 'clientkit-signing.key');
}
function clientkitPublicPath() {
  return process.env.LATCHKEY_CLIENTKIT_PUBLIC
    || path.join(path.dirname(fileURLToPath(import.meta.url)), '..', 'docs', 'clientkit-public-key.pem');
}

function initSigningKey() {
  const destination = defaultKeyPath();
  if (fs.existsSync(destination)) {
    throw new Error('release signing key already exists: ' + destination);
  }
  fs.mkdirSync(path.dirname(destination), { recursive: true, mode: 0o700 });
  const pair = crypto.generateKeyPairSync('ed25519');
  fs.writeFileSync(destination,
    pair.privateKey.export({ type: 'pkcs8', format: 'pem' }), { mode: 0o600 });
  process.stdout.write(pair.publicKey.export({ type: 'spki', format: 'pem' }));
}

function initClientkitKey() {
  const destination = clientkitKeyPath();
  if (fs.existsSync(destination)) {
    throw new Error('clientkit signing key already exists: ' + destination);
  }
  fs.mkdirSync(path.dirname(destination), { recursive: true, mode: 0o700 });
  const pair = crypto.generateKeyPairSync('ed25519');
  fs.writeFileSync(destination,
    pair.privateKey.export({ type: 'pkcs8', format: 'pem' }), { mode: 0o600 });
  process.stdout.write(pair.publicKey.export({ type: 'spki', format: 'pem' }));
}

function main() {
  const args = process.argv.slice(2);
  if (args[0] === '--init') {
    initSigningKey();
    return;
  }
  if (args[0] === '--init-clientkit') {
    initClientkitKey();
    return;
  }
  if (args.length !== 1) {
    throw new Error('usage: sign-release.mjs [--init] <release-dir>');
  }
  const result = signRelease(args[0], defaultKeyPath());
  process.stdout.write('signed ' + result.manifest.length
    + ' files in ' + path.resolve(args[0]) + '\n');
}

const invokedPath = process.argv[1] ? path.resolve(process.argv[1]) : '';
if (invokedPath && invokedPath === path.resolve(fileURLToPath(import.meta.url))) {
  try {
    main();
  } catch (error) {
    process.stderr.write('sign-release: '
      + (error && error.message ? error.message : String(error)) + '\n');
    process.exit(1);
  }
}
