// Ring-Integration (inoffizielle API über "ring-client-api").
// - Klingeln & Bewegung kommen als Push-Events und werden ans Display weitergeleitet
// - Schnappschüsse der Kameras
// - Livebild: Ring-WebRTC -> ffmpeg -> HLS (läuft im Browser mit hls.js / Safari nativ)
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { DATA_DIR } from './store.js';

const TOKEN_FILE = path.join(DATA_DIR, 'ring-token.json');
const HLS_ROOT = path.join(os.tmpdir(), 'familien-display-hls');
const LIVE_MAX_MS = 3 * 60 * 1000; // Livebild nach 3 Minuten automatisch beenden (Akku!)
const SNAPSHOT_TTL = 15 * 1000;

const state = {
  status: 'off', // off | connecting | ok | error | demo
  error: null,
  cameras: [], // RingCamera
  history: [], // letzte Ereignisse
  snapshots: new Map(), // id -> { at, buf }
  live: new Map(), // id -> { session, timer, dir }
  alarm: null,
};
let api = null;
let broadcast = () => {};

export function hlsRoot() {
  return HLS_ROOT;
}

function readToken() {
  if (process.env.RING_REFRESH_TOKEN) return process.env.RING_REFRESH_TOKEN;
  try {
    return JSON.parse(fs.readFileSync(TOKEN_FILE, 'utf8')).refreshToken;
  } catch {
    return null;
  }
}

function writeToken(refreshToken) {
  fs.mkdirSync(DATA_DIR, { recursive: true });
  fs.writeFileSync(TOKEN_FILE, JSON.stringify({ refreshToken, updatedAt: new Date().toISOString() }), { mode: 0o600 });
}

// ffmpeg aus dem System nutzen (Raspberry Pi: apt, Android: Termux), sonst das mitgelieferte
function findFfmpeg() {
  if (process.env.FFMPEG_PATH) return process.env.FFMPEG_PATH;
  for (const dir of (process.env.PATH || '').split(path.delimiter)) {
    const candidate = path.join(dir, 'ffmpeg');
    try { fs.accessSync(candidate, fs.constants.X_OK); return candidate; } catch {}
  }
  return undefined;
}

function pushHistory(evt) {
  state.history.unshift(evt);
  state.history.length = Math.min(state.history.length, 30);
  broadcast({ type: 'ring', ...evt });
}

export async function initRing(onEvent) {
  broadcast = onEvent;
  if (process.env.RING_DEMO) return initDemo();
  const refreshToken = readToken();
  if (!refreshToken) {
    state.status = 'off';
    return;
  }
  state.status = 'connecting';
  try {
    const { RingApi } = await import('ring-client-api');
    api = new RingApi({
      refreshToken,
      controlCenterDisplayName: 'Familien-Display',
      cameraStatusPollingSeconds: 30,
      avoidSnapshotBatteryDrain: true,
      ffmpegPath: findFfmpeg(),
    });
    api.onRefreshTokenUpdated.subscribe(({ newRefreshToken }) => writeToken(newRefreshToken));
    state.cameras = await api.getCameras();
    for (const cam of state.cameras) {
      cam.onNewNotification.subscribe((n) => {
        const cat = n?.android_config?.category || '';
        if (!/live-event\.(ding|motion|intercom)/.test(cat)) return;
        const kind = cat.endsWith('.motion') ? 'motion' : 'ding';
        state.snapshots.delete(cam.id); // nächstes Bild frisch holen
        pushHistory({ kind, cameraId: cam.id, camera: cam.name, at: new Date().toISOString(), text: n?.android_config?.body || '' });
      });
    }
    // Ring Alarm (falls vorhanden) – Modus anzeigen
    try {
      const locations = await api.getLocations();
      const loc = locations.find((l) => l.hasAlarmBaseStation);
      if (loc) {
        const refresh = async () => {
          try {
            state.alarm = await loc.getAlarmMode();
            broadcast({ type: 'ring-status' });
          } catch {}
        };
        await refresh();
        setInterval(refresh, 60 * 1000).unref();
      }
    } catch {}
    state.status = 'ok';
    state.error = null;
    console.log(`[ring] verbunden – ${state.cameras.length} Kamera(s): ${state.cameras.map((c) => c.name).join(', ')}`);
  } catch (err) {
    state.status = 'error';
    state.error = err.message;
    console.error('[ring] Verbindung fehlgeschlagen:', err.message);
  }
}

export function ringStatus() {
  return {
    status: state.status,
    error: state.error,
    alarm: state.alarm,
    cameras: state.cameras.map((c) => ({
      id: c.id,
      name: c.name,
      doorbell: !!c.isDoorbot,
      battery: c.batteryLevel ?? null,
      hasLight: !!c.hasLight,
    })),
    history: state.history,
  };
}

function findCam(id) {
  return state.cameras.find((c) => String(c.id) === String(id));
}

export async function getSnapshot(id) {
  const cached = state.snapshots.get(String(id));
  if (cached && Date.now() - cached.at < SNAPSHOT_TTL) return cached.buf;
  const cam = findCam(id);
  if (!cam) throw Object.assign(new Error('Kamera nicht gefunden'), { status: 404 });
  const buf = await cam.getSnapshot();
  state.snapshots.set(String(id), { at: Date.now(), buf });
  return buf;
}

export async function startLive(id) {
  const key = String(id);
  const running = state.live.get(key);
  if (running) {
    clearTimeout(running.timer);
    running.timer = setTimeout(() => stopLive(key), LIVE_MAX_MS);
    return { url: `/hls/${key}/stream.m3u8` };
  }
  const cam = findCam(id);
  if (!cam) throw Object.assign(new Error('Kamera nicht gefunden'), { status: 404 });
  const dir = path.join(HLS_ROOT, key);
  fs.rmSync(dir, { recursive: true, force: true });
  fs.mkdirSync(dir, { recursive: true });
  const session = await cam.streamVideo({
    output: [
      '-c:v', 'copy', // Ring liefert H.264 – nicht neu kodieren (schont den Pi)
      '-c:a', 'aac', '-b:a', '64k',
      '-f', 'hls',
      '-hls_time', '1',
      '-hls_list_size', '6',
      '-hls_flags', 'delete_segments+omit_endlist',
      path.join(dir, 'stream.m3u8'),
    ],
  });
  const entry = { session, dir, timer: setTimeout(() => stopLive(key), LIVE_MAX_MS) };
  state.live.set(key, entry);
  session.onCallEnded.subscribe(() => cleanupLive(key));
  return { url: `/hls/${key}/stream.m3u8` };
}

function cleanupLive(key) {
  const entry = state.live.get(key);
  if (!entry) return;
  clearTimeout(entry.timer);
  state.live.delete(key);
  setTimeout(() => fs.rmSync(entry.dir, { recursive: true, force: true }), 5000);
}

export function stopLive(id) {
  const key = String(id);
  const entry = state.live.get(key);
  if (!entry) return;
  try { entry.session?.stop(); } catch {}
  cleanupLive(key);
}

export async function setLight(id, on) {
  const cam = findCam(id);
  if (!cam?.hasLight) throw Object.assign(new Error('Kein Licht vorhanden'), { status: 400 });
  await cam.setLight(on);
}

// ---------- Testklingel / Demo-Modus (ohne Ring-Konto) ----------

export function testRing(kind = 'ding') {
  const cam = state.cameras[0];
  pushHistory({
    kind,
    cameraId: cam?.id ?? 'demo',
    camera: cam?.name ?? 'Haustür',
    at: new Date().toISOString(),
    text: kind === 'ding' ? 'Es hat geklingelt (Test)' : 'Bewegung erkannt (Test)',
    test: true,
  });
}

function demoSvg(name) {
  const t = new Date().toLocaleTimeString('de-DE');
  return Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="1280" height="720" viewBox="0 0 1280 720">
<defs><linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#8fb8de"/><stop offset="1" stop-color="#d9e7f2"/></linearGradient></defs>
<rect width="1280" height="720" fill="url(#g)"/><rect y="520" width="1280" height="200" fill="#9aa38f"/>
<rect x="470" y="170" width="340" height="420" rx="8" fill="#6b4f3a"/><circle cx="770" cy="390" r="14" fill="#e9c46a"/>
<rect x="510" y="210" width="260" height="150" rx="6" fill="#a9c6dd" opacity=".7"/>
<text x="40" y="60" font-family="sans-serif" font-size="36" fill="#fff">${name} – Demo</text>
<text x="1240" y="690" text-anchor="end" font-family="monospace" font-size="30" fill="#fff">${t}</text></svg>`);
}

function initDemo() {
  state.status = 'demo';
  state.cameras = [
    { id: 'demo', name: 'Haustür', isDoorbot: true, batteryLevel: 87, hasLight: false, getSnapshot: async () => demoSvg('Haustür') },
    { id: 'demo2', name: 'Garten', isDoorbot: false, batteryLevel: 54, hasLight: true, getSnapshot: async () => demoSvg('Garten'), setLight: async () => {} },
  ];
  console.log('[ring] Demo-Modus aktiv (RING_DEMO=1)');
}

export function isDemo() {
  return state.status === 'demo';
}
