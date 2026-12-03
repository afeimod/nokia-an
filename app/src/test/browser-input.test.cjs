// Run directly with `node --test app/src/test/browser-input.test.cjs`; no Android build needed.
// Execute the actual Java-embedded scripts against a minimal DOM, including native value setters.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(
  path.join(__dirname, '../main/java/com/nokia/ultra/BrowserPanel.java'), 'utf8');
const scripts = {};
for (const name of ['WEB_INPUT_HELPERS', 'WEB_ZOOM_SCRIPT', 'WEB_INPUT_LIST_SCRIPT', 'WEB_INPUT_EDIT_SCRIPT', 'WEB_INPUT_APPLY_SCRIPT']) {
  const expression = source.match(new RegExp('private static final String ' + name + '\\s*=([\\s\\S]*?);\\n'))?.[1];
  assert.ok(expression, 'Missing production script: ' + name);
  let rest = expression;
  scripts[name] = '';
  while (rest.trim()) {
    rest = rest.replace(/^\s*\+?\s*/, '');
    const token = rest.match(/^("(?:[^"\\]|\\.)*"|WEB_INPUT_HELPERS)/)?.[1];
    assert.ok(token, 'Unsupported script expression: ' + rest);
    scripts[name] += token === 'WEB_INPUT_HELPERS' ? scripts.WEB_INPUT_HELPERS : JSON.parse(token);
    rest = rest.slice(token.length);
  }
}

function page() {
  const listeners = {};
  const fields = [];
  const metas = [];
  const observers = [];
  const document = {
    activeElement: null,
    documentElement: { contains: e => fields.includes(e) && e.connected !== false },
    addEventListener: (name, fn) => { listeners[name] = fn; },
    querySelectorAll: selector => selector === 'meta' ? metas : fields,
  };
  class Element {
    constructor(tagName, type = 'text', attrs = {}) {
      this.ownerDocument = document;
      this.tagName = tagName.toUpperCase();
      this.type = type;
      this.attrs = attrs;
      this.events = [];
      this._value = '';
      this.textContent = '';
      fields.push(this);
    }
    getAttribute(name) { return this.attrs[name] ?? null; }
    getClientRects() { return this.hidden ? [] : [{}]; }
    dispatchEvent(event) { this.events.push(event.type); }
  }
  class HTMLInputElement extends Element {
    constructor(type = 'text', attrs) { super('input', type, attrs); }
    get value() { return this._value; }
    set value(value) { this._value = value; }
  }
  class HTMLTextAreaElement extends Element {
    constructor(attrs) { super('textarea', 'textarea', attrs); }
    get value() { return this._value; }
    set value(value) { this._value = value; }
  }
  class MutationObserver {
    constructor(callback) { this.callback = callback; observers.push(this); }
    observe() {}
  }
  const context = vm.createContext({
    window: { MutationObserver }, MutationObserver, document, HTMLInputElement, HTMLTextAreaElement,
    Event: class { constructor(type) { this.type = type; } },
  });
  const run = code => vm.runInContext(code, context);
  const list = () => JSON.parse(JSON.stringify(run(scripts.WEB_INPUT_LIST_SCRIPT)));
  const edit = (index, token) => run(scripts.WEB_INPUT_EDIT_SCRIPT + '(' + index + ',' + token + ')');
  const apply = (value, token) => run(scripts.WEB_INPUT_APPLY_SCRIPT + '(' + JSON.stringify(value) + ',' + token + ')');
  return { document, fields, metas, observers, listeners, Element, HTMLInputElement, HTMLTextAreaElement, run, list, edit, apply };
}

test('lists only visible enabled text editors and never uses passwords as labels', () => {
  const p = page();
  const input = new p.HTMLInputElement('text', { 'aria-label': '  姓名\n 输入 ' });
  const secret = new p.HTMLInputElement('password');
  secret.value = 'do-not-display';
  new p.HTMLInputElement('checkbox');
  new p.HTMLInputElement('file');
  new p.HTMLInputElement('text').hidden = true;
  new p.HTMLInputElement('text').readOnly = true;
  new p.HTMLInputElement('text').disabled = true;
  const textarea = new p.HTMLTextAreaElement({ placeholder: '备注' });
  const result = p.list();
  assert.deepEqual(result.items, [' 姓名 输入 ', '输入框 2', '备注']);
  assert.equal(result.selected, -1);
  assert.equal(p.edit(0, result.token).value, input.value);
  assert.equal(p.edit(2, result.token).multiline, true);
  assert.equal(p.edit(2, result.token).value, textarea.value);
});

test('remembers a focused editor after a native menu removes DOM focus', () => {
  const p = page();
  new p.HTMLInputElement();
  const wanted = new p.HTMLInputElement('email');
  p.run('(function(){' + scripts.WEB_INPUT_HELPERS + '})()');
  p.listeners.focusin({ target: wanted });
  p.document.activeElement = null;
  const result = p.list();
  assert.equal(result.selected, 1);
  assert.equal(p.edit(1, result.token).type, 'email');
});

test('applies quoted Unicode using the native setter and sends one input/change pair', () => {
  const p = page();
  const input = new p.HTMLInputElement();
  let trackedWrites = 0;
  Object.defineProperty(input, 'value', {
    get() { return this._value; },
    set(value) { trackedWrites++; this._value = value; },
  });
  const fields = p.list();
  p.edit(0, fields.token);
  const value = '中文 "quoted" \\ line\n<script>literal only</script>';
  assert.equal(p.apply(value, fields.token), true);
  assert.equal(input.value, value);
  assert.equal(trackedWrites, 0);
  assert.deepEqual(input.events, ['input', 'change']);
});

test('supports multiline textarea and plain-text contenteditable without executing markup', () => {
  const p = page();
  const textarea = new p.HTMLTextAreaElement();
  const editable = new p.Element('div');
  editable.isContentEditable = true;
  const child = new p.Element('span');
  child.isContentEditable = true;
  child.parentElement = editable;
  p.document.activeElement = child;
  const fields = p.list();
  assert.equal(fields.items.length, 2);
  assert.equal(fields.selected, 1);
  assert.equal(p.edit(0, fields.token).multiline, true);
  assert.equal(p.apply('one\ntwo', fields.token), true);
  assert.equal(textarea.value, 'one\ntwo');
  assert.equal(p.edit(1, fields.token).multiline, true);
  assert.equal(p.apply('<img src=x onerror=alert(1)>', fields.token), true);
  assert.equal(editable.textContent, '<img src=x onerror=alert(1)>');
});

test('rejects obsolete selections, detached fields and fields made read-only before confirmation', () => {
  const p = page();
  const input = new p.HTMLInputElement();
  const first = p.list();
  p.edit(0, first.token);
  const newer = p.list();
  assert.equal(p.edit(0, first.token), null);
  assert.equal(p.apply('stale', first.token), false);
  p.edit(0, newer.token);
  input.readOnly = true;
  assert.equal(p.apply('forbidden', newer.token), false);
  input.readOnly = false;
  input.connected = false;
  assert.equal(p.apply('detached', newer.token), false);
  assert.equal(p.edit(0, newer.token), null);
  assert.equal(input.value, '');
  assert.deepEqual(input.events, []);
});

function viewport(p, content, name = 'viewport') {
  const attributes = { name, content };
  const meta = {
    writes: 0,
    getAttribute: key => attributes[key] ?? null,
    setAttribute(key, value) { attributes[key] = value; this.writes++; },
  };
  p.metas.push(meta);
  return meta;
}

function configureZoom(p) {
  return p.run('(function(){' + scripts.WEB_INPUT_HELPERS + scripts.WEB_ZOOM_SCRIPT + '})()');
}

test('unlocks restrictive viewport zoom while preserving layout and initial scale', () => {
  const p = page();
  const meta = viewport(p, 'width=device-width, initial-scale=1; USER-SCALABLE=no, maximum-scale=1, minimum-scale=1, viewport-fit=cover');
  const unrelated = viewport(p, 'unchanged', 'description');
  configureZoom(p);
  assert.equal(meta.getAttribute('content'), 'width=device-width,initial-scale=1,viewport-fit=cover,user-scalable=yes,maximum-scale=10');
  assert.equal(unrelated.getAttribute('content'), 'unchanged');
  assert.equal(unrelated.writes, 0);
});

test('viewport normalization is idempotent and observes later viewport changes', () => {
  const p = page();
  const meta = viewport(p, 'width=980,initial-scale=0.5,user-scalable=no');
  configureZoom(p);
  configureZoom(p);
  assert.equal(meta.writes, 1);
  assert.equal(p.observers.length, 1);
  meta.setAttribute('content', 'width=980,initial-scale=0.5,maximum-scale=1');
  p.observers[0].callback();
  assert.equal(meta.getAttribute('content'), 'width=980,initial-scale=0.5,user-scalable=yes,maximum-scale=10');
  const writes = meta.writes;
  p.observers[0].callback();
  assert.equal(meta.writes, writes);
});

test('desktop pages without viewport retain their overview layout and later metas are unlocked', () => {
  const p = page();
  configureZoom(p);
  assert.equal(p.metas.length, 0);
  const meta = viewport(p, 'width=device-width,initial-scale=1,user-scalable=no');
  p.observers[0].callback();
  assert.equal(meta.getAttribute('content'), 'width=device-width,initial-scale=1,user-scalable=yes,maximum-scale=10');
});
