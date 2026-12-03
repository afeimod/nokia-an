/*
 * BrowserPanel's non-privileged handset-key bridge. Injected at document start in every frame.
 * Messages carry only a whitelisted key and down/up action; no native bridge or page data is exposed.
 */
(function () {
  'use strict';
  var apiName = '__nokiaDispatchHandsetKey';
  var channel = 'nokia-ultra-handset-key-v1';
  if (window[apiName]) return;

  var keys = {
    ArrowUp: { key: 'ArrowUp', code: 'ArrowUp', keyCode: 38 },
    ArrowDown: { key: 'ArrowDown', code: 'ArrowDown', keyCode: 40 },
    ArrowLeft: { key: 'ArrowLeft', code: 'ArrowLeft', keyCode: 37 },
    ArrowRight: { key: 'ArrowRight', code: 'ArrowRight', keyCode: 39 },
    Enter: { key: 'Enter', code: 'Enter', keyCode: 13 },
    Backspace: { key: 'Backspace', code: 'Backspace', keyCode: 8 },
    '*': { key: '*', code: 'NumpadMultiply', keyCode: 106 },
    '#': { key: '#', code: 'Digit3', keyCode: 51, shiftKey: true },
    F1: { key: 'F1', code: 'F1', keyCode: 112 },
    F2: { key: 'F2', code: 'F2', keyCode: 113 }
  };
  for (var digit = 0; digit <= 9; digit++) {
    keys[String(digit)] = { key: String(digit), code: 'Digit' + digit, keyCode: 48 + digit };
  }

  function normalize(data) {
    if (!data || data.channel !== channel || (data.action !== 'down' && data.action !== 'up')) return null;
    var key = Object.prototype.hasOwnProperty.call(keys, data.key) ? keys[data.key] : null;
    return key ? { key: key, action: data.action, repeat: data.repeat === true } : null;
  }

  function eventFor(type, key, repeat) {
    var options = { key: key.key, code: key.code, keyCode: key.keyCode, which: key.keyCode,
      bubbles: true, cancelable: true, composed: true, repeat: repeat, shiftKey: key.shiftKey === true };
    var event;
    try {
      event = new KeyboardEvent(type, options);
      if (!event.keyCode) Object.defineProperty(event, 'keyCode', { get: function () { return key.keyCode; } });
      if (!event.which) Object.defineProperty(event, 'which', { get: function () { return key.keyCode; } });
    } catch (ignored) {
      event = document.createEvent('Event');
      event.initEvent(type, true, true);
      ['key', 'code', 'keyCode', 'which', 'repeat'].forEach(function (name) {
        try { Object.defineProperty(event, name, { get: function () { return options[name]; } }); } catch (alsoIgnored) {}
      });
    }
    return event;
  }

  function dispatchLocal(message) {
    var target = document.activeElement;
    if (!target || target === document.body || target === document.documentElement) {
      var players = document.querySelectorAll('ruffle-player,ruffle-object,ruffle-embed,canvas');
      for (var i = 0; i < players.length; i++) {
        var player = players[i];
        var canvas = player.shadowRoot && player.shadowRoot.querySelector('canvas');
        target = canvas || player;
        if (target) break;
      }
    }
    target = target || document.body || document.documentElement;
    if (!target || typeof target.dispatchEvent !== 'function') return;
    target.dispatchEvent(eventFor(message.action === 'down' ? 'keydown' : 'keyup',
      message.key, message.repeat));
  }

  function forwardToChildren(message) {
    for (var i = 0; i < window.frames.length; i++) {
      try {
        window.frames[i].postMessage({ channel: channel, key: message.key.key,
          action: message.action, repeat: message.repeat }, '*');
      } catch (ignored) {}
    }
  }

  function route(message) {
    dispatchLocal(message);
    forwardToChildren(message);
  }

  window[apiName] = function (request) {
    var message = normalize({ channel: channel, key: request && request.key,
      action: request && request.action, repeat: request && request.repeat });
    if (!message) return false;
    route(message);
    return true;
  };
  window.addEventListener('message', function (event) {
    if (event.source !== window.parent) return;
    var message = normalize(event.data);
    if (message) route(message);
  }, true);
})();
