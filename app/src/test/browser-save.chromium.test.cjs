// Real packaged Ruffle/WASM SharedObject regression for orderly browser teardown.
// Run: RUFFLE_TEST_WEBGL1=1 node --test app/src/test/browser-save.chromium.test.cjs
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const test = require('node:test');
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || '/root/windroid/node_modules/playwright');

const assets = path.resolve(__dirname, '../main/assets/browser');
const bootstrap = fs.readFileSync(path.join(assets, 'flash-bootstrap.js'), 'utf8');
const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'nokia-ruffle-save-'));
let browser;
test.before(async () => {
  browser = await chromium.launch({ headless: true, args: ['--no-sandbox', '--disable-webgl2', '--enable-unsafe-swiftshader'] });
});
test.after(async () => { if (browser) await browser.close(); });

function action(op, payload) {
  return payload ? Buffer.concat([Buffer.from([op, payload.length & 255, payload.length >> 8]), payload]) : Buffer.from([op]);
}
function push(...values) {
  const body = values.map(value => typeof value === 'number'
    ? Buffer.from([7, value & 255, (value >> 8) & 255, (value >> 16) & 255, (value >> 24) & 255])
    : Buffer.concat([Buffer.from([0]), Buffer.from(value + '\0')]));
  return action(0x96, Buffer.concat(body));
}
const get = name => Buffer.concat([push(name), action(0x1c)]);
function swf({ write, flush }) {
  // AVM1: SharedObject.getLocal('audit').data.value = marker; optionally flush.
  const ops = [push('so', 'audit', 1), get('SharedObject'), push('getLocal'), action(0x52), action(0x3c)];
  if (write) ops.push(get('so'), push('data'), action(0x4e), push('value', 'persistent-marker'), action(0x4f));
  if (write && flush) ops.push(push(0), get('so'), push('flush'), action(0x52), action(0x17));
  if (!write) ops.push(get('so'), push('data'), action(0x4e), push('confirmed'), get('so'), push('data'), action(0x4e), push('value'), action(0x4e), action(0x4f), push(0), get('so'), push('flush'), action(0x52), action(0x17));
  ops.push(get('so'), push('data'), action(0x4e), push('value'), action(0x4e), action(0x26), action(0x07), Buffer.from([0]));
  const actions = Buffer.concat(ops);
  const tag = (code, bytes) => bytes.length < 63
    ? Buffer.concat([Buffer.from([(code << 6 | bytes.length) & 255, (code << 6 | bytes.length) >> 8]), bytes])
    : Buffer.concat([Buffer.from([(code << 6 | 63) & 255, (code << 6 | 63) >> 8]), Buffer.from(Uint32Array.of(bytes.length).buffer), bytes]);
  const bits = '01110' + [0, 6400, 0, 4800].map(n => n.toString(2).padStart(14, '0')).join('');
  const rect = Buffer.from(bits.padEnd(Math.ceil(bits.length / 8) * 8, '0').match(/.{8}/g).map(byte => parseInt(byte, 2)));
  const body = Buffer.concat([rect, Buffer.from([0, 12, 1, 0]), tag(12, actions), Buffer.from([64, 0, 0, 0])]);
  const header = Buffer.from('FWS\x08\0\0\0\0', 'binary');
  header.writeUInt32LE(8 + body.length, 4);
  return Buffer.concat([header, body]);
}
const writerDirty = swf({ write: true, flush: false });
const reader = swf({ write: false, flush: false });

async function openPage(context, { mode = 'write', denial = false, nested = false } = {}) {
  const bootstrapScript = denial
    ? `Object.defineProperty(window,'localStorage',{configurable:true,get:function(){throw new DOMException('blocked','SecurityError')}});\n${bootstrap}`
    : bootstrap;
  await context.addInitScript(bootstrapScript);
  await context.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.hostname === 'nokia-browser.local' && url.pathname.startsWith('/assets/browser/')) {
      const file = path.join(assets, url.pathname.slice('/assets/browser/'.length));
      const contentType = file.endsWith('.wasm') ? 'application/wasm' : file.endsWith('.ttf') ? 'font/ttf' : 'application/javascript';
      return route.fulfill({ body: fs.readFileSync(file), contentType, headers: { 'access-control-allow-origin': '*' } });
    }
    if (url.pathname.endsWith('.swf')) {
      const body = mode === 'reader' ? reader : writerDirty;
      return route.fulfill({ body, contentType: 'application/x-shockwave-flash', headers: { 'access-control-allow-origin': '*' } });
    }
    if (nested && url.hostname === 'games.example')
      return route.fulfill({ contentType: 'text/html', body: '<iframe src="https://child.example/game"></iframe>' });
    return route.fulfill({ contentType: 'text/html', body: '<!doctype html><object data="https://cdn.example/games/save.swf" type="application/x-shockwave-flash" width="320" height="240"></object>' });
  });
  const page = await context.newPage();
  await page.goto('https://games.example/index');
  if (!nested) await page.waitForFunction(() => document.querySelector('ruffle-object')?.ruffle().readyState === 2, null, { timeout: 30000 });
  else await page.frames()[1].waitForFunction(() => document.querySelector('ruffle-object')?.ruffle().readyState === 2, null, { timeout: 30000 });
  await page.waitForTimeout(400);
  return page;
}

const diskContext = (profile) => chromium.launchPersistentContext(profile, { headless: true, args: ['--no-sandbox', '--disable-webgl2', '--enable-unsafe-swiftshader'] });

test('dirty SharedObject data flushes when the production disposal hook removes Ruffle', async () => {
  const context = await browser.newContext();
  try {
    const page = await openPage(context);
    assert.equal(await page.evaluate(() => Object.keys(localStorage).length), 0, 'test SWF must have dirty, not already flushed data');
    await page.evaluate(() => window.__nokiaDisposeFlash());
    await page.waitForFunction(() => window.__nokiaFlashDisposeDone === true);
    const saved = await page.evaluate(() => Object.values(localStorage));
    assert.ok(saved.some(value => atob(value).includes('persistent-marker')), 'disposing Ruffle must synchronously flush the dirty SharedObject');
  } finally { await context.close(); }
});

test('top-frame disposal waits for and includes a cross-origin child player', async () => {
  const context = await browser.newContext();
  try {
    const page = await openPage(context, { nested: true });
    assert.equal(await page.frames()[1].evaluate(() => Object.keys(localStorage).length), 0);
    await page.evaluate(() => window.__nokiaDisposeFlash());
    await page.waitForFunction(() => window.__nokiaFlashDisposeDone === true, null, { timeout: 5000 });
    const saved = await page.frames()[1].evaluate(() => Object.values(localStorage));
    assert.ok(saved.some(value => atob(value).includes('persistent-marker')));
  } finally { await context.close(); }
});

test('a flushed SharedObject survives Chromium profile close and relaunch and is read by Ruffle', async () => {
  const profile = path.join(tmpRoot, 'persistent-profile');
  let context = await diskContext(profile);
  const first = await openPage(context);
  await first.evaluate(() => document.querySelector('ruffle-object').remove());
  assert.ok(await first.evaluate(() => Object.values(localStorage).some(value => atob(value).includes('persistent-marker'))));
  await context.close();
  context = await diskContext(profile);
  try {
    const second = await openPage(context, { mode: 'reader' });
    await second.evaluate(() => document.querySelector('ruffle-object').remove());
    const values = await second.evaluate(() => Object.values(localStorage));
    assert.ok(values.some(value => atob(value).includes('confirmed') && atob(value).split('persistent-marker').length === 3), 'reader SWF must copy the persisted marker after full browser relaunch');
  } finally { await context.close(); }
});

test('blocked localStorage is diagnosed and Ruffle does not persist the dirty save', async () => {
  const context = await browser.newContext();
  try {
    const page = await openPage(context, { denial: true });
    const state = await page.evaluate(() => ({ available: __nokiaFlashSnapshot()[0].localStorageAvailable, probe: __nokiaDocumentStartFrames }));
    assert.equal(state.available, false);
    assert.equal(await page.evaluate(() => { try { return Object.keys(localStorage).length; } catch (_) { return -1; } }), -1);
    await page.evaluate(() => __nokiaDisposeFlash());
    await page.waitForFunction(() => __nokiaFlashDisposeDone === true);
  } finally { await context.close(); }
});
