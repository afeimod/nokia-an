/* Adapted integration of AnwindWeb flash-bootstrap.js at 9a7b299; original runtime assets retained byte-for-byte. */
(function () {
    function normalizeRuffleLocale() {
        if (!window.navigator) return;
        function valid(value) {
            try { return typeof Intl === 'object' && Intl && typeof Intl.Locale === 'function'
                ? new Intl.Locale(value).toString() : null; }
            catch (error) { return null; }
        }
        var raw = String(window.navigator.language || '');
        var normalized = valid(raw);
        if (!normalized) {
            var candidate = raw.replace(/[.@].*$/, '').replace(/_/g, '-').trim();
            normalized = valid(candidate) || 'en-US';
        }
        var languages = Array.isArray(window.navigator.languages) ? window.navigator.languages : [];
        var list = languages.map(function (value) {
            var item = valid(String(value || '').replace(/[.@].*$/, '').replace(/_/g, '-').trim());
            return item || normalized;
        });
        if (!list.length) list = [normalized];
        try {
            Object.defineProperty(window.navigator, 'language', {
                configurable: true, get: function () { return normalized; }
            });
            Object.defineProperty(window.navigator, 'languages', {
                configurable: true, get: function () { return list.slice(); }
            });
        } catch (error) {
            // Some WebViews expose non-configurable Navigator properties. The runtime
            // still receives the original value there; all other integration remains active.
        }
    }
    normalizeRuffleLocale();
    if (window.__nokiaFlashInstalled && window.__nokiaFlashDocument === document) {
        if (window.__nokiaFlashLoadFailed && window.__nokiaLoadRuffle) window.__nokiaLoadRuffle().catch(function () {});
        return;
    }
    // A same-origin navigation out of an iframe's initial about:blank can reuse its
    // Window. The old root's invoked flag/HTMLCollections belong to the OLD document.
    if (window.__nokiaFlashInstalled) {
        if (window.__nokiaDisposeFlash) window.__nokiaDisposeFlash();
        window.RufflePlayer = { config: window.RufflePlayer && window.RufflePlayer.config || {} };
    }
    window.__nokiaFlashInstalled = true;
    window.__nokiaFlashDocument = document;
    var engineBase = 'https://nokia-browser.local/assets/browser/anwind-ruffle/';
    console.info('[Ruffle] document bootstrap installed; documentStart=' + Boolean(window.__nokiaDocumentStartFrames));
    var config = window.NokiaRuffleConfig ? window.NokiaRuffleConfig.apply(window.RufflePlayer && window.RufflePlayer.config) : Object.assign({}, window.RufflePlayer && window.RufflePlayer.config, {
        polyfills: true,
        favorFlash: false,
        autoplay: 'on',
        unmuteOverlay: 'visible',
        upgradeToHttps: false,
        preferredRenderer: window.__nokiaFlashRenderer || null,
        allowScriptAccess: true,
        allowFullscreen: true,
        splashScreen: false,
        logLevel: 'warn',
        fontSources: [engineBase + 'simhei.ttf'],
        defaultFonts: {
            sans: ['SimHei'], serif: ['SimHei'], typewriter: ['SimHei'],
            japaneseGothic: ['SimHei'], japaneseGothicMono: ['SimHei'], japaneseMincho: ['SimHei'],
            chineseSimplified: ['SimHei']
        }
    });
    window.RufflePlayer = window.RufflePlayer || {};
    window.RufflePlayer.config = config;
    if (window.NokiaRuffleConfig) window.NokiaRuffleConfig.installFontCache();

    if (!window.__nokiaResourceDiagnostics) {
        window.__nokiaResourceDiagnostics = true;
        var resourceExt = /\.([a-z0-9]{1,8})$/i;
        function safeResourceFields(raw, method, status, cors) {
            var url;
            try { url = new URL(raw, document.baseURI); } catch (error) { return ''; }
            if (!/^https?:$/.test(url.protocol) || !url.hostname || url.hostname.length > 253) return '';
            var ext = resourceExt.exec(url.pathname || '');
            var allowedExt = ['swf','xml','json','txt','bin','dat','data','pack','pck','bytes','zip','swz','atf','png','jpg','jpeg','gif','mp3','wav','ogg','aac','m4a','flv','f4v','mp4','webm','wasm','ttf','otf','woff','woff2','js','css'];
            var methodName = String(method || 'GET').toUpperCase();
            if (!/^(GET|HEAD|OPTIONS|POST|PUT|DELETE)$/.test(methodName)) methodName = 'OTHER';
            var statusNumber = Number(status) || 0;
            if (statusNumber < 0 || statusNumber > 599) statusNumber = 0;
            return '[NokiaResource] host=' + url.hostname.toLowerCase() +
                ' ext=' + (ext && allowedExt.indexOf(ext[1].toLowerCase()) >= 0 ? ext[1].toLowerCase() : '-') +
                ' method=' + methodName + ' status=' + statusNumber + ' cors=' + (cors ? 'possible' : 'unknown');
        }
        try {
            if (typeof window.fetch === 'function') {
                var originalFetch = window.fetch;
                window.fetch = function (input, init) {
                    var raw = typeof input === 'string' ? input : input && input.url;
                    var method = init && init.method || input && input.method || 'GET';
                    return originalFetch.apply(this, arguments).then(function (response) {
                        if (!response.ok) console.warn(safeResourceFields(raw, method, response.status, response.type === 'opaque'));
                        return response;
                    }, function (error) {
                        console.warn(safeResourceFields(raw, method, 0, true));
                        throw error;
                    });
                };
            }
        } catch (error) {}
        try {
            if (window.XMLHttpRequest) {
                var originalOpen = XMLHttpRequest.prototype.open;
                var originalSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function (method, url) {
                    this.__nokiaRequest = { method: method, url: url };
                    return originalOpen.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function () {
                    var xhr = this, request = xhr.__nokiaRequest || {};
                    xhr.addEventListener('loadend', function () {
                        if (xhr.status === 0 || xhr.status >= 400) {
                            console.warn(safeResourceFields(request.url, request.method, xhr.status, xhr.status === 0));
                        }
                    }, { once: true });
                    return originalSend.apply(this, arguments);
                };
            }
        } catch (error) {}
    }

    // Legacy plugin detection must succeed before the page decides whether to embed its movie.
    var mime = { type: 'application/x-shockwave-flash', suffixes: 'swf', description: 'Shockwave Flash' };
    var plugin = { name: 'Shockwave Flash', filename: 'libpepflashplayer.so', description: 'Shockwave Flash 32.0 r0', length: 1, 0: mime };
    mime.enabledPlugin = plugin;
    plugin.item = function (i) { return i === 0 ? mime : null; };
    plugin.namedItem = function (name) { return name === mime.type ? mime : null; };
    function augmented(original, extra, key) {
        var list = [];
        for (var i = 0; original && i < original.length; i++) list.push(original[i]);
        if (!list.some(function (item) { return item[key] === extra[key]; })) list.push(extra);
        list.forEach(function (item) { list[item[key]] = item; });
        list.item = function (index) { return list[index] || null; };
        list.namedItem = function (name) { return list[name] || null; };
        list.refresh = function () {};
        return list;
    }
    try {
        var plugins = augmented(navigator.plugins, plugin, 'name');
        var mimes = augmented(navigator.mimeTypes, mime, 'type');
        Object.defineProperty(navigator, 'plugins', { get: function () { return plugins; }, configurable: true });
        Object.defineProperty(navigator, 'mimeTypes', { get: function () { return mimes; }, configurable: true });
    } catch (error) { console.warn('[Flash] plugin detection shim unavailable'); }

    var loading, retryTimer = null, attempts = 0, initializedSources = new WeakSet();
    function availableSource() {
        var root = window.RufflePlayer;
        try { return root && typeof root.newest === 'function' ? root.newest() : null; }
        catch (error) { return null; }
    }
    function initializeSource(source) {
        if (!source || typeof source.polyfill !== 'function') throw new Error('Ruffle player API unavailable');
        if (!initializedSources.has(source)) {
            // Sites often assign a fresh RufflePlayer.config later in their page header,
            // replacing our document-start defaults. Merge the embedded-player defaults
            // again before Ruffle's init checks `polyfills` and starts object conversion.
            if (window.NokiaRuffleConfig)
                window.RufflePlayer.config = window.NokiaRuffleConfig.apply(window.RufflePlayer.config);
            // A page may have registered a runtime without invoking its API yet.
            // Do not resolve early merely because a newest() function exists.
            if (typeof window.RufflePlayer.init === 'function') window.RufflePlayer.init();
            else source.polyfill();
            // A page can replace the document-start namespace with a config-only object.
            // Some Ruffle builds retain init() but skip its polyfill registration in that
            // case; ensure native object/embed conversion is actually installed.
            if (typeof customElements === 'object' && customElements &&
                !customElements.get('ruffle-object') && !customElements.get('ruffle-embed'))
                source.polyfill();
            initializedSources.add(source);
        }
        window.__nokiaFlashLoadFailed = false;
        console.info('[Ruffle] runtime initialized; objectPolyfill=' + Boolean(typeof customElements === 'object' && customElements && customElements.get('ruffle-object')));
        return source;
    }
    window.__nokiaLoadRuffle = function () {
        if (loading) return loading;
        console.info('[Ruffle] loading local runtime');
        var existing = availableSource();
        if (existing) {
            try { return Promise.resolve(initializeSource(existing)); }
            catch (error) { return Promise.reject(error); }
        }
        attempts++;
        loading = new Promise(function (resolve, reject) {
            function append() {
                var script = document.createElement('script'), finished = false;
                script.src = engineBase + 'ruffle.js';
                var timeout = window.setTimeout(function () { fail('Local Ruffle assets timed out'); }, 10000);
                function fail(message) {
                    if (finished) return;
                    finished = true; if (window.clearTimeout) window.clearTimeout(timeout);
                    script.remove(); reject(new Error(message));
                }
                script.onload = function () {
                    if (finished) return;
                    finished = true; if (window.clearTimeout) window.clearTimeout(timeout);
                    try {
                        var source = availableSource();
                        if (window.NokiaRuffleConfig && window.RufflePlayer.sources)
                            window.NokiaRuffleConfig.bindSource(window.RufflePlayer.sources.local);
                        initializeSource(source);
                        resolve(source);
                        document.dispatchEvent(new CustomEvent('ruffleReady'));
                    } catch (error) { script.remove(); reject(error); }
                };
                script.onerror = function () { fail('Local Ruffle assets could not be loaded'); };
                (document.head || document.documentElement).appendChild(script);
            }
            if (document.documentElement) append();
            else document.addEventListener('DOMContentLoaded', append, { once: true });
        });
        loading.catch(function (error) {
            loading = null; window.__nokiaFlashLoadFailed = true;
            console.error('[Ruffle]', error.message);
            // Commit/finished may have happened before a script error. Retry a live Flash
            // document at most twice; retain the failed result and never invent success.
            if (attempts < 3 && !disposed && retryTimer === null) retryTimer = window.setTimeout(function () {
                retryTimer = null;
                if (!disposed && inspect(document)) window.__nokiaLoadRuffle().catch(function () {});
            }, attempts * 1000);
        });
        return loading;
    };

    function isFlash(element) {
        if (!element || element.nodeType !== 1 || !/^(OBJECT|EMBED)$/.test(element.tagName)) return false;
        if (/shockwave-flash/i.test(element.type || '') || /d27cdb6e/i.test(element.getAttribute('classid') || '')) return true;
        if (/\.swf(?:[?#]|$)/i.test(element.getAttribute('data') || element.getAttribute('src') || '')) return true;
        return Array.prototype.some.call(element.querySelectorAll('param'), function (param) {
            return /^(movie|src)$/i.test(param.name) && /\.swf(?:[?#]|$)/i.test(param.value);
        });
    }
    function configureMovie(element) { return isFlash(element); }
    function inspect(node) {
        var found = configureMovie(node);
        if (!node.querySelectorAll) return found;
        Array.prototype.forEach.call(node.querySelectorAll('object,embed'), function (element) {
            if (configureMovie(element)) found = true;
        });
        return found;
    }
    var trackedPlayers = new Set();
    var trackedFrames = new Set();
    var frameLoads = new WeakMap();
    var playerLoads = new WeakMap();
    var resumePlayers = new Set();
    var hostActive = window.__nokiaFlashActive !== false;
    var pageHidden = false;
    var active = hostActive && !document.hidden;
    var observer = null;
    var nativeAttributes = ['type', 'data', 'src', 'classid', 'name', 'value'];
    function forgetDetached() {
        trackedPlayers.forEach(function (player) {
            if (!player.isConnected) {
                if (player.removeEventListener) player.removeEventListener('loadeddata', playerLoads.get(player));
                trackedPlayers.delete(player); resumePlayers.delete(player); playerLoads.delete(player);
            }
        });
        trackedFrames.forEach(function (frame) {
            if (!frame.isConnected) {
                if (frame.removeEventListener) frame.removeEventListener('load', frameLoads.get(frame));
                trackedFrames.delete(frame); frameLoads.delete(frame);
            }
        });
    }
    function playerActivity(player) {
        if (active || !player.ruffle || resumePlayers.has(player)) return;
        try {
            var api = player.ruffle();
            if (api.isPlaying) { resumePlayers.add(player); api.suspend(); }
        } catch (error) {}
    }
    function trackPlayers(node) {
        if (!node || !node.querySelectorAll) return;
        var frames = Array.from(node.querySelectorAll('iframe,frame'));
        if (/^(IFRAME|FRAME)$/.test(node.tagName || '')) frames.push(node);
        frames.forEach(function (frame) {
            if (trackedFrames.has(frame)) return;
            trackedFrames.add(frame);
            var onLoad = function () {
                var child = frame.contentWindow;
                if (!child) return;
                try {
                    // Blink may reuse the initial about:blank Window without rerunning
                    // its document-start hook on a same-origin navigation. Rebind the
                    // saved installer to the NEW Document instead of leaving Ruffle's
                    // invoked flag and native-element collections on about:blank.
                    if (child.__nokiaFlashDocument !== child.document && typeof child.__nokiaInstallFlashDocument === 'function')
                        child.__nokiaInstallFlashDocument();
                } catch (error) {} // Cross-origin documents own their document-start hook.
                child.postMessage({ type: 'nokia-flash-activity', active: active }, '*');
            };
            frameLoads.set(frame, onLoad);
            frame.addEventListener('load', onLoad);
            // The host installs the bootstrap in each document, including cross-origin frames.
            // Ruffle's own frame crawler must not eagerly inject an engine into ordinary iframes.
            if (window.__nokiaDocumentStartFrames && frame.dataset) frame.dataset.rufflePolyfilled = '';
            onLoad();
        });
        var players = Array.from(node.querySelectorAll('ruffle-player,ruffle-object,ruffle-embed'));
        if (/^RUFFLE-(PLAYER|OBJECT|EMBED)$/.test(node.tagName || '')) players.push(node);
        players.forEach(function (player) {
            if (trackedPlayers.has(player)) return;
            console.info('[Ruffle] embedded player element created: ' + String(player.tagName || 'player').toLowerCase());
            trackedPlayers.add(player);
            var onLoaded = function () { playerActivity(player); };
            playerLoads.set(player, onLoaded);
            player.addEventListener('loadeddata', onLoaded);
            playerActivity(player);
        });
        forgetDetached();
    }
    function updateActivity() {
        active = hostActive && !pageHidden && !document.hidden;
        forgetDetached();
        if (active) {
            resumePlayers.forEach(function (player) {
                try { if (player.isConnected) player.ruffle().resume(); } catch (error) {}
            });
            resumePlayers.clear();
        } else trackedPlayers.forEach(playerActivity);
        trackedFrames.forEach(function (frame) {
            if (frame.contentWindow) frame.contentWindow.postMessage({ type: 'nokia-flash-activity', active: active }, '*');
        });
    }
    window.__nokiaSetFlashActive = function (value) {
        hostActive = !!value;
        window.__nokiaFlashActive = hostActive;
        updateActivity();
    };
    document.addEventListener('visibilitychange', updateActivity);
    function flashSnapshot() {
        var players = [];
        document.querySelectorAll('ruffle-player,ruffle-object,ruffle-embed').forEach(function (player) {
            try {
                var api = player.ruffle();
                var metadata = api.metadata;
                players.push({
                    state: api.readyState,
                    playing: !!api.isPlaying,
                    as3: metadata ? !!metadata.isActionScript3 : null,
                    swfVersion: metadata ? Number(metadata.swfVersion) || 0 : 0,
                    width: metadata ? Number(metadata.width) || 0 : 0,
                    height: metadata ? Number(metadata.height) || 0 : 0,
                    frameRate: metadata ? Number(metadata.frameRate) || 0 : 0,
                    renderer: String(api.loadedConfig && api.loadedConfig.preferredRenderer || 'auto').slice(0, 16)
                });
            } catch (error) {}
        });
        return players;
    }
    window.__nokiaFlashDiagnostics = {};
    window.__nokiaRequestFlashDiagnostics = function (id) {
        if (typeof id !== 'string') return;
        var results = window.__nokiaFlashDiagnostics[id] = [];
        results.push({ host: location.hostname, players: flashSnapshot() });
        document.querySelectorAll('iframe,frame').forEach(function (frame) {
            if (frame.contentWindow) frame.contentWindow.postMessage({ type: 'nokia-flash-diagnostic-request', id: id }, '*');
        });
        window.setTimeout(function () { delete window.__nokiaFlashDiagnostics[id]; }, 5000);
    };
    window.addEventListener('message', function (event) {
        if (!event.data) return;
        if (event.data.type === 'nokia-flash-diagnostic-response') {
            var results = window.__nokiaFlashDiagnostics[event.data.id];
            if (results && typeof event.data.host === 'string' && Array.isArray(event.data.players)) {
                results.push(event.data);
            } else if (window.parent !== window && event.source !== window.parent) {
                window.parent.postMessage(event.data, '*');
            }
            return;
        }
        if (window.parent === window || event.source !== window.parent) return;
        if (event.data.type === 'nokia-flash-activity') {
            window.__nokiaSetFlashActive(event.data.active);
        } else if (event.data.type === 'nokia-flash-diagnostic-request' && typeof event.data.id === 'string') {
            document.querySelectorAll('iframe,frame').forEach(function (frame) {
                if (frame.contentWindow) frame.contentWindow.postMessage(event.data, '*');
            });
            event.source.postMessage({ type: 'nokia-flash-diagnostic-response', id: event.data.id, host: location.hostname, players: flashSnapshot() }, '*');
        }
    });
    window.__nokiaFlashSnapshot = flashSnapshot;
    window.addEventListener('error', function (event) { console.error('[Flash] ' + String(event.message || 'resource error')); });
    window.addEventListener('unhandledrejection', function (event) { console.error('[Flash] ' + String(event.reason && event.reason.message || event.reason || 'promise rejection')); });
    var watchedMovies = new Set(), disposed = false;
    function watchMovies(node) {
        if (!node || !node.querySelectorAll) return;
        var movies = Array.from(node.querySelectorAll('object,embed,param'));
        // Dynamically inserted elements are not returned by querySelectorAll on themselves.
        // Watch the root too, so sites that add an empty <object> and set data/src later
        // trigger the same immediate Flash conversion as the reference's subtree observer.
        if (/^(OBJECT|EMBED|PARAM)$/.test(node.tagName || '')) movies.push(node);
        movies.forEach(function (movie) {
            if (watchedMovies.has(movie)) return;
            watchedMovies.add(movie);
            observer.observe(movie, { attributes: true, attributeFilter: nativeAttributes });
        });
    }
    function reconnectObserver() {
        observer.disconnect();
        observer.observe(document, { childList: true, subtree: true });
        watchedMovies.forEach(function (movie) {
            if (movie.isConnected) observer.observe(movie, { attributes: true, attributeFilter: nativeAttributes });
            else watchedMovies.delete(movie);
        });
    }
    function start() {
        if (disposed) return;
        if (!observer) observer = new MutationObserver(function (records) {
            var changed = new Set(), found = false, removed = false;
            records.forEach(function (record) {
                if (record.type === 'attributes') {
                    var element = record.target.tagName === 'PARAM' ? record.target.parentElement : record.target;
                    if (configureMovie(element)) { changed.add(element); found = true; }
                } else {
                    if (record.removedNodes && record.removedNodes.length) removed = true;
                    if (record.target && record.target.tagName === 'OBJECT' && inspect(record.target)) { changed.add(record.target); found = true; }
                    Array.prototype.forEach.call(record.addedNodes, function (node) {
                        watchMovies(node); trackPlayers(node);
                        if (inspect(node)) found = true;
                    });
                }
            });
            if (removed) { forgetDetached(); reconnectObserver(); }
            if (found) {
                console.info('[Ruffle] embedded Flash detected in document mutations; initializing');
                window.__nokiaLoadRuffle().then(function () {
                    // Ruffle's polyfill watches child insertion, not late movie/src attribute changes.
                    changed.forEach(function (element) {
                        if (element.parentNode) element.parentNode.insertBefore(element, element.nextSibling);
                    });
                }).catch(function () {});
            }
        });
        reconnectObserver();
        watchMovies(document); trackPlayers(document);
        if (inspect(document)) {
            console.info('[Ruffle] embedded Flash detected during document scan; initializing');
            window.__nokiaLoadRuffle().catch(function () {});
        }
    }
    window.__nokiaDisposeFlash = function () {
        if (disposed) return;
        pageHidden = true; updateActivity(); disposed = true;
        if (observer) observer.disconnect();
        if (retryTimer !== null && window.clearTimeout) window.clearTimeout(retryTimer);
        retryTimer = null;
        trackedPlayers.forEach(function (player) {
            if (player.removeEventListener) player.removeEventListener('loadeddata', playerLoads.get(player));
        });
        trackedFrames.forEach(function (frame) {
            if (frame.removeEventListener) frame.removeEventListener('load', frameLoads.get(frame));
        });
        trackedPlayers.clear(); trackedFrames.clear(); resumePlayers.clear(); watchedMovies.clear();
        if (window.NokiaRuffleConfig) window.NokiaRuffleConfig.clearFontCache();
    };
    window.addEventListener('pagehide', function (event) {
        pageHidden = true; updateActivity();
        if (observer) observer.disconnect();
        if (window.NokiaRuffleConfig) window.NokiaRuffleConfig.clearFontCache();
        if (!event.persisted) window.__nokiaDisposeFlash();
    });
    window.addEventListener('pageshow', function (event) {
        if (event.persisted && !disposed) { pageHidden = false; start(); updateActivity(); }
    });
    start();
})();
