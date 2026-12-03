// Run: node --test app/src/test/browser-*.test.cjs (no Android build or npm packages).
// Execute the production bootstrap and the PACKAGED Ruffle detection, conversion, parameter,
// source registration and MutationObserver code. Only the visual/WASM player core is stubbed.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const assetDir = path.join(__dirname, '../main/assets/browser');
const bootstrap = fs.readFileSync(path.join(assetDir, 'ruffle-polyfill.js'), 'utf8');
const bundle = fs.readFileSync(path.join(assetDir, 'ruffle.js'), 'utf8');
const java = fs.readFileSync(path.join(__dirname, '../main/java/com/nokia/ultra/BrowserPanel.java'), 'utf8');
const publicPath = 'https://nokia-browser.local/assets/browser/';
function section(start, end) {
  const a = bundle.indexOf(start);
  const b = bundle.indexOf(end, a + start.length);
  assert.ok(a >= 0 && b > a, 'Bundled API changed: ' + start);
  return bundle.slice(a, b);
}
const nativeSource = [
  section('var FA=class', 'var jA='),
  section('var gj="application/x-shockwave-flash"', 'function Jr('),
  section('function Oj(', 'async function Wd('),
  section('function Ze(', 'function J6('),
  section('function Ra(', 'function rl('),
  section('function Wj(', 'var PA=function'),
  section('var dj=window.RufflePlayer', 'Yj.installRuffle("local");'),
  'll("local");',
].join('\n');

function page(url = 'https://games.example/arcade/index.html', config = {}) {
  const observers = [], timers = [], loads = [], scripts = [], errors = [];
  const registry = new Map();
  const document = { readyState: 'complete', baseURI: url, addEventListener() {} };
  function record(change) {
    for (const observer of observers) {
      const o = observer.options;
      if (!o || !(observer.target === change.target ||
          (o.subtree && observer.target.contains(change.target)))) continue;
      if (change.type === 'attributes' && (!o.attributes ||
          (o.attributeFilter && !o.attributeFilter.includes(change.attributeName)))) continue;
      if (change.type === 'childList' && !o.childList) continue;
      observer.records.push(change);
    }
  }
  function descendants(node, predicate) {
    return node.children.flatMap(child => [ ...(predicate(child) ? [child] : []),
      ...descendants(child, predicate) ]);
  }
  class Element {
    constructor(name = 'ruffle-player') {
      this.localName = name;
      this.parentNode = null;
      this.children = [];
      this.dataset = {};
      const attrs = this.attributes = [];
      attrs.getNamedItem = name => attrs.find(a => a.name === name.toLowerCase()) || null;
      attrs.setNamedItem = attr => this.setAttribute(attr.name, attr.value);
      attrs.removeNamedItem = name => this.removeAttribute(name);
    }
    get tagName() { return this.localName.toUpperCase(); }
    get nodeName() { return this.tagName; }
    get parentElement() { return this.parentNode instanceof Element ? this.parentNode : null; }
    get ownerDocument() { return document; }
    get isConnected() { return document.contains(this); }
    get nextSibling() {
      const children = this.parentNode?.children;
      return children?.[children.indexOf(this) + 1] || null;
    }
    contains(node) { return this === node || this.children.some(child => child.contains(node)); }
    setAttribute(name, value) {
      name = name.toLowerCase();
      const old = this.getAttribute(name);
      const attr = this.attributes.getNamedItem(name);
      if (attr) attr.value = String(value);
      else this.attributes.push({ name, value: String(value), specified: true });
      record({ type: 'attributes', target: this, attributeName: name });
      if (this.constructor.observedAttributes?.includes(name))
        this.attributeChangedCallback(name, old, String(value));
    }
    getAttribute(name) { return this.attributes.getNamedItem(name)?.value ?? null; }
    removeAttribute(name) {
      const index = this.attributes.findIndex(a => a.name === name);
      if (index >= 0) this.attributes.splice(index, 1);
      record({ type: 'attributes', target: this, attributeName: name });
    }
    appendChild(node) { return this.insertBefore(node, null); }
    insertBefore(node, next) {
      if (node.parentNode) node.parentNode.removeChild(node);
      const index = next ? this.children.indexOf(next) : this.children.length;
      assert.ok(index >= 0, 'Reference child exists');
      this.children.splice(index, 0, node);
      node.parentNode = this;
      record({ type: 'childList', target: this, addedNodes: [node], removedNodes: [] });
      if (node.localName === 'script') scripts.push(node);
      if (node.isConnected) node.connectedCallback?.();
      return node;
    }
    removeChild(node) {
      const index = this.children.indexOf(node);
      assert.ok(index >= 0);
      this.children.splice(index, 1);
      node.parentNode = null;
      record({ type: 'childList', target: this, addedNodes: [], removedNodes: [node] });
      return node;
    }
    remove() { this.parentNode?.removeChild(this); }
    replaceWith(other) {
      const parent = this.parentNode, next = this.nextSibling;
      parent.removeChild(this);
      parent.insertBefore(other, next);
    }
    getElementsByTagName(name) {
      // Native DOM collections are live; conversion removes nodes during iteration.
      const nodes = () => descendants(this, e => e.localName === name);
      return new Proxy([], { get: (_, key) => key === Symbol.iterator ?
        function* () { yield* nodes(); } : nodes()[key] });
    }
    querySelector(selector) {
      return descendants(this, node => selector.split(',').some(part => {
        const [_, tag, name] = part.trim().match(/^(\w+)(?:\[name='([^']+)'\])?$/) || [];
        return node.localName === tag && (!name || node.getAttribute('name') === name);
      }))[0] || null;
    }
    addEventListener() {}
  }
  class HTMLParamElement extends Element { constructor() { super('param'); } }
  class GA extends Element {
    connectedCallback() {}
    attributeChangedCallback() {}
    load(options) {
      loads.push({ element: this, options: { ...options },
        url: new URL(options.url, document.baseURI).href });
    }
  }
  class MutationObserver {
    constructor(callback) { this.callback = callback; this.records = []; observers.push(this); }
    observe(target, options) { this.target = target; this.options = options; }
    disconnect() { this.options = null; this.records = []; }
  }
  document.documentElement = new Element('html');
  document.head = new Element('head');
  document.body = new Element('body');
  document.contains = node => document.documentElement.contains(node);
  document.documentElement.appendChild(document.head);
  document.documentElement.appendChild(document.body);
  document.getElementsByTagName = name => document.documentElement.getElementsByTagName(name);
  document.createElement = name => {
    const ctor = registry.get(name);
    const element = ctor ? new ctor() : name === 'param' ? new HTMLParamElement() : new Element(name);
    element.localName = name;
    return element;
  };
  document.createAttribute = name => ({ name, value: '', specified: true });
  const window = { RufflePlayer: { config }, location: new URL(url),
    setTimeout(callback) { timers.push(callback); return timers.length; } };
  window.navigator = { plugins: { namedItem() { return null; } } };
  const context = vm.createContext({ window, document, URL, Element, HTMLParamElement, GA,
    MutationObserver, navigator: window.navigator,
    console: { warn() {}, error(...args) { errors.push(args.join(' ')); } },
    _: () => {}, SA: 'https://ruffle.rs', fA: false, vj: new URL(publicPath),
    jA: { versionNumber: '0.8.0', buildDate: '2026-11-19' },
    _e(name, ctor) { registry.set(name, ctor); return name; },
    Wa() {}, mA: {},
  });
  function run() { return vm.runInContext(bootstrap, context); }
  function loadScript() {
    const script = scripts.at(-1);
    vm.runInContext(nativeSource, context);
    script.onload();
  }
  function flush() {
    for (let turns = 0; turns < 40; turns++) {
      let changed = false;
      // Deliver mutation records as a microtask checkpoint before timer callbacks.
      for (const observer of [...observers]) if (observer.records.length) {
        const records = observer.records.splice(0);
        observer.callback(records); changed = true;
      }
      if (observers.some(o => o.records.length)) continue;
      const callbacks = timers.splice(0);
      callbacks.forEach(fn => fn());
      if (!changed && !callbacks.length) {
        assert.deepEqual(errors, []);
        return;
      }
    }
    assert.fail('Mutation loop or leaked rescans');
  }
  function element(name, attributes = {}, parent = document.body) {
    const node = document.createElement(name);
    Object.entries(attributes).forEach(([key, value]) => node.setAttribute(key, value));
    if (parent) parent.appendChild(node);
    return node;
  }
  return { document, window, observers, loads, scripts, run, loadScript, flush, element };
}

test('packaged source exposes polyfill and resolves both offline WASM variants from publicPath', () => {
  assert.match(bundle, /polyfill\(\)\{Qa\(\)\}/);
  assert.match(bundle, /readyState==="loading"\?document\.addEventListener\("readystatechange"/);
  assert.match(bundle, /window\.setTimeout\(this\.init\.bind\(this\),0\)/);
  const wasmFiles = [...bundle.matchAll(/"\.\/(ruffle_web[^"/]+\.wasm)"/g)];
  assert.equal(wasmFiles.length, 2, 'both pinned core variants must be covered');
  for (const match of wasmFiles) {
    const bytes = fs.readFileSync(path.join(assetDir, match[1]));
    assert.equal(bytes.subarray(0, 4).toString('hex'), '0061736d');
    assert.equal(new URL(match[1], publicPath).origin, 'https://nokia-browser.local');
  }
  assert.match(bundle, /new URL\(Oj\(window\.RufflePlayer\?\.config\?\?\{\}\),document\.baseURI\)/);
});

test('late bootstrap uses pinned local source once and preserves existing page configuration', () => {
  const p = page(undefined, { volume: 0.7, publicPath: 'https://remote.invalid/', polyfills: true });
  p.element('object', { data: 'game.swf', id: 'movie', width: '320', height: '240' });
  p.run(); p.run();
  assert.equal(p.scripts.length, 1);
  assert.equal(p.scripts[0].src, publicPath + 'ruffle.js');
  assert.equal(p.window.RufflePlayer.config.polyfills, false);
  assert.equal(p.window.RufflePlayer.config.publicPath, publicPath);
  assert.equal(p.window.RufflePlayer.config.volume, 0.7);
  p.loadScript(); p.flush(); p.run(); p.flush();
  assert.equal(p.loads.length, 1);
  assert.equal(p.loads[0].url, 'https://games.example/arcade/game.swf');
  const player = p.loads[0].element;
  assert.equal(player.localName, 'ruffle-object');
  for (const [name, value] of [['id', 'movie'], ['width', '320'], ['height', '240']])
    assert.equal(player.getAttribute(name), value);
  assert.equal(p.observers.length, 2, 'one bundle observer and one attribute bridge');
});

test('legacy classid/movie param and nested fallback embed load once in the original slot', () => {
  const p = page('http://old.example/games/index.htm');
  const before = p.element('p');
  const outer = p.element('object', { classid: 'clsid:D27CDB6E-AE6D-11cf-96B8-444553540000' });
  p.element('param', { name: 'movie', value: '../play.swf?stage=2' }, outer);
  p.element('param', { name: 'flashvars', value: 'name=中文&level=3' }, outer);
  p.element('param', { name: 'allowScriptAccess', value: 'sameDomain' }, outer);
  p.element('param', { name: 'base', value: '.' }, outer);
  p.element('embed', { src: '../play.swf?stage=2', type: 'application/x-shockwave-flash',
    width: '100%', height: '200', flashvars: 'name=中文&level=3' }, outer);
  const after = p.element('p');
  p.run(); p.loadScript(); p.flush();
  assert.equal(p.loads.length, 1);
  assert.equal(p.loads[0].url, 'http://old.example/play.swf?stage=2');
  assert.equal(p.loads[0].options.parameters, 'name=中文&level=3');
  assert.equal(p.window.RufflePlayer.config.upgradeToHttps, false);
  assert.equal(p.document.body.children[0], before);
  assert.equal(p.document.body.children[2], after);
  assert.equal(p.document.body.children[1].localName, 'object');
  assert.equal(p.loads[0].element.getAttribute('width'), '100%');
});

test('object params retain FlashVars, base, fullscreen and script-access decisions', () => {
  const p = page();
  const object = p.element('object', { type: 'application/x-shockwave-flash', style: 'float:left', width: '75%' });
  for (const [name, value] of Object.entries({ movie: 'play.swf', flashvars: 'x=1&y=two',
      base: '.', allowScriptAccess: 'sameDomain', allowFullScreen: 'true', wmode: 'transparent' }))
    p.element('param', { name, value }, object);
  p.run(); p.loadScript(); p.flush();
  assert.equal(p.loads.length, 1);
  assert.equal(p.loads[0].element.localName, 'ruffle-object');
  assert.equal(p.loads[0].options.parameters, 'x=1&y=two');
  assert.equal(p.loads[0].options.base, 'https://games.example/arcade/');
  assert.equal(p.loads[0].options.allowScriptAccess, true);
  assert.equal(p.loads[0].options.allowFullscreen, true);
  assert.equal(p.loads[0].options.wmode, 'transparent');
  assert.equal(p.loads[0].element.getAttribute('style'), 'float:left');
});

test('dynamic embedded subtrees are converted by the bundle without additional observers', () => {
  const p = page(); p.run(); p.loadScript(); p.flush();
  const wrapper = p.element('div', {}, null);
  p.element('embed', { src: '/endpoint?id=7', type: 'application/x-shockwave-flash',
    flashvars: 'dynamic=true' }, wrapper);
  p.document.body.appendChild(wrapper); p.flush();
  assert.equal(p.loads.length, 1);
  assert.equal(p.loads[0].url, 'https://games.example/endpoint?id=7');
  assert.equal(p.loads[0].options.parameters, 'dynamic=true');
  assert.equal(p.loads[0].element.localName, 'ruffle-embed');
  assert.equal(p.observers.length, 2);
});

test('late src/data/type and movie param insertion or mutation are picked up without loops', () => {
  const p = page();
  const embed = p.element('embed');
  const object = p.element('object');
  const paramObject = p.element('object');
  const param = p.element('param', { name: 'movie', value: '' }, paramObject);
  const appendObject = p.element('object');
  p.run(); p.loadScript(); p.flush();
  assert.equal(p.loads.length, 0);
  embed.setAttribute('src', 'late.swf');
  object.setAttribute('data', '/download?id=3');
  object.setAttribute('type', 'application/x-shockwave-flash');
  param.setAttribute('value', 'param.swf');
  p.element('param', { name: 'movie', value: 'added.swf' }, appendObject);
  p.flush();
  assert.equal(p.loads.length, 4);
  assert.equal(p.observers.length, 2);
  assert.equal(new Set(p.loads.map(l => l.url)).size, 4);
  p.flush(); assert.equal(p.loads.length, 4);
});

test('non-Flash media and audio/video fallbacks remain untouched', () => {
  const p = page();
  const pdf = p.element('object', { data: 'guide.pdf', type: 'application/pdf' });
  const image = p.element('embed', { src: 'photo.png', type: 'image/png' });
  const video = p.element('video');
  const fallback = p.element('object', { data: 'fallback.swf' }, video);
  p.run(); p.loadScript(); p.flush();
  assert.equal(p.loads.length, 0);
  assert.equal(pdf.parentNode, p.document.body);
  assert.equal(image.parentNode, p.document.body);
  assert.equal(fallback.parentNode, video);
});

test('failed script load can retry at page finished; duplicate injection while loading is inert', () => {
  const p = page(); p.run(); p.run();
  assert.equal(p.scripts.length, 1);
  p.scripts[0].onerror();
  assert.equal(p.window.__nokiaOfflineRuffle.status, 'failed');
  p.run(); assert.equal(p.scripts.length, 2);
  p.loadScript(); p.flush();
  assert.equal(p.window.__nokiaOfflineRuffle.status, 'ready');
});

test('SAF html uses its own base URL and WebView keeps strict file/TLS boundaries', () => {
  const p = page('https://nokia-browser.local/local/folder/index.html');
  p.element('embed', { src: 'movie.swf' });
  p.run(); p.loadScript(); p.flush();
  assert.equal(p.loads[0].url, 'https://nokia-browser.local/local/folder/movie.swf');
  for (const setting of ['AllowFileAccess', 'AllowFileAccessFromFileURLs', 'AllowUniversalAccessFromFileURLs'])
    assert.match(java, new RegExp('settings\\.set' + setting + '\\(false\\)'));
  assert.doesNotMatch(java, /onReceivedSslError|\.proceed\(\)|addJavascriptInterface\(/);
  assert.match(java, /onPageCommitVisible[\s\S]*?injectRufflePolyfill\(v, url\)/);
  assert.match(java, /onPageFinished[\s\S]*?injectRufflePolyfill\(v, url\)/);
  assert.match(java, /readBrowserAsset\("ruffle-polyfill\.js"\)/);
  assert.match(java, /private void injectRufflePolyfill[\s\S]*?isBuiltInPlayerUrl\(url\)[\s\S]*?isSwfUrl\(url\)/);
  assert.match(java, /setBuiltInZoomControls\(true\)/);
  assert.match(java, /setScaleX\(1f \/ rendererDensity\)/);
});


test('document-start publishes legacy Flash detection synchronously before the runtime loads', () => {
  const p = page(); p.run();
  const plugin = p.window.navigator.plugins.namedItem('Shockwave Flash');
  assert.equal(plugin.description, 'Shockwave Flash 32.0 r0');
  assert.equal(p.window.navigator.mimeTypes['application/x-shockwave-flash'].enabledPlugin, plugin);
  assert.equal(p.window.RufflePlayer.config.favorFlash, false);
  assert.equal(p.loads.length, 0, 'capability shim does not pretend a movie was rendered');
  assert.match(java, /WebViewFeature\.isFeatureSupported\(WebViewFeature\.DOCUMENT_START_SCRIPT\)/);
  assert.match(java, /WebViewCompat\.addDocumentStartJavaScript\([\s\S]*?Collections\.singleton\("\*"\)/);
});

test('document-start tolerates a parser document without html/head and attaches only once', () => {
  const p = page();
  const root = p.document.documentElement, head = p.document.head;
  p.document.documentElement = null; p.document.head = null;
  p.run();
  assert.equal(p.scripts.length, 0);
  assert.ok(p.window.navigator.plugins.namedItem('Shockwave Flash'));
  p.document.documentElement = root; p.document.head = head;
  p.observers[0].callback([]);
  assert.equal(p.scripts.length, 1);
  p.loadScript(); p.flush(); p.run();
  assert.equal(p.scripts.length, 1);
  assert.equal(p.window.__nokiaOfflineRuffle.status, 'ready');
});
