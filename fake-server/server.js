// Faux serveur Xtream pour les essais. Identifiant : demo / demo. Aucun vrai contenu.
const http = require('http'), fs = require('fs'), path = require('path');
const PORT = 8099, B = `http://127.0.0.1:${PORT}`;
const S = ['phare', 'dunes', 'ville', 'neige', 'orbite', 'route', 'stade', 'plateau'];
const T = ['Le Dernier Phare', "Les Sables d'Ilmen", 'Minuit, quai 9', 'Haute Neige', 'Orbite 12', 'Route 40', 'La Finale', 'Édition spéciale'];
const P = ['Un gardien capte un appel de détresse émis quarante ans plus tôt.', 'Deux sœurs traversent un désert absent des cartes.', 'Une disparition, un quai désert, un seul témoin.', "Un refuge coupé du monde, et quelqu'un de trop à table.", 'La douzième station ne répond plus.', 'Cinq mille kilomètres pour rendre une voiture.', 'Quatre-vingt-dix minutes pour tout changer.', 'Une nuit dans une rédaction sous tension.'];
const n = +process.env.N || 1, now = () => Math.floor(Date.now() / 1000), b64 = s => Buffer.from(s).toString('base64');
const cats = (k, c, names) => Array.from({ length: c }, (_, i) => ({ category_id: String(k * 1000 + i), category_name: names[i % names.length] + (i >= names.length ? ' ' + (1 + Math.floor(i / names.length)) : ''), parent_id: 0 }));
const C = { live: cats(1, 40, ['Généralistes', 'Sport', 'Info', 'Cinéma', 'Jeunesse', 'Musique']), vod: cats(2, 60, ['Drame', 'Aventure', 'Science-fiction', 'Comédie', 'Thriller', 'Famille']), series: cats(3, 30, ['Policier', 'Fantastique', 'Historique', 'Comédie']) };
const ti = i => T[i % 8] + (i >= 8 ? ' ' + (1 + Math.floor(i / 8)) : '');
const live = Array.from({ length: 8000 * n }, (_, i) => ({ num: i + 1, name: ['Une', 'Sport', 'Info', 'Ciné', 'Kids', 'Mélodie'][i % 6] + ' ' + (i + 1), stream_id: i + 1, stream_icon: `${B}/img/${S[i % 8]}-w.jpg?l=${i}`, epg_channel_id: 'c' + i, category_id: C.live[i % 40].category_id, added: '1700000000' }));
const vod = Array.from({ length: 20000 * n }, (_, i) => ({ num: i + 1, name: ti(i), stream_id: 100000 + i, stream_icon: `${B}/img/${S[i % 8]}-p.jpg?m=${i}`, rating: i % 5 ? (5 + i % 5 * .9).toFixed(1) : null, added: String(1790000000 - i * 600), category_id: C.vod[i % 60].category_id, container_extension: 'mp4', year: String(2026 - i % 30) }));
const series = Array.from({ length: 6000 * n }, (_, i) => ({ num: i + 1, name: ti(i + 2), series_id: 500000 + i, cover: `${B}/img/${S[(i + 2) % 8]}-p.jpg?s=${i}`, plot: P[(i + 2) % 8], releaseDate: '2024-03-01', rating: '7.8', backdrop_path: [`${B}/img/${S[(i + 2) % 8]}-w.jpg`], category_id: C.series[i % 30].category_id, last_modified: String(1789000000 - i * 900) }));
const BBB = 'https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4';
const HLS = ['https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_ts/master.m3u8', 'https://storage.googleapis.com/shaka-demo-assets/angel-one-hls/hls.m3u8'];
http.createServer((q, r) => {
  const u = new URL(q.url, B), a = u.searchParams.get('action'), g = k => u.searchParams.get(k);
  console.log(new Date().toISOString().slice(11, 19), u.pathname, a || '');
  const json = o => { r.setHeader('content-type', 'application/json'); r.end(JSON.stringify(o)); };
  const go = l => { r.writeHead(302, { location: l }); r.end(); }, err = c => { r.writeHead(c); r.end(); };
  let m;
  if ((m = u.pathname.match(/^\/img\/([\w-]+\.jpg)$/))) return fs.readFile(path.join(__dirname, 'img', m[1]), (e, d) => e ? err(404) : (r.setHeader('content-type', 'image/jpeg'), r.setHeader('cache-control', 'max-age=86400'), r.end(d)));
  // Addon d'essai : http://127.0.0.1:8099/addon/manifest.json
  if ((m = u.pathname.match(/^\/addon\/(\w+)(?:\.json|\/(\w+)\/([^/]+?)(?:\/(.+))?\.json)$/))) {
    const [, res, type, rawId, x] = m, id = decodeURIComponent(rawId || ''), q2 = new URLSearchParams(x || '');
    const mt = (t, i) => ({ id: 'essai:' + t + i, type: t, name: ti(i), poster: `${B}/img/${S[i % 8]}-p.jpg`, background: `${B}/img/${S[i % 8]}-w.jpg`, description: P[i % 8], releaseInfo: '2025', genres: ['Essai'] });
    if (res === 'manifest') return json({ id: 'local.essai', name: 'Addon essai', version: '1.0.0', description: 'Contenu libre pour les tests', types: ['movie', 'series'], idPrefixes: ['essai:'], resources: ['catalog', 'meta', 'stream', 'subtitles'], catalogs: ['movie', 'series'].map(t => ({ type: t, id: 'top', name: 'Essai', extra: [{ name: 'search' }, { name: 'skip' }, { name: 'genre', options: ['Drame', 'Aventure'] }] })) });
    if (res === 'catalog') { const k = +q2.get('skip') || 0, s = (q2.get('search') || '').toLowerCase(); return json({ metas: Array.from({ length: k < 300 ? 100 : 0 }, (_, i) => mt(type, k + i)).filter(o => o.name.toLowerCase().includes(s)) }); }
    if (res === 'meta') { const i = +id.replace(/\D/g, ''), o = mt(type, i); if (type === 'series') o.videos = [1, 2].flatMap(s => [1, 2, 3].map(e => ({ id: `${id}:${s}:${e}`, season: s, episode: e, title: 'Épisode ' + e, released: '2025-01-01T00:00:00.000Z' }))); return json({ meta: o }); }
    if (res === 'stream') return json({ streams: [{ name: 'Essai MP4', description: 'Big Buck Bunny, 320x180', url: BBB, behaviorHints: { bingeGroup: 'mp4' } }, { name: 'Essai HLS', url: HLS[0], behaviorHints: { bingeGroup: 'hls' } }, { name: 'Source morte', url: B + '/absent.mp4' }, { name: 'Torrent', infoHash: '0'.repeat(40) }] });
    if (res === 'subtitles') return json({ subtitles: [{ id: '1', lang: 'fre', url: B + '/essai.srt' }, { id: '2', lang: 'eng', url: B + '/absent.srt' }] });
    return err(404);
  }
  if (u.pathname === '/essai.srt') { const h = s => new Date(s * 1000).toISOString().slice(11, 23).replace('.', ','); return r.end(Array.from({ length: 145 }, (_, k) => `${k + 1}\n${h(k * 4 + 1)} --> ${h(k * 4 + 4)}\nRéplique ${k + 1}\n`).join('\n')); }
  if (u.pathname === '/player_api.php') {
    if (g('username') !== 'demo' || g('password') !== 'demo') return json({ user_info: { auth: 0 } });
    switch (a) {
      case null: return json({ user_info: { auth: 1, status: 'Active', allowed_output_formats: ['m3u8', 'ts'] }, server_info: {} });
      case 'get_live_categories': return json(C.live);
      case 'get_vod_categories': return json(C.vod);
      case 'get_series_categories': return json(C.series);
      case 'get_live_streams': return json(live);
      case 'get_vod_streams': return json(vod);
      case 'get_series': return json(series);
      case 'get_vod_info': { const i = +g('vod_id') - 100000; return json({ info: { plot: P[i % 8], genre: 'Drame', releasedate: '2025-01-10', duration_secs: 6840, rating: 7.4, cast: 'Distribution fictive', backdrop_path: [`${B}/img/${S[i % 8]}-w.jpg`] }, movie_data: {} }); }
      case 'get_series_info': { const i = +g('series_id') - 500000, e = {}; for (let s = 1; s <= 3; s++) e[s] = Array.from({ length: 10 }, (_, k) => ({ id: String(900000 + i * 100 + s * 10 + k), episode_num: k + 1, title: `Épisode ${k + 1}`, container_extension: 'mp4', season: s, info: { movie_image: `${B}/img/${S[(i + k) % 8]}-w.jpg`, plot: P[k % 8] } })); return json({ info: { plot: P[(i + 2) % 8], genre: 'Policier', releaseDate: '2024-03-01', rating: '7.8', backdrop_path: [`${B}/img/${S[(i + 2) % 8]}-w.jpg`] }, episodes: e }); }
      case 'get_short_epg': { const i = +g('stream_id'), t = now() - 1500; return json({ epg_listings: Array.from({ length: 5 }, (_, k) => ({ title: b64(T[(i + k) % 8]), description: b64(P[(i + k) % 8]), start_timestamp: String(t + k * 3600), stop_timestamp: String(t + (k + 1) * 3600) })) }); }
    }
  }
  if ((m = u.pathname.match(/^\/live\/demo\/demo\/(\d+)\.(m3u8|ts)$/))) { const i = +m[1]; if (i === 4) return err(403); if (i === 3) return m[2] === 'm3u8' ? err(404) : go(BBB); return go(HLS[i % 2]); }
  if (/^\/(movie|series)\/demo\/demo\//.test(u.pathname)) return go(BBB);
  if (u.pathname === '/liste.m3u') { r.write(`#EXTM3U url-tvg="${B}/tv.xml"\n`); live.slice(0, 200).forEach(c => r.write(`#EXTINF:-1 tvg-id="${c.epg_channel_id}" tvg-logo="${c.stream_icon}" group-title="Direct",${c.name}\n${B}/live/demo/demo/${c.stream_id}.m3u8\n`)); vod.slice(0, 200).forEach(c => r.write(`#EXTINF:-1 tvg-logo="${c.stream_icon}" group-title="Films",${c.name}\n${B}/movie/demo/demo/${c.stream_id}.mp4\n`)); for (let k = 1; k <= 8; k++) r.write(`#EXTINF:-1 group-title="Séries",Minuit quai 9 S01 E0${k}\n${B}/series/demo/demo/${k}.mp4\n`); return r.end(); }
  if (u.pathname === '/tv.xml') { const f = d => new Date(d * 1000).toISOString().replace(/[-:T]/g, '').slice(0, 14) + ' +0000', t = now() - 1500; return r.end('<tv>' + Array.from({ length: 200 }, (_, i) => `<programme start="${f(t)}" stop="${f(t + 3600)}" channel="c${i}"><title>${T[i % 8]}</title><desc>${P[i % 8]}</desc></programme>`).join('') + '</tv>'); }
  err(404);
}).listen(PORT, '127.0.0.1', () => console.log('prêt sur', B));
