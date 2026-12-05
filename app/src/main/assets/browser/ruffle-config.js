/* Flash defaults match AnwindWeb 9a7b299ca767450f77130d06ea1f92a524cd10ef.
 * SimHei is loaded into Ruffle's device-font system, not a CSS substitution. */
(function () {
  'use strict';
  if (window.NokiaRuffleConfig) return;
  var publicPath = 'https://nokia-browser.local/assets/browser/anwind-ruffle/';
  function apply(existing) {
    var result = Object.assign({
      polyfills: true, favorFlash: false,
      autoplay: 'on', unmuteOverlay: 'visible', upgradeToHttps: false,
      preferredRenderer: window.__nokiaFlashRenderer || null,
      allowScriptAccess: true, allowFullscreen: true, splashScreen: false,
      logLevel: 'warn'
    }, existing || {});
    result.fontSources = [publicPath + 'simhei.ttf'].concat(existing && existing.fontSources || [])
      .filter(function (url, index, all) { return all.indexOf(url) === index; });
    result.defaultFonts = Object.assign({
      sans: ['SimHei'], serif: ['SimHei'], typewriter: ['SimHei'],
      japaneseGothic: ['SimHei'], japaneseGothicMono: ['SimHei'],
      japaneseMincho: ['SimHei'], chineseSimplified: ['SimHei']
    }, existing && existing.defaultFonts || {});
    // publicPath belongs to a runtime SOURCE, not to all versions a page may register.
    // Leaving it unset allows a site's newer Ruffle to resolve its own matching chunks.
    return result;
  }
  // Ruffle 0.4.1 must register device fonts in EACH player builder. Only share the
  // transient JS bytes for simultaneous loads; never omit a player's fontSources.
  // Leave WASM Responses streaming and all ordinary requests completely untouched.
  var fontBatch = null, fontTimer = null, cacheInstalled = false;
  function clearFontBatch() {
    fontBatch = null;
    if (fontTimer !== null && window.clearTimeout) window.clearTimeout(fontTimer);
    fontTimer = null;
  }
  function installFontCache() {
    if (cacheInstalled || typeof window.fetch !== 'function' || typeof Proxy !== 'function') return;
    cacheInstalled = true;
    var originalFetch = window.fetch;
    window.fetch = function (input, init) {
      if (input !== publicPath + 'simhei.ttf' || init !== undefined) return originalFetch.apply(this, arguments);
      if (!fontBatch) {
        var batch = originalFetch.call(this, input).then(function (response) {
          if (!response.ok) { clearFontBatch(); return { response: response }; }
          return response.arrayBuffer().then(function (bytes) {
            // Bound retained bytes to the current loading burst, not the document lifetime.
            if (fontBatch === batch) fontTimer = window.setTimeout(clearFontBatch, 1000);
            return { response: response, bytes: bytes };
          });
        });
        fontBatch = batch;
        batch.catch(function () { if (fontBatch === batch) clearFontBatch(); });
      }
      return fontBatch.then(function (entry) {
        if (!entry.bytes) return entry.response;
        return new Proxy(entry.response, { get: function (response, key) {
          if (key === 'arrayBuffer') return function () { return Promise.resolve(entry.bytes); };
          var value = Reflect.get(response, key, response);
          return typeof value === 'function' ? value.bind(response) : value;
        } });
      });
    };
  }
  function bindSource(source) {
    if (!source || !source.options || source.options.__nokiaBoundPath) return source;
    var firstLoad = source.options.onFirstLoad;
    if (typeof firstLoad !== 'function') return source;
    source.options.__nokiaBoundPath = true;
    source.options.onFirstLoad = function () {
      var root = window.RufflePlayer || (window.RufflePlayer = {});
      var originalConfig = root.config;
      var config = originalConfig && typeof originalConfig === 'object' ? originalConfig : (root.config = {});
      var hadPath = Object.prototype.hasOwnProperty.call(config, 'publicPath');
      var oldPath = config.publicPath;
      config.publicPath = publicPath;
      try { return firstLoad.apply(this, arguments); }
      finally {
        if (hadPath) config.publicPath = oldPath; else delete config.publicPath;
        if (config !== originalConfig) root.config = originalConfig;
      }
    };
    return source;
  }
  window.NokiaRuffleConfig = { apply: apply, bindSource: bindSource,
    installFontCache: installFontCache, clearFontCache: clearFontBatch };
})();
