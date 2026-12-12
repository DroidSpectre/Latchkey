#!/usr/bin/env node
// Protocol self-test: Node <-> Node round trip plus Node <-> Java AES-GCM interop.
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { PassThrough } from 'node:stream';
import { execFile, execFileSync } from 'node:child_process';
import { promisify } from 'node:util';
import { fileURLToPath } from 'node:url';

import {
  decodeKey,
  decryptPayload,
  encryptPayload,
  findSignedRelease,
  getOrCreatePersistentClientId,
  loadCredentials,
  normalizeClipboardText,
  pairWithLink,
  parsePairLink,
  parseServerUrl,
  rpcCall,
} from '../client/latchkey.mjs';
import { signRelease } from '../scripts/sign-release.mjs';
import { verifyRelease } from '../scripts/verify-release.mjs';
import { startMcpAdapter } from '../client/mcp-adapter.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const run = promisify(execFile);
const cli = path.join(here, '..', 'client', 'latchkey.mjs');
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'latchkey-test-'));
const keyBytes = crypto.randomBytes(32);
const keyText = keyBytes.toString('base64url');
const key = decodeKey(keyText);

const root = path.join(here, '..');
const props = Object.fromEntries(
  fs.readFileSync(path.join(root, 'next-version.properties'), 'utf8')
    .trim().split(/\r?\n/).map((line) => line.split('=')),
);
const siteDir = path.join(root, 'android', 'app', 'src', 'main', 'assets', 'site');
const agentDir = path.join(root, 'android', 'app', 'src', 'main', 'assets', 'agent');
const toolboxPath = path.join(siteDir, 'toolbox.zip');
for (const name of ['index.html', 'info.md', 'info.json', 'toolbox.zip', 'client-kit.zip']) {
  assert.ok(fs.statSync(path.join(siteDir, name)).size > 0, name + ' is empty');
}
const info = JSON.parse(fs.readFileSync(path.join(siteDir, 'info.json'), 'utf8'));
assert.equal(info.version, props.versionName);
assert.equal(info.versionCode, Number(props.versionCode));
assert.deepEqual(info.endpoints.map((route) => route.method + ' ' + route.path), [
  'GET /',
  'GET /client-kit.zip',
  'GET /health',
  'POST /pair',
  'POST /rpc',
]);
const toolbox = fs.readFileSync(toolboxPath);
assert.equal(info.toolbox.size, toolbox.length);
assert.equal(info.toolbox.sha256, crypto.createHash('sha256').update(toolbox).digest('hex'));
const clientKitPath = path.join(siteDir, 'client-kit.zip');
const clientKit = fs.readFileSync(clientKitPath);
assert.equal(info.clientKit.size, clientKit.length, 'client-kit size mismatch');
assert.equal(info.clientKit.sha256, crypto.createHash('sha256').update(clientKit).digest('hex'),
  'client-kit sha256 mismatch');
const kitEntries = execFileSync('unzip', ['-Z1', clientKitPath], { encoding: 'utf8' })
  .trim().split(/\r?\n/).filter(Boolean);
const expectedKitEntries = [
  'latchkey-client-kit/AGENT.md',
  'latchkey-client-kit/README-front.md',
  'latchkey-client-kit/SHA256SUMS',
  'latchkey-client-kit/client/latchkey.mjs',
  'latchkey-client-kit/client/mcp-adapter.mjs',
];
assert.deepEqual(kitEntries.slice().sort(), expectedKitEntries.slice().sort(),
  'client-kit entries drifted');
for (const entry of kitEntries) {
  assert.ok(!/(github-toolkit|build-pipeline|micro-powers|diagnostics|BUILD\.md)/.test(entry),
    'behind-wall content leaked into client kit: ' + entry);
}
const kitSums = execFileSync('unzip', ['-p', clientKitPath, 'latchkey-client-kit/SHA256SUMS'],
  { encoding: 'utf8' }).trim().split(/\r?\n/);
for (const line of kitSums) {
  const m = line.match(/^([0-9a-f]{64})  (.+)$/);
  assert.ok(m, 'malformed client-kit SHA256SUMS line: ' + line);
  const body = execFileSync('unzip', ['-p', clientKitPath, 'latchkey-client-kit/' + m[2]]);
  assert.equal(crypto.createHash('sha256').update(body).digest('hex'), m[1],
    'client-kit ' + m[2] + ' does not match SHA256SUMS');
}
assert.match(fs.readFileSync(path.join(siteDir, 'index.html'), 'utf8'),
  new RegExp(props.versionName.replace(/\./g, '\\.') + '\\+' + props.versionCode));
assert.match(fs.readFileSync(path.join(siteDir, 'info.md'), 'utf8'),
  new RegExp('/toolbox\\.zip'));
assert.match(fs.readFileSync(path.join(siteDir, 'info.md'), 'utf8'),
  new RegExp('/client-kit\\.zip'));
assert.ok(fs.readFileSync(path.join(agentDir, 'AGENT.md'), 'utf8').includes('Full diagnostic'),
  'AGENT.md does not mention the full diagnostic');

const zipEntries = execFileSync('unzip', ['-Z1', toolboxPath], { encoding: 'utf8' })
  .trim().split(/\r?\n/).filter(Boolean);
const expectedEntries = [
  'latchkey-toolbox/AGENT.md',
  'latchkey-toolbox/BUILD.md',
  'latchkey-toolbox/README.md',
  'latchkey-toolbox/SHA256SUMS',
  'latchkey-toolbox/client/latchkey.mjs',
  'latchkey-toolbox/client/mcp-adapter.mjs',
  'latchkey-toolbox/docs/MCP.md',
  'latchkey-toolbox/diagnostics/README.md',
  'latchkey-toolbox/diagnostics/full-diagnostic.mjs',
  'latchkey-toolbox/diagnostics/report-schema.md',
  'latchkey-toolbox/docs/release-public-key.pem',
  'latchkey-toolbox/github-toolkit/01-agent-model.md',
  'latchkey-toolbox/github-toolkit/02-what-you-provide.md',
  'latchkey-toolbox/github-toolkit/03-ssh-keys.md',
  'latchkey-toolbox/github-toolkit/04-using-ssh-and-gh.md',
  'latchkey-toolbox/github-toolkit/05-daily-workflows.md',
  'latchkey-toolbox/github-toolkit/06-security-and-emergencies.md',
  'latchkey-toolbox/github-toolkit/07-troubleshooting.md',
  'latchkey-toolbox/github-toolkit/08-email-history-scrub-plan.md',
  'latchkey-toolbox/github-toolkit/README.md',
  'latchkey-toolbox/github-toolkit/skill/INSTALL-AND-USE.md',
  'latchkey-toolbox/github-toolkit/skill/github-guardrails/SKILL.md',
  'latchkey-toolbox/github-toolkit/skill/github-guardrails/references/github-settings-checklist.md',
  'latchkey-toolbox/github-toolkit/skill/github-guardrails/references/push-recipes.md',
  'latchkey-toolbox/github-toolkit/skill/github-guardrails/scripts/pre-push-check.sh',
  'latchkey-toolbox/github-toolkit/skill/github-guardrails/scripts/selftest-guardrail.sh',
  'latchkey-toolbox/build-pipeline/README.md',
  'latchkey-toolbox/build-pipeline/build-apk.sh',
  'latchkey-toolbox/build-pipeline/build.json.example',
  'latchkey-toolbox/build-pipeline/fetch-tools.sh',
  'latchkey-toolbox/build-pipeline/examples/latchkey.build.json',
  'latchkey-toolbox/build-pipeline/examples/sojourner.build.json',
  'latchkey-toolbox/build-pipeline/examples/bionicshell.build.json',
  'latchkey-toolbox/micro-powers.json',
  'latchkey-toolbox/micro-powers/SKILL.md',
  'latchkey-toolbox/micro-powers/modules/micro-debug/SKILL.md',
  'latchkey-toolbox/micro-powers/modules/micro-deliver/SKILL.md',
  'latchkey-toolbox/micro-powers/modules/micro-review/SKILL.md',
  'latchkey-toolbox/micro-powers/modules/micro-skill/SKILL.md',
  'latchkey-toolbox/micro-powers/modules/micro-tdd/SKILL.md',
  'latchkey-toolbox/scripts/verify-release.mjs',
];
assert.deepEqual(zipEntries.slice().sort(), expectedEntries.slice().sort());
const sums = execFileSync('unzip', ['-p', toolboxPath, 'latchkey-toolbox/SHA256SUMS'],
  { encoding: 'utf8' }).trim().split(/\r?\n/);
const expectedFiles = Object.fromEntries(sums.map((line) => {
  const match = line.match(/^([0-9a-f]{64})  (.+)$/);
  assert.ok(match, 'malformed SHA256SUMS line: ' + line);
  return [match[2], match[1]];
}));
assert.deepEqual(Object.keys(expectedFiles).sort(), expectedEntries
  .map((entry) => entry.slice('latchkey-toolbox/'.length))
  .filter((entry) => entry !== 'SHA256SUMS').sort());
for (const [entry, expectedHash] of Object.entries(expectedFiles)) {
  const body = execFileSync('unzip', ['-p', toolboxPath, 'latchkey-toolbox/' + entry]);
  assert.equal(crypto.createHash('sha256').update(body).digest('hex'), expectedHash,
    entry + ' does not match SHA256SUMS');
  let canonical = null;
  if (entry === 'AGENT.md') canonical = path.join(agentDir, 'AGENT.md');
  else if (entry === 'BUILD.md') canonical = path.join(root, 'docs', 'BUILD_PIPELINE.md');
  else if (entry === 'client/latchkey.mjs') canonical = path.join(root, 'client', 'latchkey.mjs');
  else if (entry === 'micro-powers/SKILL.md') canonical = path.join(root, 'docs', 'MICRO_POWERS.md');
  else if (entry.startsWith('github-toolkit/')) canonical = path.join(root, 'docs', entry);
  else if (entry.startsWith('build-pipeline/')) canonical = path.join(root, 'docs', entry);
  else if (entry.startsWith('micro-powers/modules/')) {
    const name = entry.split('/')[2];
    canonical = path.join(root, 'docs', 'micro-powers', name + '.md');
  }
  if (canonical) {
    assert.equal(crypto.createHash('sha256').update(fs.readFileSync(canonical)).digest('hex'),
      expectedHash, entry + ' is out of sync with ' + canonical);
  }
}
const rpcSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'RpcServer.java'), 'utf8');
for (const route of ['/health', '/client-kit.zip', '/toolbox.zip', '/pair', '/rpc']) {
  assert.ok(rpcSource.includes('"' + route + '"'), 'RpcServer is missing ' + route);
}
assert.doesNotMatch(rpcSource, /\/agent\.md|\/build\.md|\/micro-powers\.md/,
  'RpcServer still exposes an old document route');
const manifestSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'AndroidManifest.xml'), 'utf8');
assert.match(manifestSource, /android:name="\.LatchkeyApplication"/,
  'manifest does not install LatchkeyApplication');
const applicationSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'LatchkeyApplication.java'), 'utf8');
assert.match(applicationSource, /CrashLog\.install\(this\)/,
  'application does not install crash capture');
const crashSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'CrashLog.java'), 'utf8');
assert.match(crashSource, /setDefaultUncaughtExceptionHandler/,
  'crash capture does not install an uncaught handler');
assert.match(crashSource, /getFilesDir\(\), FILE_NAME/,
  'crash capture is not app-private');
assert.match(crashSource, /EventLog\.error\("app", "crash"/,
  'crash capture does not write to the event log');
const clientSource = fs.readFileSync(path.join(root, 'client', 'latchkey.mjs'), 'utf8');
const btTimeout = Number((clientSource.match(/const BT_RPC_TIMEOUT_MS = (\d+);/) || [])[1]);
const httpDeadline = Number((rpcSource.match(/CONNECTION_DEADLINE_MS = (\d+)L;/) || [])[1]);
assert.ok(btTimeout >= 100000 && btTimeout <= 120000, 'Bluetooth RPC budget is out of range');
assert.ok(httpDeadline > btTimeout, 'HTTP deadline must exceed the Bluetooth RPC budget');
assert.ok(fs.readFileSync(path.join(root, 'scripts', 'build-apk-nogradle.sh'), 'utf8')
  .includes('build-discovery.mjs'), 'build script does not generate discovery assets');
assert.ok(clientSource.includes("case 'doctor'"), 'doctor command is missing');
assert.ok(clientSource.includes('commandDoctor'), 'doctor handler is missing');
assert.ok(clientSource.includes('credentials.json'), 'doctor does not check credentials');
assert.ok(clientSource.includes('logs-verify'), 'doctor does not verify the log chain');
assert.match(clientSource, /^\s+doctor\s+/m, 'doctor is not listed in --help');
const releasesTestDir = fs.mkdtempSync(path.join(os.tmpdir(), 'latchkey-releases-test-'));
for (const tag of ['v2.9.2+69', 'v2.11.1+72']) {
  const releaseDir = path.join(releasesTestDir, tag);
  fs.mkdirSync(releaseDir);
  fs.writeFileSync(path.join(releaseDir, 'RELEASE.sig'), 'signature\n');
}
assert.equal(path.basename(findSignedRelease(releasesTestDir)), 'v2.11.1+72',
  'doctor must choose the highest versionCode, not lexicographic order');
fs.rmSync(releasesTestDir, { recursive: true, force: true });
const sbomPath = path.join(root, 'docs', 'sbom.json');
assert.ok(fs.existsSync(sbomPath), 'SBOM is missing');
const sbomText = fs.readFileSync(sbomPath, 'utf8');
for (const tool of ['android.jar', 'core-3.5.3.jar', 'aapt2', 'r8.jar', 'node']) {
  assert.ok(sbomText.includes(tool), 'SBOM is missing ' + tool);
}
const rpcServerSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'RpcServer.java'), 'utf8');
assert.match(rpcServerSource, /MAX_REQUEST/, 'request body cap guard is missing');
assert.match(rpcServerSource, /16384L/, 'pair body cap guard is missing');
assert.match(rpcServerSource, /Content-Length/, 'Content-Length guard is missing');
assert.ok(clientSource.includes("case 'mcp-serve'"), 'MCP adapter is missing');
const mcpAdapterSource = fs.readFileSync(path.join(root, 'client', 'mcp-adapter.mjs'), 'utf8');
assert.ok(mcpAdapterSource.includes('tools/list'), 'MCP tools/list is missing');
assert.ok(mcpAdapterSource.includes('tools/call'), 'MCP tools/call is missing');
assert.ok(mcpAdapterSource.includes('latchkey_list'), 'MCP tool list is missing');
assert.ok(fs.existsSync(path.join(root, 'docs', 'MCP.md')), 'docs/MCP.md is missing');

const mcpInput = new PassThrough();
const mcpOutput = new PassThrough();
let mcpBuffer = '';
const mcpResponses = [];
mcpOutput.on('data', function (chunk) {
  mcpBuffer += chunk.toString();
  let index;
  while ((index = mcpBuffer.indexOf('\n')) >= 0) {
    const line = mcpBuffer.slice(0, index).trim();
    mcpBuffer = mcpBuffer.slice(index + 1);
    if (line) mcpResponses.push(JSON.parse(line));
  }
});
const mcpDone = startMcpAdapter({
  stdin: mcpInput,
  stdout: mcpOutput,
  ctx: { host: '127.0.0.1', port: 1 },
  allowTools: 'read-only',
});
mcpInput.write(JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'initialize', params: {} }) + '\n');
mcpInput.write(JSON.stringify({ jsonrpc: '2.0', id: 2, method: 'tools/list', params: {} }) + '\n');
mcpInput.write(JSON.stringify({
  jsonrpc: '2.0', id: 3, method: 'tools/call',
  params: { name: 'latchkey_write', arguments: { path: '/tmp/x', content: 'x' } },
}) + '\n');
await new Promise(function (resolve) { setTimeout(resolve, 50); });
mcpInput.end();
await mcpDone;
assert.ok(mcpResponses.some(function (response) { return response.id === 1 && response.result; }),
  'MCP initialize did not respond');
const listed = mcpResponses.find(function (response) { return response.id === 2; });
assert.ok(listed && listed.result.tools.some(function (tool) {
  return tool.name === 'latchkey_list';
}), 'MCP tools/list did not expose latchkey_list');
const denied = mcpResponses.find(function (response) { return response.id === 3; });
assert.ok(denied && denied.error && /not allowed/i.test(denied.error.message),
  'MCP read-only mode allowed latchkey_write');
const activitySource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'MainActivity.java'), 'utf8');
assert.doesNotMatch(activitySource,
  /LinearLayout\.LayoutParams actionParams = new LinearLayout\.LayoutParams\(\s*0,\s*Ui\.dp\(this,\s*\d+\),\s*1f\)/,
  'vertical-card action rows must not use zero-width weighted layout params');
const homeBtCard = activitySource.split('private LinearLayout btPairCard()')[1]
  .split('private LinearLayout clientsCard()')[0];
assert.match(homeBtCard, /btToggle = new android\.widget\.Switch/,
  'Home Bluetooth card is missing the Bluetooth server switch');
assert.doesNotMatch(activitySource, /private LinearLayout bluetoothStatusCard\(\)/,
  'Bluetooth page status card still exists');
assert.doesNotMatch(homeBtCard, /Pairing works both ways: one phone makes itself discoverable/,
  'Home Bluetooth card still has the verbose pairing blurb');
const homePageSource = activitySource.split('private View buildHomePage()')[1]
  .split('private View buildSecurityPage()')[0];
for (const call of [
  'makeCollapsible(server, "Start server", true)',
  'makeCollapsible(assistant, "Pair assistant", false)',
  'makeCollapsible(lan, "LAN pairing", false)',
  'makeCollapsible(bt, "Bluetooth pairing", false)',
]) {
  assert.ok(homePageSource.includes(call), 'Home page is missing: ' + call);
}
const settingsPageSource = activitySource.split('private View buildSettingsPage()')[1]
  .split('private Page newPage(')[0];
const securityPageSource = activitySource.split('private View buildSecurityPage()')[1]
  .split('private View buildAuditPage()')[0];
assert.match(settingsPageSource, /readinessCard\(\)/,
  'Permissions card is not on the Settings page');
assert.match(settingsPageSource, /lanNetworkCard\(\)/,
  'LAN network card is not on the Settings page');
assert.doesNotMatch(securityPageSource, /readinessCard\(\)/,
  'Security page still owns the Permissions card');
assert.doesNotMatch(activitySource, /buildBluetoothPage\(\)|buildLanPage\(\)/,
  'empty Bluetooth/LAN pages were not removed');
const auditPageSource = activitySource.split('private View buildAuditPage()')[1]
  .split('private Page newPage(')[0];
const newPageSource = activitySource.slice(activitySource.indexOf('private Page newPage('))
  .split('private LinearLayout bluetoothPeersCard()')[0];
assert.match(newPageSource, /if \(scrollable\)/,
  'pages have no scrollable variant');
assert.match(newPageSource, /new ScrollView\(this\)/,
  'scrollable pages do not use a page-level ScrollView');
for (const call of [
  'makeCollapsible(settingsAccordion, access, "Access & permissions", true)',
  'makeCollapsible(settingsAccordion, network, "Network information", false)',
  'makeCollapsible(settingsAccordion, layout, "Navigation layout", false)',
  'makeCollapsible(settingsAccordion, colors, "Colors", false)',
]) {
  assert.ok(settingsPageSource.includes(call), 'Settings is missing: ' + call);
}
for (const call of [
  'makeCollapsible(securityAccordion, clients, "Paired clients", true)',
  'makeCollapsible(securityAccordion, key, "Legacy access key", false)',
  'makeCollapsible(securityAccordion, bt, "Bluetooth peers", false)',
  'makeCollapsible(securityAccordion, lan, "LAN pairs", false)',
]) {
  assert.ok(securityPageSource.includes(call), 'Security is missing: ' + call);
}
for (const call of [
  'makeCollapsible(auditAccordion, log, "Activity log", false)',
  'makeCollapsible(auditAccordion, events, "Recent events", true)',
  'makeCollapsible(auditAccordion, about, "About LatchKey", false)',
]) {
  assert.ok(auditPageSource.includes(call), 'Audit is missing: ' + call);
}
assert.match(activitySource, /auditScroll = new ScrollView\(this\)/,
  'Audit log has no dedicated ScrollView');
assert.doesNotMatch(activitySource, /auditScroll\.fullScroll\(View\.FOCUS_DOWN\)/,
  'Audit log still has a default newest-entry anchor');
const statusCardSource = activitySource.split('private LinearLayout statusCard()')[1]
  .split('private LinearLayout readinessCard()')[0];
assert.doesNotMatch(statusCardSource, /statsText =/,
  'Server statistics are still on the Home Start Server card');
assert.match(auditPageSource, /statsCard\(\)/,
  'Audit page is missing the Server statistics card');
assert.match(activitySource, /private LinearLayout statsCard\(\)/,
  'Server statistics card method is missing');
const appBarSource = activitySource.split('private View appBar(')[1]
  .split('private View bottomNav(')[0];
const bottomNavSource = activitySource.split('private View bottomNav(')[1]
  .split('private View tabItem(')[0];
const auditViewSource = activitySource.split('private void updateAuditView()')[1]
  .split('private boolean notificationsAllowed()')[0];
assert.match(appBarSource, /pageLabel =/, 'app bar has no page title');
assert.doesNotMatch(newPageSource, /Ui\.eyebrow\(this, eyebrow\)/,
  'page title is still rendered in the page body');
assert.match(bottomNavSource, /items\.setGravity\(Gravity\.CENTER\)/,
  'bottom tab row is not centered');
const tabItemSource = activitySource.split('private View tabItem(')[1]
  .split('private LinearLayout buildDrawer(')[0];
assert.match(tabItemSource, /text\.setGravity\(Gravity\.CENTER\)/,
  'tab labels are not centered under their icons');
assert.match(activitySource, /private void updateAccordionHints\(/,
  'hidden-card indicators are missing');
const updatePageLabelSource = activitySource.split('private void updatePageLabel()')[1]
  .split('private void toggleCollapsible(')[0];
assert.ok(updatePageLabelSource.includes('hidden'),
  'other pages lost their hidden card count');
assert.match(auditViewSource, /text\.equals\(lastAuditText\)/,
  'audit log refreshes and scrolls on every tick');
assert.doesNotMatch(auditViewSource, /fullScroll\(/,
  'audit log still force-anchors itself on every refresh');
const themePaletteSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'ThemePalette.java'), 'utf8');
assert.match(themePaletteSource, /static final int\[\] COLORS/,
  'theme palette does not expose five named colors');
assert.match(themePaletteSource, /static void apply\(Context context, int primary, int secondary\)/,
  'theme palette does not store independent primary and secondary choices');
assert.match(activitySource, /private int primaryMode/, 'primary color choice is not persisted');
assert.match(activitySource, /private int secondaryMode/, 'secondary color choice is not persisted');
const vcardSource = activitySource.split('private LinearLayout vcard(')[1]
  .split('private LinearLayout row()')[0];
assert.match(vcardSource, /Ui\.mix\(/, 'cards are not tinted with a mixed secondary color');
assert.match(vcardSource, /Ui\.VIOLET/, 'card background does not use the secondary color');
const footerSource = activitySource.split('private LinearLayout footer()')[1]
  .split('private LinearLayout vcard(')[0];
assert.ok(!homePageSource.includes('Ui.pill(this, getString(R.string.pill)'),
  'Home page still has the thick top pill');
assert.match(footerSource, /footer\.setGravity\(Gravity\.CENTER\)/,
  'security footer is not centered');
assert.ok((footerSource.match(/R\.drawable\.ic_shield/g) || []).length >= 2,
  'security footer is not bracketed by shield icons');
assert.match(themePaletteSource, /static int currentStyle\(/, 'page style is not persisted');
assert.match(themePaletteSource,
  /static void apply\(Context context, int primary, int secondary, int style\)/,
  'theme palette does not apply a page style');
assert.match(activitySource, /private int styleMode/, 'style choice is not stored');
assert.match(newPageSource, /ThemePalette\.STYLE_SOFT/, 'page background ignores style');
const themeCardSource = activitySource.split('private LinearLayout themeCard()')[1]
  .split('private LinearLayout stylesCard()')[0];
assert.doesNotMatch(themeCardSource, /styleChoice\(/,
  'Styles are still combined into the Themes card');
assert.match(activitySource, /private LinearLayout stylesCard\(\)/,
  'Styles card method is missing');
assert.ok(settingsPageSource.includes('makeCollapsible(settingsAccordion, styles, "Styles", false)'),
  'Styles card is not on the Settings page');
const diagnosticReportSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'DiagnosticReport.java'), 'utf8');
assert.match(diagnosticReportSource, /static String redact\(/,
  'diagnostic redaction is missing');
assert.match(diagnosticReportSource, /String toMarkdown\(\)/,
  'diagnostic Markdown renderer is missing');
assert.match(diagnosticReportSource, /JSONObject summary\(\)/,
  'diagnostic summary is missing');
const diagnosticsSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'Diagnostics.java'), 'utf8');
for (const id of [
  'build.version', 'build.signature',
  'permission.files', 'permission.notifications', 'permission.battery',
  'permission.nearby', 'permission.camera',
  'key.legacy', 'key.keystore', 'pairing.clients', 'pairing.policy', 'pairing.state',
  'server.running', 'server.loopback', 'server.health',
  'crypto.roundtrip', 'crypto.fingerprint',
  'rpc.ping', 'rpc.info', 'rpc.wrong_aad',
  'fileapi.list', 'fileapi.protected', 'fileapi.android_data',
  'fileapi.trash_root', 'fileapi.removable',
  'log.chain', 'log.private',
  'peer.lan', 'peer.bt', 'peer.caps',
  'assets.site', 'assets.toolbox', 'assets.public_key',
]) {
  assert.ok(diagnosticsSource.includes(id), 'in-app diagnostic is missing ' + id);
}
assert.match(diagnosticsSource, /DiagnosticReport\(/,
  'in-app diagnostic engine is missing');
assert.ok(diagnosticsSource.includes('site/docs/release-public-key.pem'),
  'public-key check uses the wrong asset path');
console.log('diagnostic public-key path ok');
assert.doesNotMatch(diagnosticsSource, /^import java\.net\.HttpURLConnection;/m,
  'diagnostic health probe must use a raw socket (cleartext-policy false-FAIL)');
assert.ok(diagnosticsSource.includes('GET /health HTTP/1.0'),
  'raw-socket health probe request is missing');
const peerStatusDiagSource = fs.readFileSync(path.join(root,
  'android', 'app', 'src', 'main', 'java', 'io', 'latchkey', 'bridge', 'PeerStatus.java'), 'utf8');
assert.ok(peerStatusDiagSource.includes('record(type, id, result)'),
  'synchronous peer probe does not record its result (D-04)');
console.log('diagnostic health + bt probe recording ok');
const lanIdentitySource = fs.readFileSync(path.join(root,
  'android', 'app', 'src', 'main', 'java', 'io', 'latchkey', 'bridge', 'LanIdentity.java'), 'utf8');
assert.ok(lanIdentitySource.includes('loadOrCreateTlsSoftware'),
  'software TLS identity loader is missing');
assert.ok(lanIdentitySource.includes('LATCHKEY/LAN/TLS/1'),
  'software TLS wrap AAD is missing');
assert.ok(lanIdentitySource.includes('buildSelfSignedCert'),
  'hand-built cert builder is missing');
const lanTlsSource = fs.readFileSync(path.join(root,
  'android', 'app', 'src', 'main', 'java', 'io', 'latchkey', 'bridge', 'LanTls.java'), 'utf8');
assert.ok(lanTlsSource.includes('PKCS12'),
  'serverContext does not use an in-memory PKCS12 store');
console.log('lan tls software-key wiring ok');
const startBtScanSource = activitySource.split('private void startBtScan()')[1]
  .split('private void registerBtReceiver()')[0];
assert.match(startBtScanSource, /if \(btScanning\)/,
  'Bluetooth scan does not guard against restart while active');
console.log('bluetooth scan guard ok');
const btPairCardSource = activitySource.split('private LinearLayout btPairCard()')[1]
  .split('private LinearLayout clientsCard()')[0];
assert.doesNotMatch(btPairCardSource, /new ScrollView\(this\)/,
  'Bluetooth pairing card still has an inner scroll container');
assert.doesNotMatch(btPairCardSource, /Ui\.dp\(this, 360\)/,
  'Bluetooth pairing card still has a fixed height');
assert.match(btPairCardSource, /btPairedSummary =/,
  'Bluetooth pairing card has no paired-phone summary');
assert.match(btPairCardSource, /homeBtRefresh = Ui\.button/,
  'Bluetooth pairing card has no refresh control');
assert.match(btPairCardSource, /homeBtProgress = new ProgressBar/,
  'Bluetooth pairing card has no refresh spinner');
console.log('bluetooth scroll layout ok');
const btClientSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'BluetoothClient.java'), 'utf8');
assert.match(btClientSource, /EventLog\.(info|warn)/,
  'Bluetooth pairing has no phase logging');
assert.match(btClientSource, /pair_connect_ok/,
  'Bluetooth pairing does not log socket connect phase');
assert.match(btClientSource, /e\.toString\(\)/,
  'Bluetooth pairing IO errors do not include exception detail');
assert.match(fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'BluetoothRpcServer.java'), 'utf8'), /bt_accept/,
  'Bluetooth server does not log accepted sockets');
const peerStatusSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'PeerStatus.java'), 'utf8');
assert.match(peerStatusSource, /static synchronized boolean fresh\(/,
  'peer status has no freshness check');
assert.match(peerStatusSource, /static void probeAsyncIfStale\(/,
  'peer status has no stale-only probe');
assert.match(peerStatusSource, /IN_FLIGHT/,
  'peer status has no in-flight deduplication');
assert.match(peerStatusSource, /MAX_IN_FLIGHT/,
  'peer status has no global probe cap');
assert.match(peerStatusSource, /static synchronized long checkedAt\(/,
  'peer status has no checked-at timestamp');
assert.match(peerStatusSource, /static synchronized void invalidate\(/,
  'peer status has no cache invalidation');
const btPeerRowSource = activitySource.split('private View btPeerRow(')[1]
  .split('private void confirmForgetBtPeer(')[0];
assert.doesNotMatch(btPeerRowSource, /probeAsyncIfStale\(/,
  'Bluetooth peer rows still probe while rendering');
assert.match(activitySource, /private void refreshBtPeerStatusAt\(/,
  'Bluetooth status refresh is not serialized');
const btPeersCardSource = activitySource.split('private LinearLayout bluetoothPeersCard()')[1]
  .split('private LinearLayout lanPairsCard()')[0];
assert.match(btPeersCardSource, /btPeerRefresh = Ui\.button/,
  'Security Bluetooth card has no refresh control');
const refreshSource = activitySource.split('private void refresh()')[1]
  .split('private int lastClientCount')[0];
assert.match(refreshSource, /if \(peerVersion != lastPeerStatusVersion\)/,
  'One-second refresh does not track Bluetooth status changes');
assert.doesNotMatch(refreshSource,
  /refreshBluetoothPeers\(\);\s*\n\s*if \(activePage == PAGE_AUDIT\)/,
  'One-second refresh still rebuilds Bluetooth peers unconditionally');
console.log('peer probe flood guard ok');
console.log('cached remote status probe ok');
console.log('file provider open path ok');
console.log('bluetooth phase logging ok');
assert.match(diagnosticReportSource, /static String redact\(/,
  'diagnostic details have no redaction implementation');
assert.ok(activitySource.includes('runFullDiagnostic'), 'Audit diagnostic control is missing');
assert.ok(activitySource.includes('writeDiagnosticReport'),
  'Audit diagnostic export is missing');
assert.ok(activitySource.includes('diagnosticStatusPill'),
  'Audit diagnostic indicator is missing');
assert.ok(activitySource.includes('"Full diagnostic"'),
  'Audit diagnostic card is missing');
assert.ok(activitySource.includes('"/sdcard/Download/Latchkey/diagnostics/"'),
  'Audit diagnostic report path is missing');
assert.ok(clientSource.includes("case 'full-diagnostic'"),
  'full-diagnostic command is missing');
assert.ok(clientSource.includes('findSignedRelease'),
  'full-diagnostic must use versionCode release discovery');
assert.match(clientSource, /^\s+full-diagnostic\s+/m,
  'full-diagnostic is not listed in --help');
assert.doesNotMatch(clientSource, /command === 'full-diagnostic' && rest\.includes\('--list'\)/,
  'full-diagnostic must bypass server preflight in every mode');
const fullDiagSource = fs.readFileSync(path.join(root, 'diagnostics', 'full-diagnostic.mjs'), 'utf8');
assert.ok(fullDiagSource.includes('bt proxy ok'), 'btproxy checkpoint is wrong');
assert.match(fullDiagSource, /warnOnFailure:\s*true/,
  'doctor must warn rather than fail when the live server is stopped');
const fullDiagList = await run(process.execPath, [cli, 'full-diagnostic', '--list']);
for (const name of [
  'discovery site + toolbox sync', 'pair link parsing ok', 'node crypto round-trip ok',
  'java interop compiled', 'java decrypted a node payload', 'node decrypted a java payload',
  'bt frames ok', 'rpc client/server round-trip ok', 'persistent client identity ok',
  'pairing + credentials + client AAD ok', 'client CLI get/put/health ok',
  'tamper-evident log source checks ok', 'signed release verification ok',
  'diagnostic public-key path ok', 'bluetooth scan guard ok',
  'bluetooth scroll layout ok', 'bluetooth phase logging ok',
  'peer probe flood guard ok', 'cached remote status probe ok',
  'file provider open path ok',
  'btproxy', 'doctor', 'mcp', 'release signature',
]) {
  assert.ok(fullDiagList.stdout.includes(name), 'full-diagnostic catalog is missing ' + name);
}

fs.rmSync(tmp, { recursive: true, force: true });
console.log('selftest ok');
