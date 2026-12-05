// Executes the actual document-start bridge; no Android/DOM event implementation is mocked into production.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const source = fs.readFileSync(path.join(__dirname, '../main/assets/browser/handset-keys.js'), 'utf8');

function fixture(parent) {
  const nodes = [], events = {}, messages = [];
  function node(tag) {
    const element = { tagName: tag.toUpperCase(), received: [], dispatchEvent(event) {
      this.received.push(event); return true;
    } };
    nodes.push(element); return element;
  }
  const body = node('body'), html = node('html');
  const document = { body, documentElement: html, activeElement: body,
    querySelectorAll(selector) { return nodes.filter(node => selector.split(',').includes(node.tagName.toLowerCase())); },
    createEvent() { return { initEvent(type, bubbles, cancelable) { Object.assign(this, { type, bubbles, cancelable }); } }; }
  };
  const window = { addEventListener(type, fn) { events[type] = fn; } };
  window.parent = parent || window;
  const context = vm.createContext({ window, document, Map,
    KeyboardEvent: class { constructor(type, options) { this.type = type; Object.assign(this, options); this.keyCode = this.which = 0; } }
  });
  vm.runInContext(source, context);
  const api = request => window.__nokiaDispatchHandsetKey(request);
  function wire(child) {
    const frame = node('iframe');
    frame.contentWindow = { postMessage(data) { messages.push(data); child.events.message({ source: window, data }); } };
    child.window.parent = window;
    return frame;
  }
  function press(code, options = {}) {
    assert.equal(api({ code, action: 'down', ...options }), true);
    assert.equal(api({ code, action: 'up', ...options }), true);
    return body.received.slice(-2);
  }
  return { node, body, html, document, window, api, press, events, messages, wire, context };
}

test('letters, digits and F1 through F24 derive fixed identities instead of trusting request fields', () => {
  const p = fixture();
  for (let i = 65; i <= 90; i++) {
    const [down, up] = p.press('Key' + String.fromCharCode(i), { key: 'INJECTED', keyCode: 1, location: 9 });
    assert.equal(down.key, String.fromCharCode(i + 32)); assert.equal(down.keyCode, i); assert.equal(down.location, 0);
    assert.equal(up.code, down.code); assert.equal(up.type, 'keyup');
  }
  for (let i = 0; i < 10; i++) assert.equal(p.press('Digit' + i)[0].keyCode, 48 + i);
  for (let i = 1; i <= 24; i++) {
    const [down] = p.press('F' + i); assert.equal(down.key, 'F' + i); assert.equal(down.keyCode, 111 + i);
  }
});

test('US Shift/CapsLock punctuation, modifier state and legacy hash/star mapping are normalized', () => {
  const p = fixture();
  for (const [shiftKey, capsLock, key] of [[false, false, 'a'], [true, false, 'A'], [false, true, 'A'], [true, true, 'a']])
    assert.equal(p.press('KeyA', { shiftKey, capsLock })[0].key, key);
  const shifted = { Backquote: '~', Minus: '_', Equal: '+', BracketLeft: '{', BracketRight: '}', Backslash: '|',
    Semicolon: ':', Quote: '"', Comma: '<', Period: '>', Slash: '?' };
  for (const [code, key] of Object.entries(shifted)) assert.equal(p.press(code, { shiftKey: true })[0].key, key);
  assert.equal(p.press('Digit3', { shiftKey: true })[0].key, '#');
  const [event] = p.press('KeyZ', { shiftKey: true, ctrlKey: true, altKey: true, metaKey: true,
    capsLock: true, numLock: false, scrollLock: true, fnKey: true, fnLock: true });
  for (const modifier of ['Shift', 'Control', 'Alt', 'Meta', 'CapsLock', 'ScrollLock', 'Fn', 'FnLock']) assert.equal(event.getModifierState(modifier), true);
  const [plain] = p.press('KeyX');
  for (const modifier of ['ScrollLock', 'Fn', 'FnLock']) assert.equal(plain.getModifierState(modifier), false);
  assert.equal(event.getModifierState('NumLock'), false); assert.equal(event.getModifierState('Bogus'), false);
  assert.equal(event.composed, true); assert.equal(event.bubbles, true); assert.equal(event.cancelable, true);
  p.api({ key: '#', action: 'down' }); p.api({ key: '#', action: 'up' });
  assert.equal(p.body.received.at(-2).key, '#'); assert.equal(p.body.received.at(-2).code, 'Digit3');
  p.api({ key: '*', action: 'down' }); p.api({ key: '*', action: 'up' });
  assert.equal(p.body.received.at(-2).code, 'NumpadMultiply');
});

test('sided modifiers, numpad navigation and extended standard code families are supported', () => {
  const p = fixture();
  for (const side of ['Left', 'Right']) for (const [modifier, keyCode] of [['Shift', 16], ['Control', 17], ['Alt', 18], ['Meta', side === 'Left' ? 91 : 92]]) {
    const [event] = p.press(modifier + side); assert.equal(event.key, modifier); assert.equal(event.keyCode, keyCode);
    assert.equal(event.location, side === 'Left' ? 1 : 2);
  }
  const navigation = ['Insert', 'End', 'ArrowDown', 'PageDown', 'ArrowLeft', 'Clear', 'ArrowRight', 'Home', 'ArrowUp', 'PageUp'];
  for (let i = 0; i < 10; i++) {
    const [number] = p.press('Numpad' + i, { numLock: true }); assert.equal(number.key, String(i)); assert.equal(number.location, 3);
    assert.equal(p.press('Numpad' + i, { numLock: false })[0].key, navigation[i]);
  }
  assert.equal(p.press('NumpadEnter')[0].location, 3); assert.equal(p.press('NumLock')[0].location, 3);
  assert.equal(p.press('NumpadDecimal', { numLock: false })[0].key, 'Delete');
  for (const code of ['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight', 'Escape', 'Tab', 'CapsLock', 'Space', 'Enter',
    'Backspace', 'Insert', 'Delete', 'Home', 'End', 'PageUp', 'PageDown', 'PrintScreen', 'ScrollLock', 'Pause', 'ContextMenu',
    'IntlBackslash', 'IntlRo', 'IntlYen', 'Convert', 'NonConvert', 'KanaMode', 'Lang1', 'Lang2', 'Lang3', 'Lang4', 'Lang5',
    'AudioVolumeMute', 'AudioVolumeDown', 'AudioVolumeUp', 'MediaPlayPause', 'MediaStop', 'MediaTrackNext', 'MediaTrackPrevious',
    'MediaSelect', 'MediaRecord', 'MediaRewind', 'MediaFastForward', 'Eject', 'BrowserBack', 'BrowserForward', 'BrowserRefresh',
    'BrowserStop', 'BrowserSearch', 'BrowserFavorites', 'BrowserHome', 'LaunchMail', 'LaunchApp1', 'LaunchApp2', 'Again', 'Undo',
    'Copy', 'Cut', 'Paste', 'Find', 'Open', 'Props', 'Select', 'Help', 'Power', 'Sleep', 'WakeUp', 'Fn', 'FnLock',
    'NumpadDivide', 'NumpadMultiply', 'NumpadAdd', 'NumpadSubtract', 'NumpadEqual', 'NumpadComma', 'NumpadParenLeft',
    'NumpadParenRight', 'NumpadBackspace', 'NumpadClear', 'NumpadClearEntry', 'NumpadHash', 'NumpadStar',
    'NumpadMemoryAdd', 'NumpadMemoryClear', 'NumpadMemoryRecall', 'NumpadMemoryStore', 'NumpadMemorySubtract']) {
    const [event] = p.press(code, { key: 'spoof', keyCode: 999, location: 999 });
    assert.equal(event.code, code); assert.notEqual(event.key, 'spoof'); assert.notEqual(event.keyCode, 999); assert.notEqual(event.location, 999);
  }
});

test('all explicit Java catalog identities agree with the fallback code catalog', () => {
  const java = fs.readFileSync(path.join(__dirname, '../main/java/com/nokia/ultra/BrowserKeyboard.java'), 'utf8');
  const p = fixture(); let count = 0;
  const quoted = '"(?:[^"\\\\]|\\\\.)*"';
  const rows = new RegExp('b\\.add\\(\\w+,\\s*(' + quoted + '),\\s*' + quoted + ',\\s*(' + quoted + '),\\s*(\\d+),\\s*(\\d+),', 'g');
  for (const match of java.matchAll(rows)) {
    const code = JSON.parse(match[1]), key = JSON.parse(match[2]);
    const [event] = p.press(code, { numLock: true });
    assert.equal(event.key, key, code); assert.equal(event.keyCode, Number(match[3]), code);
    assert.equal(event.location, Number(match[4]), code); count++;
  }
  assert.ok(count >= 100, 'must inspect the full explicit catalog rather than silently match zero entries');
});

test('one keydown, explicit repeats and one keyup stay on the initial local/shadow target', () => {
  const p = fixture(), first = p.node('input'), second = p.node('input');
  p.document.activeElement = first;
  p.api({ code: 'KeyA', action: 'down', repeat: true });
  p.api({ code: 'KeyA', action: 'down' });
  p.document.activeElement = second;
  p.api({ code: 'KeyA', action: 'down', repeat: true });
  p.api({ code: 'KeyA', action: 'up', repeat: true });
  p.api({ code: 'KeyA', action: 'up' });
  assert.deepEqual(first.received.map(event => [event.type, event.repeat]), [['keydown', false], ['keydown', true], ['keyup', false]]);
  assert.equal(second.received.length, 0);
  const player = p.node('ruffle-player'), canvas = p.node('canvas');
  player.shadowRoot = { activeElement: canvas, querySelector: () => canvas };
  p.document.activeElement = player;
  p.press('F24'); assert.equal(canvas.received.length, 2);
});

test('focused child routing recurses and pins release without local or sibling delivery', () => {
  const top = fixture(), child = fixture(), sibling = fixture(), grandchild = fixture();
  const frame = top.wire(child); top.wire(sibling);
  const nested = child.wire(grandchild);
  top.document.activeElement = frame; child.document.activeElement = nested;
  top.api({ code: 'ArrowUp', action: 'down', ctrlKey: true });
  top.document.activeElement = top.body; child.document.activeElement = child.body;
  top.api({ code: 'ArrowUp', action: 'down', repeat: true, ctrlKey: true });
  top.api({ code: 'ArrowUp', action: 'up' });
  assert.equal(top.body.received.length, 0); assert.equal(child.body.received.length, 0); assert.equal(sibling.body.received.length, 0);
  assert.deepEqual(grandchild.body.received.map(event => event.type), ['keydown', 'keydown', 'keyup']);
  assert.equal(grandchild.body.received[0].ctrlKey, true);
  assert.equal(top.messages.length, 3); assert.equal(child.messages.length, 3);
});

test('unfocused game chooses Ruffle before unrelated canvas or first child and never broadcasts', () => {
  const top = fixture(), child = fixture(); top.wire(child);
  const unrelated = top.node('canvas'), player = top.node('ruffle-object');
  const gameCanvas = { received: [], dispatchEvent(event) { this.received.push(event); } };
  player.shadowRoot = { querySelector: () => gameCanvas };
  top.press('F13');
  assert.equal(gameCanvas.received.length, 2); assert.equal(unrelated.received.length, 0);
  assert.equal(top.messages.length, 0); assert.equal(child.body.received.length, 0);
});

test('invalid identities/actions and non-parent window messages cannot dispatch events', () => {
  const top = fixture(), child = fixture(); top.wire(child);
  for (const request of [null, {}, { code: 'F25', action: 'down' }, { code: '__proto__', action: 'down' },
    { code: 'Bogus', key: 'ArrowUp', action: 'down' }, { code: 'KeyA', action: 'keypress' }, { key: 'not-a-key', action: 'down' }])
    assert.equal(top.api(request), false);
  const data = { channel: 'nokia-ultra-handset-key-v1', code: 'KeyA', action: 'down' };
  child.events.message({ source: {}, data }); top.events.message({ source: top.window, data });
  child.events.message({ source: top.window, data: { ...data, channel: 'other' } });
  assert.equal(top.body.received.length, 0); assert.equal(child.body.received.length, 0);
  child.events.message({ source: top.window, data });
  child.events.message({ source: top.window, data: { ...data, action: 'up' } });
  assert.equal(child.body.received.length, 2);
});

test('fallback Event construction preserves identity/modifiers without keypress or text editing', () => {
  const p = fixture(); vm.runInContext('KeyboardEvent = undefined', p.context);
  p.body.value = 'unchanged';
  const [down, up] = p.press('NumpadEnter', { shiftKey: true, metaKey: true });
  assert.equal(down.code, 'NumpadEnter'); assert.equal(down.keyCode, 13); assert.equal(down.which, 13);
  assert.equal(down.location, 3); assert.equal(down.shiftKey, true); assert.equal(down.metaKey, true);
  assert.equal(up.type, 'keyup'); assert.equal(up.getModifierState('Meta'), true);
  assert.equal(p.body.value, 'unchanged');
  assert.deepEqual(p.body.received.map(event => event.type), ['keydown', 'keyup']);
});
