const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const assert = require('node:assert/strict');
const {randomUUID} = require('node:crypto');
let generate;
let darkPixels = 0;
const nodes = {
  endpoint: {value:'https://hermes.example.com/base/'},
  name: {value:'Мой Hermes'},
  payload: {value:''},
  error: {textContent:''},
  generate: {addEventListener: (_, handler) => {generate = handler;}},
  qr: {getContext: () => ({fillStyle:'', fillRect: () => {darkPixels++;}})}
};
const context = vm.createContext({document:{getElementById: id => nodes[id]}, URL, crypto:{randomUUID}});
for (const name of ['qrcode.js','qrcode_UTF8.js','pairing.js']) vm.runInContext(fs.readFileSync(path.join(__dirname,'..',name),'utf8'),context);
generate();
const payload = JSON.parse(nodes.payload.value);
assert.equal(payload.endpoint,'https://hermes.example.com/base');
assert.equal(payload.name,'Мой Hermes');
assert.deepEqual(Object.keys(payload).sort(),['endpoint','id','name']);
assert.ok(darkPixels > 100);
for (const url of ['https://user:secret@example.com','https://example.com?token=secret','http://localhost','file:///tmp']) {
  nodes.endpoint.value = url;
  nodes.error.textContent = '';
  generate();
  assert.notEqual(nodes.error.textContent,'');
}
process.stdout.write('Pairing QR validation passed\n');
