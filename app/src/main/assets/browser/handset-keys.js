/* Non-privileged keyboard fallback, installed at document start in every frame. */
(function () {
  'use strict';
  var apiName = '__nokiaDispatchHandsetKey';
  var channel = 'nokia-ultra-handset-key-v1';
  if (window[apiName]) return;

  // The physical code is the authority. Never take key/keyCode/location from page messages.
  var codes = Object.create(null), aliases = Object.create(null);
  function add(code, key, keyCode, location, shifted) {
    codes[code] = { code: code, key: key, keyCode: keyCode, location: location || 0, shifted: shifted };
    if (!Object.prototype.hasOwnProperty.call(aliases, key)) aliases[key] = code;
  }
  for (var letter = 65; letter <= 90; letter++) add('Key' + String.fromCharCode(letter), String.fromCharCode(letter + 32), letter);
  for (var digit = 0; digit <= 9; digit++) {
    add('Digit' + digit, String(digit), 48 + digit, 0, ')!@#$%^&*('[digit]);
    add('Numpad' + digit, String(digit), 96 + digit, 3);
  }
  for (var f = 1; f <= 24; f++) add('F' + f, 'F' + f, 111 + f);
  [
    ['Backquote', '`', 192, '~'], ['Minus', '-', 189, '_'], ['Equal', '=', 187, '+'],
    ['BracketLeft', '[', 219, '{'], ['BracketRight', ']', 221, '}'], ['Backslash', '\\', 220, '|'],
    ['Semicolon', ';', 186, ':'], ['Quote', "'", 222, '"'], ['Comma', ',', 188, '<'],
    ['Period', '.', 190, '>'], ['Slash', '/', 191, '?'], ['IntlBackslash', '\\', 226, '|'],
    ['IntlRo', '\\', 226, '_'], ['IntlYen', '¥', 220, '|']
  ].forEach(function (entry) { add(entry[0], entry[1], entry[2], 0, entry[3]); });
  [
    ['Escape', 'Escape', 27], ['Tab', 'Tab', 9], ['CapsLock', 'CapsLock', 20],
    ['Backspace', 'Backspace', 8], ['Enter', 'Enter', 13], ['Space', ' ', 32],
    ['Insert', 'Insert', 45], ['Delete', 'Delete', 46], ['Home', 'Home', 36], ['End', 'End', 35],
    ['PageUp', 'PageUp', 33], ['PageDown', 'PageDown', 34], ['ArrowUp', 'ArrowUp', 38],
    ['ArrowDown', 'ArrowDown', 40], ['ArrowLeft', 'ArrowLeft', 37], ['ArrowRight', 'ArrowRight', 39],
    ['PrintScreen', 'PrintScreen', 44], ['ScrollLock', 'ScrollLock', 145], ['Pause', 'Pause', 19],
    ['ContextMenu', 'ContextMenu', 93],
    ['Power', 'Power', 0], ['Sleep', 'Standby', 95], ['WakeUp', 'WakeUp', 0],
    ['Help', 'Help', 47], ['Abort', 'Cancel', 3], ['Again', 'Again', 0], ['Copy', 'Copy', 0],
    ['Cut', 'Cut', 0], ['Find', 'Find', 0], ['Open', 'Open', 0], ['Paste', 'Paste', 0],
    ['Props', 'Props', 0], ['Select', 'Select', 41], ['Undo', 'Undo', 0],
    ['Convert', 'Convert', 28], ['NonConvert', 'NonConvert', 29], ['KanaMode', 'KanaMode', 21],
    ['Lang1', 'HangulMode', 21], ['Lang2', 'HanjaMode', 25], ['Lang3', 'Katakana', 0],
    ['Lang4', 'Hiragana', 0], ['Lang5', 'ZenkakuHankaku', 0],
    ['AudioVolumeMute', 'AudioVolumeMute', 173], ['AudioVolumeDown', 'AudioVolumeDown', 174],
    ['AudioVolumeUp', 'AudioVolumeUp', 175], ['MediaTrackNext', 'MediaTrackNext', 176],
    ['MediaTrackPrevious', 'MediaTrackPrevious', 177], ['MediaStop', 'MediaStop', 178],
    ['MediaPlayPause', 'MediaPlayPause', 179], ['MediaSelect', 'LaunchMediaPlayer', 181],
    ['MediaRecord', 'MediaRecord', 0], ['MediaRewind', 'MediaRewind', 0], ['MediaFastForward', 'MediaFastForward', 0],
    ['Eject', 'Eject', 0], ['LaunchMail', 'LaunchMail', 180], ['LaunchApp1', 'LaunchApplication1', 182],
    ['LaunchApp2', 'LaunchApplication2', 183], ['BrowserBack', 'BrowserBack', 166],
    ['BrowserForward', 'BrowserForward', 167], ['BrowserRefresh', 'BrowserRefresh', 168],
    ['BrowserStop', 'BrowserStop', 169], ['BrowserSearch', 'BrowserSearch', 170],
    ['BrowserFavorites', 'BrowserFavorites', 171], ['BrowserHome', 'BrowserHome', 172],
    ['Fn', 'Fn', 0], ['FnLock', 'FnLock', 0], ['Hyper', 'Hyper', 0], ['Super', 'Super', 0],
    ['Turbo', 'Turbo', 0], ['Resume', 'Resume', 0], ['Suspend', 'Suspend', 0]
  ].forEach(function (entry) { add(entry[0], entry[1], entry[2]); });
  ['Left', 'Right'].forEach(function (side, index) {
    add('Shift' + side, 'Shift', 16, index + 1);
    add('Control' + side, 'Control', 17, index + 1);
    add('Alt' + side, 'Alt', 18, index + 1);
    add('Meta' + side, 'Meta', side === 'Left' ? 91 : 92, index + 1);
  });
  add('NumLock', 'NumLock', 144, 3);
  [
    ['NumpadEnter', 'Enter', 13], ['NumpadAdd', '+', 107], ['NumpadSubtract', '-', 109],
    ['NumpadMultiply', '*', 106], ['NumpadDivide', '/', 111], ['NumpadDecimal', '.', 110],
    ['NumpadComma', ',', 108], ['NumpadEqual', '=', 187], ['NumpadParenLeft', '(', 0],
    ['NumpadParenRight', ')', 0], ['NumpadBackspace', 'Backspace', 8],
    ['NumpadClear', 'Clear', 12], ['NumpadClearEntry', 'Clear', 12], ['NumpadHash', '#', 0],
    ['NumpadStar', '*', 0], ['NumpadMemoryAdd', 'MemoryAdd', 0],
    ['NumpadMemoryClear', 'MemoryClear', 0], ['NumpadMemoryRecall', 'MemoryRecall', 0],
    ['NumpadMemoryStore', 'MemoryStore', 0], ['NumpadMemorySubtract', 'MemorySubtract', 0]
  ].forEach(function (entry) { add(entry[0], entry[1], entry[2], 3); });
  // Keep the old handset API working, including its star/hash conventions.
  aliases['*'] = 'NumpadMultiply'; aliases['#'] = 'Digit3'; aliases.Enter = 'Enter';
  aliases.Backspace = 'Backspace'; aliases[' '] = 'Space';
  var numpadNavigation = [
    ['Insert', 45], ['End', 35], ['ArrowDown', 40], ['PageDown', 34], ['ArrowLeft', 37],
    ['Clear', 12], ['ArrowRight', 39], ['Home', 36], ['ArrowUp', 38], ['PageUp', 33]
  ];

  function normalize(data) {
    if (!data || typeof data !== 'object' || (data.action !== 'down' && data.action !== 'up')) return null;
    var code = typeof data.code === 'string' ? data.code : aliases[data.key];
    if (!Object.prototype.hasOwnProperty.call(codes, code)) return null;
    var known = codes[code];
    var message = { code: code, key: known.key, keyCode: known.keyCode, location: known.location,
      action: data.action, repeat: data.action === 'down' && data.repeat === true,
      shiftKey: data.shiftKey === true || (!data.code && data.key === '#'),
      ctrlKey: data.ctrlKey === true, altKey: data.altKey === true, metaKey: data.metaKey === true,
      capsLock: data.capsLock === true, numLock: data.numLock !== false,
      scrollLock: data.scrollLock === true, fnKey: data.fnKey === true, fnLock: data.fnLock === true };
    if (/^Key[A-Z]$/.test(code)) {
      if (message.shiftKey !== message.capsLock) message.key = known.key.toUpperCase();
    } else if (known.shifted && message.shiftKey) message.key = known.shifted;
    if (/^Numpad[0-9]$/.test(code) && message.numLock === message.shiftKey) {
      var navigation = numpadNavigation[Number(code.slice(-1))];
      message.key = navigation[0]; message.keyCode = navigation[1];
    } else if (code === 'NumpadDecimal' && message.numLock === message.shiftKey) {
      message.key = 'Delete'; message.keyCode = 46;
    }
    return message;
  }

  function eventFor(message) {
    var options = { key: message.key, code: message.code, keyCode: message.keyCode, which: message.keyCode,
      location: message.location, bubbles: true, cancelable: true, composed: true,
      repeat: message.repeat, shiftKey: message.shiftKey, ctrlKey: message.ctrlKey,
      altKey: message.altKey, metaKey: message.metaKey };
    var event, type = message.action === 'down' ? 'keydown' : 'keyup';
    try { event = new KeyboardEvent(type, options); }
    catch (ignored) { event = document.createEvent('Event'); event.initEvent(type, true, true); }
    Object.keys(options).forEach(function (name) {
      if (event[name] === options[name]) return;
      try { Object.defineProperty(event, name, { configurable: true, get: function () { return options[name]; } }); } catch (ignored) {}
    });
    try { Object.defineProperty(event, 'getModifierState', { configurable: true, value: function (name) {
      return name === 'Shift' ? message.shiftKey : name === 'Control' ? message.ctrlKey
        : name === 'Alt' ? message.altKey : name === 'Meta' ? message.metaKey
        : name === 'CapsLock' ? message.capsLock : name === 'NumLock' ? message.numLock
        : name === 'ScrollLock' ? message.scrollLock : name === 'Fn' ? message.fnKey
        : name === 'FnLock' ? message.fnLock : false;
    } }); } catch (ignored) {}
    return event;
  }

  function deepActive(root) {
    var target = root.activeElement;
    while (target && target.shadowRoot && target.shadowRoot.activeElement) target = target.shadowRoot.activeElement;
    return target;
  }
  function playerTarget(player) {
    if (!player) return null;
    var focused = player.shadowRoot && deepActive(player.shadowRoot);
    return focused || (player.shadowRoot && player.shadowRoot.querySelector('canvas')) || player;
  }
  function chooseRoute() {
    var target = deepActive(document);
    if (target && /^(IFRAME|FRAME)$/.test(target.tagName || '') && target.contentWindow)
      return { child: target.contentWindow };
    if (target && /^RUFFLE-(PLAYER|OBJECT|EMBED)$/.test(target.tagName || '')) target = playerTarget(target);
    if (!target || target === document.body || target === document.documentElement) {
      var players = document.querySelectorAll('ruffle-player,ruffle-object,ruffle-embed');
      target = players.length ? playerTarget(players[0]) : null;
      if (!target) {
        var canvases = document.querySelectorAll('canvas');
        target = canvases.length ? canvases[0] : null;
      }
      if (!target) {
        var frames = document.querySelectorAll('iframe,frame');
        if (frames.length && frames[0].contentWindow) return { child: frames[0].contentWindow };
      }
    }
    return { target: target || document.body || document.documentElement };
  }
  function deliver(route, message) {
    if (route.child) {
      try { route.child.postMessage(Object.assign({ channel: channel }, message), '*'); return true; }
      catch (ignored) { return false; }
    }
    if (!route.target || typeof route.target.dispatchEvent !== 'function') return false;
    route.target.dispatchEvent(eventFor(message));
    return true;
  }
  // Retain the initial destination through repeats/key-up even if DOM focus changes.
  var held = new Map();
  function route(message) {
    var destination = held.get(message.code);
    if (message.action === 'up') {
      if (!destination) return true;
      held.delete(message.code);
      message.repeat = false;
      return deliver(destination, message);
    }
    if (destination) {
      if (!message.repeat) return true; // A second non-repeat down must not start another press.
    } else {
      destination = chooseRoute();
      message.repeat = false; // The first down is never a repeat.
      held.set(message.code, destination);
    }
    if (deliver(destination, message)) return true;
    held.delete(message.code);
    return false;
  }
  window[apiName] = function (request) {
    var message = normalize(request);
    return message ? route(message) : false;
  };
  window.addEventListener('message', function (event) {
    if (window.parent === window || event.source !== window.parent
        || !event.data || event.data.channel !== channel) return;
    var message = normalize(event.data);
    if (message) route(message);
  }, true);
})();
