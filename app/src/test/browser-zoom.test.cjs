// Execute the shipped viewport asset, with queued MutationObserver/rAF semantics; no Android UI claim.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const test = require('node:test');
const source = fs.readFileSync(path.join(__dirname, '../main/assets/browser/page-zoom.js'), 'utf8');

function page(contents = []) {
  const observers = [], frames = [], scrolls = [];
  let writes = 0;
  const notify = record => {
    for (const observer of observers) {
      if (observer.enabled && (record.type !== 'attributes' || ['name', 'content', 'style'].includes(record.attributeName))) {
        observer.records.push(record);
      }
    }
  };
  class Style {
    constructor(node) { this.node = node; this.values = new Map(); }
    getPropertyValue(name) { return this.values.get(name)?.value || ''; }
    getPropertyPriority(name) { return this.values.get(name)?.priority || ''; }
    setProperty(name, value, priority = '') {
      if (name === 'overflow') {
        this.setProperty('overflow-x', value, priority); this.setProperty('overflow-y', value, priority); return;
      }
      this.values.set(name, { value, priority });
      if (this.node.isConnected) { writes++; notify({ type: 'attributes', target: this.node, attributeName: 'style' }); }
    }
    removeProperty(name) {
      const value = this.getPropertyValue(name); this.values.delete(name);
      if (this.node.isConnected) { writes++; notify({ type: 'attributes', target: this.node, attributeName: 'style' }); }
      return value;
    }
  }
  class Element {
    constructor(tag) { this.tagName = tag.toUpperCase(); this.attributes = {}; this.children = []; this.parentNode = null; this.style = new Style(this); }
    get isConnected() { return this === root || !!this.parentNode?.isConnected; }
    getAttribute(name) { return Object.hasOwn(this.attributes, name) ? this.attributes[name] : null; }
    setAttribute(name, value) {
      const oldValue = this.getAttribute(name); this.attributes[name] = String(value);
      if (this.isConnected) { writes++; notify({ type: 'attributes', target: this, attributeName: name, oldValue }); }
    }
    removeAttribute(name) {
      const oldValue = this.getAttribute(name); delete this.attributes[name];
      if (this.isConnected) { writes++; notify({ type: 'attributes', target: this, attributeName: name, oldValue }); }
    }
    appendChild(node) {
      if (node.parentNode) node.parentNode.removeChild(node);
      this.children.push(node); node.parentNode = this;
      if (this.isConnected) { writes++; notify({ type: 'childList', target: this, addedNodes: [node], removedNodes: [] }); }
      return node;
    }
    removeChild(node) {
      assert.ok(this.children.includes(node));
      this.children.splice(this.children.indexOf(node), 1); node.parentNode = null;
      if (this.isConnected) { writes++; notify({ type: 'childList', target: this, addedNodes: [], removedNodes: [node] }); }
      return node;
    }
    contains(node) { return node === this || this.children.some(child => child.contains(node)); }
    querySelectorAll(selector) {
      const tags = selector.toUpperCase().split(',');
      return this.children.flatMap(child => [...(tags.includes(child.tagName) ? [child] : []), ...child.querySelectorAll(selector)]);
    }
  }
  const root = new Element('html'); root.clientWidth = 352;
  const head = root.appendChild(new Element('head'));
  const body = root.appendChild(new Element('body'));
  const document = { documentElement: root, head, body, createElement: tag => new Element(tag), querySelectorAll: s => root.querySelectorAll(s) };
  class MutationObserver {
    constructor(callback) { this.callback = callback; this.records = []; this.enabled = false; observers.push(this); }
    observe() { this.enabled = true; }
    disconnect() { this.enabled = false; this.records = []; }
  }
  const events = {};
  const window = {
    addEventListener(name, fn) { (events[name] ||= []).push(fn); },
    MutationObserver, innerWidth: 352, innerHeight: 416, scrollX: 0, scrollY: 0,
    visualViewport: { width: 352, height: 416, scale: 1, pageLeft: 0, pageTop: 0 },
    requestAnimationFrame: fn => frames.push(fn),
    scrollTo: (x, y) => { scrolls.push([x, y]); window.scrollX = x; window.scrollY = y; },
  };
  const meta = (content, name = 'viewport', parent = head) => {
    const node = new Element('meta'); node.setAttribute('name', name);
    if (content !== null) node.setAttribute('content', content);
    parent.appendChild(node); return node;
  };
  const originals = contents.map(content => meta(content));
  const context = vm.createContext({ window, document });
  const install = () => vm.runInContext(source, context);
  writes = 0; install();
  const flush = () => {
    for (let round = 0; round < 20; round++) {
      let didWork = false;
      for (const observer of observers) if (observer.records.length) {
        const records = observer.records.splice(0); observer.callback(records); didWork = true;
      }
      if (!didWork) return;
    }
    assert.fail('observer feedback loop');
  };
  const runFrames = () => { for (const fn of frames.splice(0)) fn(); };
  return { window, document, root, head, originals, meta, install, observers, frames, scrolls, flush, runFrames, events,
    get writes() { return writes; }, get zoom() { return window.NokiaPageZoom; } };
}
function properties(node) {
  return Object.fromEntries((node.getAttribute('content') || '').split(/[,;]/).map(part => part.trim().split(/\s*=\s*/)).filter(pair => pair.length === 2));
}

test('document-start installation is idempotent and performs zero layout writes or observation', () => {
  const p = page(['width=device-width,initial-scale=1,user-scalable=no']);
  const api = p.zoom; p.install(); p.install();
  assert.equal(p.zoom, api); assert.equal(p.writes, 0); assert.equal(p.observers.length, 0);
  assert.equal(p.zoom.getState().active, false);
});

test('a page without viewport remains untouched until explicit user zoom and reset removes created meta', () => {
  const p = page();
  assert.equal(p.document.querySelectorAll('meta').length, 0); assert.equal(p.writes, 0);
  assert.equal(p.zoom.apply(.5, .5, .5), true);
  const node = p.document.querySelectorAll('meta')[0];
  assert.equal(properties(node).width, '704'); assert.equal(properties(node)['initial-scale'], '0.5');
  p.zoom.reset(); assert.equal(p.document.querySelectorAll('meta').length, 0);
  p.runFrames(); assert.equal(p.scrolls.length, 0);
});

test('intentional native unlock preserves width, initial-scale and viewport-fit and restores exact string', () => {
  const original = 'width=980; initial-scale=0.8, viewport-fit=cover, user-scalable=no, maximum-scale=1';
  const p = page([original]); p.zoom.unlock();
  const actual = properties(p.originals[0]);
  assert.equal(actual.width, '980'); assert.equal(actual['initial-scale'], '0.8');
  assert.equal(actual['viewport-fit'], 'cover'); assert.equal(actual['user-scalable'], 'yes');
  assert.equal(actual['minimum-scale'], '0.25'); assert.equal(actual['maximum-scale'], '10');
  p.zoom.reset(); assert.equal(p.originals[0].getAttribute('content'), original);
});

test('forced viewport uses original CSS width and page scale without CSS or Android view zoom', () => {
  const p = page(['width=device-width,viewport-fit=cover']); p.root.clientWidth = 980; p.window.visualViewport.scale = .8;
  p.zoom.apply(.5, .25, .75);
  const actual = properties(p.originals[0]);
  assert.equal(actual.width, '1960'); assert.equal(actual['initial-scale'], '0.4');
  assert.equal(actual['minimum-scale'], '0.4'); assert.equal(actual['maximum-scale'], '0.4');
  assert.equal(actual['viewport-fit'], 'cover');
  p.root.clientWidth = 1960; p.window.visualViewport.scale = .4;
  p.zoom.apply(.25); assert.equal(properties(p.originals[0]).width, '3920');
  assert.equal(properties(p.originals[0])['initial-scale'], '0.2');
  assert.doesNotMatch(source, /\.style\s*\.\s*(?:zoom|transform)\s*=/);
});

test('all duplicate viewport declarations are controlled while retaining their independent properties', () => {
  const originals = ['width=device-width,viewport-fit=cover,user-scalable=no', 'width=980,initial-scale=.8,interactive-widget=resizes-content'];
  const p = page(originals); p.zoom.apply(2);
  for (const node of p.originals) { assert.equal(properties(node).width, '352'); assert.equal(properties(node)['initial-scale'], '2'); }
  assert.equal(properties(p.originals[0])['viewport-fit'], 'cover');
  assert.equal(properties(p.originals[1])['interactive-widget'], 'resizes-content');
  p.zoom.reset(); p.originals.forEach((node, i) => assert.equal(node.getAttribute('content'), originals[i]));
});

test('page viewport overwrites are reasserted without corrupting the original reset snapshot', () => {
  const original = 'width=980,maximum-scale=1,user-scalable=no';
  const p = page([original]); p.zoom.apply(.5);
  p.originals[0].setAttribute('content', 'width=10,user-scalable=no'); p.flush();
  assert.equal(properties(p.originals[0]).width, '704');
  assert.equal(properties(p.originals[0])['user-scalable'], 'yes');
  p.zoom.reset(); assert.equal(p.originals[0].getAttribute('content'), original);
});

test('late and nested viewport additions are taken over and restored to authored values', () => {
  const p = page(['width=device-width']); p.zoom.apply(.5);
  const container = p.document.createElement('div');
  const late = p.meta('width=999,viewport-fit=contain', 'VIEWPORT', container); p.head.appendChild(container); p.flush();
  assert.equal(properties(late).width, '704'); assert.equal(properties(late)['viewport-fit'], 'contain');
  p.zoom.reset(); assert.equal(late.getAttribute('content'), 'width=999,viewport-fit=contain'); assert.equal(late.getAttribute('name'), 'VIEWPORT');
});

test('a dynamically overwritten or removed synthetic viewport is replaced and every synthetic node is removed on reset', () => {
  const p = page(); p.zoom.apply(.5); const first = p.document.querySelectorAll('meta')[0];
  first.setAttribute('content', 'user-scalable=no'); p.flush(); assert.equal(properties(first).width, '704');
  p.head.removeChild(first); p.flush(); const second = p.document.querySelectorAll('meta')[0];
  assert.ok(second); assert.notEqual(second, first);
  p.head.appendChild(first); p.flush(); p.zoom.reset(); assert.equal(p.document.querySelectorAll('meta').length, 0);
});

test('removed and reinserted authored viewport keeps its original reset snapshot', () => {
  const original = 'width=980,user-scalable=no'; const p = page([original]); p.zoom.apply(.5);
  p.head.removeChild(p.originals[0]); p.flush(); p.head.appendChild(p.originals[0]); p.flush();
  p.zoom.reset(); assert.equal(p.document.querySelectorAll('meta').length, 1);
  assert.equal(p.originals[0].getAttribute('content'), original);
});

test('consecutive apply callbacks retain only the latest scroll anchor and reset invalidates pending work', () => {
  const p = page(['width=device-width']);
  p.zoom.apply(.5, .25, .75); p.zoom.apply(.4, .5, .5); assert.equal(p.frames.length, 2);
  p.window.visualViewport.width = 880; p.window.visualViewport.height = 1040; p.runFrames();
  assert.equal(p.scrolls.length, 1); assert.deepEqual(p.scrolls[0], [-264, -312]);
  p.zoom.apply(.3); p.zoom.reset(); p.runFrames(); assert.equal(p.scrolls.length, 1);
});

test('bounds, invalid input and scale-one reset are safe and observers stop after reset', () => {
  const p = page([null]); assert.equal(p.zoom.apply(NaN), false); assert.equal(p.writes, 0);
  p.zoom.apply(100); assert.equal(p.zoom.getZoom(), 10);
  p.zoom.apply(-5); assert.equal(p.zoom.getZoom(), .25);
  p.zoom.apply(1); assert.equal(p.zoom.getState().active, false);
  assert.equal(p.originals[0].getAttribute('content'), null);
  assert.ok(p.observers.every(observer => !observer.enabled));
  p.originals[0].setAttribute('content', 'width=123'); p.flush(); assert.equal(properties(p.originals[0]).width, '123');
});

test('viewport reset preserves unrelated meta values and zoom installation does not need a DOM head', () => {
  const p = page(['width=device-width']); const unrelated = p.meta('dark', 'color-scheme'); p.zoom.apply(.5);
  unrelated.setAttribute('content', 'light'); p.flush(); p.zoom.reset(); assert.equal(unrelated.getAttribute('content'), 'light');
  const q = page(); q.document.head = null; q.zoom.apply(2); assert.equal(q.document.querySelectorAll('meta').length, 1);
  q.zoom.reset(); assert.equal(q.document.querySelectorAll('meta').length, 0);
});


test('magnification keeps the original layout canvas so visual viewport can pan horizontally', () => {
  const p = page(['width=device-width,user-scalable=no']);
  p.root.clientWidth = 980; p.window.visualViewport.scale = .36;
  p.zoom.apply(2);
  const value = properties(p.originals[0]);
  assert.equal(value.width, '980'); assert.equal(value['initial-scale'], '0.72');
  p.zoom.apply(4); assert.equal(properties(p.originals[0]).width, '980');
  p.zoom.apply(.5); assert.equal(properties(p.originals[0]).width, '1960');
  p.zoom.reset(); assert.equal(p.originals[0].getAttribute('content'), 'width=device-width,user-scalable=no');
});

test('multi-touch activation guard blocks trusted pointer clicks and permits keyboard, page script and fresh taps', () => {
  const p = page();
  function click(isTrusted = true, detail = 1) {
    const event = {type:'click',isTrusted,detail,preventDefault(){this.blocked=true},stopImmediatePropagation(){this.stopped=true}};
    p.events.click.forEach(fn=>fn(event)); return !!event.blocked;
  }
  assert.equal(click(),false);
  p.zoom.suppressTap(true); assert.equal(click(),true);
  assert.equal(click(true,0),false); assert.equal(click(false),false);
  p.zoom.suppressTap(false); assert.equal(click(),true);
  p.zoom.suppressTap(null); assert.equal(click(),false);
  assert.equal(p.writes,0);
});


test('explicit magnification unlocks fixed-width root/body scrolling and restores priorities without losing unrelated styles', () => {
  const p = page(['width=980,user-scalable=no']); p.root.clientWidth = 980;
  const nodes = [p.root, p.document.body];
  for (const node of nodes) {
    node.style.setProperty('overflow', 'hidden', 'important');
    node.style.setProperty('touch-action', 'none', 'important');
    node.style.setProperty('width', '980px');
  }
  const before = p.writes; p.install(); assert.equal(p.writes, before);
  p.zoom.apply(3);
  assert.equal(properties(p.originals[0]).width, '980');
  for (const node of nodes) for (const name of ['overflow-x', 'overflow-y', 'touch-action']) {
    assert.equal(node.style.getPropertyValue(name), 'auto');
    assert.equal(node.style.getPropertyPriority(name), 'important');
  }
  p.document.body.style.setProperty('color', 'red');
  p.document.body.style.setProperty('overflow-x', 'clip', 'important'); p.flush();
  assert.equal(p.document.body.style.getPropertyValue('overflow-x'), 'auto');
  p.zoom.reset();
  for (const node of nodes) {
    assert.equal(node.style.getPropertyValue('overflow-x'), 'hidden');
    assert.equal(node.style.getPropertyValue('overflow-y'), 'hidden');
    assert.equal(node.style.getPropertyValue('touch-action'), 'none');
    assert.equal(node.style.getPropertyPriority('overflow-x'), 'important');
    assert.equal(node.style.getPropertyPriority('touch-action'), 'important');
    assert.equal(node.style.getPropertyValue('width'), '980px');
  }
  assert.equal(p.document.body.style.getPropertyValue('color'), 'red');
});

test('reset removes pan overrides absent before zoom and handles a late replacement body', () => {
  const p = page(); p.zoom.apply(2);
  const oldBody = p.document.body; p.root.removeChild(oldBody);
  const body = p.document.createElement('body'); body.style.setProperty('touch-action', 'none');
  p.document.body = body; p.root.appendChild(body); p.flush();
  assert.equal(body.style.getPropertyValue('touch-action'), 'auto');
  p.zoom.reset();
  for (const node of [p.root, oldBody]) for (const name of ['overflow-x', 'overflow-y', 'touch-action'])
    assert.equal(node.style.getPropertyValue(name), '');
  assert.equal(body.style.getPropertyValue('touch-action'), 'none');
  assert.equal(body.style.getPropertyValue('overflow-x'), '');
});
