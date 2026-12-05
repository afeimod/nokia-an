/* User-triggered dynamic viewport zoom. Loading this script performs no DOM mutation. */
(function installNokiaPageZoom(window, document) {
  'use strict';
  if (!window || !document) return;
  if (window.NokiaPageZoom && window.NokiaPageZoom.version === 1) return;

  var state = {
    active: false,
    mode: 'idle',
    zoom: 1,
    generation: 0,
    anchorGeneration: 0,
    baseWidth: 0,
    baseScale: 1,
    snapshots: [],
    createdMetas: [],
    panStyles: [],
    observer: null
  };

  function attr(node, name) { return node && node.getAttribute(name); }
  function isViewport(node) {
    return !!node && String(attr(node, 'name') || '').toLowerCase() === 'viewport';
  }
  function viewportMetas() {
    var nodes = document.querySelectorAll ? document.querySelectorAll('meta') : [];
    var result = [];
    for (var i = 0; i < nodes.length; i++) if (isViewport(nodes[i])) result.push(nodes[i]);
    return result;
  }
  function connected(node) {
    if (!node) return false;
    if (node.isConnected !== undefined) return node.isConnected;
    return !!(document.documentElement && document.documentElement.contains
      && document.documentElement.contains(node));
  }
  function snapshotFor(node) {
    for (var i = 0; i < state.snapshots.length; i++) {
      if (state.snapshots[i].node === node) return state.snapshots[i];
    }
    return null;
  }
  function isCreated(node) { return state.createdMetas.indexOf(node) !== -1; }
  function hasViewport(node) {
    if (isViewport(node) || snapshotFor(node) || isCreated(node)) return true;
    var descendants = node && node.querySelectorAll ? node.querySelectorAll('meta') : [];
    for (var i = 0; i < descendants.length; i++) if (isViewport(descendants[i])) return true;
    return false;
  }
  function save(node) {
    if (!isViewport(node) || isCreated(node) || snapshotFor(node)) return;
    state.snapshots.push({ node: node, name: attr(node, 'name'), content: attr(node, 'content') });
  }
  function savePage() {
    state.snapshots = [];
    var list = viewportMetas();
    for (var i = 0; i < list.length; i++) save(list[i]);
    var root = document.documentElement;
    var visual = window.visualViewport;
    state.baseWidth = Number(root && root.clientWidth) || Number(window.innerWidth) || 0;
    state.baseScale = Number(visual && visual.scale) || 1;
    if (!isFinite(state.baseScale) || state.baseScale <= 0) state.baseScale = 1;
  }
  function editProperty(content, property, value) {
    var parts = String(content || '').split(/[,;]/);
    var output = [];
    var replaced = false;
    for (var i = 0; i < parts.length; i++) {
      var part = parts[i].trim();
      if (!part) continue;
      var match = part.match(/^([^=\s]+)\s*(?:=\s*(.*))?$/);
      if (match && match[1].toLowerCase() === property) {
        if (!replaced) output.push(property + '=' + value);
        replaced = true;
      } else output.push(part);
    }
    if (!replaced) output.push(property + '=' + value);
    return output.join(',');
  }
  function baseContent(node) {
    var snapshot = snapshotFor(node);
    return snapshot ? snapshot.content || '' : '';
  }
  function mutate(fn) {
    var observer = state.observer;
    if (observer) observer.disconnect();
    try { fn(); }
    finally {
      if (observer) observeAgain();
    }
  }
  function observeAgain() {
    if (state.observer && (document.documentElement || document)) {
      state.observer.observe(document.documentElement || document, {
        subtree: true,
        childList: true,
        attributes: true,
        attributeOldValue: true,
        attributeFilter: ['name', 'content', 'style']
      });
    }
  }
  function setAttr(node, name, value) {
    if (value == null) node.removeAttribute(name);
    else node.setAttribute(name, String(value));
  }
  function ensureViewportMeta() {
    var list = viewportMetas();
    if (list.length) return list;
    var node = document.createElement('meta');
    node.setAttribute('name', 'viewport');
    var parent = document.head || document.documentElement;
    if (!parent || !parent.appendChild) return [];
    parent.appendChild(node);
    state.createdMetas.push(node);
    return [node];
  }
  function forcedContent(zoom, node) {
    var scale = state.baseScale * zoom;
    var content = baseContent(node);
    // The reference's cw/z canvas is the zoom-OUT domain only. Shrinking the
    // layout width while enlarging reflows responsive sites to the screen width,
    // leaving Chromium no horizontal extent to pan. Keep the original canvas
    // when magnifying; visualViewport becomes smaller and can move on both axes.
    content = editProperty(content, 'width', Math.round(state.baseWidth / Math.min(zoom, 1)));
    content = editProperty(content, 'initial-scale', scale);
    content = editProperty(content, 'minimum-scale', scale);
    content = editProperty(content, 'maximum-scale', scale);
    content = editProperty(content, 'user-scalable', 'yes');
    return content;
  }
  function unlockedContent(node) {
    var content = baseContent(node);
    content = editProperty(content, 'user-scalable', 'yes');
    content = editProperty(content, 'minimum-scale', '0.25');
    content = editProperty(content, 'maximum-scale', '10');
    return content;
  }
  function applyMetaContent(contentForNode) {
    var list = ensureViewportMeta();
    if (!list.length) return;
    mutate(function () {
      for (var i = 0; i < list.length; i++) {
        save(list[i]);
        list[i].setAttribute('content', contentForNode(list[i]));
      }
    });
  }
  var panProperties = ['overflow-x', 'overflow-y', 'touch-action'];
  function unlockPan() {
    var nodes = [document.documentElement, document.body];
    mutate(function () {
      for (var i = 0; i < nodes.length; i++) {
        var node = nodes[i];
        if (!node || !node.style || !node.style.setProperty) continue;
        var found = null;
        for (var j = 0; j < state.panStyles.length; j++) if (state.panStyles[j].node === node) found = state.panStyles[j];
        if (!found) {
          found = { node: node, values: [] };
          for (var k = 0; k < panProperties.length; k++) {
            var name = panProperties[k];
            found.values.push({ name: name, value: node.style.getPropertyValue(name), priority: node.style.getPropertyPriority(name) });
          }
          state.panStyles.push(found);
        }
        // Only an explicit user zoom overrides document-wide scroll/gesture locks.
        // Keep width/position/game descendants intact and restore the exact original
        // property values/priorities without overwriting unrelated inline changes.
        for (var n = 0; n < panProperties.length; n++) node.style.setProperty(panProperties[n], 'auto', 'important');
      }
    });
  }
  function restorePan() {
    for (var i = 0; i < state.panStyles.length; i++) {
      var item = state.panStyles[i];
      for (var j = 0; j < item.values.length; j++) {
        var property = item.values[j];
        if (property.value) item.node.style.setProperty(property.name, property.value, property.priority);
        else item.node.style.removeProperty(property.name);
      }
    }
    state.panStyles = [];
  }
  function installObserver() {
    if (state.observer || !window.MutationObserver) return;
    state.observer = new window.MutationObserver(function (records) {
      if (!state.active) return;
      var changed = false;
      for (var i = 0; i < records.length; i++) {
        var record = records[i];
        if (record.type === 'attributes' && record.attributeName === 'style' &&
            (record.target === document.documentElement || record.target === document.body)) changed = true;
        else if (record.type === 'attributes' && String(record.target.tagName || '').toLowerCase() === 'meta') {
          var node = record.target;
          if (isViewport(node) || snapshotFor(node) || isCreated(node)) {
            // Keep the exact pre-takeover values; page overwrites must not replace our snapshot.
            save(node);
            changed = true;
          }
        } else if (record.type === 'childList') {
          var removed = record.removedNodes || [];
          for (var r = 0; r < removed.length; r++) if (hasViewport(removed[r])) changed = true;
          var added = record.addedNodes || [];
          for (var a = 0; a < added.length; a++) if (hasViewport(added[a]) || String(added[a].tagName).toLowerCase() === 'body') changed = true;
        }
      }
      if (changed) applyCurrent();
    });
    observeAgain();
  }
  function begin() {
    if (state.active) return true;
    savePage();
    if (!(state.baseWidth > 0)) return false;
    state.active = true;
    state.generation++;
    installObserver();
    return true;
  }
  function applyCurrent() {
    if (!state.active) return;
    applyMetaContent(function (node) {
      return state.mode === 'forced' ? forcedContent(state.zoom, node) : unlockedContent(node);
    });
    unlockPan();
  }
  function anchorBefore(xFraction, yFraction) {
    var visual = window.visualViewport;
    var width = Number(visual && visual.width) || Number(window.innerWidth) || 1;
    var height = Number(visual && visual.height) || Number(window.innerHeight) || 1;
    var left = Number(visual && visual.pageLeft);
    var top = Number(visual && visual.pageTop);
    if (!isFinite(left)) left = Number(window.scrollX) || 0;
    if (!isFinite(top)) top = Number(window.scrollY) || 0;
    return { x: left + xFraction * width, y: top + yFraction * height };
  }
  function scheduleAnchor(anchor, xFraction, yFraction, generation, token) {
    var callback = function () {
      if (!state.active || generation !== state.generation || token !== state.anchorGeneration) return;
      var visual = window.visualViewport;
      var width = Number(visual && visual.width) || Number(window.innerWidth) || 1;
      var height = Number(visual && visual.height) || Number(window.innerHeight) || 1;
      if (window.scrollTo) window.scrollTo(anchor.x - xFraction * width, anchor.y - yFraction * height);
    };
    if (window.requestAnimationFrame) window.requestAnimationFrame(callback);
    else if (window.setTimeout) window.setTimeout(callback, 0);
    else callback();
  }
  function normalizeFraction(value) {
    var n = Number(value);
    if (!isFinite(n)) return 0.5;
    return Math.max(0, Math.min(1, n));
  }
  function apply(zoom, xFraction, yFraction) {
    var z = Number(zoom);
    if (!isFinite(z)) return false;
    z = Math.max(0.25, Math.min(10, z));
    var xf = normalizeFraction(xFraction);
    var yf = normalizeFraction(yFraction);
    if (!begin()) return false;
    var anchor = anchorBefore(xf, yf);
    state.mode = Math.abs(z - 1) < 0.001 ? 'reset' : 'forced';
    state.zoom = z;
    if (state.mode === 'reset') return reset();
    var generation = state.generation;
    var token = ++state.anchorGeneration;
    applyCurrent();
    scheduleAnchor(anchor, xf, yf, generation, token);
    return true;
  }
  function unlock() {
    if (!begin()) return false;
    state.mode = 'unlock';
    state.zoom = 1;
    state.anchorGeneration++;
    applyCurrent();
    return true;
  }
  function reset() {
    state.anchorGeneration++;
    state.generation++;
    if (!state.active) {
      state.zoom = 1;
      state.mode = 'idle';
      return true;
    }
    if (state.observer) {
      state.observer.disconnect();
      state.observer = null;
    }
    mutate(function () {
      restorePan();
      for (var i = 0; i < state.snapshots.length; i++) {
        var item = state.snapshots[i];
        if (!connected(item.node)) continue;
        setAttr(item.node, 'name', item.name);
        setAttr(item.node, 'content', item.content);
      }
      for (var j = 0; j < state.createdMetas.length; j++) {
        var created = state.createdMetas[j];
        if (connected(created) && created.parentNode) created.parentNode.removeChild(created);
      }
    });
    state.active = false;
    state.mode = 'idle';
    state.zoom = 1;
    state.baseWidth = 0;
    state.baseScale = 1;
    state.snapshots = [];
    state.createdMetas = [];
    state.observer = null;
    return true;
  }

  // Native pinch streams end with CANCEL. Retain a short guard for delayed trusted
  // activation events, including in child documents, without blocking keyboard clicks.
  var multiTapActive = false, tapBlockedUntil = 0;
  function suppressTap(value, relay) {
    multiTapActive = value === true;
    tapBlockedUntil = value === null ? 0 : Date.now() + 500;
    if (relay !== false && document.querySelectorAll) {
      var frames = document.querySelectorAll('iframe,frame');
      for (var i = 0; i < frames.length; i++) {
        try { if (frames[i].contentWindow) frames[i].contentWindow.postMessage({ type: 'nokia-suppress-tap', active: value }, '*'); } catch (ignore) {}
      }
    }
  }
  function blockActivation(event) {
    if (!event.isTrusted || (event.type === 'click' && event.detail === 0)) return;
    if (multiTapActive || Date.now() < tapBlockedUntil) {
      event.preventDefault(); event.stopImmediatePropagation();
    }
  }
  if (window.addEventListener) {
    ['click', 'auxclick', 'contextmenu'].forEach(function (name) { window.addEventListener(name, blockActivation, true); });
    window.addEventListener('message', function (event) {
      if (window.parent !== window && event.source === window.parent && event.data && event.data.type === 'nokia-suppress-tap') suppressTap(event.data.active);
    });
    window.addEventListener('touchstart', function (event) {
      if (event.isTrusted && event.touches && event.touches.length > 1) suppressTap(true);
      else if (event.isTrusted && !multiTapActive) suppressTap(null);
    }, { capture: true, passive: true });
  }
  window.NokiaPageZoom = {
    version: 1,
    apply: apply,
    unlock: unlock,
    suppressTap: suppressTap,
    reset: reset,
    getZoom: function () { return state.zoom; },
    getState: function () {
      return { active: state.active, mode: state.mode, zoom: state.zoom,
        generation: state.generation, baseWidth: state.baseWidth, baseScale: state.baseScale };
    }
  };
})(window, document);
