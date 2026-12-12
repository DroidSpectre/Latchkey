#!/usr/bin/env node
import { execFile } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { promisify } from 'node:util';
import { fileURLToPath } from 'node:url';

const run = promisify(execFile);
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const cli = path.join(root, 'client', 'latchkey.mjs');
const selftest = path.join(root, 'tests', 'selftest.mjs');
const btproxy = path.join(root, 'tests', 'btproxy.mjs');
const verifier = path.join(root, 'scripts', 'verify-release.mjs');
const releasesDir = '/sdcard/Download/Latchkey/releases';

const CHECKPOINTS = [
  'discovery site + toolbox sync',
  'pair link parsing ok',
  'node crypto round-trip ok',
  'java interop compiled',
  'java decrypted a node payload',
  'node decrypted a java payload',
  'bt frames ok',
  'rpc client/server round-trip ok',
  'persistent client identity ok',
  'pairing + credentials + client AAD ok',
  'client CLI get/put/health ok',
  'tamper-evident log source checks ok',
  'signed release verification ok',
  'diagnostic public-key path ok',
  'bluetooth scan guard ok',
  'bluetooth scroll layout ok',
  'bluetooth phase logging ok',
  'peer probe flood guard ok',
  'cached remote status probe ok',
  'file provider open path ok',
  'selftest ok',
];

const GROUPS = [
  {
    id: 'selftest',
    title: 'selftest',
    command: process.execPath,
    args: function () { return [selftest]; },
    checkpoints: CHECKPOINTS,
  },
  {
    id: 'btproxy',
    title: 'btproxy',
    command: process.execPath,
    args: function () { return [btproxy]; },
    checkpoints: ['bt proxy ok'],
  },
  {
    id: 'doctor',
    title: 'doctor',
    command: process.execPath,
    args: function () { return [cli, 'doctor']; },
    checkpoints: ['reachability'],
    warnOnFailure: true,
  },
  {
    id: 'mcp',
    title: 'mcp',
    command: process.execPath,
    args: function () { return [cli, '--help']; },
    checkpoints: ['mcp-serve'],
  },
  {
    id: 'release signature',
    title: 'release signature',
    command: process.execPath,
    args: function () {
      return [verifier, latestRelease()];
    },
    checkpoints: ['verified'],
  },
];

export const DIAGNOSTIC_CHECKS = GROUPS.flatMap(function (group) {
  return group.checkpoints.map(function (checkpoint) {
    return {
      id: group.id + '.' + checkpoint.replace(/[^a-z0-9]+/gi, '_').toLowerCase(),
      title: group.title,
      checkpoint: checkpoint,
    };
  });
});

function latestRelease() {
  if (!fs.existsSync(releasesDir)) return '';
  let best = '';
  let bestCode = -1;
  for (const name of fs.readdirSync(releasesDir)) {
    const match = /^(.+)\+(\d+)$/.exec(name);
    if (!match) continue;
    const code = Number(match[2]);
    const candidate = path.join(releasesDir, name);
    if (code > bestCode && fs.existsSync(path.join(candidate, 'RELEASE.sig'))) {
      bestCode = code;
      best = candidate;
    }
  }
  return best;
}

export function redact(value) {
  if (!value) return '';
  return String(value)
    .replace(/\b(tok|token|key|password|secret)=([^\s&]+)/gi, '$1=[REDACTED]')
    .replace(/[A-Za-z0-9_-]{40,}/g, '[REDACTED]')
    .replace(/[\r\n]+/g, ' ')
    .slice(0, 600);
}

function summarize(checks) {
  const counts = { PASS: 0, WARN: 0, FAIL: 0, SKIP: 0, 'AGENT-ONLY': 0 };
  for (const check of checks) counts[check.state] = (counts[check.state] || 0) + 1;
  return counts;
}

function statusOf(checks) {
  const counts = summarize(checks);
  if (counts.FAIL > 0) return 'RED';
  if (counts.WARN > 0 || counts.SKIP > 0 || counts['AGENT-ONLY'] > 0) return 'YELLOW';
  return 'GREEN';
}

export async function runFullDiagnostic(options = {}) {
  const checks = [];
  for (const group of GROUPS) {
    let stdout = '';
    let stderr = '';
    let code = 0;
    let target = '';
    try {
      const args = group.args();
      target = args.join(' ');
      const result = await run(group.command, args, {
        cwd: root,
        timeout: 180000,
        maxBuffer: 16 * 1024 * 1024,
      });
      stdout = result.stdout || '';
      stderr = result.stderr || '';
    } catch (error) {
      stdout = error.stdout || '';
      stderr = error.stderr || '';
      code = typeof error.code === 'number' ? error.code : 1;
    }
    const selftestOk = group.id === 'selftest' && code === 0 && stdout.includes('selftest ok');
    for (const checkpoint of group.checkpoints) {
      const found = stdout.includes(checkpoint)
        || selftestOk
        || (group.id === 'release signature' && code === 0 && stdout.includes('verified'));
      const state = code !== 0
                ? (group.warnOnFailure ? 'WARN' : 'FAIL')
                : (found ? 'PASS' : 'WARN');
      const line = stdout.split(/\r?\n/).find(function (text) {
        return text.includes(checkpoint) || text.startsWith('verified');
      }) || (selftestOk ? 'selftest ok' : ('exit ' + code + (stderr ? ' ' + stderr : '')));
      checks.push({
        id: group.id + '.' + checkpoint.replace(/[^a-z0-9]+/gi, '_').toLowerCase(),
        title: group.title + ': ' + checkpoint,
        state: state,
        detail: redact(line || target),
      });
    }
  }

  const report = {
    schema: 'latchkey-diagnostic/1',
    generatedAt: Date.now(),
    version: process.version,
    versionCode: 0,
    source: 'cli',
    status: statusOf(checks),
    summary: summarize(checks),
    checks: checks,
  };
  if (options.mergeInapp) {
    // Canonical in-app export dir (MainActivity.writeDiagnosticReport):
    // independent of --out. Previously --out shadowed the lookup, so
    // --merge-inapp silently found nothing whenever --out was passed.
    const dir = options.inappDir || '/sdcard/Download/Latchkey/diagnostics';
    const inApp = newestInAppReport(dir);
    if (inApp) report.inApp = inApp;
    else report.inApp = { state: 'WARN', detail: 'no in-app report found in ' + dir };
  }
  if (options.out) writeReports(report, options.out);
  return report;
}

function newestInAppReport(dir) {
  try {
    const names = fs.readdirSync(dir).filter(function (name) {
      return /^diagnostic-.*\.json$/.test(name);
    }).sort().reverse();
    if (names.length === 0) return null;
    return JSON.parse(fs.readFileSync(path.join(dir, names[0]), 'utf8'));
  } catch (error) {
    return { state: 'WARN', detail: redact(error.message) };
  }
}

function writeReports(report, out) {
  fs.mkdirSync(out, { recursive: true });
  const stamp = new Date().toISOString().replace(/[:.]/g, '-');
  const json = path.join(out, 'latchkey-cli-diagnostic-' + stamp + '.json');
  const md = path.join(out, 'latchkey-cli-diagnostic-' + stamp + '.md');
  fs.writeFileSync(json, JSON.stringify(report, null, 2) + '\n', { mode: 0o600 });
  const lines = ['# LatchKey CLI diagnostic', '', 'Status: **' + report.status + '**', ''];
  for (const check of report.checks) {
    lines.push('- `' + check.id + '` ' + check.state + ' — ' + check.detail);
  }
  fs.writeFileSync(md, lines.join('\n') + '\n', { mode: 0o600 });
}

export function printCatalog() {
  for (const check of DIAGNOSTIC_CHECKS) {
    process.stdout.write(check.id + '  ' + check.title + '  ' + check.checkpoint + '\n');
  }
}
