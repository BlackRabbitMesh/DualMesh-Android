// Exercise the exact inline basemap script extracted from Flask's rendered page.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync(0,'utf8');
const prefix = source.slice(0,source.indexOf('const nodes='));
const active = new Set(), pane = {style:{}};
const map = {setView(){return this;}, getPane(){return pane;}, removeLayer(layer){active.delete(layer);}};
const document={createElement(){return {set textContent(value){this.innerHTML=value.replaceAll('<','&lt;');}}}};
const env=vm.createContext({map, document,L:{map(){return map;},tileLayer(url,options){
    return {url,options,steps:{},on(name,fn){this.steps[name]=fn;return this;},addTo(){active.add(this);return this;}};
}}});
vm.runInContext(prefix,env);
const layer=()=>[...active][0];
assert.match(layer().url,/tile\.openstreetmap\.org/);
assert.equal(env.selectBasemap('Terrain'),true);
const terrain=layer();
assert.match(terrain.url,/opentopomap/);
terrain.steps.tileerror();terrain.steps.tileerror();terrain.steps.tileerror();
assert.match(layer().url,/tile\.openstreetmap\.org/);
assert.equal(active.size,1);
assert.equal(env.selectBasemap('Custom','file:///a/{z}/{x}/{y}.png','Terms'),false);
assert.equal(env.selectBasemap('CARTO'),false);
assert.equal(env.selectBasemap('Dark'),true);
assert.match(pane.style.filter,/invert/);
assert.equal(env.selectBasemap('Offline','','Offline source'),true);
assert.match(layer().url,/^\/tiles\//);
assert.equal(layer().options.attribution,'Offline source');
console.log('Verified default, terrain fallback, dark styling, offline tiles and provider validation.');
