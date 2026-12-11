#!/usr/bin/env node
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

export function buildSbom(root) {
  const base = path.resolve(root);
  // Logical paths only (Dec 2026): absolute host paths break cross-machine
  // reproducibility comparison. Hashes still cover the real files.
  const tools = [
    {
      name: 'android.jar',
      version: 'android-35',
      path: '$ANDROID_HOME/platforms/android-35/android.jar',
      fsPath: '/opt/android-sdk/platforms/android-35/android.jar',
    },
    {
      name: 'core-3.5.3.jar',
      version: '3.5.3',
      path: 'libs/core-3.5.3.jar',
      fsPath: path.join(base, 'libs', 'core-3.5.3.jar'),
    },
    {
      name: 'aapt2',
      version: '2.20',
      path: 'tools/aapt2',
      fsPath: path.join(base, 'tools', 'aapt2'),
    },
    {
      name: 'r8.jar',
      version: '8.3.37',
      path: 'tools/r8.jar',
      fsPath: path.join(base, 'tools', 'r8.jar'),
    },
    {
      name: 'node',
      version: process.version,
      path: '$NODE',
      fsPath: process.execPath,
    },
  ];
  return {
    schema: 'latchkey-sbom/1',
    tools: tools.map(function (tool) {
      let sha256 = null;
      try {
        sha256 = crypto.createHash('sha256')
          .update(fs.readFileSync(tool.fsPath || tool.path)).digest('hex');
      } catch (error) {
        sha256 = null;
      }
      return {
        name: tool.name,
        version: tool.version,
        path: tool.path,
        sha256: sha256,
      };
    }),
  };
}

function main() {
  const here = path.dirname(fileURLToPath(import.meta.url));
  const root = process.argv[2] || path.join(here, '..');
  const output = path.join(path.resolve(root), 'docs', 'sbom.json');
  fs.writeFileSync(output, JSON.stringify(buildSbom(root), null, 2) + '\n');
  process.stdout.write('wrote ' + output + '\n');
}

const invokedPath = process.argv[1] ? path.resolve(process.argv[1]) : '';
if (invokedPath && invokedPath === path.resolve(fileURLToPath(import.meta.url))) {
  main();
}
