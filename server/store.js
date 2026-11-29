// Einfache JSON-Datenbank: alles liegt in data/db.json.
// Schreiben erfolgt atomar (tmp-Datei + rename), damit bei Stromausfall nichts kaputtgeht.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';

export const DATA_DIR = process.env.DATA_DIR || path.resolve('data');
const DB_FILE = path.join(DATA_DIR, 'db.json');

const DEFAULTS = {
  config: {
    familyName: 'Familie',
    location: { name: 'Berlin', lat: 52.52, lon: 13.405 },
    calendars: [], // { id, name, url, color, memberId }
    screensaverMinutes: 5,
    photoSeconds: 12,
    nightMode: { enabled: true, from: '22:00', to: '06:30' },
    ring: { showMotion: true, chime: true },
    settingsPin: '',
    weekStartsMonday: true,
    // Streaming-Kacheln. android = Paketname der App (öffnet auf Android-Tablets direkt die App)
    streaming: [
      { id: 'youtube', name: 'YouTube', url: 'https://www.youtube.com/', android: 'com.google.android.youtube', color: '#e62117', enabled: true },
      { id: 'netflix', name: 'Netflix', url: 'https://www.netflix.com/browse', android: 'com.netflix.mediaclient', color: '#b20710', enabled: true },
      { id: 'prime', name: 'Prime Video', url: 'https://www.primevideo.com/', android: 'com.amazon.avod.thirdpartyclient', color: '#1a98ff', enabled: true },
      { id: 'twitch', name: 'Twitch', url: 'https://www.twitch.tv/', android: 'tv.twitch.android.app', color: '#9146ff', enabled: true },
      { id: 'disney', name: 'Disney+', url: 'https://www.disneyplus.com/', android: 'com.disney.disneyplus', color: '#0e47a1', enabled: false },
      { id: 'ard', name: 'ARD Mediathek', url: 'https://www.ardmediathek.de/', android: '', color: '#004b8d', enabled: false },
      { id: 'zdf', name: 'ZDF Mediathek', url: 'https://www.zdf.de/', android: '', color: '#fa7d19', enabled: false },
    ],
  },
  members: [
    { id: 'm1', name: 'Mama', color: '#e76f51', emoji: '🌻' },
    { id: 'm2', name: 'Papa', color: '#2a9d8f', emoji: '🚲' },
  ],
  events: [], // lokale Termine: { id, title, start, end, allDay, memberIds, notes }
  tasks: [], // { id, title, memberId, routine, recurrence:{type,days}, due, points, doneDates }
  meals: {}, // { 'YYYY-MM-DD': { breakfast, lunch, dinner } }
  lists: [
    { id: 'l1', name: 'Einkauf', icon: '🛒', items: [] },
    { id: 'l2', name: 'Erledigen', icon: '📌', items: [] },
  ],
};

let db = load();
let writeTimer = null;

function load() {
  fs.mkdirSync(DATA_DIR, { recursive: true });
  try {
    const raw = JSON.parse(fs.readFileSync(DB_FILE, 'utf8'));
    // fehlende Felder (z. B. nach Update) mit Standardwerten auffüllen
    return {
      ...structuredClone(DEFAULTS),
      ...raw,
      config: { ...structuredClone(DEFAULTS.config), ...raw.config },
    };
  } catch (err) {
    if (err.code !== 'ENOENT') {
      const backup = `${DB_FILE}.broken-${Date.now()}`;
      try { fs.copyFileSync(DB_FILE, backup); } catch {}
      console.error(`[store] db.json unlesbar, Sicherung unter ${backup}:`, err.message);
    }
    return structuredClone(DEFAULTS);
  }
}

function flush() {
  writeTimer = null;
  const tmp = `${DB_FILE}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify(db, null, 2));
  fs.renameSync(tmp, DB_FILE);
}

export function save() {
  if (!writeTimer) writeTimer = setTimeout(flush, 200);
}

export function flushNow() {
  if (writeTimer) { clearTimeout(writeTimer); flush(); }
}

export function getDb() {
  return db;
}

export function newId() {
  return crypto.randomBytes(6).toString('hex');
}

process.on('SIGTERM', () => { flushNow(); process.exit(0); });
process.on('SIGINT', () => { flushNow(); process.exit(0); });
