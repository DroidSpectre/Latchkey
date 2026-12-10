import crypto from 'node:crypto';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import process from 'node:process';

const root = process.argv[2];
const version = process.argv[3];
const versionCode = process.argv[4];
if (!root || !version || !versionCode) {
  console.error('usage: build-discovery.mjs <root> <versionName> <versionCode>');
  process.exit(2);
}

const assetDir = path.join(root, 'android', 'app', 'src', 'main', 'assets');
const siteDir = path.join(assetDir, 'site');
const agentDir = path.join(assetDir, 'agent');
const docsDir = path.join(root, 'docs');
const buildDir = path.join(root, 'build', 'discovery');
const stageRoot = path.join(buildDir, 'stage');
const toolboxRoot = path.join(stageRoot, 'latchkey-toolbox');
const fixedTime = new Date('1980-01-01T00:00:00Z');

const moduleFiles = [
  'micro-debug.md',
  'micro-tdd.md',
  'micro-review.md',
  'micro-deliver.md',
  'micro-skill.md',
];

function read(file) {
  return fs.readFileSync(file, 'utf8');
}

function sha256(buffer) {
  return crypto.createHash('sha256').update(buffer).digest('hex');
}

function frontmatter(file) {
  const text = read(file);
  const match = text.match(/^---\r?\n([\s\S]*?)\r?\n---\r?\n/);
  if (!match) throw new Error('missing frontmatter: ' + file);
  const fields = {};
  for (const line of match[1].split(/\r?\n/)) {
    const colon = line.indexOf(':');
    if (colon < 0) continue;
    const key = line.slice(0, colon).trim();
    let value = line.slice(colon + 1).trim();
    if ((value.startsWith('"') && value.endsWith('"'))
        || (value.startsWith("'") && value.endsWith("'"))) {
      value = value.slice(1, -1);
    }
    fields[key] = value;
  }
  return { text, fields };
}

function write(file, content) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, content);
}

function copy(file, target) {
  write(target, fs.readFileSync(file));
}

function walk(dir, prefix = '') {
  const out = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })
    .sort((a, b) => a.name.localeCompare(b.name))) {
    const rel = prefix ? prefix + '/' + entry.name : entry.name;
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) out.push(...walk(full, rel));
    else if (entry.isFile()) out.push(rel);
  }
  return out;
}

function esc(value) {
  return String(value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function sizeText(bytes) {
  if (bytes < 1024) return bytes + ' B';
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KiB';
  return (bytes / (1024 * 1024)).toFixed(2) + ' MiB';
}

const core = frontmatter(path.join(docsDir, 'MICRO_POWERS.md'));
const coreName = core.fields.name || 'micro-powers';
const coreDescription = core.fields.description || '';
const modules = moduleFiles.map((name) => {
  const file = path.join(docsDir, 'micro-powers', name);
  const parsed = frontmatter(file);
  const moduleName = parsed.fields.name || path.basename(name, '.md');
  return {
    name: moduleName,
    description: parsed.fields.description || '',
    file,
    text: parsed.text,
    installPath: 'micro-powers/modules/' + moduleName + '/SKILL.md',
    tokens: Math.ceil(Buffer.byteLength(parsed.text, 'utf8') / 4),
  };
});

const coreModule = {
  name: coreName,
  description: coreDescription,
  file: path.join(docsDir, 'MICRO_POWERS.md'),
  text: core.text,
  installPath: 'micro-powers/SKILL.md',
  tokens: Math.ceil(Buffer.byteLength(core.text, 'utf8') / 4),
};

fs.rmSync(buildDir, { recursive: true, force: true });
fs.mkdirSync(toolboxRoot, { recursive: true });

const staged = [];
function stage(rel, content) {
  const target = path.join(toolboxRoot, rel);
  write(target, content);
  staged.push(rel);
}

stage('AGENT.md', read(path.join(agentDir, 'AGENT.md')));
stage('BUILD.md', read(path.join(docsDir, 'BUILD_PIPELINE.md')));
stage('client/latchkey.mjs', read(path.join(root, 'client', 'latchkey.mjs')));
stage('client/mcp-adapter.mjs', read(path.join(root, 'client', 'mcp-adapter.mjs')));
stage('diagnostics/README.md', read(path.join(root, 'diagnostics', 'README.md')));
stage('diagnostics/full-diagnostic.mjs', read(path.join(root, 'diagnostics', 'full-diagnostic.mjs')));
stage('diagnostics/report-schema.md', read(path.join(root, 'diagnostics', 'report-schema.md')));
stage('docs/MCP.md', read(path.join(root, 'docs', 'MCP.md')));
stage('scripts/verify-release.mjs', read(path.join(root, 'scripts', 'verify-release.mjs')));
stage('docs/release-public-key.pem', read(path.join(root, 'docs', 'release-public-key.pem')));
// GitHub toolkit (docs/github-toolkit/) — agent GitHub operating model + bundled
// github-guardrails v2 skill (pre-finalization + pre-publication security scans).
// Staged only if present (older trees still build).
{
  const tkRoot = path.join(root, 'docs', 'github-toolkit');
  if (fs.existsSync(path.join(tkRoot, 'README.md'))) {
    for (const rel of walk(tkRoot).sort()) {
      stage('github-toolkit/' + rel, read(path.join(tkRoot, rel)));
    }
  }
}
// Reusable build pipeline (docs/build-pipeline/) — generic builder + schema +
// worked examples. Staged only if present.
{
  const bpRoot = path.join(root, 'docs', 'build-pipeline');
  if (fs.existsSync(path.join(bpRoot, 'README.md'))) {
    for (const rel of walk(bpRoot).sort()) {
      stage('build-pipeline/' + rel, read(path.join(bpRoot, rel)));
    }
  }
}
stage('micro-powers/SKILL.md', core.text);
for (const module of modules) {
  stage(module.installPath, module.text);
}

const microPowersManifest = {
  name: coreName,
  version: 2,
  noSubagents: true,
  core: {
    name: coreModule.name,
    description: coreModule.description,
    install: coreModule.installPath,
    tokens: coreModule.tokens,
  },
  modules: modules.map((module) => ({
    name: module.name,
    description: module.description,
    install: module.installPath,
    tokens: module.tokens,
  })),
};
stage('micro-powers.json', JSON.stringify(microPowersManifest, null, 2) + '\n');

const readme = [
  '# LatchKey toolbox',
  '',
  'Version: ' + version + ' (build ' + versionCode + ')',
  '',
  'This archive is the complete single-agent toolkit served by LatchKey.',
  'It contains no keys, tokens, credentials, or user files.',
  '',
  '## Contents',
  '',
  '- `AGENT.md` — LatchKey discovery, pairing, commands, and limits',
  '- `BUILD.md` — the no-Gradle Android build guide',
  '- `client/latchkey.mjs` — dependency-free Node client',
  '- `diagnostics/` — offline CLI/Agent diagnostic and report schema',
  '- `micro-powers/SKILL.md` — core workflow',
  '- `micro-powers/modules/*/SKILL.md` — optional add-ons',
  '- `micro-powers.json` — machine-readable module index',
  '- `github-toolkit/` — GitHub-as-agent guide + bundled github-guardrails skill v2',
  '- `build-pipeline/` — reusable no-Gradle build pipeline (generic builder + examples)',
  '- `SHA256SUMS` — checksums for every file above',
  '',
  '## Quick start',
  '',
  '1. Extract this archive somewhere writable.',
  '2. Read AGENT.md or BUILD.md.',
  '3. Install the skills by copying each SKILL.md into a skills directory',
  '   using its archive path (for example `.opencode/skills/micro-powers/SKILL.md`).',
  '4. Run `node client/latchkey.mjs pair --clipboard` after the app shows a pairing link.',
  '5. Use `node client/latchkey.mjs ls /sdcard` without a key after pairing.',
  '',
  'The live human/agent guide is at the LatchKey loopback server:',
  '`http://127.0.0.1:<port>/` (first free from 39401, 39402, 39408, 39409, 39410), `/?format=md`, and `/?format=json`.',
  '',
].join('\n');
stage('README.md', readme);

for (const rel of staged.slice()) {
  const full = path.join(toolboxRoot, rel);
  fs.utimesSync(full, fixedTime, fixedTime);
}

const checksumLines = staged
  .slice()
  .sort()
  .map((rel) => sha256(fs.readFileSync(path.join(toolboxRoot, rel))) + '  ' + rel);
stage('SHA256SUMS', checksumLines.join('\n') + '\n');
fs.utimesSync(path.join(toolboxRoot, 'SHA256SUMS'), fixedTime, fixedTime);

const zipPath = path.join(buildDir, 'toolbox.zip');
const zipFiles = walk(toolboxRoot).map((rel) => 'latchkey-toolbox/' + rel);
execFileSync('zip', ['-X', '-q', zipPath, ...zipFiles], { cwd: stageRoot });
const zip = fs.readFileSync(zipPath);
const zipHash = sha256(zip);
const zipSize = zip.length;

const files = walk(toolboxRoot).sort().map((rel) => {
  const data = fs.readFileSync(path.join(toolboxRoot, rel));
  return {
    path: rel,
    size: data.length,
    sha256: sha256(data),
  };
});

const routes = [
  {
    method: 'GET',
    path: '/',
    description: 'Human HTML guide; use ?format=md or ?format=json for agents',
  },
  {
    method: 'GET',
    path: '/toolbox.zip',
    description: 'Single archive: client, AGENT.md, BUILD.md, micro-powers, GitHub toolkit, build pipeline, checksums',
  },
  {
    method: 'GET',
    path: '/health',
    description: 'Plaintext JSON status and discovery fields',
  },
  {
    method: 'POST',
    path: '/pair',
    description: 'Plaintext pairing token exchange',
  },
  {
    method: 'POST',
    path: '/rpc',
    description: 'Encrypted file and control operations',
  },
];

const docs = [
  { title: 'Agent guide', path: 'AGENT.md', description: 'Discovery, pairing, commands, transports, limits' },
  { title: 'Build guide', path: 'BUILD.md', description: 'Complete no-Gradle Android build, use, porting, verification' },
  { title: 'Toolbox README', path: 'README.md', description: 'Archive contents and quick start' },
  { title: 'GitHub toolkit', path: 'github-toolkit/README.md', description: 'Using GitHub as an agent: SSH keys, gh, MCP, guardrails skill' },
  { title: 'GitHub guardrails skill', path: 'github-toolkit/skill/github-guardrails/SKILL.md', description: 'Push gates, secrets, approvals, releases (bundled v2)' },
  { title: 'Reusable build pipeline', path: 'build-pipeline/README.md', description: 'Project-agnostic no-Gradle builder + fetch-tools guide' },
  { title: 'Micro-powers core', path: coreModule.installPath, description: coreDescription },
  ...modules.map((module) => ({
    title: module.name,
    path: module.installPath,
    description: module.description,
  })),
];

const info = {
  app: 'latchkey',
  version,
  versionCode: Number(versionCode),
  loopback: 'first free loopback port from 39401, 39402, 39408, 39409, 39410',
  website: '/',
  formats: {
    html: '/',
    markdown: '/?format=md',
    json: '/?format=json',
  },
  health: '/health',
  toolbox: {
    url: '/toolbox.zip',
    filename: 'toolbox.zip',
    root: 'latchkey-toolbox/',
    size: zipSize,
    sha256: zipHash,
  },
  endpoints: routes,
  docs,
  microPowers: microPowersManifest,
  files,
  note: 'Discovery metadata and public assets only; contains no token, key, credential, or user file.',
};

const infoJson = JSON.stringify(info, null, 2) + '\n';

function mdTable(rows, headers) {
  return [
    '| ' + headers.join(' | ') + ' |',
    '|' + headers.map(() => '---').join('|') + '|',
    ...rows.map((row) => '| ' + row.join(' | ') + ' |'),
  ].join('\n');
}

const infoMd = `# LatchKey ${version}+${versionCode}

Loopback: ${info.loopback}

LatchKey exposes a small discovery surface and one downloadable toolbox. It is
not a general web server and serves no user files.

## Routes

${mdTable(routes.map((r) => ['`' + r.method + '`', '`' + r.path + '`', r.description]), ['Method', 'Path', 'Purpose'])}

## Toolbox

Download \`/toolbox.zip\` (${sizeText(zipSize)}, SHA-256 \`${zipHash}\`).
It extracts to \`latchkey-toolbox/\`.

${mdTable(files.map((f) => ['`' + f.path + '`', sizeText(f.size), '`' + f.sha256.slice(0, 16) + '…`']), ['Path', 'Size', 'SHA-256'])} 

## Micro-powers

Core: \`${coreModule.installPath}\` (~${coreModule.tokens} tokens). No subagents.
Load one module only when its trigger applies.

${mdTable(modules.map((m) => ['`' + m.name + '`', '`' + m.installPath + '`', '~' + m.tokens, m.description]), ['Module', 'Path', 'Tokens', 'Use'])} 

## Quick start

1. Install LatchKey, grant All files access, and start the server.
2. Open \`/\` in a browser, or fetch \`/?format=md\` for this guide.
3. Download \`/toolbox.zip\` and extract it.
4. Pair with \`node client/latchkey.mjs pair --clipboard\`.
5. Run \`node client/latchkey.mjs ls /sdcard\`.

The clipboard is the only pairing-token channel. These routes expose no token,
key, credential, or file content.
`;

const moduleRows = modules.map((m) => `
      <tr>
        <td><code>${esc(m.name)}</code></td>
        <td>${esc(m.description)}</td>
        <td>${m.tokens}</td>
      </tr>`).join('');

const fileRows = files.map((f) => `
      <tr>
        <td><code>${esc(f.path)}</code></td>
        <td>${esc(sizeText(f.size))}</td>
        <td><code>${esc(f.sha256)}</code></td>
      </tr>`).join('');

const routeRows = routes.map((r) => `
      <tr>
        <td><code>${esc(r.method)}</code></td>
        <td><code>${esc(r.path)}</code></td>
        <td>${esc(r.description)}</td>
      </tr>`).join('');

const docRows = docs.map((d) => `
      <tr>
        <td><code>${esc(d.path)}</code></td>
        <td>${esc(d.title)}</td>
        <td>${esc(d.description)}</td>
      </tr>`).join('');

const html = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>LatchKey ${esc(version)}+${esc(versionCode)}</title>
<style>
  :root {
    color-scheme: light dark;
    --bg: #f4f1ea;
    --panel: #fffdf8;
    --text: #1e2926;
    --muted: #5d6b66;
    --line: #d8d2c4;
    --accent: #0d7a68;
    --accent-soft: #dcefe9;
    --warn: #8a5a00;
    --code: #eef3f1;
  }
  @media (prefers-color-scheme: dark) {
    :root {
      --bg: #111715;
      --panel: #18201d;
      --text: #e9f0ed;
      --muted: #9fb0a9;
      --line: #2d3a35;
      --accent: #62d3b8;
      --accent-soft: #17352d;
      --warn: #e0b45b;
      --code: #0e1412;
    }
  }
  * { box-sizing: border-box; }
  body {
    margin: 0;
    background: var(--bg);
    color: var(--text);
    font: 16px/1.55 ui-sans-serif, system-ui, -apple-system, Segoe UI, sans-serif;
  }
  main { max-width: 980px; margin: 0 auto; padding: 28px 20px 56px; }
  header {
    display: flex; flex-wrap: wrap; align-items: end; justify-content: space-between;
    gap: 14px; padding-bottom: 18px; border-bottom: 1px solid var(--line);
  }
  h1 { margin: 0; font-size: clamp(2rem, 5vw, 3.2rem); letter-spacing: -0.04em; }
  h2 { margin: 34px 0 12px; font-size: 1.2rem; letter-spacing: 0.01em; }
  h3 { margin: 24px 0 8px; font-size: 1rem; }
  p { margin: 10px 0; }
  a { color: var(--accent); }
  code, pre { font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; }
  code { background: var(--code); padding: 0.12em 0.3em; border-radius: 4px; font-size: 0.9em; }
  pre { background: var(--code); padding: 14px; overflow-x: auto; border-radius: 8px; border: 1px solid var(--line); }
  .tag {
    display: inline-block; background: var(--accent-soft); color: var(--accent);
    border: 1px solid color-mix(in srgb, var(--accent) 35%, transparent);
    border-radius: 999px; padding: 3px 10px; font-size: 0.82rem; font-weight: 650;
  }
  .lead { color: var(--muted); max-width: 62ch; }
  .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: 14px; }
  .card {
    background: var(--panel); border: 1px solid var(--line); border-radius: 12px;
    padding: 16px 18px;
  }
  .card h3 { margin-top: 0; }
  .actions { display: flex; flex-wrap: wrap; gap: 10px; margin: 16px 0 4px; }
  .button {
    display: inline-block; text-decoration: none; font-weight: 700; padding: 10px 14px;
    background: var(--accent); color: #06110e; border-radius: 8px;
  }
  .button.secondary { background: transparent; color: var(--accent); border: 1px solid var(--accent); }
  table { width: 100%; border-collapse: collapse; font-size: 0.92rem; }
  th, td { text-align: left; vertical-align: top; padding: 9px 8px; border-bottom: 1px solid var(--line); }
  th { color: var(--muted); font-size: 0.78rem; text-transform: uppercase; letter-spacing: 0.06em; }
  td code { overflow-wrap: anywhere; }
  footer { margin-top: 42px; color: var(--muted); font-size: 0.85rem; border-top: 1px solid var(--line); padding-top: 16px; }
  @media (max-width: 620px) { th, td { padding: 8px 5px; } }
</style>
</head>
<body>
<main>
  <header>
    <div>
      <div class="tag">LatchKey ${esc(version)}+${esc(versionCode)}</div>
      <h1>A keyed door to this device.</h1>
      <p class="lead">Loopback discovery, a no-Gradle build guide, and a compact
      single-agent toolkit. No cloud service, no subagents, no secrets in these pages.</p>
    </div>
    <div>
      <a class="button" href="/toolbox.zip">Download toolbox</a>
      <a class="button secondary" href="/?format=md">Agent Markdown</a>
      <a class="button secondary" href="/?format=json">JSON</a>
    </div>
  </header>

  <h2>Quick start</h2>
  <div class="grid">
    <div class="card"><h3>1. Install</h3><p>Open the APK from
      <code>/sdcard/Download/Latchkey/releases/</code>, then grant All files access.</p></div>
    <div class="card"><h3>2. Start</h3><p>Tap <strong>Start server</strong>. LatchKey listens on
      <code>127.0.0.1:39401/39402/39408/39409/39410</code>.</p></div>
    <div class="card"><h3>3. Pair</h3><p>Tap <strong>Pair assistant</strong> to copy a
      two-minute, single-use link, then run <code>node client/latchkey.mjs pair --clipboard</code>.</p></div>
    <div class="card"><h3>4. Use</h3><p>Run <code>node client/latchkey.mjs ls /sdcard</code>. No key is
      needed after pairing.</p></div>
  </div>

  <h2>Routes</h2>
  <p>Five routes. The root route returns HTML by default; append
  <code>?format=md</code> or <code>?format=json</code> for the agent formats.</p>
  <table>
    <thead><tr><th>Method</th><th>Path</th><th>Purpose</th></tr></thead>
    <tbody>${routeRows}
    </tbody>
  </table>

  <h2>Toolbox</h2>
  <p><a href="/toolbox.zip"><strong>toolbox.zip</strong></a> is the single download:
  ${esc(sizeText(zipSize))}, SHA-256 <code>${esc(zipHash)}</code>. It extracts to
  <code>latchkey-toolbox/</code> and contains the client, guides, micro-powers,
  and checksums.</p>
  <table>
    <thead><tr><th>Path</th><th>Size</th><th>SHA-256</th></tr></thead>
    <tbody>${fileRows}
    </tbody>
  </table>

  <h2>Micro-powers</h2>
  <p>Core: <code>${esc(coreModule.installPath)}</code> (~${coreModule.tokens} tokens).
  Load one module only when its trigger applies. No subagents.</p>
  <table>
    <thead><tr><th>Module</th><th>Use</th><th>Tokens</th></tr></thead>
    <tbody>${moduleRows}
    </tbody>
  </table>

  <h2>Documentation</h2>
  <table>
    <thead><tr><th>Path</th><th>Document</th><th>Purpose</th></tr></thead>
    <tbody>${docRows}
    </tbody>
  </table>

  <h2>Safety</h2>
  <p>These pages are static, loopback-only, and unauthenticated. They expose no
  key, token, credential, log, or user file. Pairing still happens only through
  the clipboard link generated by the app. LAN and Bluetooth file operations
  remain encrypted RPC, not this website.</p>

  <footer>
    LatchKey ${esc(version)}+${esc(versionCode)} · <a href="/health">live health</a> ·
    <a href="/?format=md">Markdown</a> ·
    <a href="/?format=json">JSON manifest</a>
  </footer>
</main>
</body>
</html>
`;

fs.mkdirSync(siteDir, { recursive: true });
write(path.join(siteDir, 'index.html'), html);
write(path.join(siteDir, 'info.md'), infoMd);
write(path.join(siteDir, 'info.json'), infoJson);
write(path.join(siteDir, 'toolbox.zip'), zip);
fs.mkdirSync(path.join(siteDir, 'docs'), { recursive: true });
write(path.join(siteDir, 'docs', 'release-public-key.pem'),
  read(path.join(root, 'docs', 'release-public-key.pem')));

console.log('discovery: site + toolbox.zip (' + zipSize + ' bytes, ' + zipHash + ')');
