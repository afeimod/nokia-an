// Run: node --test app/src/test/browser-*.test.cjs (no Android build or npm packages).
// Execute the actual production flash-bootstrap.js in a small DOM/event fixture.
// Script fetch/initialization and player APIs are controlled test doubles: this suite does
// not run Ruffle's polyfill conversion, custom elements, rendering, audio or WASM playback.
// Runtime asset integrity and WASM compilation are independently checked below.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');
const assetDir = path.join(__dirname, '../main/assets/browser');
const bootstrap = fs.readFileSync(path.join(assetDir, 'flash-bootstrap.js'), 'utf8');
const bundle = fs.readFileSync(path.join(assetDir, 'anwind-ruffle/ruffle.js'), 'utf8');
const java = fs.readFileSync(path.join(__dirname, '../main/java/com/nokia/ultra/BrowserPanel.java'), 'utf8');
const publicPath = 'https://nokia-browser.local/assets/browser/anwind-ruffle/';
function page(url = 'https://games.example/arcade/index.html', config = {}) {
  const observers = [], timers = [], scripts = [], errors = [], logs = [], events = {}, documentEvents = {};
  const dispatchedEvents = [], insertions = [];
  let polyfills = 0;
  function addListener(target, name, fn, options) {
    const callback = options?.once ? function (event) {
      target[name] = target[name].filter(item => item !== callback);
      fn(event);
    } : fn;
    (target[name] ||= []).push(callback);
  }
  function emit(target, name, event = {}) {
    for (const callback of [...(target[name] || [])]) callback(event);
  }
  const registry = new Map(), loads = [];
  const document = { readyState: 'complete', baseURI: url,
    addEventListener(name, fn, options) { addListener(documentEvents, name, fn, options); } };
  function record(change) {
    for (const observer of observers) {
      for (const [target, o] of observer.targets) {
        if (!(target === change.target || (o.subtree && target.contains(change.target)))) continue;
        if (change.type === 'attributes' && (!o.attributes ||
            (o.attributeFilter && !o.attributeFilter.includes(change.attributeName)))) continue;
        if (change.type === 'childList' && !o.childList) continue;
        observer.records.push(change); break;
      }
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
    get nodeType() { return 1; }
    get name() { return this.getAttribute('name'); }
    get value() { return this.getAttribute('value'); }
    get type() { return this.getAttribute('type'); }
    get tagName() { return this.localName.toUpperCase(); }
    get nodeName() { return this.tagName; }
    get parentElement() { return this.parentNode instanceof Element ? this.parentNode : null; }
    get ownerDocument() { return document; }
    get isConnected() { return document.contains(this); }
    getBoundingClientRect() { return { width: this.width || 0, height: this.height || 0 }; }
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
    hasAttribute(name) { return this.attributes.getNamedItem(name) != null; }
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
    querySelectorAll(selector) { return descendants(this, node => selector.split(',').some(tag => node.localName === tag.trim())); }
    addEventListener(name, fn) { (this.events ||= new Map()).set(name, fn); }
    removeEventListener(name, fn) { if(this.events?.get(name) === fn)this.events.delete(name); }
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
    constructor(callback) { this.callback = callback; this.records = []; this.targets = new Map(); observers.push(this); }
    observe(target, options) { this.target = target; this.options = options; this.targets.set(target, options); }
    disconnect() { this.options = null; this.targets.clear(); this.records = []; }
  }
  document.documentElement = new Element('html');
  document.head = new Element('head');
  document.body = new Element('body');
  document.contains = node => document.documentElement.contains(node);
  document.documentElement.appendChild(document.head);
  document.documentElement.appendChild(document.body);
  document.querySelectorAll = selector => document.documentElement ? document.documentElement.querySelectorAll(selector) : [];
  document.dispatchEvent = () => {};
  document.getElementsByTagName = name => document.documentElement.getElementsByTagName(name);
  document.createElement = name => {
    const ctor = registry.get(name);
    const element = ctor ? new ctor() : name === 'param' ? new HTMLParamElement() : new Element(name);
    element.localName = name;
    return element;
  };
  document.createAttribute = name => ({ name, value: '', specified: true });
  const window = { RufflePlayer: { config }, location: new URL(url),
    addEventListener(name, fn) { (events[name] ||= []).push(fn); },
    removeEventListener(name, fn) { events[name] = (events[name] || []).filter(item => item !== fn); },
    setTimeout(callback) { timers.push(callback); return timers.length; } };
  window.parent = window;
  window.devicePixelRatio = 3;
  window.localStorage = { _values: new Map(), setItem(key,value){this._values.set(String(key),String(value));},
    getItem(key){return this._values.has(String(key))?this._values.get(String(key)):null;},
    removeItem(key){this._values.delete(String(key));} };
  window.navigator = { plugins: { namedItem() { return null; } } };
  const context = vm.createContext({ window, document, URL, Element, HTMLParamElement, GA,
    MutationObserver, navigator: window.navigator, location: window.location, CustomEvent: class { constructor(type) { this.type = type; } },
    console: { info(...args) { logs.push(args.join(' ')); }, warn(...args) { logs.push(args.join(' ')); }, error(...args) { errors.push(args.join(' ')); } },
    _: () => {}, SA: 'https://ruffle.rs', fA: false, vj: new URL(publicPath),
    jA: { versionNumber: '0.8.0', buildDate: '2026-11-19' },
    _e(name, ctor) { registry.set(name, ctor); return name; },
    Wa() {}, mA: {},
  });
  function run() {
    return vm.runInContext(bootstrap, context);
  }
  function loadScript() {
    const script = scripts.at(-1);
    window.RufflePlayer.newest = () => ({ polyfill() { polyfills++; } });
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
        // Rejected-load/error diagnostics are inspected by their own tests.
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
  function evaluate(code) { return vm.runInContext(code, context); }
  return { document, window, observers, loads, scripts, run, loadScript, flush, element, evaluate, events, errors, logs, get polyfills() { return polyfills; } };
}


// Visual player core is stubbed in this DOM harness. Real runtime/font bytes are
// independently pinned and validated below; no Flash rendering/device claim.
const tick = () => new Promise(resolve => setImmediate(resolve));
const reference = JSON.parse(fs.readFileSync(path.join(assetDir, 'anwind-reference.json')));
const crypto = require('node:crypto');

test('active split runtime and font exactly match the reference Git blobs', () => {
  assert.equal(reference.commit, '9a7b299ca767450f77130d06ea1f92a524cd10ef');
  assert.equal(reference.files.length, 6);
  for (const entry of reference.files) {
    const bytes = fs.readFileSync(path.join(assetDir, entry.file));
    assert.equal(bytes.length, entry.bytes);
    assert.equal(crypto.createHash('sha256').update(bytes).digest('hex'), entry.sha256);
    assert.equal(crypto.createHash('sha1').update(Buffer.concat([Buffer.from('blob '+bytes.length+'\0'),bytes])).digest('hex'), entry.gitBlob);
  }
  assert.match(bundle, /versionNumber:"0\.4\.1"/);
});

test('both actual reference WASM binaries compile', async () => {
  for (const entry of reference.files.filter(file => file.file.endsWith('.wasm')))
    await WebAssembly.compile(fs.readFileSync(path.join(assetDir, entry.file)));
});

test('document-start synchronously publishes Flash detection without starting a movie', () => {
  const p = page(); p.run();
  const plugin = p.window.navigator.plugins.namedItem('Shockwave Flash');
  assert.equal(plugin.description, 'Shockwave Flash 32.0 r0');
  assert.equal(p.window.navigator.mimeTypes['application/x-shockwave-flash'].enabledPlugin, plugin);
  assert.equal(p.scripts.length, 0);
  assert.ok(p.logs.some(message => message.includes('[Ruffle] bootstrap-installed frame=top')));
});

test('Ruffle bootstrap normalizes Android POSIX locale tags before custom element construction', () => {
  const p = page();
  Object.defineProperty(p.window.navigator, 'language', { configurable: true, value: 'en-US@posix' });
  Object.defineProperty(p.window.navigator, 'languages', { configurable: true, value: ['en-US@posix', 'zh_CN.UTF-8'] });
  p.run();
  assert.equal(p.window.navigator.language, 'en-US');
  assert.deepEqual(Array.from(p.window.navigator.languages), ['en-US', 'zh-CN']);
  assert.equal(p.evaluate('new Intl.Locale(navigator.language).toString()'), 'en-US');
});

test('plugin augmentation retains PDF plugins and item/namedItem/refresh', () => {
  const p = page(), pdf = { name: 'PDF Viewer' }, mime = { type: 'application/pdf' };
  p.window.navigator.plugins = [pdf]; p.window.navigator.mimeTypes = [mime]; p.run();
  assert.equal(p.window.navigator.plugins.namedItem(pdf.name), pdf);
  assert.equal(p.window.navigator.mimeTypes.item(0), mime);
  assert.equal(p.window.navigator.plugins.refresh(), undefined);
});

test('ordinary non-Flash documents do not load the WASM runtime', () => {
  const p = page(); p.element('object', { type: 'application/pdf', data: 'a.pdf' });
  p.element('video', { src: 'a.mp4' }); p.run(); p.flush(); assert.equal(p.scripts.length, 0);
});

test('4399 10px objtest probe stays native and only reports support after a trusted runtime is ready', () => {
  const p = page('https://www.4399.com/flash/18012.htm');
  const probe = p.element('object', { id: 'objtest', type: 'application/x-shockwave-flash',
    data: 'https://www.4399.com/jss/objtest.swf', width: '10', height: '10' });
  p.element('param', { name: 'movie', value: 'https://www.4399.com/jss/objtest.swf' }, probe);
  const embed = p.element('embed', { id: 'objtest_embed', src: 'https://www.4399.com/jss/objtest.swf' }, probe);
  p.run(); p.flush();
  assert.equal(p.scripts.length, 0, 'the probe alone must not request a runtime');
  assert.throws(() => probe.checkflash(), /Ruffle runtime is not ready/);
  for (const listener of p.events.message || []) listener({
    data: { type: 'nokia-flash-runtime-ready' }, origin: 'https://attacker.example', source: {}
  });
  assert.throws(() => probe.checkflash(), /Ruffle runtime is not ready/);
  for (const listener of p.events.message || []) listener({
    data: { type: 'nokia-flash-runtime-ready' }, origin: 'https://s4.4399.com', source: {}
  });
  assert.equal(probe.checkflash(), 1);
  assert.equal(embed.checkflash(), 1);
  assert.ok(p.logs.some(message => message.includes('compat-plugin-probe')));
});

test('object data triggers one lazy load across repeated bootstrap injection', () => {
  const p = page(); p.element('object', { data: 'game.swf' }); p.run(); p.run();
  assert.equal(p.scripts.length, 1); assert.equal(p.scripts[0].src, publicPath+'ruffle.js');
  assert.equal(p.logs.filter(message=>message.includes('bootstrap-installed')).length,1);
  assert.equal(p.logs.filter(message=>message.includes('runtime-request')).length,1);
});

test('loader state shares one in-flight promise across repeated requests', async () => {
  const p = page(); p.element('object', { data: 'game.swf' }); p.run();
  const first = p.window.__nokiaLoadRuffle();
  const second = p.window.__nokiaLoadRuffle();
  assert.equal(first, second);
  assert.equal(p.scripts.length, 1);
  assert.equal(p.window.RufflePlayer.config.polyfills, true,
    'leave the runtime plugin shim and its idempotent init enabled');
  p.loadScript(); await first;
  assert.equal(p.window.RufflePlayer.config.polyfills, true);
  assert.equal(p.logs.filter(message => message.includes('runtime-request')).length, 1);
  assert.equal(p.logs.filter(message => message.includes('runtime-ready')).length, 1);
});

test('dynamically inserted empty object starts local Ruffle when its movie URL is set afterward', () => {
  const p=page();p.run();const object=p.element('object');
  object.setAttribute('data','late-dynamic.swf');p.flush();
  assert.equal(p.scripts.length,1);assert.equal(p.scripts[0].src,publicPath+'ruffle.js');
});
test('type and legacy classid/param Flash detection match reference', () => {
  for (const attrs of [{ type: 'application/x-shockwave-flash' }, { classid: 'clsid:D27CDB6E-AE6D-11cf-96B8-444553540000' }]) {
    const p = page(), object = p.element('object',attrs); p.element('param',{name:'movie',value:'a.swf'},object);
    p.run(); assert.equal(p.scripts.length,1);
  }
});

test('runtime load initializes once and preserves the existing root and page settings', async () => {
  const p = page(undefined,{volume:.7}); p.element('object',{data:'a.swf'});
  const root=p.window.RufflePlayer; root.sources={site:{marker:1}};
  p.run(); p.loadScript(); await tick(); p.run();
  assert.equal(p.polyfills,1); assert.equal(p.window.RufflePlayer,root);
  assert.equal(root.config.volume,.7); assert.equal(root.sources.site.marker,1);
  assert.equal(root.config.polyfills,true);
});

test('active config uses reference SimHei font and renderer defaults', () => {
  const p=page();p.run();const c=p.window.RufflePlayer.config;
  assert.deepEqual(Array.from(c.fontSources),[publicPath+'simhei.ttf']);
  assert.equal(c.defaultFonts.sans[0],'SimHei');assert.equal(c.defaultFonts.chineseSimplified[0],'SimHei');
  assert.equal(c.allowScriptAccess,true);assert.equal(c.unmuteOverlay,'visible');assert.equal(c.upgradeToHttps,false);
  assert.equal(c.quality,'low');assert.equal(c.logLevel,'warn');assert.equal(c.preferredRenderer,null);
});

test('Flash performance mode keeps the original canvas geometry while lowering authored quality', () => {
  const p=page();p.run();assert.equal(p.window.devicePixelRatio,3);
  const object=p.element('object',{data:'a.swf',quality:'high'});
  const param=p.element('param',{name:'quality',value:'high'},object);p.flush();
  const player=p.element('ruffle-object');
  player.shadowRoot={styles:[],appendChild(style){this.styles.push(style);}};
  assert.equal(object.getAttribute('quality'),'low');assert.equal(param.value,'low');
  assert.equal(p.window.devicePixelRatio,3);
  assert.equal(player.shadowRoot.styles.length,0);
  assert.equal(player.__nokiaRenderScaleCapped,undefined);
  assert.ok(!p.logs.some(message=>message.includes('render-scale-capped')));
});

test('performance mode can be disabled without altering authored quality or DPR', () => {
  const p=page();p.window.__nokiaFlashPerformance=false;p.run();
  const object=p.element('object',{data:'a.swf',quality:'high'});
  const param=p.element('param',{name:'quality',value:'high'},object);p.flush();
  const player=p.document.createElement('ruffle-object');
  player.shadowRoot={styles:[],appendChild(style){this.styles.push(style);}};
  p.document.body.appendChild(player);p.flush();
  assert.equal(p.window.RufflePlayer.config.quality,null);
  assert.equal(p.window.RufflePlayer.config.logLevel,'warn');
  assert.equal(object.getAttribute('quality'),'high');assert.equal(param.value,'high');
  assert.equal(p.window.devicePixelRatio,3);assert.equal(player.shadowRoot.styles.length,0);
});

test('Ruffle disposal removes players so their SharedObjects flush before WebView teardown', () => {
  const p=page(), player=p.element('ruffle-object');p.run();
  assert.equal(player.isConnected,true);
  p.window.__nokiaDisposeFlash();
  assert.equal(player.isConnected,false);
  assert.equal(p.window.__nokiaFlashDisposeDone,true);
});

test('parent disposal waits for child-frame acknowledgements before declaring completion', () => {
  const p=page();p.run();
  const frame=p.element('iframe'),sent=[];
  const childWindow={postMessage(message){sent.push(message);}};
  frame.contentWindow=childWindow;p.flush();
  p.window.__nokiaDisposeFlash();
  assert.equal(sent.length,1);
  assert.equal(sent[0].type,'nokia-flash-dispose');
  assert.equal(p.window.__nokiaFlashDisposeDone,false);
  for(const fn of p.events.message)fn({source:childWindow,data:{type:'nokia-flash-dispose-ack'}});
  assert.equal(p.window.__nokiaFlashDisposeDone,true);
});

test('flash diagnostics report blocked localStorage and emit an actionable frame warning', () => {
  const p=page();
  Object.defineProperty(p.window,'localStorage',{configurable:true,get(){throw new Error('blocked');}});
  p.run();
  const player=p.element('ruffle-player');
  player.ruffle=()=>({readyState:2,isPlaying:true,metadata:{},loadedConfig:{}});
  assert.equal(p.window.__nokiaFlashSnapshot()[0].localStorageAvailable,false);
  assert.ok(p.logs.some(message=>message.includes('local-storage-unavailable')));
});

test('failed runtime load can be retried by a later local loader request', async () => {
  const p=page();p.element('object',{data:'a.swf'});p.run();p.scripts[0].onerror();await tick();
  assert.equal(p.scripts.length,1);
  const retry=p.window.__nokiaLoadRuffle();assert.equal(p.scripts.length,2);
  p.loadScript();await retry;
  assert.ok(p.logs.some(message=>message.includes('[Ruffle] runtime-ready')));
});

test('late movie attribute triggers runtime loading and same-position reinsertion', async () => {
  const p=page(), before=p.element('p'), object=p.element('object'), after=p.element('p');p.run();
  object.setAttribute('data','late.swf');p.flush();assert.equal(p.scripts.length,1);
  p.loadScript();await tick();p.flush();
  assert.equal(p.document.body.children[0],before);assert.equal(p.document.body.children[1],object);assert.equal(p.document.body.children[2],after);
});

test('late movie PARAM insertion triggers native object rescan', async () => {
  const p=page(),object=p.element('object');p.run();p.element('param',{name:'movie',value:'late.swf'},object);
  p.flush();assert.equal(p.scripts.length,1);p.loadScript();await tick();p.flush();assert.equal(object.parentNode,p.document.body);
});

test('late Flash subtree loads runtime without changing authored dimensions or params', () => {
  const p=page();p.run();const outer=p.element('div'),object=p.element('object',{data:'a.swf',width:'320',height:'200'},outer);
  const param=p.element('param',{name:'flashvars',value:'level=3&name=中文'},object);p.flush();
  assert.equal(p.scripts.length,1);assert.equal(object.getAttribute('width'),'320');assert.equal(param.value,'level=3&name=中文');
});

test('startup before DOM root waits for parser and avoids duplicate attachment', () => {
  const p=page();const root=p.document.documentElement,head=p.document.head;p.document.documentElement=null;p.document.head=null;p.run();
  assert.equal(p.scripts.length,0);p.document.documentElement=root;p.document.head=head;p.element('embed',{src:'a.swf'});p.flush();assert.equal(p.scripts.length,1);
});

test('diagnostic snapshot reports metadata without movie URLs or request bodies', () => {
  const p=page(),player=p.element('ruffle-player');
  player.ruffle=()=>({readyState:2,isPlaying:true,metadata:{isActionScript3:true,swfVersion:15,width:320,height:240,frameRate:30},loadedConfig:{preferredRenderer:'webgl'}});
  p.run();const data=p.window.__nokiaFlashSnapshot();assert.equal(data.length,1);assert.equal(data[0].swfVersion,15);assert.equal(data[0].renderer,'webgl');assert.equal(data[0].url,undefined);
});

test('inactive Flash players suspend and only previously playing players resume', () => {
  const p=page(),player=p.element('ruffle-player');let suspended=0,resumed=0;
  player.ruffle=()=>({isPlaying:true,suspend(){suspended++},resume(){resumed++}});p.run();
  p.window.__nokiaSetFlashActive(false);p.window.__nokiaSetFlashActive(true);assert.equal(suspended,1);assert.equal(resumed,1);
});

test('frame activity messages require the parent source', () => {
  const p=page();p.run();const stranger={};const parent={postMessage(){}};p.window.parent=parent;
  for(const fn of p.events.message)fn({source:stranger,data:{type:'nokia-flash-activity',active:false}});
  assert.equal(p.window.__nokiaFlashActive,undefined);
  for(const fn of p.events.message)fn({source:parent,data:{type:'nokia-flash-activity',active:false}});
  assert.equal(p.window.__nokiaFlashActive,false);
});

function standaloneHtml(movieUrl) {
 const start=java.indexOf('private String playerHtml(String movieUrl)'),end=java.indexOf('private void openLocalMovie',start);
 return [...java.slice(start,end).matchAll(/"(?:[^"\\]|\\.)*"|APP_ORIGIN|RUFFLE_DIR|flashPerformance|TextUtils\.htmlEncode\(movieUrl\)/g)]
 .map(([token])=>token[0]==='"'?JSON.parse(token):token==='APP_ORIGIN'?'https://nokia-browser.local':token==='RUFFLE_DIR'?'/assets/browser/':token==='flashPerformance'?'true':movieUrl).join('');
}
for (const kind of ['local','remote']) test(kind+' standalone uses the reference bootstrap and one lazy loader', () => {
 const movie=kind==='local'?'https://nokia-browser.local/local/folder/game.swf':'https://games.example/arcade/game.swf';
 const html=standaloneHtml(movie);assert.match(html,/flash-bootstrap\.js/);assert.doesNotMatch(html,/ruffle-polyfill\.js/);assert.doesNotMatch(html,/NokiaRuffleConfig/);
});

test('document-start and fallback paths inject one bootstrap per document', () => {
 const started=java.slice(java.indexOf('public void onPageStarted'),java.indexOf('public void onScaleChanged'));
 assert.doesNotMatch(started,/injectRufflePolyfill/);
 assert.equal((java.match(/fallbackBootstrapGeneration != pageGeneration/g)||[]).length,2);
 const finishStart=java.indexOf('public void onPageFinished');
 const finished=java.slice(finishStart,java.indexOf('public void onReceivedError',finishStart));
 assert.equal((finished.match(/injectRufflePolyfill\(v, url\)/g)||[]).length,1,
   'page-finished must have only the guarded fallback injection');
 assert.match(finished,/if \(!documentStartScriptsInstalled && fallbackBootstrapGeneration != pageGeneration\) \{\s*fallbackBootstrapGeneration = pageGeneration;\s*injectRufflePolyfill\(v, url\);\s*\}/);
 const inject=java.slice(java.indexOf('private void injectRufflePolyfill'),java.indexOf('private void openRemoteSwf'));
 assert.match(inject,/if \(documentStartScriptsInstalled/);
 assert.match(java,/String bootstrapTag = documentStartScriptsInstalled \? ""/);
 assert.match(java,/\+ bootstrapTag \+ "<script>"/);
});

test('BFCache restore reinstalls a scan after the previous document lifecycle disconnects', () => {
  const p=page();p.run();const first=p.observers[0];
  p.events.pagehide.forEach(fn=>fn({persisted:true}));assert.equal(first.targets.size,0);
  p.events.pageshow.forEach(fn=>fn({persisted:true}));
  assert.equal(p.observers.length,2);assert.equal(p.observers[1].targets.size,1);
});

test('ordinary iframes do not eagerly load Ruffle and receive activity updates on load', () => {
  const p=page(),frame=p.element('iframe'),messages=[];
  frame.contentWindow={postMessage(message){messages.push(message)}};p.run();
  assert.equal(p.scripts.length,0);frame.events.get('load')();
  assert.equal(messages.length,1);assert.equal(messages[0].type,'nokia-flash-activity');assert.equal(messages[0].active,true);
});

test('ordinary DOM src mutations do not load Ruffle, while Flash src changes do', () => {
  const p=page(),image=p.element('img'),object=p.element('object');p.run();
  image.setAttribute('src','photo.png');p.flush();assert.equal(p.scripts.length,0);
  object.setAttribute('data','late.swf');p.flush();assert.equal(p.scripts.length,1);
});


test('WebView keeps local-resource settings and bounded diagnostics enabled', () => {
  for(const name of ['AllowFileAccess','AllowFileAccessFromFileURLs','AllowUniversalAccessFromFileURLs'])assert.ok(java.includes('settings.set'+name+'(true)'));
  assert.ok(java.includes('settings.setSupportMultipleWindows(false)'));
  assert.ok(java.includes('WebSettings.MIXED_CONTENT_ALWAYS_ALLOW'));
  assert.doesNotMatch(java,/\.proceed\(\)|addJavascriptInterface\(/);assert.match(java,/handler\.cancel\(\)/);
  assert.match(java,/onConsoleMessage/);assert.match(java,/onReceivedHttpError/);assert.match(java,/REQUEST_EXPORT_DIAGNOSTICS/);
});

test('WebView shutdown requests Ruffle disposal and waits with a bounded native fallback', () => {
  assert.match(java,/window\.__nokiaDisposeFlash\(\)/);
  assert.match(java,/window\.__nokiaFlashDisposeDone===true/);
  assert.match(java,/uptimeMillis\(\) \+ 1500/);
  assert.match(java,/view\.destroy\(\)/);
  assert.match(bootstrap,/nokia-flash-dispose-ack/);
});

test('Flash transport retains POST/ordinary traffic and caps redirects/timeouts', () => {
  const transport=fs.readFileSync(path.join(__dirname,'../main/java/com/nokia/ultra/BrowserFlashResources.java'),'utf8');
 assert.match(transport,/!"GET"\.equals\(request\.getMethod\(\)\) && !"HEAD"/);
 assert.match(transport,/redirect < 6/);assert.match(transport,/setConnectTimeout\(10000\)/);assert.match(transport,/setReadTimeout\(20000\)/);
 assert.match(transport,/Blocked insecure Flash redirect/);assert.match(transport,/isSiteLocalAddress/);
});

test('diagnostic store is bounded and excludes sensitive URL components', () => {
 const diagnostics=fs.readFileSync(path.join(__dirname,'../main/java/com/nokia/ultra/BrowserDiagnostics.java'),'utf8');
 assert.match(diagnostics,/MAX_EVENTS = 256/);assert.match(diagnostics,/clearQuery\(\)\.fragment\(null\)/);
 assert.match(diagnostics,/encodedAuthority\(uri\.getHost\(\)/);assert.match(diagnostics,/262144/);
});
