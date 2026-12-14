const {test} = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const script = fs.readFileSync(path.join(__dirname, '../../main/resources/static/js/passkeys.js'), 'utf8');

function setup(login, available = true, ok = true) {
  let submit;
  const result = { requests: [], status: {}, button: {}, reset: false };
  const form = {
    dataset: {passkeys:login ? 'login' : 'settings', destination:'/mypage'},
    action: login ? '/passkeys' : '/mypage/passkeys',
    querySelector: () => result.status, querySelectorAll: () => [result.button],
    addEventListener: (_, listener) => { submit = listener; },
    reset: () => { result.reset = true; }
  };
  const type = {prototype:{toJSON(){}},parseRequestOptionsFromJSON:v=>v,parseCreationOptionsFromJSON:v=>v};
  const key = async () => ({toJSON:()=>({id:'test-key'})});
  vm.runInNewContext(script, {
    document: {querySelector:()=>form}, URLSearchParams,
    FormData: class extends Array {constructor(){super(['_csrf','token']);}},
    window: {PublicKeyCredential:available ? type : null, isSecureContext:true,
      confirm:()=>true, location:{assign:page=>{ result.target=page; }}},
    navigator: {credentials:{get:key,create:key}},
    fetch:async (url, options)=>{
      assert.equal(options.method,'POST');
      assert.equal(options.redirect,'error');
      assert.equal(options.body.get('_csrf'),'token');
      result.requests.push(url);
      return {ok,json:async ()=>({publicKey:{}})};
    }
  });
  result.run = (value='') => submit({preventDefault(){},submitter:{value}});
  return result;
}

test('passkey sign in uses the challenge and verified response', async () => {
  const flow=setup(true);
  await flow.run();
  assert.deepEqual(flow.requests,['/passkeys/options','/passkeys/login']);
  assert.equal(flow.target,'/mypage');
});
test('settings use distinct registration and removal routes', async () => {
  const flow=setup(false);
  await flow.run('register');
  await flow.run('remove');
  assert.deepEqual(flow.requests,['/mypage/passkeys/options','/mypage/passkeys/register','/mypage/passkeys/remove']);
  assert.equal(flow.reset,true);
});
test('unsupported devices and failed responses cannot finish login', async () => {
  assert.equal(setup(true,false).button.disabled,true);
  const flow=setup(true,true,false);
  await flow.run();
  assert.deepEqual(flow.requests,['/passkeys/options']);
  assert.equal(flow.target,undefined);
  assert.equal(flow.button.disabled,false);
});
