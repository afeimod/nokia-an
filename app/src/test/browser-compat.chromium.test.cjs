// Real original Ruffle 0.4.1 + Chromium integration; no user browser/UI is controlled.
// PLAYWRIGHT_MODULE=/path/to/playwright node --test app/src/test/browser-compat.chromium.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const assets = path.resolve(__dirname, '../main/assets/browser');
let chromium;
try { ({ chromium } = require(process.env.PLAYWRIGHT_MODULE || '/root/windroid/node_modules/playwright')); } catch (_) {}
const source = file => fs.readFileSync(path.join(assets, file), 'utf8');
// Same exact ordering as BrowserPanel.installDocumentStartScripts. The AnwindWeb bootstrap is
// installed at document-start; it detects Flash embeds and loads Ruffle only when needed.
const documentStart = source('page-zoom.js') + '\n;' + source('flash-bootstrap.js') + '\n;' + source('handset-keys.js');
// Observe the packaged custom elements without replacing Ruffle or its WASM/player APIs.
const playerLifecycle = `(() => {
  const events = window.__testPlayerLifecycle = [], ids = new WeakMap(); let nextId = 1;
  const define = customElements.define.bind(customElements);
  customElements.define = function(name, ctor, options) {
    if (name.startsWith('ruffle-')) for (const method of ['connectedCallback', 'disconnectedCallback', 'load']) {
      const original = ctor.prototype[method];
      if (typeof original === 'function') ctor.prototype[method] = function(...args) {
        if (!ids.has(this)) ids.set(this, nextId++);
        events.push({ method, id: ids.get(this), tag: this.localName, url: method === 'load' ? args[0]?.url : undefined });
        return original.apply(this, args);
      };
    }
    return define(name, ctor, options);
  };
})();`;
function movie() {
  const bits = '01110' + [0, 6400, 0, 4800].map(n => n.toString(2).padStart(14, '0')).join('');
  const rect = Buffer.from(bits.padEnd(Math.ceil(bits.length / 8) * 8, '0').match(/.{8}/g).map(b => parseInt(b, 2)));
  const bytes = Buffer.concat([Buffer.from('FWS\x09\0\0\0\0', 'binary'), rect,
    Buffer.from([0, 12, 1, 0, 0x43, 2, 0x12, 0xaa, 0x55, 0x40, 0, 0, 0])]);
  bytes.writeUInt32LE(bytes.length, 4); return bytes;
}
let browser;
test.before(async () => {
  if (chromium) browser = await chromium.launch({ headless: true,
    args: ['--no-sandbox', '--enable-unsafe-swiftshader',
      ...(process.env.RUFFLE_TEST_WEBGL1 === '1' ? ['--disable-webgl2'] : [])] });
});
test.after(async () => { if (browser) await browser.close(); });
async function fixture(html, options = {}) {
  const context = await browser.newContext({ locale: options.locale || 'zh-CN',
    ...(options.deviceScaleFactor ? { deviceScaleFactor: options.deviceScaleFactor } : {}) }); const requests = [], errors = [];
  if (options.early !== false) {
    const renderer = options.renderer || process.env.RUFFLE_TEST_RENDERER;
    assert.ok(!renderer || ['canvas', 'webgl', 'wgpu-webgl'].includes(renderer));
    const performance = typeof options.performanceMode === 'boolean'
      ? 'window.__nokiaFlashPerformance=' + JSON.stringify(options.performanceMode) + ';\n' : '';
    await context.addInitScript((options.tracePlayers ? playerLifecycle + '\n' : '') +
      (renderer ? 'window.__nokiaFlashRenderer=' + JSON.stringify(renderer) + ';\n' : '') + performance + documentStart);
  }
  await context.route('**/*', async route => {
    const url = new URL(route.request().url()); requests.push(url.href);
    const headers = { 'access-control-allow-origin': '*', 'cache-control': 'no-store' };
    if (url.hostname === 'nokia-browser.local' && url.pathname.startsWith('/assets/browser/')) {
      const relative = url.pathname.slice('/assets/browser/'.length);
      if (!/^(?:anwind-ruffle\/)?[a-zA-Z0-9_.-]+$/.test(relative)) return route.abort();
      const mime = relative.endsWith('.wasm') ? 'application/wasm' : relative.endsWith('.ttf') ? 'font/ttf' : 'application/javascript';
      if (relative === 'anwind-ruffle/ruffle.js' && options.runtimeFailure) return route.abort();
      if (relative === 'anwind-ruffle/ruffle.js' && options.runtimeDelay) await new Promise(resolve => setTimeout(resolve, options.runtimeDelay));
      return route.fulfill({ status: 200, contentType: mime, headers, body: fs.readFileSync(path.join(assets, relative)) });
    }
    if (url.pathname.endsWith('.swf')) return route.fulfill({ status: 200, contentType: 'application/x-shockwave-flash', headers, body: movie() });
    if (url.pathname === '/child') return route.fulfill({ status: 200, contentType: 'text/html', body: options.child || html });
    return route.fulfill({ status: 200, contentType: 'text/html', body: html });
  });
  const page = await context.newPage(); page.on('pageerror', e => { errors.push(e.message); if (process.env.BROWSER_COMPAT_DEBUG) console.error(e.stack); });
  page.on('console', msg => { if (process.env.BROWSER_COMPAT_DEBUG && ['error', 'warning'].includes(msg.type())) console.error(msg.type(), msg.text()); });
  await page.goto(options.url || 'https://games.example/index', { waitUntil: 'load' });
  return { context, page, requests, errors, async close() { await context.close(); } };
}
// Execute the HTML literals from the production Java builder; only the two native
// Uri/JSONObject values are supplied by this desktop fixture.
function standaloneDocument(movieUrl) {
  const java = fs.readFileSync(path.resolve(__dirname, '../main/java/com/nokia/ultra/BrowserPanel.java'), 'utf8');
  const start = java.indexOf('private String playerHtml(String movieUrl)');
  const method = java.slice(start, java.indexOf('private void openLocalMovie', start));
  const expression = method.slice(method.indexOf('return "<!doctype'), method.lastIndexOf(';'));
  const options = JSON.stringify({ url: movieUrl, base: new URL('.', movieUrl).href, allowScriptAccess: false }).replace(/</g, '\\u003c');
  return [...expression.matchAll(/"(?:[^"\\]|\\.)*"|APP_ORIGIN|RUFFLE_DIR|flashPerformance|bootstrapTag|\boptions\b/g)].map(([token]) =>
    token[0] === '"' ? JSON.parse(token) : token === 'APP_ORIGIN' ? 'https://nokia-browser.local' : token === 'RUFFLE_DIR' ? '/assets/browser/' : token === 'flashPerformance' ? 'true' : token === 'bootstrapTag' ? "<script src='https://nokia-browser.local/assets/browser/flash-bootstrap.js'></script>" : options).join('');
}
const enabled = { skip: !chromium };
test('Chromium starts Ruffle for an embedded Flash object and gives it a ready, sized canvas', enabled, async () => {
  const f = await fixture(`<!doctype html><object id="movie" data="movie.swf" type="application/x-shockwave-flash" width="320" height="240"></object>`);
  try {
    await f.page.waitForFunction(() => {
      const player = document.querySelector('ruffle-object');
      return !!player && typeof player.ruffle === 'function' && player.ruffle().readyState === 2;
    }, null, { timeout: 60000 });
    const state = await f.page.evaluate(() => {
      const player = document.querySelector('ruffle-object');
      const api = player.ruffle();
      const canvas = player.shadowRoot && player.shadowRoot.querySelector('canvas');
      const rect = (canvas || player).getBoundingClientRect();
      return { width: rect.width, height: rect.height, ready: api.readyState, metadata: api.metadata,
        renderer: api.rendererName, runtimeLoaded: !!RufflePlayer.newest() };
    });
    assert.ok(state.width >= 320 && state.height >= 240, JSON.stringify(state));
    assert.equal(state.ready, 2); assert.ok(state.metadata);
    assert.equal(state.runtimeLoaded, true);
     assert.equal(f.requests.filter(url => url.endsWith('/anwind-ruffle/ruffle.js')).length, 1, 'one document should request the Ruffle runtime once');
     assert.equal(await f.page.locator('ruffle-object').count(), 1, 'one embedded object should create one player');
    assert.ok(f.requests.some(url => url.endsWith('/anwind-ruffle/ruffle.js')));
    assert.ok(f.requests.some(url => url.endsWith('.wasm')));
    assert.ok(f.requests.some(url => url.endsWith('/simhei.ttf')));
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});
// The legacy 4399 game1.htm writes this classid OBJECT + nested EMBED shape. Ruffle
// converts only the EMBED and leaves the native OBJECT, so moving that OBJECT restarts
// a real player even though there is just one runtime script and one player in the DOM.
for (const insertion of ['parser', 'innerHTML', 'warm-runtime']) test(
  `4399 classid fallback starts its SWF once after ${insertion} insertion`, enabled, async () => {
    const object = '<object id="game" classid="clsid:D27CDB6E-AE6D-11cf-96B8-444553540000" width="320" height="240">' +
      '<param name="movie" value="movie.swf"><param name="quality" value="high">' +
      '<embed id="movie" src="movie.swf" quality="high" type="application/x-shockwave-flash" width="320" height="240"></object>';
    const html = insertion === 'parser' ? object : '<div id="container"></div>' + (insertion === 'innerHTML'
      ? `<script>document.getElementById('container').innerHTML=${JSON.stringify(object)};</script>` : '');
    const f = await fixture('<!doctype html>' + html, { tracePlayers: true });
    try {
      if (insertion === 'warm-runtime') {
        await f.page.evaluate(() => window.__nokiaLoadRuffle());
        await f.page.evaluate(html => { document.getElementById('container').innerHTML = html; }, object);
      }
      await f.page.waitForFunction(() => document.querySelector('ruffle-embed')?.ruffle().readyState === 2, null, { timeout: 30000 });
      // Change a non-movie PARAM after playback, as legacy pages do when updating options.
      await f.page.evaluate(() => { document.querySelector('object > param[name="quality"]').value = 'high'; });
      await f.page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
      const lifecycle = await f.page.evaluate(() => window.__testPlayerLifecycle);
      const detail = JSON.stringify(lifecycle);
      assert.equal(lifecycle.filter(event => event.method === 'load').length, 1, detail);
      assert.equal(lifecycle.filter(event => event.method === 'connectedCallback').length, 1, detail);
      assert.equal(lifecycle.filter(event => event.method === 'disconnectedCallback').length, 0, detail);
      assert.equal(f.requests.filter(url => new URL(url).pathname === '/movie.swf').length, 1, 'the SWF must actually be fetched only once');
      assert.equal(f.requests.filter(url => url.endsWith('/anwind-ruffle/ruffle.js')).length, 1);
      assert.equal(await f.page.locator('ruffle-embed').count(), 1);
      assert.deepEqual(f.errors, []);
    } finally { await f.close(); }
  });

test('4399 loader-to-game callback replaces the preloader once without restarting either player', enabled, async () => {
  const markup = url => '<object classid="clsid:D27CDB6E-AE6D-11cf-96B8-444553540000" width="320" height="240">' +
    `<param name="movie" value="${url}"><param name="quality" value="high">` +
    `<embed src="${url}" quality="high" type="application/x-shockwave-flash" width="320" height="240"></object>`;
  const child = '<!doctype html><div id="game"></div><script>' +
    `document.getElementById('game').innerHTML=${JSON.stringify(markup('preloader.swf'))};` +
    `window.gameLoaded=function(){document.getElementById('game').innerHTML=${JSON.stringify(markup('game.swf'))};};</script>`;
  const f = await fixture('<!doctype html><iframe src="https://s4.4399.com/child"></iframe>',
    { url: 'https://www.4399.com/flash/18012.htm', child, tracePlayers: true });
  try {
    const frame = f.page.frames()[1];
    await frame.waitForFunction(() => document.querySelector('ruffle-embed')?.ruffle().readyState === 2, null, { timeout: 30000 });
    await frame.evaluate(() => window.gameLoaded());
    await frame.waitForFunction(() => {
      const player = document.querySelector('ruffle-embed');
      return player?.getAttribute('src') === 'game.swf' && player.ruffle().readyState === 2;
    }, null, { timeout: 30000 });
    const lifecycle = await frame.evaluate(() => window.__testPlayerLifecycle);
    assert.deepEqual(lifecycle.filter(event => event.method === 'load').map(event => event.url), ['preloader.swf', 'game.swf'], JSON.stringify(lifecycle));
    assert.equal(lifecycle.filter(event => event.method === 'connectedCallback').length, 2);
    assert.equal(lifecycle.filter(event => event.method === 'disconnectedCallback').length, 1, 'only the replaced preloader is disconnected');
    assert.equal(f.requests.filter(url => new URL(url).pathname === '/preloader.swf').length, 1);
    assert.equal(f.requests.filter(url => new URL(url).pathname === '/game.swf').length, 1);
    assert.equal(f.requests.filter(url => url.endsWith('/anwind-ruffle/ruffle.js')).length, 1);
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});

test('4399 keeps its tiny checkflash probe native while the game iframe gets one Ruffle runtime', enabled, async () => {
  const probe = '<object id="objtest" data="https://www.4399.com/jss/objtest.swf" type="application/x-shockwave-flash" width="10" height="10"><param name="movie" value="https://www.4399.com/jss/objtest.swf"><embed id="objtest_embed" src="https://www.4399.com/jss/objtest.swf"></object>';
  const child = '<!doctype html><object id="game" data="movie.swf" type="application/x-shockwave-flash" width="320" height="240"></object>';
  const f = await fixture(`<!doctype html>${probe}<iframe src="/child"></iframe>`, {
    url: 'https://www.4399.com/flash/18012.htm', child
  });
  try {
    const gameFrame = f.page.frames()[1];
    await gameFrame.waitForFunction(() => document.querySelector('ruffle-object#game')?.ruffle().readyState === 2, null, { timeout: 30000 });
    const parentState = await f.page.evaluate(() => ({
      checkflash: document.getElementById('objtest_embed').checkflash(),
      hasRuntime: typeof (window.RufflePlayer && window.RufflePlayer.newest) === 'function',
      players: document.querySelectorAll('ruffle-object').length
    }));
    assert.deepEqual(parentState, { checkflash: 1, hasRuntime: false, players: 0 });
    assert.equal(await gameFrame.locator('ruffle-object#game').count(), 1);
    assert.equal(f.requests.filter(url => url.endsWith('/anwind-ruffle/ruffle.js')).length, 1,
      'only the actual game frame should request a Ruffle runtime');
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});

test('Chromium performance mode preserves Ruffle canvas geometry and unrelated canvases', enabled, async () => {
  const f = await fixture('<!doctype html><canvas id="regular" style="width:320px;height:240px"></canvas><script>regular.width=320*devicePixelRatio;regular.height=240*devicePixelRatio</script><object data="movie.swf" type="application/x-shockwave-flash" width="320" height="240"><param name="quality" value="high"></object>',
    { deviceScaleFactor: 3, performanceMode: true });
  try {
    await f.page.waitForFunction(() => document.querySelector('ruffle-object')?.ruffle().readyState === 2, null, { timeout: 30000 });
    const state = await f.page.evaluate(() => {
      const player = document.querySelector('ruffle-object'); const canvas = player.shadowRoot.querySelector('canvas');
      const rect = canvas.getBoundingClientRect();
      return { dpr: devicePixelRatio, canvasWidth: canvas.width, canvasHeight: canvas.height,
        width: rect.width, height: rect.height, quality: player.ruffle().loadedConfig.quality,
        authoredQuality: player.querySelector('param[name="quality"]')?.value,
        otherCanvasWidth: document.getElementById('regular').width, otherCanvasHeight: document.getElementById('regular').height,
        style: getComputedStyle(canvas).transform };
    });
    assert.equal(state.dpr, 3); assert.equal(state.width, 320); assert.equal(state.height, 240);
    assert.equal(state.canvasWidth, 960); assert.equal(state.canvasHeight, 720);
    assert.equal(state.otherCanvasWidth, 960); assert.equal(state.otherCanvasHeight, 720);
    assert.equal(state.style, 'none');
    assert.equal(state.quality, 'low'); assert.equal(state.authoredQuality, 'low');
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});

test('Chromium performance mode off preserves DPR3 canvas size and authored quality', enabled, async () => {
  const f = await fixture('<!doctype html><object data="movie.swf" type="application/x-shockwave-flash" width="320" height="240"><param name="quality" value="high"></object>',
    { deviceScaleFactor: 3, performanceMode: false });
  try {
    await f.page.waitForFunction(() => document.querySelector('ruffle-object')?.ruffle().readyState === 2, null, { timeout: 30000 });
    const state = await f.page.evaluate(() => {
      const player = document.querySelector('ruffle-object'); const canvas = player.shadowRoot.querySelector('canvas');
      const rect = canvas.getBoundingClientRect();
      return { dpr: devicePixelRatio, canvasWidth: canvas.width, canvasHeight: canvas.height,
        width: rect.width, height: rect.height, quality: player.ruffle().loadedConfig.quality,
        authoredQuality: player.querySelector('param[name="quality"]')?.value };
    });
    assert.equal(state.dpr, 3); assert.equal(state.width, 320); assert.equal(state.height, 240);
    assert.equal(state.canvasWidth, 960); assert.equal(state.canvasHeight, 720);
    assert.equal(state.authoredQuality, 'high'); assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});

test('Chromium normalizes Android POSIX locale before Ruffle custom element rendering', enabled, async () => {
  const f = await fixture(`<!doctype html><object data="movie.swf" type="application/x-shockwave-flash" width="320" height="240"></object>`, { locale: 'en-US@posix' });
  try {
    await f.page.waitForFunction(() => {
      const player = document.querySelector('ruffle-object');
      return !!player && typeof player.ruffle === 'function' && player.ruffle().readyState === 2;
    }, null, { timeout: 60000 });
    const state = await f.page.evaluate(() => {
      const player = document.querySelector('ruffle-object');
      const api = player.ruffle();
      const canvas = player.shadowRoot && player.shadowRoot.querySelector('canvas');
      const rect = (canvas || player).getBoundingClientRect();
      return { language: navigator.language, locale: new Intl.Locale(navigator.language).toString(),
        width: rect.width, height: rect.height, ready: api.readyState, metadata: !!api.metadata };
    });
    assert.equal(state.language, 'en-US');
    assert.equal(state.locale, 'en-US');
    assert.ok(state.width >= 320 && state.height >= 240, JSON.stringify(state));
    assert.equal(state.ready, 2); assert.equal(state.metadata, true);
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});

test('Chromium ordinary pages leave Ruffle unloaded and do not inject engines into iframes', enabled, async () => {
  const f = await fixture('<!doctype html><iframe src="https://child.example/child"></iframe><p>plain page</p>', { child: '<script>window.plugin=navigator.mimeTypes["application/x-shockwave-flash"].enabledPlugin.description</script><p>child</p>' });
  try {
    assert.match(await f.page.frames()[1].evaluate(() => plugin), /Shockwave Flash/);
    assert.equal(await f.page.evaluate(() => typeof RufflePlayer.newest), 'undefined');
    assert.equal(f.requests.filter(url => /\.(wasm|ttf)$/.test(url)).length, 0);
    assert.equal(f.requests.filter(url => /ruffle\.js$/.test(url)).length, 0);
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});
test('Chromium same-origin and cross-origin frames run earliest plugin detection and original player conversion', enabled, async () => {
  const child = '<!doctype html><script>window.plugin=navigator.mimeTypes["application/x-shockwave-flash"].enabledPlugin.description;</script><object data="movie.swf" type="application/x-shockwave-flash" width="320" height="240"><param name="quality" value="high"></object>';
  const f = await fixture('<!doctype html><iframe src="/child"></iframe><iframe src="https://cross.example/child"></iframe>',
    { child, deviceScaleFactor: 3, performanceMode: true });
  try {
    try {
      await Promise.all(f.page.frames().slice(1).map(frame => frame.waitForFunction(() => document.querySelector('ruffle-object')?.ruffle().readyState === 2, null, { timeout: 30000 })));
    } catch (error) {
      if (process.env.BROWSER_COMPAT_DEBUG) {
        console.error(f.requests);
        for (const frame of f.page.frames().slice(1)) {
          const state = await frame.evaluate(() => ({ html: document.body.innerHTML,
            players: window.__nokiaFlashSnapshot && __nokiaFlashSnapshot(), config: RufflePlayer && RufflePlayer.config,
            docMatch: window.__nokiaFlashDocument === document }));
          console.error(frame.url(), state);
        }
      }
      throw error;
    }
    for (const frame of f.page.frames().slice(1)) {
      const state = await frame.evaluate(() => {
        const player=document.querySelector('ruffle-object'),canvas=player.shadowRoot.querySelector('canvas'),rect=canvas.getBoundingClientRect();
        return { plugin, width: player.ruffle().metadata.width, dpr: devicePixelRatio,
          hostWidth: player.getBoundingClientRect().width, hostHeight: player.getBoundingClientRect().height,
          canvasWidth: canvas.width, canvasHeight: canvas.height, canvasRectWidth: rect.width, canvasRectHeight: rect.height,
          quality: player.ruffle().loadedConfig.quality, authoredQuality: player.querySelector('param[name="quality"]')?.value };
      });
      assert.match(state.plugin, /Shockwave Flash/); assert.equal(state.width, 320);
      assert.equal(state.dpr,3);assert.equal(state.hostWidth,320);assert.equal(state.hostHeight,240);
      assert.equal(state.canvasWidth,960);assert.equal(state.canvasHeight,720);
      assert.equal(state.canvasRectWidth,320);assert.equal(state.canvasRectHeight,240);
      assert.equal(state.quality,'low');assert.equal(state.authoredQuality,'low');
    }
    for (const frame of f.page.frames().slice(1)) {
      await frame.evaluate(() => {
        document.querySelector('ruffle-object').remove();
        const object=document.createElement('object');object.type='application/x-shockwave-flash';
        object.width='320';object.height='240';object.data='replacement.swf';document.body.append(object);
      });
      await frame.waitForFunction(() => document.querySelector('ruffle-object')?.ruffle().readyState===2,null,{timeout:30000});
      const replacement=await frame.evaluate(() => {
        const player=document.querySelector('ruffle-object'),canvas=player.shadowRoot.querySelector('canvas'),rect=canvas.getBoundingClientRect();
        return { dpr:devicePixelRatio, width:canvas.width, height:canvas.height, rectWidth:rect.width, rectHeight:rect.height };
      });
      assert.equal(replacement.dpr,3);assert.equal(replacement.width,960);assert.equal(replacement.height,720);
      assert.equal(replacement.rectWidth,320);assert.equal(replacement.rectHeight,240);
      await frame.evaluate(() => { const player=document.querySelector('ruffle-object');player.style.width='480px';player.style.height='360px'; });
      await frame.waitForFunction(() => {
        const canvas=document.querySelector('ruffle-object')?.shadowRoot?.querySelector('canvas');
        return canvas?.width===1440&&canvas?.height===1080;
      },null,{timeout:10000});
      const resized=await frame.evaluate(() => {
        const player=document.querySelector('ruffle-object'),canvas=player.shadowRoot.querySelector('canvas'),rect=canvas.getBoundingClientRect();
        return { width:canvas.width,height:canvas.height,rectWidth:rect.width,rectHeight:rect.height };
      });
      assert.equal(resized.width,1440);assert.equal(resized.height,1080);
      assert.equal(resized.rectWidth,480);assert.equal(resized.rectHeight,360);
    }
    await f.page.evaluate(() => window.__nokiaRequestFlashDiagnostics('iframe-regression'));
    await f.page.waitForFunction(() => window.__nokiaFlashDiagnostics['iframe-regression'].length === 3);
    const snapshots = await f.page.evaluate(() => window.__nokiaFlashDiagnostics['iframe-regression']);
    assert.equal(snapshots.filter(frame => frame.players.length === 1).length, 2);
    for (const frame of snapshots.filter(frame => frame.players.length)) {
      assert.equal(frame.players[0].state, 2);
      assert.ok(frame.players[0].displayWidth >= 320 && frame.players[0].canvasWidth > 0);
      assert.equal(frame.players[0].renderer, 'auto'); // Product keeps the reference backend selection.
    }
    await f.page.evaluate(() => window.__nokiaSetFlashActive(false));
    for (const frame of f.page.frames().slice(1)) {
      await frame.waitForFunction(() => !document.querySelector('ruffle-object').ruffle().isPlaying);
    }
    await f.page.evaluate(() => window.__nokiaSetFlashActive(true));
    for (const frame of f.page.frames().slice(1)) {
      await frame.waitForFunction(() => document.querySelector('ruffle-object').ruffle().isPlaying);
    }
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});
test('Chromium dynamically added empty object begins embedded Flash playback after its URL is assigned', enabled, async () => {
  const f = await fixture(`<!doctype html><script>
    document.addEventListener('DOMContentLoaded',()=>{
      const object=document.createElement('object');object.type='application/x-shockwave-flash';
      object.width='320';object.height='240';document.body.append(object);
      setTimeout(()=>object.data='movie.swf',0);
    });
    </script><body></body>`);
  try {
    await f.page.waitForFunction(() => document.querySelector('ruffle-object')?.ruffle().readyState === 2, null, { timeout: 30000 });
    const state = await f.page.evaluate(() => ({ player: !!document.querySelector('ruffle-object'),
      width: document.querySelector('ruffle-object').ruffle().metadata.width }));
    assert.equal(state.player, true); assert.equal(state.width, 320);
    assert.ok(f.requests.some(url => url.endsWith('/anwind-ruffle/ruffle.js')));
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});

test('Chromium late PARAM and movie attributes convert with original Ruffle and preserve flashvars', enabled, async () => {
  const f = await fixture('<!doctype html><object id="late"></object>');
  try {
    await f.page.evaluate(() => { const object = document.getElementById('late');
      const movie = document.createElement('param'); movie.name = 'movie'; movie.value = 'movie.swf'; object.append(movie);
      const variables = document.createElement('param'); variables.name = 'flashvars'; variables.value = 'level=3&name=中文'; object.append(variables); });
    await f.page.waitForFunction(() => document.querySelector('ruffle-object')?.ruffle().readyState === 2, null, { timeout: 60000 });
    const state = await f.page.evaluate(() => { const player = document.querySelector('ruffle-object');
      return { width: player.ruffle().metadata.width, flashvars: player.querySelector('param[name="flashvars"]')?.value }; });
    assert.equal(state.width, 320); assert.equal(state.flashvars, 'level=3&name=中文');
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});


test('Chromium standalone Java document creates the reference player explicitly without document-start support', enabled, async () => {
  const html = standaloneDocument('https://games.example/arcade/direct.swf?level=2');
  const f = await fixture(html, { early: false });
  try {
    await f.page.waitForFunction(() => document.querySelector('ruffle-player')?.ruffle().readyState === 2, null, { timeout: 30000 });
    const state = await f.page.evaluate(() => {
      const api = document.querySelector('ruffle-player').ruffle();
      return { width: api.metadata.width, scriptAccess: api.loadedConfig.allowScriptAccess,
        base: api.loadedConfig.base, hidden: document.getElementById('error').hidden };
    });
    assert.equal(state.width, 320); assert.equal(state.scriptAccess, false);
    assert.equal(state.base, 'https://games.example/arcade/'); assert.equal(state.hidden, true);
    assert.equal(f.requests.filter(url => url.endsWith('/anwind-ruffle/ruffle.js')).length, 1);
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});


test('4399 timed native-plugin probe preserves the actual game and survives nested EMBED replacement', enabled, async () => {
  const f = await fixture(`<!doctype html><div id="game"><object data="actual-game.swf" width="640" height="470"></object></div>
    <object id="testplayer" width="10" height="10"><param name="movie" value="/jss/objtest.swf">
      <embed id="testplayer1" src="/jss/objtest.swf" type="application/x-shockwave-flash" width="10" height="10"></embed></object>
    <script>window.probePassed=false;var tries=0;var timer=setInterval(function(){
      try{document.getElementById('testplayer1').checkflash();probePassed=true;clearInterval(timer);}
      catch(e){if(++tries>5){document.getElementById('game').textContent='blocked';clearInterval(timer);}}
    },100);</script>`, { url: 'https://www.4399.com/flash/probe-regression.htm' });
  try {
    await f.page.waitForFunction(() => window.probePassed, null, { timeout: 10000 });
    await f.page.waitForFunction(() => document.querySelector('#game ruffle-object')?.ruffle().readyState === 2);
    assert.equal(await f.page.evaluate(() => document.querySelector('#game ruffle-object').ruffle().metadata.width), 320);
    assert.equal(await f.page.evaluate(() => document.getElementById('testplayer1').checkflash()), 1);
    assert.deepEqual(f.errors, []);
  } finally { await f.close(); }
});


test('4399 probe never reports runtime failure as plugin success and does not change other movies', enabled, async () => {
  const f = await fixture(`<!doctype html><object id="testplayer" data="/jss/objtest.swf" width="10" height="10"></object>
    <object id="game" data="real-game.swf" width="640" height="470"></object>`,
    { url: 'https://www.4399.com/flash/probe-failure.htm', runtimeFailure: true });
  try {
    assert.equal(await f.page.evaluate(() => {
      try { document.getElementById('testplayer').checkflash(); return true; } catch (_) { return false; }
    }), false);
    assert.equal(await f.page.evaluate(() => typeof document.getElementById('game').checkflash), 'undefined');
    assert.ok(f.requests.some(url => url.endsWith('/anwind-ruffle/ruffle.js')));
  } finally { await f.close(); }
  const other = await fixture('<!doctype html><object id="testplayer" data="/jss/objtest.swf"></object>',
    { runtimeFailure: true });
  try {
    assert.equal(await other.page.evaluate(() => typeof document.getElementById('testplayer').checkflash), 'undefined');
  } finally { await other.close(); }
});
