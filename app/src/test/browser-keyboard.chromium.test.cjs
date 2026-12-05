// Real document-start JS bridge + packaged Ruffle/WASM, including cross-origin focus routing.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const assets = path.resolve(__dirname, '../main/assets/browser');
let chromium;
try { ({ chromium } = require(process.env.PLAYWRIGHT_MODULE || '/root/windroid/node_modules/playwright')); } catch (_) {}
let browser;
test.before(async () => { if (chromium) browser = await chromium.launch({ headless: true,
  args: ['--no-sandbox', '--disable-webgl2', '--enable-unsafe-swiftshader'] }); });
test.after(async () => { if (browser) await browser.close(); });
function movie() {
  const bits = '01110' + [0, 6400, 0, 4800].map(n => n.toString(2).padStart(14, '0')).join('');
  const rect = Buffer.from(bits.padEnd(Math.ceil(bits.length / 8) * 8, '0').match(/.{8}/g).map(byte => parseInt(byte, 2)));
  const bytes = Buffer.concat([Buffer.from('FWS\x09\0\0\0\0', 'binary'), rect,
    Buffer.from([0, 12, 1, 0, 0x43, 2, 0x12, 0xaa, 0x55, 0x40, 0, 0, 0])]);
  bytes.writeUInt32LE(bytes.length, 4); return bytes;
}
const recorder = `(() => {
  window.receivedKeys = [];
  for (const type of ['keydown', 'keyup', 'keypress']) document.addEventListener(type, event => receivedKeys.push({
    type: event.type, code: event.code, key: event.key, keyCode: event.keyCode, which: event.which,
    location: event.location, repeat: event.repeat, shiftKey: event.shiftKey, ctrlKey: event.ctrlKey,
    altKey: event.altKey, metaKey: event.metaKey, capsLock: event.getModifierState('CapsLock'),
    numLock: event.getModifierState('NumLock'), scrollLock: event.getModifierState('ScrollLock'),
    fnKey: event.getModifierState('Fn'), fnLock: event.getModifierState('FnLock'), target: event.composedPath()[0].localName,
    shadowHost: event.composedPath()[0].getRootNode().host?.localName || null
  }), true);
})();`;
async function fixture() {
  const context = await browser.newContext();
  await context.addInitScript(recorder + '\n' + fs.readFileSync(path.join(assets, 'flash-bootstrap.js'), 'utf8') +
    '\n;' + fs.readFileSync(path.join(assets, 'handset-keys.js'), 'utf8'));
  await context.route('**/*', async route => {
    const url = new URL(route.request().url());
    const headers = { 'access-control-allow-origin': '*' };
    if (url.hostname === 'nokia-browser.local' && url.pathname.startsWith('/assets/browser/')) {
      const relative = url.pathname.slice('/assets/browser/'.length);
      if (!/^(?:anwind-ruffle\/)?[a-zA-Z0-9_.-]+$/.test(relative)) return route.abort();
      return route.fulfill({ body: fs.readFileSync(path.join(assets, relative)), headers,
        contentType: relative.endsWith('.wasm') ? 'application/wasm' : relative.endsWith('.ttf') ? 'font/ttf' : 'application/javascript' });
    }
    if (url.pathname.endsWith('.swf')) return route.fulfill({ body: movie(), headers, contentType: 'application/x-shockwave-flash' });
    const body = url.hostname === 'top.example' ? '<input id="top"><iframe id="game" src="https://game.example/child"></iframe><iframe id="sibling" src="https://sibling.example/child"></iframe>'
      : url.hostname === 'game.example' ? '<object data="movie.swf" type="application/x-shockwave-flash" width="320" height="240"></object><input id="editor">'
      : '<input id="sibling">';
    return route.fulfill({ contentType: 'text/html', body: '<!doctype html>' + body });
  });
  const page = await context.newPage(); await page.goto('https://top.example/index');
  const child = page.frames().find(frame => frame.url() === 'https://game.example/child');
  const sibling = page.frames().find(frame => frame.url() === 'https://sibling.example/child');
  await child.waitForFunction(() => document.querySelector('ruffle-object')?.ruffle().readyState === 2, null, { timeout: 30000 });
  return { context, page, child, sibling };
}
const enabled = { skip: !chromium };
test('cross-origin Ruffle receives one letter/arrow/F24/modifier/numpad down-up pair, with no top/sibling duplicate', enabled, async () => {
  const f = await fixture();
  try {
    await f.child.evaluate(() => { document.querySelector('ruffle-object').focus(); });
    const requests = [
      { code: 'KeyA', key: 'spoof', keyCode: 999, location: 9, shiftKey: true, capsLock: true, ctrlKey: true },
      { code: 'ArrowUp' }, { code: 'F24', fnKey: true, fnLock: true, scrollLock: true },
      { code: 'ControlRight', ctrlKey: true }, { code: 'NumpadEnter', numLock: true }
    ];
    for (const request of requests) {
      assert.equal(await f.page.evaluate(request => __nokiaDispatchHandsetKey({ ...request, action: 'down' }), request), true);
      await f.child.waitForFunction(count => receivedKeys.length >= count, requests.indexOf(request) * 2 + 1);
      // Pin keyup to the same shadow target even when local focus changes.
      await f.child.evaluate(() => document.getElementById('editor').focus());
      assert.equal(await f.page.evaluate(request => __nokiaDispatchHandsetKey({ ...request, action: 'up' }), request), true);
      await f.child.waitForFunction(count => receivedKeys.length >= count, (requests.indexOf(request) + 1) * 2);
      await f.child.evaluate(() => document.querySelector('ruffle-object').focus());
    }
    const keys = await f.child.evaluate(() => receivedKeys);
    assert.equal(keys.length, 10); assert.deepEqual(keys.map(event => event.type), Array(5).fill(['keydown', 'keyup']).flat());
    assert.deepEqual(keys.filter(event => event.type === 'keydown').map(event => event.code), requests.map(request => request.code));
    assert.ok(keys.every(event => event.shadowHost === 'ruffle-object'), JSON.stringify(keys));
    assert.ok(keys.every((event, i) => i % 2 === 0 || event.target === keys[i - 1].target), 'key-up stays on the initial shadow target');
    assert.equal(keys[0].key, 'a'); assert.equal(keys[0].keyCode, 65); assert.equal(keys[0].location, 0);
    assert.equal(keys[0].ctrlKey, true); assert.equal(keys[0].capsLock, true);
    assert.equal(keys[4].keyCode, 135); assert.equal(keys[6].location, 2); assert.equal(keys[8].location, 3);
    for (const name of ['fnKey', 'fnLock', 'scrollLock']) {
      assert.equal(keys[4][name], true); assert.equal(keys[5][name], true); assert.equal(keys[0][name], false);
    }
    assert.deepEqual(await f.page.evaluate(() => receivedKeys), []); assert.deepEqual(await f.sibling.evaluate(() => receivedKeys), []);
  } finally { await f.context.close(); }
});

test('cross-origin route retains child through repeat/up after top focus changes and rejects forged sibling messages', enabled, async () => {
  const f = await fixture();
  try {
    await f.child.evaluate(() => document.querySelector('ruffle-object').focus());
    await f.page.evaluate(() => __nokiaDispatchHandsetKey({ code: 'ArrowLeft', action: 'down' }));
    await f.child.waitForFunction(() => receivedKeys.length === 1);
    await f.page.evaluate(() => document.getElementById('top').focus());
    await f.page.evaluate(() => {
      __nokiaDispatchHandsetKey({ code: 'ArrowLeft', action: 'down' });
      __nokiaDispatchHandsetKey({ code: 'ArrowLeft', action: 'down', repeat: true, altKey: true });
      __nokiaDispatchHandsetKey({ code: 'ArrowLeft', action: 'up' });
    });
    await f.child.waitForFunction(() => receivedKeys.length === 3);
    assert.deepEqual(await f.child.evaluate(() => receivedKeys.map(event => [event.type, event.repeat])), [['keydown', false], ['keydown', true], ['keyup', false]]);
    assert.deepEqual(await f.page.evaluate(() => receivedKeys), []);
    // A child/sibling cannot send bridge commands upstream into the top document.
    await f.sibling.evaluate(() => parent.postMessage({ channel: 'nokia-ultra-handset-key-v1', code: 'KeyX', action: 'down' }, '*'));
    await f.page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
    assert.deepEqual(await f.page.evaluate(() => receivedKeys), []); assert.deepEqual(await f.sibling.evaluate(() => receivedKeys), []);
  } finally { await f.context.close(); }
});
