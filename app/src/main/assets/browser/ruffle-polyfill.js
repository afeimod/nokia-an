/* Injected by BrowserPanel into HTTP(S) documents. Uses the pinned bundle's native polyfill,
 * not a second SWF parser: object/embed attributes, params, dimensions and FlashVars stay intact. */
(function () {
  'use strict';
  var key = '__nokiaOfflineRuffle';
  var previous = window[key];
  if (previous && previous.document === document && previous.status !== 'failed') return;

  var state = { document: document, status: 'loading' };
  window[key] = state;
  var publicPath = 'https://nokia-browser.local/assets/browser/';
  var location = window.location;
  var protocol = location && String(location.protocol || '').toLowerCase();
  var host = location && String(location.hostname || '').toLowerCase();
  var path = location && String(location.pathname || '');
  if (protocol && protocol !== 'http:' && protocol !== 'https:') return;
  if (host === 'nokia-browser.local' &&
      (path === '/home' || path.indexOf('/local-player/') === 0 ||
       path.indexOf('/assets/browser/') === 0)) return;

  // Legacy sites often test navigator.plugins before loading their own scripts. Publish only
  // the harmless, read-only Flash capability shape expected by those tests; Ruffle remains the
  // actual renderer and the pinned bundle still performs its own plugin polyfill later.
  function installLegacyPluginDetection() {
    var nav = window.navigator;
    if (!nav) return;
    try {
      var existing = nav.plugins && nav.plugins.namedItem &&
          nav.plugins.namedItem('Shockwave Flash');
      if (existing) return;
      var plugin = { name: 'Shockwave Flash', filename: 'ruffle.js',
        description: 'Shockwave Flash 32.0 r0', length: 1 };
      var mime = { type: 'application/x-shockwave-flash', description: 'Shockwave Flash',
        suffixes: 'swf', enabledPlugin: plugin };
      plugin[0] = mime;
      plugin.item = function (index) { return index === 0 ? mime : null; };
      plugin.namedItem = function (type) {
        return String(type).toLowerCase() === mime.type ? mime : null;
      };
      var plugins = [plugin];
      plugins.namedItem = function (name) {
        return String(name).toLowerCase() === 'shockwave flash' ? plugin : null;
      };
      plugins.item = function (index) { return index === 0 ? plugin : null; };
      plugins['Shockwave Flash'] = plugin;
      var mimeTypes = [mime];
      mimeTypes.namedItem = function (type) {
        return String(type).toLowerCase() === mime.type ? mime : null;
      };
      mimeTypes.item = function (index) { return index === 0 ? mime : null; };
      mimeTypes[mime.type] = mime;
      Object.defineProperty(nav, 'plugins', { configurable: true, get: function () { return plugins; } });
      Object.defineProperty(nav, 'mimeTypes', { configurable: true, get: function () { return mimeTypes; } });
    } catch (ignored) {
      // Some WebView versions expose non-configurable Navigator properties. Ruffle still works
      // when its normal plugin polyfill runs after loading the local bundle.
    }
  }
  installLegacyPluginDetection();

  var root = window.RufflePlayer || (window.RufflePlayer = {});
  root.config = Object.assign({ autoplay: 'on', splashScreen: false, logLevel: 'warn',
    // Keep an HTTP page's authored movie URL; this does not bypass TLS or mixed-content policy.
    upgradeToHttps: false }, root.config || {}, { publicPath: publicPath, favorFlash: false, polyfills: false });

  function fail() {
    state.status = 'failed';
    state.failure = 'bundle-load-or-CSP';
    if (window.console && typeof window.console.warn === 'function')
      window.console.warn('Offline Ruffle could not start; network or site CSP may block the local player.');
    script.remove();
  }

  var script = document.createElement('script');
  script.src = publicPath + 'ruffle.js';
  script.async = true;
  script.onerror = fail;
  script.onload = function () {
    try {
      // In the packaged self-hosted 0.8.0 bundle the API is on a source, not the root object.
      // "local" is the source registered by the script just loaded, even if a page has others.
      var api = window.RufflePlayer.sources && window.RufflePlayer.sources.local;
      if (!api || typeof api.polyfill !== 'function') throw new Error('Missing Ruffle local source');
      api.pluginPolyfill();
      api.polyfill();
      state.status = 'ready';

      // Ruffle already observes added object/embed subtrees. Its observer does not see an
      // existing native element whose src/data/type, or movie param, is populated later.
      // Reinsert only these still-native nodes at the very same position to hand them back
      // to that observer, without calling polyfill() again (which would leak observers).
      var pending = new Set();
      var timer = null;
      function queue(node) {
        if (!node || (node.localName !== 'object' && node.localName !== 'embed')) return;
        pending.add(node);
        if (timer !== null) return;
        timer = window.setTimeout(function () {
          timer = null;
          pending.forEach(function (element) {
            var parent = element.parentNode;
            if (!parent || !document.documentElement.contains(element)) return;
            var next = element.nextSibling;
            parent.removeChild(element);
            parent.insertBefore(element, next);
          });
          pending.clear();
        }, 0);
      }
      state.observer = new MutationObserver(function (records) {
        records.forEach(function (record) {
          if (record.type === 'attributes') {
            var node = record.target;
            queue(node.localName === 'param' ? node.parentElement : node);
          } else if (record.target.localName === 'object' &&
              Array.prototype.some.call(record.addedNodes, function (node) {
                return node.localName === 'param';
              })) {
            queue(record.target);
          }
        });
      });
      state.observer.observe(document, { subtree: true, childList: true, attributes: true,
        attributeFilter: ['src', 'data', 'type', 'classid', 'name', 'value'] });
    } catch (error) {
      fail();
    }
  };
  // A document-start callback can run before the parser has created <html>/<head>.
  // Legacy plugin detection above is synchronous; defer only attaching the local runtime.
  function attach() {
    var parent = document.head || document.documentElement;
    if (!parent) return false;
    parent.appendChild(script);
    return true;
  }
  if (!attach()) {
    var rootObserver = new MutationObserver(function () {
      if (attach()) rootObserver.disconnect();
    });
    rootObserver.observe(document, { childList: true, subtree: true });
  }
})();
