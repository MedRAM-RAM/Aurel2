'use strict';
const {test} = require('node:test');
const assert = require('node:assert/strict');
const {createMockServer, CSP} = require('./dashboard-mock/server.cjs');
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
async function fixture(t) {
  const logs = [], server = createMockServer({log: s => logs.push(s), delayMs: 15, jobStepMs: 1});
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  t.after(() => { server.closeAllConnections(); server.close(); });
  const request = async (route, method = 'GET', body, auth = true) => {
    const res = await fetch(base + '/api/' + route, {method, headers: {...(auth ? {Authorization: 'Bearer demo'} : {}), ...(body === undefined ? {} : {'Content-Type': 'application/json'})}, body: body === undefined ? undefined : JSON.stringify(body)});
    return {status: res.status, data: await res.json(), headers: res.headers};
  };
  async function waitFor(route, ready) {
    const deadline = performance.now() + 5000;
    do {
      const {status, data} = await request(route);
      assert.equal(status, 200, route);
      if (ready(data)) return data;
      await sleep(15);
    } while (performance.now() < deadline);
    assert.fail(`${route} did not reach the expected state`);
  }
  return {base, server, request, logs, waitFor};
}
test('mock serves the CSP dashboard, login cookies, and explicit unknown-route errors', async t => {
  const f = await fixture(t);
  const page = await fetch(f.base); assert.equal(page.status, 200); assert.equal(page.headers.get('content-security-policy'), CSP); assert.match(await page.text(), /How to add a page/);
  assert.equal((await f.request('status', 'GET', undefined, false)).status, 401);
  assert.equal((await f.request('login', 'POST', {password: 'wrong'}, false)).status, 401);
  const login = await f.request('login', 'POST', {password: 'demo'}, false); assert.equal(login.status, 200);
  const cookie = login.headers.get('set-cookie').split(';')[0];
  assert.equal((await fetch(f.base + '/api/status', {headers: {Cookie: cookie}})).status, 200);
  assert.equal((await f.request('missing')).status, 404); assert.match(f.logs[0], /Unhandled GET \/api\/missing/);
  assert.equal((await fetch(f.base + '/vendor/%2e%2e%2fDashboard.kt')).status, 404);
});
test('mock serves bundled module logo PNGs on the dashboard origin', async t => {
  const f = await fixture(t);
  const response = await fetch(f.base + '/module-icons/jellyfin.png');
  assert.equal(response.status, 200);
  assert.equal(response.headers.get('content-type'), 'image/png');
  assert.equal(Buffer.from(await response.arrayBuffer()).subarray(0, 8).toString('hex'), '89504e470d0a1a0a');
  assert.equal((await fetch(f.base + '/module-icons/missing.png')).status, 404);
  assert.equal((await fetch(f.base + '/module-icons/%2e%2e%2fapps.json')).status, 404);
});
test('mock reads every dashboard page with Kotlin-shaped fixtures and independent phones', async t => {
  const f = await fixture(t);
  for (const route of ['status', 'overview', 'settings', 'modules', 'deploys', 'services', 'job', 'files', 'files/media', 'files/transfers', 'ssh/keys', 'ssh/sessions', 'ssh/history', 'ai', 'ai/routines', 'ai/briefs', 'network', 'network/enabled', 'camera', 'camera/audio', 'cluster', 'wol', 'update', 'tailscale']) {
    const r = await f.request(route); assert.equal(r.status, 200, route); assert.ok(r.data, route);
  }
  const overview = (await f.request('overview')).data;
  assert.ok(overview.status.metrics.rxBps >= 0); assert.equal(typeof overview.status.metrics.cpu, 'number');
  assert.ok(overview.modules.apps.some(a => a.installed));
  const {members} = (await f.request('cluster')).data;
  const remote = `nodes/${members[0].id}/`;
  assert.equal((await f.request(remote + 'settings', 'POST', {sshPort: 2223})).status, 200);
  assert.equal((await f.request(remote + 'settings')).data.sshPort, 2223);
  assert.equal((await f.request('settings')).data.sshPort, 8022);
  assert.equal((await f.request(`nodes/${members[1].id}/status`)).status, 502);
});
test('mock validates and persists DNS settings, including server errors and password sessions', async t => {
  const f = await fixture(t);
  assert.equal((await f.request('settings', 'POST', {appsDns: 'not-an-ip'})).status, 400);
  assert.equal((await f.request('settings', 'POST', {appsDns: '1.1.1.1, 9.9.9.9'})).status, 200);
  const settings = (await f.request('settings')).data; assert.equal(settings.appsDns, '1.1.1.1, 9.9.9.9');
  await f.request('settings', 'POST', {appsDns: ''}); assert.equal((await f.request('settings')).data.appsDns, '');
  assert.equal((await f.request('settings', 'POST', {password: 'new-demo-password', currentPassword: 'wrong'})).status, 403);
  const changed = await f.request('settings', 'POST', {password: 'new-demo-password', currentPassword: 'demo'}); assert.equal(changed.status, 200); assert.ok(changed.headers.get('set-cookie'));
  assert.equal((await f.request('status')).status, 401);
});
test('module update shares the install progress job and rejects overlapping work', async t => {
  const f = await fixture(t);
  assert.equal((await f.request('modules/jellyfin/update', 'POST')).status, 200);
  const started = (await f.request('job')).data; assert.equal(started.running, true); assert.match(started.title, /Updating Jellyfin/);
  assert.equal((await f.request('modules/jellyfin/update', 'POST')).status, 409);
  const finished = await f.waitFor('job', data => !data.running);
  assert.ok(finished.log.includes('Done'));
  assert.ok(f.server.state.self.apps.find(a => a.def.id === 'jellyfin').updatedAt);
  assert.equal(f.server.state.self.apps.find(a => a.def.id === 'jellyfin').update.status, 'current');
});
test('module check-updates and update-all update only eligible outdated apps sequentially', async t => {
  const f = await fixture(t);
  const before = (await f.request('modules')).data;
  const byId = id => before.apps.find(a => a.id === id);
  assert.equal(byId('jellyfin').update.status, 'outdated');
  assert.equal(byId('aria2').update.status, 'outdated');
  assert.equal(byId('qbittorrent').update.status, 'error');
  assert.equal(before.updateChecking, false);

  const batch = await f.request('modules/update-all', 'POST', {});
  assert.equal(batch.status, 200);
  assert.deepEqual(batch.data.ids, ['jellyfin', 'aria2']);
  assert.equal((await f.request('modules/update-all', 'POST', {})).status, 409);
  assert.equal((await f.request('modules/check-updates', 'POST')).status, 409);
  const after = await f.waitFor('modules', data => !data.job.running);
  assert.ok(after.job.log.some(l => l.includes('Updating (1/2): Jellyfin')));
  assert.ok(after.job.log.some(l => l.includes('Updating (2/2): aria2')));
  assert.equal(after.apps.find(a => a.id === 'jellyfin').update.status, 'current');
  assert.equal(after.apps.find(a => a.id === 'aria2').update.status, 'current');
  assert.equal(after.apps.find(a => a.id === 'qbittorrent').update.status, 'error');
  assert.equal((await f.request('modules/update-all', 'POST', {})).status, 409);

  const check = await f.request('modules/check-updates', 'POST');
  assert.equal(check.status, 200);
  assert.equal(check.data.updateChecking, true);
  const rechecked = await f.waitFor('modules', data => !data.updateChecking);
  assert.equal(rechecked.apps.find(a => a.id === 'qbittorrent').update.status, 'outdated');
});
test('mock file upload, collision, move, cross-phone transfer, download and delete mutate memory', async t => {
  const f = await fixture(t), headers = {Authorization: 'Bearer demo'};
  await f.request('files/home/mkdir?path=demo', 'POST');
  const put = () => fetch(f.base + '/api/files/home?path=demo/readme.txt', {method: 'PUT', headers, body: 'hello from upload'});
  assert.equal((await put()).status, 201); assert.equal((await put()).status, 409);
  const dl = await fetch(f.base + '/api/files/home/download?path=demo/readme.txt', {headers}); assert.equal(await dl.text(), 'hello from upload');
  await f.request('files/home/move?path=demo/readme.txt', 'POST', {to: 'demo/renamed.txt'});
  const peer = f.server.state.members[0];
  const copy = await f.request(`nodes/${peer.id}/files/home/fetch?path=copy.txt`, 'POST', {from: f.server.state.self.id, root: 'home', path: 'demo/renamed.txt', move: false}); assert.equal(copy.status, 200);
  await sleep(30); assert.equal((await f.request(`nodes/${peer.id}/files/transfers`)).data[0].state, 'done');
  const zip = await fetch(f.base + '/api/files/home/download?path=demo', {headers}); assert.equal(zip.headers.get('content-type'), 'application/zip'); assert.equal(Buffer.from(await zip.arrayBuffer()).readUInt32LE(), 0x04034b50);
  assert.equal((await f.request('files/home?path=demo/renamed.txt', 'DELETE')).status, 200);
  assert.equal((await f.request('files/home?path=demo')).data.entries.length, 0);
});
test('mock camera provides decodable media, state transitions, audio chunks and saved preferences', async t => {
  const f = await fixture(t);
  await f.request('camera/settings', 'POST', {id: '0', rotation: 180, fps: 10});
  assert.equal((await f.request('camera')).data.cameras[0].settings.rotation, 180);
  await f.request('camera/live/start', 'POST', {id: '0'});
  const frame = await fetch(f.base + '/api/camera/live/frame', {headers: {Authorization: 'Bearer demo'}});
  assert.equal(frame.status, 200); assert.equal(frame.headers.get('x-frame'), '1'); assert.equal(Buffer.from(await frame.arrayBuffer()).subarray(1, 4).toString(), 'PNG');
  await f.request('camera/photo', 'POST', {id: '0'}); await sleep(30);
  const c = (await f.request('camera')).data; assert.equal(c.files.length, 4);
  await f.request('camera/microphone/start', 'POST', {record: true});
  assert.equal((await f.request('camera/audio')).data.running, true);
  await f.request('camera/microphone/stop', 'POST'); assert.equal((await f.request('camera')).data.files.length, 5);
});
test('mock network jobs, AI streaming/downloads/routines and deployments complete', async t => {
  const f = await fixture(t);
  const {waitFor} = f;
  assert.equal((await f.request('network/run/http', 'POST', {url: 'https://example.com'})).status, 200);
  const http = await waitFor('network', data => data.jobs[0]?.result);
  assert.equal(http.jobs[0].result.Status, 200);
  assert.equal((await f.request('network/run/ping', 'POST', {host: 'denied'})).status, 200);
  const ping = await waitFor('network', data => data.jobs.some(j => j.kind === 'ping' && !j.running));
  assert.equal(ping.jobs.find(j => j.kind === 'ping').tcpFallback, true);
  const ai = (await f.request('ai')).data;
  const chat = await fetch(f.base + '/api/ai/chat', {method: 'POST', headers: {Authorization: 'Bearer demo', 'Content-Type': 'application/json'}, body: JSON.stringify({model: ai.models[0].id, messages: [{role: 'user', content: 'Hello'}]})});
  assert.equal(chat.headers.get('content-type'), 'text/event-stream'); assert.match(await chat.text(), /data: \[DONE\]/);
  assert.equal((await f.request('ai/download', 'POST', {id: 'qwen2.5-0.5b'})).status, 200);
  await waitFor('ai', data => data.download.state === 'done');
  const id = (await f.request('ai/routines')).data.routines[0].id;
  const previousBrief = (await f.request('ai/briefs')).data[0]?.id;
  assert.equal((await f.request(`ai/routines/${id}/run`, 'POST')).status, 200);
  const briefs = await waitFor('ai/briefs', data => data[0] && data[0].id !== previousBrief);
  assert.match(briefs[0].text, /Demo brief/);
  assert.equal((await f.request('deploys', 'POST', {name: 'test', repo: 'https://example.com/test', port: 3300, runtime: 'node', env: {}})).status, 200);
  await waitFor('deploys', data => data.find(d => d.id === 'test')?.commit);
});
test('mock refuses to delete a library without the typed confirmation word', async t => {
  const f = await fixture(t);
  for (const [action, body] of [['remove', {deleteData: true, deleteLibrary: true}], ['clear', {deleteLibrary: true}],
    ['remove', {deleteLibrary: true, confirmLibrary: 'yes'}], ['clear', {deleteLibrary: true, confirmLibrary: ''}]]) {
    const r = await f.request(`modules/jellyfin/${action}`, 'POST', body);
    assert.equal(r.status, 400, `${action} ${JSON.stringify(body)}`); assert.match(r.data.error, /Type "delete"/);
  }
  assert.equal((await f.request('job')).data.running, false);
  assert.equal((await f.request('modules/jellyfin/clear', 'POST', {deleteLibrary: true, confirmLibrary: ' Delete '})).status, 200);
});
test('the Stremio library addon turns on and off and can get a new address', async t => {
  const f = await fixture(t);
  const find = async () => (await f.request('modules')).data.core.find(m => m.id === 'stremio');
  const off = await find();
  assert.equal(off.enabled, false); assert.equal(off.state, 'stopped'); assert.equal(off.addonUrl, null); assert.equal(off.port, 7070);
  assert.equal((await f.request('modules/stremio/enable', 'POST')).status, 200);
  const on = await find();
  assert.equal(on.enabled, true); assert.equal(on.state, 'running'); assert.match(on.addonUrl, /^http:\/\/[\d.]+:7070\/\w+\/manifest\.json$/);
  assert.equal((await f.request('modules/stremio/newkey', 'POST')).status, 200);
  assert.notEqual((await find()).addonUrl, on.addonUrl);
  assert.equal((await f.request('modules/stremio/restart', 'POST')).status, 400);
  assert.equal((await f.request('library')).data.addon.enabled, true);
});
test('Discover searches, opens titles, lists ranked streams and starts downloads that the Library follows', async t => {
  const f = await fixture(t);
  assert.equal((await f.request('discover/search?q=')).status, 400);
  const found = (await f.request('discover/search?q=matrix&type=movie')).data;
  assert.deepEqual(found.results.map(r => r.id), ['tt0133093', 'tt0234215']); assert.equal(found.searchable, true);
  const show = (await f.request('discover/meta?type=series&id=tt0903747')).data;
  assert.deepEqual(show.seasons, [1, 2]); assert.deepEqual(show.library.episodes, ['1:1']);
  assert.equal((await f.request('discover/meta?type=movie&id=tt0')).status, 404);
  const none = (await f.request('discover/streams?type=movie&id=tt0133093')).data;
  assert.equal(none.addons, 0); assert.equal(none.streams.length, 0);
  assert.equal((await f.request('discover/addons', 'POST', {url: 'ftp://x'})).status, 400);
  const added = (await f.request('discover/addons', 'POST', {url: 'stremio://torrents.example/conf/manifest.json'})).data.addons;
  assert.equal(added.at(-1).url, 'https://torrents.example/conf'); assert.deepEqual(added.at(-1).resources, ['stream']);
  const streams = (await f.request('discover/streams?type=movie&id=tt0133093')).data;
  assert.equal(streams.best, 0); assert.equal(streams.client, 'qbittorrent'); assert.ok(streams.streams.every(s => s.downloadable));
  const packs = (await f.request('discover/streams?type=series&id=tt0903747&season=1&packs=1')).data;
  assert.ok(packs.streams.length > 0 && packs.streams.every(s => s.seasonPack));
  const body = {type: 'movie', id: 'tt0133093', name: 'The Matrix', year: 1999, stream: streams.streams[0]};
  const req = (await f.request('discover/download', 'POST', body)).data;
  assert.equal(req.state, 'downloading'); assert.equal(req.imdb, 'tt0133093');
  assert.equal((await f.request('discover/download', 'POST', body)).status, 409);
  assert.equal((await f.request('discover/download', 'POST', {...body, stream: {title: 'x'}})).status, 400);
  const lib = (await f.request('library')).data;
  assert.equal(lib.requests[0].id, req.id); assert.equal(lib.hasClient, true); assert.equal(lib.counts.movies, 42);
  assert.equal((await f.request(`library/requests/${req.id}/remove`, 'POST', {})).status, 200);
  const moved = (await f.request('discover/addons/move', 'POST', {url: 'https://torrents.example/conf', up: true})).data.addons;
  assert.equal(moved.at(-2).url, 'https://torrents.example/conf');
  assert.equal((await f.request('discover/addons/remove', 'POST', {url: 'https://nope'})).status, 404);
});
test('Library previews, organizes, undoes runs, files reviewed videos and validates its settings', async t => {
  const f = await fixture(t);
  const preview = (await f.request('library/organize', 'POST', {dryRun: true})).data.plans;
  assert.deepEqual(preview.map(p => p.action), ['import', 'review']);
  assert.equal((await f.request('library/organize', 'POST', {})).status, 200);
  assert.equal((await f.request('library/undo', 'POST', {run: 'm1x2'})).data.undone, 2);
  assert.equal((await f.request('library/undo', 'POST', {run: 'm1x2'})).status, 400);
  assert.equal((await f.request('library/review/1a2b3c', 'POST', {type: 'series', name: 'Clips'})).status, 400);
  const filed = (await f.request('library/review/1a2b3c', 'POST', {type: 'movie', name: 'Clip', year: 2003})).data;
  assert.equal(filed.destination, 'Movies/Clip (2003)/Clip (2003).mp4');
  assert.equal((await f.request('library/review/1a2b3c/ignore', 'POST')).status, 404);
  const saved = (await f.request('library/settings', 'POST', {organizeMethod: 'move', subtitleLangs: 'Arabic, en', maxResolution: 720})).data;
  assert.equal(saved.organizeMethod, 'move'); assert.equal(saved.subtitleLangs, 'ara,eng'); assert.equal(saved.maxResolution, 720);
  assert.equal((await f.request('library/settings', 'POST', {subtitleLangs: 'klingon'})).status, 400);
  assert.equal((await f.request('library/settings', 'POST', {maxResolution: 999})).status, 400);
  assert.equal((await f.request('library/settings', 'POST', {organizeMethod: 'copy'})).status, 400);
  assert.ok((await f.request('services/organizer/logs')).data.lines.length > 0);
});
