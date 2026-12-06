'use strict';
// Discover (Stremio addons) and Library (organizer) for the dashboard mock, as MediaEngine answers them.
const RESULTS = [
  {id: 'tt0133093', type: 'movie', name: 'The Matrix', year: 1999, poster: null, description: 'A hacker learns what the Matrix really is.'},
  {id: 'tt0903747', type: 'series', name: 'Breaking Bad', year: 2008, poster: null, description: 'A chemistry teacher turns to making meth.'},
  {id: 'tt0234215', type: 'movie', name: 'The Matrix Reloaded', year: 2003, poster: null, description: null},
];
const META = {
  tt0133093: {id: 'tt0133093', type: 'movie', name: 'The Matrix', year: 1999, poster: null, background: null, description: 'A hacker learns what the Matrix really is.', genres: ['Action', 'Sci-Fi'], runtime: '136 min', seasons: [], videos: []},
  tt0903747: {id: 'tt0903747', type: 'series', name: 'Breaking Bad', year: 2008, poster: null, background: null, description: 'A chemistry teacher turns to making meth.', genres: ['Crime', 'Drama'], runtime: '49 min', seasons: [1, 2],
    videos: [1, 2, 3].map(e => ({id: `tt0903747:1:${e}`, season: 1, episode: e, title: ['Pilot', "Cat's in the Bag...", "...And the Bag's in the River"][e - 1], released: `2008-01-${String(19 + e * 7 % 28).padStart(2, '0')}T00:00:00.000Z`}))
      .concat([1, 2].map(e => ({id: `tt0903747:2:${e}`, season: 2, episode: e, title: `Episode ${e}`, released: '2009-03-08T00:00:00.000Z'})))},
};
const stream = (hash, release, quality, resolution, size, seeders, extra = {}) => ({addon: 'Torrents', name: 'Torrents\n' + quality, title: `${release}\n👤 ${seeders}`, infoHash: hash.repeat(40).slice(0, 40), fileIdx: null, url: null,
  filename: null, trackers: ['udp://tracker.example:1337/announce'], seeders, size, quality, resolution, score: 0, seasonPack: false, release, ...extra});

function createMedia() {
  const st = {
    addons: [
      {url: 'https://v3-cinemeta.strem.io', id: 'com.linvo.cinemeta', name: 'Cinemeta', version: '3.0.13', description: 'The official addon for movie and series catalogs', logo: null, types: ['movie', 'series'], resources: ['catalog', 'meta'], enabled: true},
      {url: 'https://opensubtitles-v3.strem.io', id: 'org.stremio.opensubtitlesv3', name: 'OpenSubtitles v3', version: '1.0.0', description: 'Subtitles from OpenSubtitles', logo: null, types: ['movie', 'series'], resources: ['subtitles'], enabled: true},
    ],
    requests: [
      {id: 'r1', type: 'series', imdb: 'tt0903747', name: 'Breaking Bad', year: 2008, poster: '', season: 1, episode: 1, pack: false, infoHash: 'a'.repeat(40), client: 'qbittorrent', release: 'Breaking.Bad.S01E01.1080p.BluRay.x264', quality: '1080p BluRay x264', size: 2.1e9, state: 'downloading', added: Date.now() - 600_000, updated: Date.now() - 60_000, progress: 0.42, speed: 3_400_000, eta: 380, torrentState: 'downloading'},
      {id: 'r2', type: 'movie', imdb: 'tt2543164', name: 'Arrival', year: 2016, poster: '', season: null, episode: null, pack: false, infoHash: 'b'.repeat(40), client: 'qbittorrent', release: 'Arrival.2016.1080p.WEB-DL.x265', quality: '1080p WEB-DL x265', size: 1.9e9, state: 'organized', added: Date.now() - 86_400_000, updated: Date.now() - 80_000_000, files: ['Movies/Arrival (2016) [imdbid-tt2543164]/Arrival (2016).mkv'], torrentState: null},
    ],
    review: [{id: '1a2b3c', path: 'home videos/clip 03.mp4', size: 734_003_200, reason: "The name doesn't say what this is", action: 'review', replaces: null, guess: null}],
    runs: [{id: 'm1x2', at: Date.now() - 80_000_000, count: 2, undone: false, items: [
      {source: '/storage/Downloads/Arrival.2016.1080p.WEB-DL.x265/Arrival.2016.1080p.WEB-DL.x265.mkv', dest: '/storage/Movies/Arrival (2016) [imdbid-tt2543164]/Arrival (2016).mkv', action: 'import'},
      {source: '/storage/Downloads/Arrival.2016.1080p.WEB-DL.x265/Subs/Arabic.srt', dest: '/storage/Movies/Arrival (2016) [imdbid-tt2543164]/Arrival (2016).ara.srt', action: 'import'}]}],
    settings: {organizeMethod: 'link', organizeAuto: true, organizeLookup: true, removeFinished: false, subtitleLangs: 'ara,eng', maxResolution: 1080, maxSizeGb: 0, torrentClient: 'auto'},
    log: ['Downloading Breaking.Bad.S01E01.1080p.BluRay.x264 with qbittorrent', 'Added Movies/Arrival (2016) [imdbid-tt2543164]/Arrival (2016).mkv', 'Subtitles (ara) for Arrival (2016).mkv'],
  };
  const LANGS = {ar: 'ara', ara: 'ara', arabic: 'ara', en: 'eng', eng: 'eng', english: 'eng', fr: 'fre', fre: 'fre', french: 'fre'};
  const isSeries = p => p.apps.some(a => a.installed && (a.def.id === 'qbittorrent' || a.def.id === 'aria2'));

  /** Answers /api/discover/* and /api/library/*; returns undefined for other paths. */
  return function handle(p, s, method, b, query, fail) {
    const key = s.join('/');
    const client = () => p.apps.find(a => a.installed && a.def.id === 'qbittorrent') ? 'qbittorrent' : p.apps.find(a => a.installed && a.def.id === 'aria2') ? 'aria2' : null;
    const addons = () => ({addons: st.addons});
    const findAddon = () => { const a = st.addons.find(x => x.url === b.url); if (!a) fail(404, 'No such addon'); return a; };
    if (method === 'GET' && key === 'discover/addons') return addons();
    if (method === 'POST' && key === 'discover/addons') {
      const url = String(b.url || '').trim().replace(/^stremio:\/\//i, 'https://').replace(/\/manifest\.json$/, '').replace(/\/$/, '');
      if (!/^https?:\/\/[^\s/]+/.test(url)) fail(400, "Paste the addon's manifest link (https://…/manifest.json)");
      if (!st.addons.some(a => a.url === url)) st.addons.push({url, id: 'mock.' + st.addons.length, name: 'Torrents', version: '1.0.0', description: 'Streams for movies and series', logo: null, types: ['movie', 'series'], resources: ['stream'], enabled: true});
      return addons();
    }
    if (method === 'POST' && key === 'discover/addons/remove') { const a = findAddon(); st.addons = st.addons.filter(x => x !== a); return addons(); }
    if (method === 'POST' && key === 'discover/addons/toggle') { findAddon().enabled = !!b.enabled; return addons(); }
    if (method === 'POST' && key === 'discover/addons/move') {
      const i = st.addons.indexOf(findAddon()), j = b.up ? i - 1 : i + 1;
      if (j < 0 || j >= st.addons.length) fail(404, 'No such addon');
      st.addons.splice(j, 0, st.addons.splice(i, 1)[0]); return addons();
    }
    if (method === 'GET' && key === 'discover/search') {
      const q = String(query.get('q') || '').trim().toLowerCase(), type = query.get('type');
      if (!q || q.length > 100) fail(400, 'Type what to look for');
      return {results: RESULTS.filter(r => r.name.toLowerCase().includes(q) && (!type || r.type === type)), searchable: st.addons.some(a => a.enabled && a.resources.includes('catalog'))};
    }
    if (method === 'GET' && key === 'discover/meta') {
      const m = META[query.get('id')]; if (!m) fail(404, 'No addon knows this title');
      return {...m, library: m.type === 'series' ? {present: true, episodes: ['1:1']} : {present: false}};
    }
    if (method === 'GET' && key === 'discover/streams') {
      const has = st.addons.filter(a => a.enabled && a.resources.includes('stream')).length, packs = query.get('packs') === '1';
      let streams = has ? [stream('c', 'The.Matrix.1999.1080p.BluRay.x264', '1080p BluRay x264', 1080, 2.2e9, 140), stream('d', 'The.Matrix.1999.2160p.WEB-DL.HDR', '4K WEB-DL HDR', 2160, 19e9, 30),
        stream('e', 'The.Matrix.1999.720p.WEBRip', '720p WEBRip', 720, 0.9e9, 0), stream('f', 'Breaking.Bad.S01.1080p.BluRay', '1080p BluRay', 1080, 14e9, 55, {seasonPack: true, fileIdx: 0})] : [];
      if (packs) streams = streams.filter(x => x.seasonPack);
      return {streams: streams.map((x, i) => ({...x, rank: i, downloadable: !!client()})), addons: has, failed: [], client: client(), best: streams.length ? 0 : -1};
    }
    if (method === 'POST' && (key === 'discover/download' || key === 'discover/quick')) {
      const c = client(); if (!c) fail(409, 'Install qBittorrent or aria2 from Modules first');
      const sx = key === 'discover/quick' ? stream('c', 'The.Matrix.1999.1080p.BluRay.x264', '1080p BluRay x264', 1080, 2.2e9, 140) : b.stream;
      if (!sx || !(/^[0-9a-f]{40}$/i.test(sx.infoHash || '') || /^https?:/.test(sx.url || ''))) fail(400, 'This stream has nothing to download');
      if (st.requests.some(r => r.infoHash === sx.infoHash && r.state === 'downloading')) fail(409, 'Already downloading: ' + sx.release);
      const req = {id: 'r' + (st.requests.length + 1), type: b.type, imdb: String(b.id || '').split(':')[0], name: b.name, year: b.year, poster: b.poster || '', season: b.type === 'series' ? b.season : null,
        episode: b.type === 'series' && !b.pack ? b.episode : null, pack: !!b.pack, infoHash: sx.infoHash, client: c, release: sx.release, quality: sx.quality, size: sx.size, state: 'downloading', added: Date.now(), updated: Date.now(), progress: 0, speed: 0, eta: -1, torrentState: 'metaDL'};
      st.requests.push(req); st.log.push(`Downloading ${sx.release} with ${c}`);
      return req;
    }
    if (method === 'GET' && key === 'library') {
      return {requests: [...st.requests].reverse(), organizer: {review: st.review, runs: st.runs, running: false, lastRun: Date.now() - 300_000, lastError: null},
        counts: {movies: 42, shows: 7, free: 93_760 * 1048576, root: '/storage/7A1B-22F0/Aurel/Media'},
        clients: p.apps.filter(a => a.installed && ['qbittorrent', 'aria2'].includes(a.def.id)).map(a => ({id: a.def.id, running: a.enabled})),
        hasClient: isSeries(p), hasJellyfin: p.apps.some(a => a.installed && a.def.id === 'jellyfin'), settings: st.settings,
        addon: {enabled: p.libraryAddon, url: p.libraryAddon ? `http://${p.ips[0]}:7070/${p.addonKey}/manifest.json` : null}};
    }
    if (method === 'GET' && key === 'library/log') return {lines: st.log};
    if (method === 'POST' && key === 'library/organize') {
      if (b.dryRun) return {plans: [{source: 'Breaking.Bad.S01E02.720p/Breaking.Bad.S01E02.720p.mkv', action: 'import', destination: 'Shows/Breaking Bad (2008) [imdbid-tt0903747]/Season 01/Breaking Bad S01E02.mkv', reason: 'New', quality: '720p'},
        {source: 'home videos/clip 03.mp4', action: 'review', destination: null, reason: "The name doesn't say what this is", quality: ''}]};
      st.log.push('Organizing'); return {ok: true};
    }
    if (method === 'POST' && key === 'library/undo') {
      const r = st.runs.find(x => x.id === b.run && !x.undone); if (!r) fail(400, 'Nothing to undo for that run');
      r.undone = true; return {undone: r.count};
    }
    if (method === 'POST' && s[0] === 'library' && s[1] === 'review' && s.length === 4 && s[3] === 'ignore') {
      const n = st.review.length; st.review = st.review.filter(e => e.id !== s[2]); if (st.review.length === n) fail(404, 'That file is no longer waiting'); return {ok: true};
    }
    if (method === 'POST' && s[0] === 'library' && s[1] === 'review' && s.length === 3) {
      const e = st.review.find(x => x.id === s[2]); if (!e) fail(400, 'That file is no longer waiting');
      if (!['movie', 'series'].includes(b.type)) fail(400, 'Choose movie or series');
      if (!String(b.name || '').trim()) fail(400, 'Enter the title');
      if (b.type === 'series' && (b.season == null || b.episode == null)) fail(400, 'Enter the season and episode');
      st.review = st.review.filter(x => x !== e);
      const dest = b.type === 'movie' ? `Movies/${b.name}${b.year ? ` (${b.year})` : ''}/${b.name}${b.year ? ` (${b.year})` : ''}.mp4` : `Shows/${b.name}/Season ${String(b.season).padStart(2, '0')}/${b.name} S${String(b.season).padStart(2, '0')}E${String(b.episode).padStart(2, '0')}.mp4`;
      return {destination: dest};
    }
    if (method === 'POST' && s[0] === 'library' && s[1] === 'requests' && s[3] === 'remove') {
      const r = st.requests.find(x => x.id === s[2]); if (!r) fail(404, 'No such download');
      r.state = 'removed'; return {ok: true};
    }
    if (method === 'POST' && key === 'library/settings') {
      const n = {...st.settings};
      if ('organizeMethod' in b) { if (!['link', 'move'].includes(b.organizeMethod)) fail(400, 'Choose link or move'); n.organizeMethod = b.organizeMethod; }
      for (const k of ['organizeAuto', 'organizeLookup', 'removeFinished']) if (k in b) n[k] = !!b[k];
      if ('subtitleLangs' in b) {
        const codes = String(b.subtitleLangs).split(/[, ]+/).filter(Boolean).map(x => { const c = LANGS[x.toLowerCase()]; if (!c) fail(400, 'Unknown language: ' + x); return c; });
        n.subtitleLangs = [...new Set(codes)].join(',');
      }
      if ('maxResolution' in b) { if (![0, 480, 720, 1080, 2160].includes(b.maxResolution)) fail(400, 'Invalid resolution'); n.maxResolution = b.maxResolution; }
      if ('maxSizeGb' in b) { if (!Number.isInteger(b.maxSizeGb) || b.maxSizeGb < 0 || b.maxSizeGb > 500) fail(400, 'Use 0–500 GB'); n.maxSizeGb = b.maxSizeGb; }
      if ('torrentClient' in b) { if (!['auto', 'qbittorrent', 'aria2'].includes(b.torrentClient)) fail(400, 'Invalid client'); n.torrentClient = b.torrentClient; }
      st.settings = n; return n;
    }
    return undefined;
  };
}
module.exports = {createMedia};
