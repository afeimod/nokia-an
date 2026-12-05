(function () {
    // Android WebView can report POSIX/underscore locale tags that Intl rejects. Normalize
    // before Ruffle constructs its locale tables, while keeping the reference bootstrap flow.
    (function normalizeLocale() {
        if (!window.navigator) return;
        function valid(value) {
            try { return typeof Intl === 'object' && Intl && typeof Intl.Locale === 'function'
                ? new Intl.Locale(value).toString() : null; } catch (error) { return null; }
        }
        var raw = String(window.navigator.language || ''), normalized = valid(raw);
        if (!normalized) normalized = valid(raw.replace(/[.@].*$/, '').replace(/_/g, '-').trim()) || 'en-US';
        var languages = Array.isArray(window.navigator.languages) ? window.navigator.languages : [];
        var list = languages.map(function (value) {
            return valid(String(value || '').replace(/[.@].*$/, '').replace(/_/g, '-').trim()) || normalized;
        });
        if (!list.length) list = [normalized];
        try {
            Object.defineProperty(window.navigator, 'language', { configurable: true, get: function () { return normalized; } });
            Object.defineProperty(window.navigator, 'languages', { configurable: true, get: function () { return list.slice(); } });
        } catch (error) {}
    }());
    window.__nokiaDocumentStartFrames = true;
    if (window.__nokiaFlashInstalled) return;
    window.__nokiaFlashInstalled = true;
    function stage(name) {
        console.info('[Ruffle] ' + name + ' frame=' + (window.parent === window ? 'top' : 'child') + ' host=' + location.hostname);
    }
    function is4399Host(host) { return /(^|\.)4399\.com$/i.test(host || ''); }
    function announceRuntimeReady() {
        if (window.parent !== window && is4399Host(location.hostname))
            window.parent.postMessage({ type: 'nokia-flash-runtime-ready' }, '*');
    }
    stage('bootstrap-installed');
    var engineBase = 'https://nokia-browser.local/assets/browser/anwind-ruffle/';
    var performanceMode = window.__nokiaFlashPerformance !== false;
    var flashStorageAvailable = false;
    try {
        var storageProbe = '__nokia_flash_storage_probe__' + Math.random().toString(36).slice(2);
        window.localStorage.setItem(storageProbe, '1');
        window.localStorage.removeItem(storageProbe);
        flashStorageAvailable = true;
    } catch (storageError) {
        stage('local-storage-unavailable');
    }
    var config = Object.assign({}, window.RufflePlayer && window.RufflePlayer.config, {
        publicPath: engineBase,
        polyfills: true,
        favorFlash: false,
        autoplay: 'on',
        unmuteOverlay: 'visible',
        upgradeToHttps: false,
        preferredRenderer: window.__nokiaFlashRenderer || null,
        allowScriptAccess: true,
        allowFullscreen: true,
        splashScreen: false,
        // Keep SWF timing/renderer selection intact; remove MSAA and runtime warning spam
        // in the small handset LCD. Authored quality params are normalized below too.
        quality: performanceMode ? 'low' : null,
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

    // Keep the loader state on Window rather than in this script's closure. WebView can
    // evaluate the bootstrap again during a commit/finish callback, and a closure-local
    // promise would allow a second ruffle.js tag before the first one finishes.
    var loaderState = window.__nokiaRuffleLoaderState || {
        promise: null,
        initialized: false,
        attempts: 0
    };
    window.__nokiaRuffleLoaderState = loaderState;
    window.__nokiaLoadRuffle = function () {
        if (loaderState.promise) return loaderState.promise;
        var existing = window.RufflePlayer.newest && window.RufflePlayer.newest();
        if (existing) {
            try {
                if (!loaderState.initialized) {
                    if (window.RufflePlayer.init) window.RufflePlayer.init();
                    else if (typeof existing.polyfill === 'function') existing.polyfill();
                    loaderState.initialized = true;
                }
                announceRuntimeReady();
                return Promise.resolve(existing);
            } catch (error) {
                return Promise.reject(error);
            }
        }
        loaderState.attempts++;
        loaderState.promise = new Promise(function (resolve, reject) {
            function append() {
                var script = document.createElement('script');
                script.src = engineBase + 'ruffle.js';
                stage('runtime-request');
                script.onload = function () {
                    var source = window.RufflePlayer.newest && window.RufflePlayer.newest();
                    if (!source) { reject(new Error('Ruffle player API unavailable')); return; }
                    try {
                        if (!loaderState.initialized) {
                            if (window.RufflePlayer.init) window.RufflePlayer.init();
                            else source.polyfill();
                            loaderState.initialized = true;
                        }
                    } catch (error) { reject(error); return; }
                    stage('runtime-ready');
                    announceRuntimeReady();
                    resolve(source);
                    document.dispatchEvent(new CustomEvent('ruffleReady'));
                };
                script.onerror = function () {
                    script.remove();
                    reject(new Error('Local Ruffle assets could not be loaded'));
                };
                (document.head || document.documentElement).appendChild(script);
            }
            if (document.documentElement) append();
            else document.addEventListener('DOMContentLoaded', append, { once: true });
        });
        loaderState.promise.catch(function (error) {
            loaderState.promise = null;
            loaderState.initialized = false;
            console.error('[Ruffle]', error.message);
        });
        return loaderState.promise;
    };

    function isFlash(element) {
        if (!element || element.nodeType !== 1 || !/^(OBJECT|EMBED)$/.test(element.tagName)) return false;
        if (/shockwave-flash/i.test(element.type || '') || /d27cdb6e/i.test(element.getAttribute('classid') || '')) return true;
        if (/\.swf(?:[?#]|$)/i.test(element.getAttribute('data') || element.getAttribute('src') || '')) return true;
        return Array.prototype.some.call(element.querySelectorAll('param'), function (param) {
            return /^(movie|src)$/i.test(param.name) && /\.swf(?:[?#]|$)/i.test(param.value);
        });
    }
    // 4399's native-plugin preflight calls a 10px objtest.swf's checkflash()
    // after only 600ms. The capability probe itself is not playable content:
    // leave it native and answer only after this frame or a trusted 4399 game
    // frame has successfully initialized the local Ruffle runtime.
    var probeAliases = new Map();
    function configureProbe(element) {
        if (!element || !/^(OBJECT|EMBED|RUFFLE-OBJECT|RUFFLE-EMBED)$/.test(element.tagName || '')) return false;
        var movie = element.getAttribute('data') || element.getAttribute('src') || '';
        Array.prototype.forEach.call(element.querySelectorAll('param'), function (param) {
            if (/^movie$/i.test(param.name)) movie = param.value;
        });
        var url;
        try { url = new URL(movie, document.baseURI); } catch (error) { return false; }
        if (!/(^|\.)4399\.com$/i.test(location.hostname) || !/(^|\.)4399\.com$/i.test(url.hostname)
            || url.pathname !== '/jss/objtest.swf') return false;
        if (typeof element.checkflash !== 'function') element.checkflash = function () {
            var ready = false;
            try { ready = !!(window.RufflePlayer && typeof window.RufflePlayer.newest === 'function'
                && window.RufflePlayer.newest()); } catch (error) {}
            if (!ready && !window.__nokiaFlashRuntimeReadyFromFrame)
                throw new Error('Ruffle runtime is not ready');
            if (!element.__nokiaProbeLogged) { element.__nokiaProbeLogged = true; stage('compat-plugin-probe'); }
            return 1;
        };
        var id = element.getAttribute('id');
        if (id && probeAliases.size < 32) Array.prototype.forEach.call(element.querySelectorAll('embed'), function (embed) {
            var nestedId = embed.getAttribute('id');
            if (nestedId) probeAliases.set(nestedId, id);
        });
        return true;
    }
    if (/(^|\.)4399\.com$/i.test(location.hostname) && document.getElementById) {
        var nativeGetElementById = document.getElementById;
        document.getElementById = function (id) {
            var element = nativeGetElementById.call(this, id);
            if (this === document) {
                if (!element && probeAliases.has(String(id))) element = nativeGetElementById.call(this, probeAliases.get(String(id)));
                configureProbe(element);
            }
            return element;
        };
    }
    function enforcePerformanceQuality(element) {
        if (!performanceMode || !element) return;
        if (element.tagName === 'PARAM' && /^quality$/i.test(element.name || element.getAttribute('name') || '')) {
            if (String(element.value || '').toLowerCase() !== 'low') element.setAttribute('value', 'low');
            return;
        }
        if (/^(OBJECT|EMBED)$/.test(element.tagName || '') && element.hasAttribute('quality')
            && String(element.getAttribute('quality') || '').toLowerCase() !== 'low') element.setAttribute('quality', 'low');
        if (element.querySelectorAll) Array.prototype.forEach.call(element.querySelectorAll('param'), function (param) {
            if (/^quality$/i.test(param.name || param.getAttribute('name') || '')
                && String(param.value || '').toLowerCase() !== 'low') param.setAttribute('value', 'low');
        });
    }
    function configureMovie(element) {
        enforcePerformanceQuality(element);
        if (configureProbe(element)) return false;
        return isFlash(element);
    }
    function inspect(node) {
        var found = configureMovie(node);
        if (!node.querySelectorAll) return found;
        Array.prototype.forEach.call(node.querySelectorAll('object,embed'), function (element) {
            if (configureMovie(element)) found = true;
        });
        return found;
    }
    var trackedPlayers = new Set();
    var trackedFrames = new WeakSet();
    var resumePlayers = new Set();
    var active = window.__nokiaFlashActive !== false;
    function playerActivity(player) {
        if (active || !player.ruffle) return;
        var api = player.ruffle();
        if (api.isPlaying) { resumePlayers.add(player); api.suspend(); }
    }
    function trackPlayers(node) {
        if (!node || !node.querySelectorAll) return;
        var frames = Array.from(node.querySelectorAll('iframe,frame'));
        if (/^(IFRAME|FRAME)$/.test(node.tagName || '')) frames.push(node);
        frames.forEach(function (frame) {
            if (trackedFrames.has(frame)) return;
            trackedFrames.add(frame);
            frame.addEventListener('load', function () {
                if (frame.contentWindow) frame.contentWindow.postMessage({ type: 'nokia-flash-activity', active: active }, '*');
            });
        });
        var players = Array.from(node.querySelectorAll('ruffle-player,ruffle-object,ruffle-embed'));
        if (/^RUFFLE-(PLAYER|OBJECT|EMBED)$/.test(node.tagName || '')) players.push(node);
        players.forEach(function (player) {
            if (trackedPlayers.has(player)) return;
            trackedPlayers.add(player);
            player.addEventListener('loadeddata', function () {
                playerActivity(player);
                stage('player-loaded');
            });
            playerActivity(player);
        });
        trackedPlayers.forEach(function (player) {
            if (!player.isConnected) { trackedPlayers.delete(player); resumePlayers.delete(player); }
        });
    }
    window.__nokiaSetFlashActive = function (value) {
        active = !!value;
        window.__nokiaFlashActive = active;
        if (active) {
            resumePlayers.forEach(function (player) { if (player.isConnected) player.ruffle().resume(); });
            resumePlayers.clear();
        } else trackedPlayers.forEach(playerActivity);
        document.querySelectorAll('iframe,frame').forEach(function (frame) {
            if (frame.contentWindow) frame.contentWindow.postMessage({ type: 'nokia-flash-activity', active: active }, '*');
        });
    };
    function flashSnapshot() {
        var players = [];
        document.querySelectorAll('ruffle-player,ruffle-object,ruffle-embed').forEach(function (player) {
            try {
                var api = player.ruffle();
                var metadata = api.metadata;
                var rect = player.getBoundingClientRect();
                var canvas = player.shadowRoot && player.shadowRoot.querySelector('canvas');
                players.push({
                    displayWidth: Math.round(rect.width), displayHeight: Math.round(rect.height),
                    canvasWidth: canvas ? canvas.width : 0, canvasHeight: canvas ? canvas.height : 0,
                    state: api.readyState,
                    playing: !!api.isPlaying,
                    as3: metadata ? !!metadata.isActionScript3 : null,
                    swfVersion: metadata ? Number(metadata.swfVersion) || 0 : 0,
                    width: metadata ? Number(metadata.width) || 0 : 0,
                    height: metadata ? Number(metadata.height) || 0 : 0,
                    frameRate: metadata ? Number(metadata.frameRate) || 0 : 0,
                    localStorageAvailable: flashStorageAvailable,
                    renderer: String(api.loadedConfig && api.loadedConfig.preferredRenderer || 'auto').slice(0, 16)
                });
            } catch (error) {}
        });
        return players;
    }
    window.__nokiaFlashDiagnostics = {};
    function disposeFlashPlayers(done) {
        var waiting = new Set(), finished = false;
        function complete() {
            if (finished) return;
            finished = true;
            if (window.removeEventListener) window.removeEventListener('message', onAck);
            done();
        }
        function onAck(event) {
            if (!event.data || event.data.type !== 'nokia-flash-dispose-ack') return;
            waiting.delete(event.source);
            if (waiting.size === 0) complete();
        }
        window.addEventListener('message', onAck);
        document.querySelectorAll('iframe,frame').forEach(function (frame) {
            if (!frame.contentWindow) return;
            waiting.add(frame.contentWindow);
            frame.contentWindow.postMessage({ type: 'nokia-flash-dispose' }, '*');
        });
        document.querySelectorAll('ruffle-player,ruffle-object,ruffle-embed').forEach(function (player) {
            try { player.remove(); } catch (error) {}
        });
        if (waiting.size === 0) complete();
        else window.setTimeout(complete, 750);
    }
    window.__nokiaFlashDisposeDone = false;
    window.__nokiaDisposeFlash = function () {
        if (window.__nokiaFlashDisposeStarted) return;
        window.__nokiaFlashDisposeStarted = true;
        disposeFlashPlayers(function () { window.__nokiaFlashDisposeDone = true; });
    };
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
        if (event.data.type === 'nokia-flash-runtime-ready') {
            var childHost = '';
            try { childHost = new URL(event.origin).hostname; } catch (error) {}
            if (is4399Host(location.hostname) && is4399Host(childHost)
                && event.source !== window.parent) {
                window.__nokiaFlashRuntimeReadyFromFrame = true;
                if (window.parent !== window) window.parent.postMessage({ type: 'nokia-flash-runtime-ready' }, '*');
            }
            return;
        }
        if (event.data.type === 'nokia-flash-dispose' && window.parent !== window && event.source === window.parent) {
            disposeFlashPlayers(function () {
                try { event.source.postMessage({ type: 'nokia-flash-dispose-ack' }, '*'); } catch (error) {}
            });
            return;
        }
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
    function start() {
        trackPlayers(document);
        if (inspect(document)) window.__nokiaLoadRuffle();
        var observer = new MutationObserver(function (records) {
            var changed = new Set();
            var found = false;
            records.forEach(function (record) {
                if (record.type === 'attributes') {
                    var element = record.target.tagName === 'PARAM' ? record.target.parentElement : record.target;
                    if (configureMovie(element)) { changed.add(element); found = true; }
                } else {
                    Array.prototype.forEach.call(record.addedNodes, trackPlayers);
                    Array.prototype.forEach.call(record.addedNodes, function (node) {
                        if (node && node.nodeType === 1 && node.tagName === 'PARAM'
                            && configureMovie(node.parentElement)) {
                            changed.add(node.parentElement); found = true;
                        }
                    });
                    if (Array.prototype.some.call(record.addedNodes, inspect)) found = true;
                }
            });
            if (found) window.__nokiaLoadRuffle().then(function () {
                // Ruffle watches child insertion, not late movie/src attribute changes. Only
                // nudge unconverted native elements. A classid OBJECT may remain around a
                // converted RUFFLE-EMBED; moving it disconnects/reconnects the player, which
                // destroys its running instance and loads the SWF again. Recheck after the
                // loader resolves because conversion may have happened while we waited.
                changed.forEach(function (element) {
                    if (!element.isConnected || !isFlash(element)
                        || element.querySelectorAll('ruffle-player,ruffle-object,ruffle-embed').length) return;
                    for (var parent = element.parentElement; parent; parent = parent.parentElement) {
                        if (/^RUFFLE-(PLAYER|OBJECT|EMBED)$/.test(parent.tagName || '')) return;
                    }
                    element.parentNode.insertBefore(element, element.nextSibling);
                });
            }).catch(function () {});
        });
        observer.observe(document, { childList: true, subtree: true, attributes: true, attributeFilter: ['type', 'data', 'src', 'classid', 'name', 'value', 'quality'] });
        window.addEventListener('pagehide', function () { observer.disconnect(); }, { once: true });
    }
    window.addEventListener('pageshow', function (event) { if (event.persisted) start(); });
    start();
})();
