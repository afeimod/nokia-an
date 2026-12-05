// Run with node --test app/src/test/browser-ruffle-fonts.test.cjs
// No CSS-font mocks: validate the actual sfnt files fetched by Ruffle fontSources.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const test = require('node:test');
const vm = require('node:vm');
const dir = path.join(__dirname, '../main/assets/browser');
const configScript = fs.readFileSync(path.join(dir, 'ruffle-config.js'), 'utf8');
function config() {
  const window = {};
  vm.runInNewContext(configScript, { window });
  return window.NokiaRuffleConfig;
}
function sfnt(file) {
  const bytes = fs.readFileSync(path.join(dir, file));
  assert.ok(bytes.subarray(0, 4).equals(Buffer.from([0, 1, 0, 0])) ||
    bytes.subarray(0, 4).toString() === 'OTTO', 'fontSources contains an sfnt, not WOFF/CSS/HTML');
  const tables = {};
  for (let i = 0; i < bytes.readUInt16BE(4); i++) {
    const o = 12 + 16 * i;
    const start = bytes.readUInt32BE(o + 8), length = bytes.readUInt32BE(o + 12);
    assert.ok(start + length <= bytes.length);
    tables[bytes.toString('ascii', o, o + 4)] = bytes.subarray(start, start + length);
  }
  for (const required of ['head', 'hhea', 'hmtx', 'maxp', 'name', 'cmap']) assert.ok(tables[required], required);
  assert.ok(tables['CFF '] || (tables.glyf && tables.loca), 'actual glyph outlines exist');
  function names(id) {
    const table = tables.name, strings = table.readUInt16BE(4), result = [];
    for (let i = 0; i < table.readUInt16BE(2); i++) {
      const o = 6 + i * 12, platform = table.readUInt16BE(o);
      if (table.readUInt16BE(o + 6) !== id || (platform !== 0 && platform !== 3)) continue;
      const n = table.readUInt16BE(o + 8), start = strings + table.readUInt16BE(o + 10);
      let text = '';
      for (let j = 0; j < n; j += 2) text += String.fromCharCode(table.readUInt16BE(start + j));
      result.push(text);
    }
    return result;
  }
  function glyph(code) {
    const cmap = tables.cmap;
    for (let i = 0; i < cmap.readUInt16BE(2); i++) {
      const o = 4 + 8 * i, platform = cmap.readUInt16BE(o), encoding = cmap.readUInt16BE(o + 2);
      if (platform !== 0 && !(platform === 3 && (encoding === 1 || encoding === 10))) continue;
      const sub = cmap.readUInt32BE(o + 4), format = cmap.readUInt16BE(sub);
      if (format === 12) {
        for (let j = 0; j < cmap.readUInt32BE(sub + 12); j++) {
          const g = sub + 16 + j * 12, first = cmap.readUInt32BE(g), last = cmap.readUInt32BE(g + 4);
          if (code >= first && code <= last) return cmap.readUInt32BE(g + 8) + code - first;
        }
      }
      if (format === 4 && code <= 0xffff) {
        const count = cmap.readUInt16BE(sub + 6) / 2;
        const ends = sub + 14, starts = ends + count * 2 + 2, deltas = starts + count * 2;
        const offsets = deltas + count * 2;
        for (let j = 0; j < count; j++) {
          const end = cmap.readUInt16BE(ends + j * 2), start = cmap.readUInt16BE(starts + j * 2);
          if (code < start || code > end) continue;
          const delta = cmap.readInt16BE(deltas + j * 2), offset = cmap.readUInt16BE(offsets + j * 2);
          if (!offset) return (code + delta) & 0xffff;
          const gid = cmap.readUInt16BE(offsets + j * 2 + offset + (code - start) * 2);
          return gid ? (gid + delta) & 0xffff : 0;
        }
      }
    }
    return 0;
  }
  return { bytes, tables, names, glyph };
}
test('shared configuration matches reference SimHei mappings and keeps non-default authored settings', () => {
  const api = config(), authored = { volume: .7, parameters: 'name=中文', fontSources: ['custom.swf'] };
  const once = api.apply(authored), twice = api.apply(once);
  assert.equal(JSON.stringify(once), JSON.stringify(twice));
  assert.equal(authored.fontSources.length, 1);
  assert.equal(once.volume, .7); assert.equal(once.parameters, 'name=中文');
  assert.deepEqual(Array.from(once.fontSources), ['https://nokia-browser.local/assets/browser/anwind-ruffle/simhei.ttf', 'custom.swf']);
  for (const key of ['sans','serif','typewriter','japaneseGothic','japaneseGothicMono','japaneseMincho','chineseSimplified'])
    assert.deepEqual(Array.from(once.defaultFonts[key]), ['SimHei']);
  assert.equal(once.allowScriptAccess, true); assert.equal(once.polyfills, true);
});
test('reference SimHei is a real TrueType font with matching FULL_NAME and broad CJK/Latin glyph coverage', () => {
  const font = sfnt('anwind-ruffle/simhei.ttf');
  assert.ok(font.names(4).includes('SimHei'));
  for (const letter of '中文简体繁體測試游戏开始分数设置保存读档你好世界，。！？ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789')
    assert.ok(font.glyph(letter.codePointAt(0)) > 0, 'SimHei glyph ' + letter);
  let cjk = 0;
  for (let code = 0x4e00; code <= 0x9fff; code++) if (font.glyph(code)) cjk++;
  assert.ok(cjk > 20000, 'broad CJK glyph coverage: ' + cjk);
});
test('active reference font bytes match the pinned GitHub blob and recorded digest', () => {
  const manifest = JSON.parse(fs.readFileSync(path.join(dir, 'anwind-reference.json')));
  const entry = manifest.files.find(entry => entry.file.endsWith('/simhei.ttf'));
  const font = sfnt(entry.file);
  assert.equal(crypto.createHash('sha256').update(font.bytes).digest('hex'), entry.sha256);
  assert.equal(crypto.createHash('sha1').update(Buffer.concat([Buffer.from('blob ' + font.bytes.length + '\0'),font.bytes])).digest('hex'), '5bd4687e7212775e23bea569f08fdd1cd7395dc3');
  assert.equal(entry.bytes, 9753388);
  const notices = fs.readFileSync(path.join(dir, 'THIRD_PARTY_NOTICES.txt'), 'utf8');
  assert.match(notices, /SimHei/); assert.match(notices, /No license grant for SimHei/);
});
