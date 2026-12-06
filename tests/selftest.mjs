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
for (const name of ['index.html', 'info.md', 'info.json', 'toolbox.zip']) {
  assert.ok(fs.statSync(path.join(siteDir, name)).size > 0, name + ' is empty');
}
const info = JSON.parse(fs.readFileSync(path.join(siteDir, 'info.json'), 'utf8'));
assert.equal(info.version, props.versionName);
assert.equal(info.versionCode, Number(props.versionCode));
assert.deepEqual(info.endpoints.map((route) => route.method + ' ' + route.path), [
  'GET /',
  'GET /toolbox.zip',
  'GET /health',
  'POST /pair',
  'POST /rpc',
]);
const toolbox = fs.readFileSync(toolboxPath);
assert.equal(info.toolbox.size, toolbox.length);
assert.equal(info.toolbox.sha256, crypto.createHash('sha256').update(toolbox).digest('hex'));
assert.match(fs.readFileSync(path.join(siteDir, 'index.html'), 'utf8'),
  new RegExp(props.versionName.replace(/\./g, '\\.') + '\\+' + props.versionCode));
assert.match(fs.readFileSync(path.join(siteDir, 'info.md'), 'utf8'),
  new RegExp('/toolbox\\.zip'));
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
for (const route of ['/health', '/toolbox.zip', '/pair', '/rpc']) {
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
const newPageSource = activitySource.split('private Page newPage(')[1]
  .split('private LinearLayout ')[0];
assert.doesNotMatch(newPageSource, /new ScrollView\(this\)/,
  'pages still use a page-level ScrollView');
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
assert.match(updatePageLabelSource, /File explorer/,
  'Files page title is not used in the app bar');
assert.match(updatePageLabelSource, /activePage == PAGE_FILES/,
  'app bar does not special-case the Files page');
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
const filesPageSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'FilesPage.java'), 'utf8');
const pasteSource = filesPageSource.split('private void pasteClipboard()')[1]
  .split('private String uniqueName(')[0];
assert.doesNotMatch(pasteSource, /setMessage\([\s\S]*setItems\(/,
  'paste conflict still combines a message with an item list');
assert.match(pasteSource, /setCustomTitle\(dialogTitle\("Name already exists", message\)\)/,
  'paste conflict does not use a custom title');
assert.ok(pasteSource.includes('"Rename", "Replace", "Skip", "Cancel"'),
  'paste conflict lost a choice');
assert.match(filesPageSource, /private TextView dialogTitle\(/,
  'dialogTitle helper is missing');
const railSource = filesPageSource.split('private void renderRail()')[1]
  .split('private String path()')[0];
const locationSource = filesPageSource.split('private static final class Location {')[1]
  .split('private static final class Clipboard {')[0];
assert.ok(railSource.includes('location.copy()'),
  'rail click does not copy the location');
assert.ok(railSource.includes('location.defaultPath'),
  'rail click does not reset to the default path');
assert.match(locationSource, /Location copy\(\)/,
  'Location.copy() is missing');
const buildViewSource = filesPageSource.split('private View buildView()')[1]
  .split('private Button iconButton(')[0];
const iconButtonSource = filesPageSource.split('private Button iconButton(')[1]
  .split('private Button actionButton(')[0];
assert.match(buildViewSource,
  /pane\.addView\(tools, new LinearLayout\.LayoutParams\(\s*LinearLayout\.LayoutParams\.MATCH_PARENT,\s*LinearLayout\.LayoutParams\.WRAP_CONTENT\s*\)\)/,
  'tool row does not fill the pane width');
assert.match(iconButtonSource, /0, Ui\.dp\(activity, 40\), 1f\)/,
  'tool buttons are not weighted with the new height');
assert.doesNotMatch(iconButtonSource, /Ui\.dp\(activity, 44\), Ui\.dp\(activity, 38\)/,
  'tool buttons still use fixed dimensions');
assert.match(iconButtonSource, /setTextSize\(14f\)/,
  'tool buttons do not use the spaced text size');
assert.match(iconButtonSource, /Ui\.dp\(activity, 4\)\, 0, Ui\.dp\(activity, 4\)\, 0\)/,
  'tool buttons do not have horizontal breathing room');
assert.match(buildViewSource, /tools\.setPadding\(0, Ui\.dp\(activity, 2\), 0, Ui\.dp\(activity, 4\)\)/,
  'tool row does not have vertical spacing');
const loadLocationsSource = filesPageSource.split('private void loadLocations()')[1]
  .split('private void addPeerLocation(')[0];
assert.match(filesPageSource, /private int railWidthDp = 72;/,
  'narrow adaptive rail width field is missing');
assert.match(buildViewSource, /Math\.max\(66f, Math\.min\(88f, widthDp \* 0\.20f\)\)/,
  'rail width is not narrowed');
assert.match(railSource, /Math\.max\(24, Math\.min\(30, railWidthDp \/ 3\)\)/,
  'rail icons are not enlarged');
assert.match(railSource, /11f, Ui\.TEXT, Ui\.sansMedium\(\)/,
  'rail labels do not use the adaptive size');
const locationOrder = ['"main"', '"downloads"', '"images"', '"trash"', '"sdcard"',
  'LanProxy.handle', 'BtProxy.handle'].map(function (needle) {
  return loadLocationsSource.indexOf(needle);
});
assert.ok(locationOrder.every(function (value, index) {
  return value >= 0 && (index === 0 || value > locationOrder[index - 1]);
}), 'local locations and peers are not in the required rail order');
assert.ok(filesPageSource.includes('files_show_hidden'),
  'hidden-files preference key is missing');
assert.match(filesPageSource,
  /listEntries\(Location location, String directoryPath,\s*boolean includeHidden\)/,
  'listEntries does not accept an includeHidden flag');
assert.match(filesPageSource, /!includeHidden &&/,
  'dotfiles are not filtered when hidden is off');
assert.ok(filesPageSource.includes('listEntries(source, fromDir, true)'),
  'copyTree drops hidden files');
assert.match(filesPageSource, /private void toggleHidden\(\)/,
  'hidden-files toggle is missing');
assert.doesNotMatch(buildViewSource, /Ui\.text\(activity, "File explorer", 18f/,
  'File Explorer subheading was not removed');
assert.ok(buildViewSource.includes('"Locations + paired devices are on the left"'),
  'one-line explorer description was removed');
assert.match(buildViewSource, /R\.drawable\.ic_settings/,
  'rail has no Settings button');
assert.match(buildViewSource,
  /railColumn\.addView\(railScroll, new LinearLayout\.LayoutParams\(\s*LinearLayout\.LayoutParams\.MATCH_PARENT,\s*0,\s*1f\s*\)\)/,
  'rail locations do not leave room for a bottom-anchored Settings button');
assert.match(filesPageSource, /private void showRailSettings\(\)/,
  'rail Settings dialog is missing');
const railSettingsSource = filesPageSource.split('private void showRailSettings()')[1]
  .split('private void showSortDialog()')[0];
assert.match(railSettingsSource, /toggleHidden\(\)/,
  'rail Settings cannot toggle hidden files');
assert.match(railSettingsSource, /toggleViewMode\(\)/,
  'rail Settings cannot switch List/Grid');
assert.doesNotMatch(buildViewSource, /hiddenButton = actionButton\(/,
  'hidden-files button is still in the pane');
assert.ok(filesPageSource.includes('files_sort_mode'),
  'sort preference key is missing');
for (const label of ['"No Sort"', '"Name ▲"', '"Name ▼"', '"Size ▲"', '"Size ▼"',
  '"Date ▲"', '"Date ▼"', '"Type ▲"', '"Type ▼"']) {
  assert.ok(filesPageSource.includes(label), 'sort dialog is missing ' + label);
}
for (const value of ['"none"', '"name_asc"', '"name_desc"', '"size_asc"', '"size_desc"',
  '"date_asc"', '"date_desc"', '"type_asc"', '"type_desc"']) {
  assert.ok(filesPageSource.includes(value), 'sort mode is missing ' + value);
}
const sortDialogSource = filesPageSource.split('private void showSortDialog()')[1]
  .split('private void sortEntries(')[0];
assert.match(sortDialogSource, /setSingleChoiceItems\(/,
  'sort dialog does not use single-choice items');
assert.doesNotMatch(sortDialogSource, /setMessage\(/,
  'sort dialog still uses a message with items');
assert.match(filesPageSource, /private void sortEntries\(List<Entry> rows\)/,
  'sort comparator is missing');
assert.match(filesPageSource, /sortEntries\(out\)/,
  'sort comparator is not applied to listings');
assert.match(buildViewSource, /sortButton = iconButton\("⇅", "Sort files"/,
  'sort button is not an icon-only nav button');
assert.doesNotMatch(buildViewSource, /"SORT ⇅"/,
  'sort button still has a text label');
assert.ok(filesPageSource.includes('files_view_mode'),
  'view-mode preference key is missing');
assert.match(filesPageSource, /new GridView\(activity\)/,
  'grid view is not created');
assert.match(filesPageSource, /GridView\.AUTO_FIT/,
  'grid columns are not adaptive');
assert.match(filesPageSource, /itemClick = new AdapterView\.OnItemClickListener\(/,
  'list and grid do not share one click listener');
assert.match(filesPageSource, /private void updateViewVisibility\(\)/,
  'view visibility swap is missing');
const finishRefreshSource = filesPageSource.split('private void finishRefresh(')[1]
  .split('private List<Entry> listEntries(')[0];
assert.match(finishRefreshSource, /updateViewVisibility\(\)/,
  'refresh does not apply the view mode');
assert.doesNotMatch(buildViewSource, /viewButton = actionButton\(/,
  'view-mode button is still in the pane');
assert.doesNotMatch(buildViewSource, /LinearLayout options = new LinearLayout\(activity\)/,
  'obsolete explorer options row was not removed');
const javaRoot = path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge');
const thumbnailPath = path.join(javaRoot, 'ThumbnailCache.java');
const tilePath = path.join(javaRoot, 'TileAdapter.java');
assert.ok(fs.existsSync(thumbnailPath), 'ThumbnailCache.java is missing');
assert.ok(fs.existsSync(tilePath), 'TileAdapter.java is missing');
const thumbnailSource = fs.readFileSync(thumbnailPath, 'utf8');
const tileSource = fs.readFileSync(tilePath, 'utf8');
assert.match(thumbnailSource, /MAX_ENTRIES = 64/, 'thumbnail LRU size is wrong');
assert.match(thumbnailSource, /latchkey-thumbnails/, 'thumbnail worker is missing');
assert.match(thumbnailSource, /BitmapFactory/, 'thumbnail decoder is missing');
assert.match(thumbnailSource, /runOnUiThread\(/, 'thumbnail results do not post to the UI');
assert.match(tileSource, /selectedIds/, 'tile selection state is missing');
assert.match(tileSource, /!entry\.remote/, 'tiles do not guard remote paths');
assert.match(filesPageSource, /new ThumbnailCache\(activity\)/,
  'thumbnail cache is not constructed');
assert.match(filesPageSource, /new TileAdapter\(/,
  'grid does not use the tile adapter');
assert.match(filesPageSource, /tileAdapter\.setSelected\(/,
  'grid selection is not pushed to tiles');
assert.doesNotMatch(thumbnailSource, /remote\(/,
  'thumbnail cache must never call the RPC bridge');
const detailsSource = filesPageSource.split('private void showDetails()')[1]
  .split('private void runTransfer(')[0];
assert.match(detailsSource, /findEntry\(selected\)/,
  'Details does not resolve the selected entry');
assert.match(detailsSource, /folderStats\(/,
  'Details has no folder size/contents summary');
for (const field of ['Type:', 'Size:', 'Contents:', 'Folders:', 'Files:',
  'Modified:', 'Path:', 'Permissions:']) {
  assert.ok(detailsSource.includes(field), 'Details is missing ' + field);
}
assert.match(detailsSource, /MMM d, yyyy, h:mm a/,
  'Details does not use the readable modified date');
assert.match(detailsSource, /Read Write/,
  'Details does not show combined permissions');
console.log('discovery site + toolbox sync ok');

assert.equal(key.length, 32);
assert.throws(() => decodeKey('nope'), /43 base64url/);
assert.throws(() => decodeKey('A'.repeat(43) + '='), /43 base64url/);
assert.throws(() => decodeKey('!'.repeat(43)), /43 base64url/);
assert.throws(() => parseServerUrl('http://192.168.1.10:39401'), /127\.0\.0\.1|loopback/);
assert.throws(() => parseServerUrl('https://127.0.0.1:39401'), /http/);
assert.throws(() => parseServerUrl('http://127.0.0.1:39401/other'), /path|credential/);
assert.equal(parseServerUrl('http://localhost:39401').host, '127.0.0.1');

const pairTokenBytes = crypto.randomBytes(32);
const pairToken = pairTokenBytes.toString('base64url');
const pairExpires = Date.now() + 120000;
const validPairLink = 'latchkey://pair?scope=loopback&v=1&id='
  + '0123456789abcdef0123456789abcdef'
  + '&name=Test%20Device&host=127.0.0.1&port=39401&fp=ABCDEF0123456789'
  + '&tok=' + pairToken + '&exp=' + pairExpires;
const parsedLink = parsePairLink(validPairLink);
assert.equal(parsedLink.port, 39401);
assert.equal(parsedLink.token, pairToken);
assert.equal(parsedLink.name, 'Test Device');
assert.throws(() => parsePairLink(validPairLink.replace('scope=loopback', 'scope=lan')),
  /loopback/);
assert.throws(() => parsePairLink(validPairLink.replace('host=127.0.0.1', 'host=192.168.1.2')),
  /loopback/);
assert.throws(() => parsePairLink(validPairLink.replace(/exp=\d+/, 'exp=' + (Date.now() - 1000))),
  /expired/);
assert.throws(() => parsePairLink(validPairLink.replace('latchkey://pair', 'http://pair')),
  /pairing link/);
assert.equal(normalizeClipboardText(JSON.stringify({
  result: validPairLink,
  output: '',
})), validPairLink);
assert.equal(normalizeClipboardText(validPairLink), validPairLink);
console.log('pair link parsing ok');

const plaintext = crypto.randomBytes(4096);
const payload = { bin: plaintext.toString('base64'), note: 'round trip' };
const blob = encryptPayload(key, payload);
const decrypted = JSON.parse(decryptPayload(key, blob).toString('utf8'));
assert.deepEqual(decrypted, payload);

const tampered = Buffer.from(blob);
tampered[tampered.length - 1] ^= 0xff;
assert.throws(() => decryptPayload(key, tampered));

console.log('node crypto round-trip ok');

const classes = path.join(tmp, 'classes');
fs.mkdirSync(classes);
execFileSync('javac', ['-d', classes, path.join(here, 'CryptoInterop.java')], {
  stdio: 'inherit',
});
console.log('java interop compiled');

const plainFile = path.join(tmp, 'plain.bin');
const nodeBlob = path.join(tmp, 'node.blob');
const javaPlain = path.join(tmp, 'java-plain.bin');
const javaBlob = path.join(tmp, 'java.blob');
const nodePlain = path.join(tmp, 'node-plain.bin');
fs.writeFileSync(plainFile, plaintext);
fs.writeFileSync(nodeBlob, encryptPayload(key, { hello: 'world', n: 42 }));

execFileSync('java', ['-cp', classes, 'CryptoInterop', 'decrypt', keyText,
  nodeBlob, javaPlain], { stdio: 'inherit' });
assert.equal(fs.readFileSync(javaPlain, 'utf8'), JSON.stringify({ hello: 'world', n: 42 }));
console.log('java decrypted a node payload');

execFileSync('java', ['-cp', classes, 'CryptoInterop', 'encrypt', keyText,
  plainFile, javaBlob], { stdio: 'inherit' });
fs.writeFileSync(nodePlain, decryptPayload(key, fs.readFileSync(javaBlob)));
assert.deepEqual(fs.readFileSync(nodePlain), plaintext);
console.log('node decrypted a java payload');

const btClasses = path.join(tmp, 'bt-classes');
fs.mkdirSync(btClasses);
const bridgeSrc = path.join(here, '..', 'android', 'app', 'src', 'main', 'java',
  'io', 'latchkey', 'bridge');
execFileSync('javac', ['-d', btClasses,
  path.join(bridgeSrc, 'BtFrames.java'),
  path.join(here, 'BtFramesTest.java')], { stdio: 'inherit' });
execFileSync('java', ['-cp', btClasses, 'io.latchkey.bridge.BtFramesTest'],
  { stdio: 'inherit' });

const remoteContent = Buffer.from('hello from the fake device\n');
const written = new Map();
let pairedClientId = '';
const pairedKey = crypto.randomBytes(32);
let issuedPair = false;
let lastClientId = null;

function rawSeal(rawKey, aad, plaintext) {
  const nonce = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv('aes-256-gcm', rawKey, nonce);
  cipher.setAAD(aad);
  const ciphertext = Buffer.concat([cipher.update(plaintext), cipher.final()]);
  return Buffer.concat([nonce, ciphertext, cipher.getAuthTag()]);
}

function keyFor(clientId) {
  if (clientId === pairedClientId) return pairedKey;
  return key;
}

function aadFor(clientId) {
  return clientId ? Buffer.from('LATCHKEY/1|client:' + clientId, 'utf8') : undefined;
}

const server = http.createServer((req, res) => {
  if (req.method === 'GET' && req.url === '/health') {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({
      app: 'latchkey', ok: true, version: '1.1.0', port: 39401,
      uptimeMs: 12345, requests: 0,
    }));
    return;
  }
  if (req.method === 'POST' && req.url === '/pair') {
    const chunks = [];
    req.on('data', (chunk) => chunks.push(chunk));
    req.on('end', () => {
      let request;
      try {
        request = JSON.parse(Buffer.concat(chunks).toString('utf8'));
      } catch (err) {
        res.writeHead(400, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ ok: false, code: 'BAD_REQUEST', error: 'invalid json' }));
        return;
      }
      if (request.v !== 1 || request.token !== pairToken
          || !request.client || !/^[a-f0-9]{32}$/.test(request.client.id)) {
        res.writeHead(403, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ ok: false, code: 'BAD_TOKEN', error: 'invalid token' }));
        return;
      }
      issuedPair = true;
      pairedClientId = request.client.id;
      const pairKey = crypto.createHash('sha256').update(pairToken, 'utf8').digest();
      const aad = Buffer.from('LATCHKEY/PAIR/1|' + request.client.id, 'utf8');
      const blob = rawSeal(pairKey, aad, pairedKey);
      pairKey.fill(0);
      const fingerprint = crypto.createHash('sha256').update(pairedKey).digest()
        .subarray(0, 8).toString('hex').toUpperCase();
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({
        ok: true,
        v: 1,
        clientId: request.client.id,
        clientName: request.client.name,
        key: blob.toString('base64url'),
        fingerprint,
        serverTime: Date.now(),
      }));
    });
    return;
  }
  if (req.method !== 'POST' || req.url !== '/rpc') {
    res.writeHead(404);
    res.end();
    return;
  }
  const chunks = [];
  req.on('data', (chunk) => chunks.push(chunk));
  req.on('end', () => {
    const clientId = req.headers['x-latchkey-client'] || null;
    lastClientId = clientId;
    const useKey = keyFor(clientId);
    const useAad = aadFor(clientId);
    if (clientId && clientId !== pairedClientId) {
      res.writeHead(401);
      res.end();
      return;
    }
    const request = JSON.parse(decryptPayload(useKey, Buffer.concat(chunks), useAad).toString('utf8'));
    let response;
    if (request.path === '/bad-id') {
      response = { ok: true, id: 'wrong-id', serverTime: Date.now() };
    } else if (request.path === '/stale-time') {
      response = {
        ok: true,
        id: request.id,
        serverTime: Date.now() - 10 * 60 * 1000,
      };
    } else if (request.op === 'ping') {
      response = {
        ok: true,
        app: 'latchkey',
        version: '1.1.0',
        id: request.id,
        port: 39401,
        uptimeMs: 12345,
        keyFingerprint: 'DEADBEEFDEADBEEF',
      };
    } else if (request.op === 'logs') {
      response = {
        ok: true,
        id: request.id,
        entries: [{
          t: Date.now(), level: 'INFO', cat: 'test', event: 'test', msg: 'hello',
        }],
        count: 1,
        matched: 1,
        tail: 1,
        since: 0,
        nextSince: Date.now(),
        truncated: false,
        files: [],
      };
    } else if (request.op === 'list') {
      response = {
        ok: true,
        id: request.id,
        path: request.path,
        total: 1,
        truncated: false,
        entries: [{ name: 'demo.txt', type: 'file', size: 5, mtime: 0 }],
      };
    } else if (request.op === 'read') {
      if (request.path !== '/remote.txt') {
        response = { ok: false, id: request.id, code: 'NOT_FOUND', error: 'missing' };
      } else {
        const offset = Number(request.offset) || 0;
        const length = Number(request.length) || 1024 * 1024;
        const slice = remoteContent.subarray(offset, offset + length);
        const next = offset + slice.length;
        response = {
          ok: true,
          id: request.id,
          path: request.path,
          offset,
          nextOffset: next,
          eof: next >= remoteContent.length,
          size: remoteContent.length,
          mtime: 0,
          data: slice.toString('base64'),
        };
      }
    } else if (request.op === 'write') {
      let buffer = written.get(request.path) || Buffer.alloc(0);
      if (request.truncate) buffer = Buffer.alloc(0);
      const at = request.append ? buffer.length : (Number(request.offset) || 0);
      const data = Buffer.from(request.data || '', 'base64');
      const end = at + data.length;
      if (buffer.length < end) {
        const grown = Buffer.alloc(end);
        buffer.copy(grown);
        buffer = grown;
      }
      data.copy(buffer, at);
      written.set(request.path, buffer);
      response = {
        ok: true,
        id: request.id,
        path: request.path,
        offset: at,
        written: data.length,
        size: buffer.length,
        mtime: 0,
      };
    } else {
      response = { ok: false, id: request.id, code: 'BAD_OP', error: 'unknown op' };
    }
    if (typeof response.serverTime !== 'number') {
      response.serverTime = Date.now();
    }
    const out = encryptPayload(useKey, response, useAad);
    res.writeHead(200, {
      'Content-Type': 'application/octet-stream',
      'Content-Length': out.length,
    });
    res.end(out);
  });
});

await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
const port = server.address().port;
try {
  const ping = await rpcCall({ key, host: '127.0.0.1', port }, 'ping');
  assert.equal(ping.ok, true);
  assert.equal(ping.version, '1.1.0');
  const list = await rpcCall({ key, host: '127.0.0.1', port }, 'list', {
    path: '/sdcard/Download',
  });
  assert.equal(list.entries[0].name, 'demo.txt');
  await assert.rejects(
    rpcCall({ key, host: '127.0.0.1', port }, 'nope'),
    (err) => err.code === 'BAD_OP',
  );
  await assert.rejects(
    rpcCall({ key, host: '127.0.0.1', port }, 'ping', { path: '/bad-id' }),
    /id does not match/,
  );
  await assert.rejects(
    rpcCall({ key, host: '127.0.0.1', port }, 'ping', { path: '/stale-time' }),
    /timestamp/,
  );
  const logResult = await rpcCall({ key, host: '127.0.0.1', port }, 'logs', { tail: 1 });
  assert.equal(logResult.entries[0].event, 'test');
  console.log('rpc client/server round-trip ok');

  const url = `http://127.0.0.1:${port}`;
  const health = await run(process.execPath, [cli, '--url', url, 'health']);
  assert.match(health.stdout, /latchkey 1\.1\.0/);
  const logsCli = await run(process.execPath, [cli, '--key', keyText, '--url', url,
    'logs', '--tail', '1']);
  assert.match(logsCli.stdout, /test/);

  const outOk = path.join(tmp, 'out.txt');
  fs.writeFileSync(outOk, 'ORIGINAL');
  await run(process.execPath, [cli, '--key', keyText, '--url', url,
    'get', '/remote.txt', outOk]);
  assert.equal(fs.readFileSync(outOk, 'utf8'), remoteContent.toString('utf8'));
  assert.equal(fs.readdirSync(tmp).filter((name) => name.includes('.latchkey-part-')).length, 0);

  const outKeep = path.join(tmp, 'keep.txt');
  fs.writeFileSync(outKeep, 'KEEP');
  await assert.rejects(
    run(process.execPath, [cli, '--key', keyText, '--url', url,
      'get', '/missing', outKeep]),
    (err) => err.code === 1,
  );
  assert.equal(fs.readFileSync(outKeep, 'utf8'), 'KEEP');
  assert.equal(fs.readdirSync(tmp).filter((name) => name.includes('.latchkey-part-')).length, 0);

  const localPut = path.join(tmp, 'note.txt');
  fs.writeFileSync(localPut, 'uploaded bytes');
  await run(process.execPath, [cli, '--key', keyText, '--url', url,
    'put', localPut, '/upload/note.txt']);
  assert.equal(written.get('/upload/note.txt').toString('utf8'), 'uploaded bytes');
  const credsFile = path.join(tmp, 'credentials.json');
  const link = 'latchkey://pair?scope=loopback&v=1&id='
    + '0123456789abcdef0123456789abcdef'
    + '&name=Test%20Device&host=127.0.0.1&port=' + port
    + '&fp=ABCDEF0123456789&tok=' + pairToken
    + '&exp=' + (Date.now() + 120000);
  const paired = await pairWithLink(link, { credentialsFile: credsFile });
  assert.equal(paired.verified, true);
  assert.equal(paired.credentials.clientId, pairedClientId);
  assert.match(paired.credentials.clientId, /^[a-f0-9]{32}$/);
  assert.equal(issuedPair, true);
  assert.equal(fs.statSync(credsFile).mode & 0o777, 0o600);
  const credsText = fs.readFileSync(credsFile, 'utf8');
  assert.equal(credsText.includes(pairToken), false);
  assert.equal(credsText.includes('latchkey://'), false);
  const autoPing = await run(process.execPath, [cli, '--credentials', credsFile, 'ping']);
  assert.match(autoPing.stdout, /pong/);
  assert.equal(lastClientId, pairedClientId);
  const direct = await rpcCall({
    key: pairedKey,
    host: '127.0.0.1',
    port,
    clientId: pairedClientId,
    aad: Buffer.from('LATCHKEY/1|client:' + pairedClientId, 'utf8'),
  }, 'ping');
  assert.equal(direct.ok, true);

  // Persistent client identity: the same credentials file must reuse one id
  // so the host rotates the key instead of storing a duplicate client.
  const stored = loadCredentials(credsFile);
  assert.equal(stored.persistentClientId, pairedClientId);
  assert.equal(getOrCreatePersistentClientId(credsFile), pairedClientId);
  assert.equal(getOrCreatePersistentClientId(credsFile), pairedClientId);

  // Backward compatibility: a legacy credentials file without
  // persistentClientId adopts its existing clientId.
  const legacyFile = path.join(tmp, 'legacy-credentials.json');
  const legacyId = 'fedcba9876543210fedcba9876543210';
  fs.writeFileSync(legacyFile, JSON.stringify({
    version: 1,
    url: 'http://127.0.0.1:' + port,
    clientId: legacyId,
    key: keyText,
    name: 'Legacy',
    hostId: '0123456789abcdef0123456789abcdef',
    fingerprint: 'ABCDEF0123456789',
    pairedAt: new Date().toISOString(),
  }));
  assert.equal(getOrCreatePersistentClientId(legacyFile), legacyId);
  assert.equal(loadCredentials(legacyFile).persistentClientId, legacyId);
  console.log('persistent client identity ok');
  console.log('pairing + credentials + client AAD ok');
  console.log('client CLI get/put/health ok');
} finally {
  server.close();
}

const rpcHandlerSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'RpcHandler.java'), 'utf8');
const pairStoreSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'PairStore.java'), 'utf8');
const pairingManagerSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'PairingManager.java'), 'utf8');
const clientsCardSource = activitySource.split('private LinearLayout clientsCard()')[1]
  .split('private LinearLayout keyCard()')[0];
assert.match(pairStoreSource, /static final class Policy/,
  'per-client policy is missing');
assert.match(pairStoreSource, /FULL\s*=\s*0/, 'FULL policy constant is missing');
assert.match(pairStoreSource, /static int getPolicy\(/, 'getPolicy is missing');
assert.match(pairStoreSource, /static boolean setPolicy\(/, 'setPolicy is missing');
assert.match(pairStoreSource, /static boolean revokeOne\(/, 'revokeOne is missing');
assert.match(pairStoreSource, /static boolean allows\(/, 'Policy.allows is missing');
assert.match(pairStoreSource, /optInt\("policy",\s*Policy\.FULL\)/,
  'legacy clients do not migrate to FULL');
assert.match(pairingManagerSource, /optString\("policy"/,
  'pairing does not accept an optional policy');
assert.match(rpcHandlerSource, /Policy\.allows/,
  'RPC dispatch does not enforce client policy');
assert.ok(clientsCardSource.includes('Policy'), 'clients card has no policy control');
assert.ok(clientsCardSource.includes('Revoke'), 'clients card has no per-client Revoke');

assert.match(pairingManagerSource, /static boolean isEnabled\(/,
  'pairing lifecycle is missing');
assert.match(pairingManagerSource, /static void setEnabled\(/,
  'pairing lock control is missing');
assert.match(pairingManagerSource, /static JSONObject status\(/,
  'pairing status is missing');
assert.match(pairingManagerSource, /static void cancelLink\(/,
  'pairing cancel is missing');
assert.match(pairingManagerSource, /PAIR_CLOSED/,
  'closed pairing has no error code');
const assistantCardSource = activitySource.split('private LinearLayout assistantCard()')[1]
  .split('private LinearLayout btPairCard()')[0];
assert.ok(assistantCardSource.includes('Pairing open'), 'assistant card has no open state');
assert.ok(assistantCardSource.includes('Pairing closed'), 'assistant card has no closed state');
assert.ok(assistantCardSource.includes('Cancel link'), 'assistant card has no Cancel link');
assert.match(assistantCardSource, /status\(/, 'assistant card does not read pairing status');

const peerCapsSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'PeerCaps.java'), 'utf8');
const lanPairsCardSource = activitySource.split('private void rebuildLanSecurityPeers(')[1]
  .split('private LinearLayout statusCard()')[0];
const bluetoothPeersCardSource = activitySource.split('private View btPeerRow(')[1]
  .split('private void confirmForgetBtPeer(')[0];
assert.match(peerCapsSource, /CAP_PROXY\s*=\s*16/, 'peer proxy capability is missing');
assert.match(peerCapsSource, /ALL\s*=\s*31/, 'full peer capabilities are wrong');
assert.match(rpcHandlerSource, /PeerCaps\.allows/,
  'RPC dispatch does not enforce peer capabilities');
assert.ok(lanPairsCardSource.includes('PeerCaps.label'), 'LAN card has no capability label');
assert.ok(bluetoothPeersCardSource.includes('PeerCaps.label'),
  'Bluetooth card has no capability label');

const eventLogSource = fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'EventLog.java'), 'utf8');
assert.match(eventLogSource, /entry\.put\("prev"/, 'log entries have no previous hash');
assert.match(eventLogSource, /entry\.put\("h"/, 'log entries have no chain hash');
assert.match(eventLogSource, /static JSONObject verifyChain\(File base\)/,
  'log-chain verifier is missing');
assert.match(rpcHandlerSource, /"logs-verify"\.equals\(op\)/,
  'logs-verify RPC op is missing');
assert.match(peerCapsSource, /"logs-verify"\.equals\(op\)/,
  'logs-verify is not allowed by the capability check');
assert.ok(fs.readFileSync(cli, 'utf8').includes('logs-verify'),
  'logs --verify does not call the RPC op');
console.log('tamper-evident log source checks ok');

const releaseTestDir = fs.mkdtempSync(path.join(os.tmpdir(), 'latchkey-release-test-'));
const signingKeyDir = fs.mkdtempSync(path.join(os.tmpdir(), 'latchkey-signing-test-'));
for (const name of ['payload.txt', 'toolbox.zip']) {
  fs.writeFileSync(path.join(releaseTestDir, name), name + '\n');
}
const releaseSums = ['payload.txt', 'toolbox.zip'].map(function (name) {
  return crypto.createHash('sha256')
    .update(fs.readFileSync(path.join(releaseTestDir, name)))
    .digest('hex') + '  ' + name;
}).join('\n') + '\n';
fs.writeFileSync(path.join(releaseTestDir, 'SHA256SUMS'), releaseSums);
const keyPair = crypto.generateKeyPairSync('ed25519');
const privateKeyPath = path.join(signingKeyDir, 'test-signing.key');
fs.writeFileSync(privateKeyPath,
  keyPair.privateKey.export({ type: 'pkcs8', format: 'pem' }), { mode: 0o600 });
const publicKeyPem = keyPair.publicKey.export({ type: 'spki', format: 'pem' });
assert.equal(signRelease(releaseTestDir, privateKeyPath).ok, true);
assert.equal(verifyRelease(releaseTestDir, publicKeyPem).ok, true);
fs.writeFileSync(path.join(releaseTestDir, 'payload.txt'), 'tampered\n');
const badRelease = verifyRelease(releaseTestDir, publicKeyPem);
assert.equal(badRelease.ok, false);
assert.match(badRelease.error, /payload\.txt/);
fs.rmSync(releaseTestDir, { recursive: true, force: true });
fs.rmSync(signingKeyDir, { recursive: true, force: true });
console.log('signed release verification ok');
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
  'explorer.prefs', 'explorer.rail_order',
  'log.chain', 'log.private',
  'peer.lan', 'peer.bt', 'peer.caps',
  'assets.site', 'assets.toolbox', 'assets.public_key',
  'diagnostics.mcp',
]) {
  assert.ok(diagnosticsSource.includes(id), 'in-app diagnostic is missing ' + id);
}
assert.match(diagnosticsSource, /DiagnosticReport\(/,
  'in-app diagnostic engine is missing');
assert.ok(diagnosticsSource.includes('site/docs/release-public-key.pem'),
  'public-key check uses the wrong asset path');
console.log('diagnostic public-key path ok');
const startBtScanSource = activitySource.split('private void startBtScan()')[1]
  .split('private void registerBtReceiver()')[0];
assert.match(startBtScanSource, /if \(btScanning\)/,
  'Bluetooth scan does not guard against restart while active');
console.log('bluetooth scan guard ok');
const btPairCardSource = activitySource.split('private LinearLayout btPairCard()')[1]
  .split('private LinearLayout clientsCard()')[0];
assert.match(btPairCardSource, /new ScrollView\(this\)/,
  'Bluetooth pairing card has no bounded scroll container');
console.log('bluetooth card scroll ok');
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
const btPeerRowSource = activitySource.split('private View btPeerRow(')[1]
  .split('private void confirmForgetBtPeer(')[0];
assert.match(btPeerRowSource, /probeAsyncIfStale\(/,
  'Bluetooth peer rows still probe on every refresh');
const openPeerSource = filesPageSource.split('private void openPeer(')[1]
  .split('private void refreshRemote(')[0];
assert.match(openPeerSource, /probeAsyncIfStale\(/,
  'File Explorer still uses an uncached remote status probe');
assert.match(manifestSource, /\.LatchkeyFileProvider/,
  'manifest has no app-owned file provider');
assert.match(manifestSource, /grantUriPermissions="true"/,
  'file provider does not grant URI permissions');
assert.ok(fs.existsSync(path.join(root, 'android', 'app', 'src', 'main', 'java', 'io',
  'latchkey', 'bridge', 'LatchkeyFileProvider.java')), 'file provider class is missing');
assert.match(fs.readFileSync(path.join(root, 'android', 'app', 'src', 'main',
  'java', 'io', 'latchkey', 'bridge', 'LatchkeyFileProvider.java'), 'utf8'),
  /public final class LatchkeyFileProvider extends ContentProvider/,
  'file provider must be public so Android can instantiate the manifest provider');
assert.match(filesPageSource, /private void viewSelected\(/,
  'File Explorer has no file viewer');
assert.match(filesPageSource, /Intent\.ACTION_VIEW/,
  'file viewer does not launch ACTION_VIEW');
assert.ok(filesPageSource.includes('Copy > Open'),
  'remote file dialog has no Copy > Open option');
assert.match(filesPageSource, /readChunk\(/,
  'remote file copy does not use the chunked reader');
for (const id of ['bluetooth.sharing', 'bluetooth.status_cache', 'bluetooth.open_dir',
  'bluetooth.provider']) {
  assert.ok(diagnosticsSource.includes(id), 'in-app diagnostic is missing ' + id);
}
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
  'bluetooth card scroll ok', 'bluetooth phase logging ok',
  'peer probe flood guard ok', 'cached remote status probe ok',
  'file provider open path ok',
  'btproxy', 'doctor', 'mcp', 'release signature',
]) {
  assert.ok(fullDiagList.stdout.includes(name), 'full-diagnostic catalog is missing ' + name);
}

fs.rmSync(tmp, { recursive: true, force: true });
console.log('selftest ok');
