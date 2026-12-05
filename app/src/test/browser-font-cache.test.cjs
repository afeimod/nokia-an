const assert=require('node:assert/strict');
const test=require('node:test');
const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');
const source=fs.readFileSync(path.join(__dirname,'../main/assets/browser/ruffle-config.js'),'utf8');
const font='https://nokia-browser.local/assets/browser/anwind-ruffle/simhei.ttf';
function environment(fetch){
  const timers=new Map();let id=0;
  const window={fetch,setTimeout(fn){timers.set(++id,fn);return id;},clearTimeout(id){timers.delete(id)}};
  vm.runInNewContext(source,{window});window.NokiaRuffleConfig.installFontCache();
  return {window,timers,release(){for(const fn of [...timers.values()])fn();timers.clear()}};
}
test('simultaneous SimHei requests share one transient fetch/ArrayBuffer while every builder receives bytes',async()=>{
  let requests=0,reads=0;const bytes=new ArrayBuffer(16);
  const e=environment(async()=>{requests++;return {ok:true,status:200,arrayBuffer:async()=>{reads++;return bytes}}});
  const responses=await Promise.all([e.window.fetch(font),e.window.fetch(font),e.window.fetch(font)]);
  const all=await Promise.all(responses.map(r=>r.arrayBuffer()));
  assert.equal(requests,1);assert.equal(reads,1);assert.ok(all.every(b=>b===bytes));assert.equal(e.timers.size,1);
  // Necessary registration is still per player; only fetch and JS bytes are shared.
  assert.equal(e.window.NokiaRuffleConfig.apply({}).fontSources[0],font);
  e.release();await e.window.fetch(font);assert.equal(requests,2);
  e.window.NokiaRuffleConfig.clearFontCache();assert.equal(e.timers.size,0);
});
test('WASM Responses stream unchanged and ordinary POST, custom init and other fonts bypass cache',async()=>{
  const response={ok:true,arrayBuffer(){throw Error('must not buffer unrelated response')}};const calls=[];
  const e=environment(async(...args)=>{calls.push(args);return response});
  for(const [url,init] of [['https://site/core.wasm',undefined],['https://site/api',{method:'POST',body:'x'}],[font,{headers:{Range:'bytes=0-1'}}],['https://site/custom.ttf',undefined]]){
    assert.equal(await e.window.fetch(url,init),response);
  }
  assert.equal(calls.length,4);assert.equal(calls[1][1].method,'POST');assert.equal(e.timers.size,0);
});
test('font failure clears single flight and explicit teardown releases an in-flight batch',async()=>{
  let calls=0;const e=environment(async()=>{calls++;if(calls===1)throw Error('offline');return {ok:true,arrayBuffer:async()=>new ArrayBuffer(2)}});
  await assert.rejects(e.window.fetch(font),/offline/);await e.window.fetch(font);assert.equal(calls,2);
  e.window.NokiaRuffleConfig.clearFontCache();await e.window.fetch(font);assert.equal(calls,3);
});
