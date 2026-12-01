// Screenshots of the Wavestr web app (web/dist) with sample data, in English, phone size.
// Nothing real: Radio Browser, the Nostr relays and the images are answered by this script (signed sample events).
// Usage: cd web && npm ci && npm run build && cd .. && node scripts/screenshots-web.mjs
//   → site/img/{live,radio,fav,upcoming}-en.webp (landing) and screenshots/0N-*.jpg (README, Zapstore).
// Needs Playwright (PLAYWRIGHT=/path/to/playwright/index.mjs if it isn't installed next to the repo).
import { spawn } from "node:child_process";
import { writeFileSync, mkdirSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const { chromium } = await import(process.env.PLAYWRIGHT || "playwright");
const { finalizeEvent, getPublicKey } = await import(path.join(ROOT, "web/node_modules/nostr-tools/lib/esm/pure.js"));
const { hexToBytes } = await import(path.join(ROOT, "web/node_modules/nostr-tools/lib/esm/utils.js"));

const NOW = Math.floor(Date.now() / 1000), H = 3600;
const key = n => hexToBytes(n.toString(16).padStart(2, "0").repeat(32));
const img = n => `https://img.wavestr.test/${n}.svg`;
const HOSTS = [
  ["Marta Beats", "Lo-fi and chillhop, made live."], ["Nostr Devs", "Open calls for client and relay developers."], ["Sensei Ken", "Japanese in bite-sized lessons."],
  ["Bitcoin Talk", "Weekly talks on Bitcoin and privacy."], ["Night Jazz Club", "Late-night jazz sessions."], ["Rooftop DJ", "House and disco from the rooftop."],
].map(([name, about], i) => ({ sk: key(i + 1), name, about, pk: getPublicKey(key(i + 1)) }));
const LIVE = [
  [0, "Lo-fi to code to, live", ["music", "lofi"], 58], [3, "Bitcoin and sovereignty: Monday talk", ["bitcoin", "talk"], 142], [1, "Nostr dev call: NIP-53 and clients", ["nostr", "tech"], 91],
  [2, "Japanese in 30 minutes · basic keigo", ["learn", "japanese"], 23], [4, "Late-night jazz session", ["music", "jazz"], 37], [5, "Sunset rooftop set", ["music", "house"], 64],
];
const events = [
  ...HOSTS.map((h, i) => finalizeEvent({ kind: 0, created_at: NOW - 86400, tags: [], content: JSON.stringify({ name: h.name.toLowerCase().replace(/ /g, ""), display_name: h.name, about: h.about, picture: img("a" + i) }) }, h.sk)),
  ...LIVE.map(([h, title, tags, n], i) => finalizeEvent({ kind: 30311, created_at: NOW - 300, content: "", tags: [["d", "stream-" + i], ["title", title], ["summary", HOSTS[h].about], ["image", img("s" + i)],
    ["streaming", `https://video.wavestr.test/${i}/index.m3u8`], ["status", "live"], ["starts", String(NOW - H)], ["current_participants", String(n)], ...tags.map(t => ["t", t]), ["p", HOSTS[h].pk, "", "host"]] }, HOSTS[h].sk)),
  ...[[0, "Lo-fi Sunday: requests by zap", 26], [3, "Bitcoin Talk: self-custody Q&A", 50]].map(([h, title, inH], i) => finalizeEvent({ kind: 30311, created_at: NOW - 600, content: "",
    tags: [["d", "next-" + i], ["title", title], ["summary", HOSTS[h].about], ["image", img("n" + i)], ["status", "planned"], ["starts", String(NOW + inH * H)], ["p", HOSTS[h].pk, "", "host"]] }, HOSTS[h].sk)),
];
const STATIONS = [
  ["Jazz Lounge FM", "jazz,lounge", "United Kingdom", "GB", "AAC", 128, 9120], ["Classic Hits 24/7", "pop,80s,90s", "United States", "US", "MP3", 128, 8710],
  ["Radio Montaña", "news,talk", "Spain", "ES", "AAC", 64, 7340], ["Ambient Waves", "ambient,chillout", "Germany", "DE", "MP3", 192, 6980],
  ["Indie Underground", "indie,alternative", "Canada", "CA", "AAC", 96, 6120], ["Classical Morning", "classical", "Austria", "AT", "OGG", 160, 5890],
  ["Tokyo City Pop", "citypop,japanese", "Japan", "JP", "AAC", 128, 5410], ["Reggae Island", "reggae", "Jamaica", "JM", "MP3", 128, 4980],
].map(([name, tags, country, cc, codec, bitrate, votes], i) => ({ stationuuid: "uuid-" + i, name, url_resolved: `https://radio.wavestr.test/${i}`, homepage: `https://radio${i}.example`,
  favicon: img("r" + i), tags, country, countrycode: cc, language: "english", codec, bitrate, hls: 0, lastcheckok: 1, votes }));
const PALETTE = [["#7C3AED", "#F472B6"], ["#0EA5E9", "#22D3EE"], ["#F59E0B", "#EF4444"], ["#10B981", "#84CC16"], ["#6366F1", "#06B6D4"], ["#EC4899", "#F97316"], ["#14B8A6", "#6366F1"], ["#A855F7", "#3B82F6"]];
const svg = n => { const h = [...n].reduce((a, c) => a + c.charCodeAt(0), 0), [a, b] = PALETTE[h % PALETTE.length];
  return `<svg xmlns="http://www.w3.org/2000/svg" width="320" height="320"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="${a}"/><stop offset="1" stop-color="${b}"/></linearGradient></defs><rect width="320" height="320" fill="url(#g)"/><circle cx="${90 + (h % 140)}" cy="${120 + (h % 90)}" r="${50 + (h % 40)}" fill="#fff" opacity=".18"/></svg>`; };
const station = i => { const s = STATIONS[i]; return { id: s.stationuuid, name: s.name, variants: [{ url: s.url_resolved, codec: s.codec, bitrate: s.bitrate, hls: false, uuid: s.stationuuid }],
  homepage: s.homepage, favicon: s.favicon, tags: s.tags.split(","), country: s.country, cc: s.countrycode, votes: s.votes, ok: true, imported: false }; };
const LIBRARY = { v: 1, folders: [{ id: "f1", name: "For work" }, { id: "f2", name: "Jazz nights" }],
  favorites: [
    { key: "station:uuid-3", kind: "STATION", title: STATIONS[3].name, subtitle: "Germany · MP3 192 kbps", image: img("r3"), folder: "f1", added: NOW * 1000 - 9e6, station: station(3) },
    { key: "station:uuid-0", kind: "STATION", title: STATIONS[0].name, subtitle: "United Kingdom · AAC 128 kbps", image: img("r0"), folder: "f2", added: NOW * 1000 - 8e6, station: station(0) },
    { key: "station:uuid-5", kind: "STATION", title: STATIONS[5].name, subtitle: "Austria · OGG 160 kbps", image: img("r5"), added: NOW * 1000 - 7e6, station: station(5) },
    { key: "npub:" + HOSTS[0].pk, kind: "STREAMER", title: HOSTS[0].name, subtitle: "Nostr streamer", image: img("a0"), host: HOSTS[0].pk, added: NOW * 1000 - 6e6 },
    { key: "npub:" + HOSTS[3].pk, kind: "STREAMER", title: HOSTS[3].name, subtitle: "Nostr streamer", image: img("a3"), host: HOSTS[3].pk, added: NOW * 1000 - 5e6 },
    { key: "station:uuid-6", kind: "STATION", title: STATIONS[6].name, subtitle: "Japan · AAC 128 kbps", image: img("r6"), added: NOW * 1000 - 4e6, station: station(6) },
  ], imported: [] };

const match = (e, f) => (!f.kinds || f.kinds.includes(e.kind)) && (!f.authors || f.authors.includes(e.pubkey)) && (!f.ids || f.ids.includes(e.id))
  && (!f.since || e.created_at >= f.since) && (!f["#d"] || f["#d"].includes((e.tags.find(t => t[0] === "d") || [])[1]))
  && (!f["#p"] || e.tags.some(t => t[0] === "p" && f["#p"].includes(t[1])));
const PORT = 8097, srv = spawn("python3", ["-m", "http.server", String(PORT), "--bind", "127.0.0.1"], { cwd: path.join(ROOT, "web/dist"), stdio: "ignore" });
await new Promise(r => setTimeout(r, 800));
const browser = await chromium.launch();
const OUT = { webp: path.join(ROOT, "site/img"), jpg: path.join(ROOT, "screenshots") };
mkdirSync(OUT.jpg, { recursive: true });
try {
  const ctx = await browser.newContext({ viewport: { width: 360, height: 780 }, deviceScaleFactor: 1.5, isMobile: true, hasTouch: true, locale: "en-GB", colorScheme: "dark" });
  await ctx.addInitScript(lib => { try { localStorage.setItem("wavestr.lang", "en"); localStorage.setItem("wavestr.scope", "global"); localStorage.setItem("wavestr.theme", '"dark"'); localStorage.setItem("wavestr.library", JSON.stringify(lib)); } catch {} }, LIBRARY);
  await ctx.route(/radio-browser\.info/, r => { const u = r.request().url(); r.fulfill({ contentType: "application/json", body: JSON.stringify(/\/json\/(countries|tags|languages)/.test(u) ? [] : STATIONS) }); });
  await ctx.route(/img\.wavestr\.test/, r => r.fulfill({ contentType: "image/svg+xml", body: svg(r.request().url().split("/").pop()) }));
  await ctx.route(/(radio|video)\.wavestr\.test/, r => r.abort());
  await ctx.routeWebSocket(/^wss?:\/\//, ws => ws.onMessage(raw => {
    let m; try { m = JSON.parse(raw); } catch { return; }
    if (m[0] === "REQ") { const [, id, ...fs] = m; const seen = new Set();
      for (const f of fs) events.filter(e => match(e, f)).slice(0, f.limit || 500).forEach(e => { if (!seen.has(e.id)) { seen.add(e.id); ws.send(JSON.stringify(["EVENT", id, e])); } });
      ws.send(JSON.stringify(["EOSE", id])); }
    else if (m[0] === "EVENT") ws.send(JSON.stringify(["OK", m[1].id, true, ""]));
  }));
  const page = await ctx.newPage(); page.on("pageerror", e => console.error("page:", e.message));
  await page.goto(`http://127.0.0.1:${PORT}/`); await page.waitForTimeout(1500);
  const tab = async name => { await page.locator("nav.bottom button.tab").filter({ hasText: name }).first().click(); await page.waitForTimeout(2500); };
  const shot = async (n, j) => {
    const png = await page.screenshot();
    writeFileSync(path.join(OUT.jpg, j + ".jpg"), await page.screenshot({ type: "jpeg", quality: 88 }));
    const webp = await page.evaluate(async b64 => { const i = new Image(); i.src = "data:image/png;base64," + b64; await i.decode(); const c = document.createElement("canvas"); c.width = i.naturalWidth; c.height = i.naturalHeight; c.getContext("2d").drawImage(i, 0, 0); return c.toDataURL("image/webp", 0.84); }, png.toString("base64"));
    writeFileSync(path.join(OUT.webp, n + ".webp"), Buffer.from(webp.split(",")[1], "base64")); console.log("shot", n);
  };
  await tab("Streams"); await shot("live-en", "01-live");
  await tab("Radios"); await shot("radio-en", "02-radio");
  await tab("Favorites"); await shot("fav-en", "03-fav");
  await tab("Streams"); await page.locator(".section-label").filter({ hasText: /coming up/i }).first().scrollIntoViewIfNeeded().catch(() => console.log("no upcoming")); await page.evaluate(() => { const e = [...document.querySelectorAll(".section-label")].find(x => /coming up/i.test(x.textContent)); if (e) window.scrollBy(0, e.getBoundingClientRect().top - 90); }); await page.waitForTimeout(800); await shot("upcoming-en", "04-upcoming");
} finally { await browser.close(); srv.kill(); }
