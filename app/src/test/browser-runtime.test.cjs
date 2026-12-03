// Real packaged WASM validation plus non-privileged key-bridge behaviour.
// This does not render pixels, decode a movie or prove Android/Chromium playback.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const assets = path.join(__dirname, '../main/assets/browser');
const keyScript = fs.readFileSync(path.join(assets, 'handset-keys.js'), 'utf8');

for (const filename of fs.readdirSync(assets).filter(name => name.endsWith('.wasm'))) {
  test('packaged real WASM compiles and instantiates with stub imports: ' + filename, async () => {
    const bytes = fs.readFileSync(path.join(assets, filename));
    assert.equal(WebAssembly.validate(bytes), true);
    const module = await WebAssembly.compile(bytes);
    const imports = {};
    for (const entry of WebAssembly.Module.imports(module)) {
      assert.equal(entry.kind, 'function', 'unexpected import must be modeled explicitly');
      (imports[entry.module] ??= {})[entry.name] = () => undefined;
    }
    const instance = await WebAssembly.instantiate(module, imports);
    assert.ok(instance.exports.memory instanceof WebAssembly.Memory);
    assert.ok(Object.keys(instance.exports).length > 20);
  });
}

function frame() {
  const events = [], forwarded = [], listeners = {};
  const target = { dispatchEvent(event) { events.push(event); } };
  const parent = {};
  const window = { parent, frames: [{ postMessage(message, origin) { forwarded.push({ message, origin }); } }],
    addEventListener(name, callback) { listeners[name] = callback; } };
  const document = { activeElement: target, querySelectorAll() { return []; } };
  class KeyboardEvent { constructor(type, options) { this.type = type; Object.assign(this, options); } }
  const context = vm.createContext({ window, document, KeyboardEvent });
  vm.runInContext(keyScript, context);
  return { window, parent, events, forwarded, listeners, context };
}

test('bridge pairs DOM down/up and uses web keyCode values rather than Android codes', () => {
  const f = frame(), dispatch = f.window.__nokiaDispatchHandsetKey;
  assert.equal(dispatch({ key: 'ArrowUp', action: 'down' }), true);
  assert.equal(dispatch({ key: 'ArrowUp', action: 'up' }), true);
  assert.deepEqual(f.events.map(e => [e.type, e.keyCode]), [['keydown', 38], ['keyup', 38]]);
  for (const [key, code] of [['5', 53], ['Enter', 13], ['Backspace', 8], ['F1', 112], ['F2', 113]]) {
    dispatch({ key, action: 'down' });
    assert.equal(f.events.at(-1).keyCode, code);
  }
  dispatch({ key: '#', action: 'down' });
  assert.equal(f.events.at(-1).shiftKey, true);
});

test('frame messages accept only a parent, whitelisted keys and down/up; registration is idempotent', () => {
  const f = frame(), receive = f.listeners.message;
  const message = { channel: 'nokia-ultra-handset-key-v1', key: 'ArrowLeft', action: 'down' };
  receive({ source: {}, data: message });
  assert.equal(f.events.length, 0);
  receive({ source: f.parent, data: message });
  assert.equal(f.events.length, 1);
  assert.equal(f.forwarded.length, 1);
  for (const key of ['constructor', '__proto__', 'fetch', 'Power'])
    assert.equal(f.window.__nokiaDispatchHandsetKey({ key, action: 'down' }), false);
  assert.equal(f.window.__nokiaDispatchHandsetKey({ key: 'Enter', action: 'execute' }), false);
  const registered = f.window.__nokiaDispatchHandsetKey;
  vm.runInContext(keyScript, f.context);
  assert.equal(f.window.__nokiaDispatchHandsetKey, registered);
});

test('manual IME boundary and lifecycle close are wired without automatic or forced show calls', () => {
  const source = fs.readFileSync(path.join(__dirname, '../main/java/com/nokia/ultra/BrowserPanel.java'), 'utf8');
  assert.doesNotMatch(source, /setShowSoftInputOnFocus\(true\)|SHOW_FORCED|SHOW_IMPLICIT/);
  assert.match(source, /manualImeOpen \? super\.onCreateInputConnection\(info\) : null/);
  assert.match(source, /private void showPendingIme\(\)[\s\S]*?\|\| !manualImeOpen/);
  for (const hook of ['public void onPause()', 'public void destroy()', 'public boolean onBackPressed()']) {
    const at = source.indexOf(hook);
    assert.ok(at >= 0);
    assert.match(source.slice(at, at + 350), /closeManualIme\(\)/);
  }
});
