// Familien-Display – Server
// Läuft auf dem Raspberry Pi und liefert die Oberfläche fürs Wanddisplay UND für alle Handys im WLAN.
import express from 'express';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { getDb, save, newId } from './store.js';
import { getEvents, testCalendar, clearCache, ymd } from './calendar.js';
import { getWeather, geocode } from './weather.js';
import * as ring from './ring.js';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const PHOTO_DIR = process.env.PHOTO_DIR || path.join(ROOT, 'photos');
const PORT = Number(process.env.PORT || 8080);
const PHOTO_EXT = /\.(jpe?g|png|webp|gif|avif)$/i;

fs.mkdirSync(PHOTO_DIR, { recursive: true });

const app = express();
app.disable('x-powered-by');
app.use(express.json({ limit: '1mb' }));

// ---------- Live-Updates (Server-Sent Events) ----------
const clients = new Set();
function broadcast(msg) {
  const data = `data: ${JSON.stringify(msg)}\n\n`;
  for (const res of clients) res.write(data);
}
function changed(...what) {
  save();
  broadcast({ type: 'changed', what });
}

app.get('/api/stream', (req, res) => {
  res.set({ 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache', Connection: 'keep-alive' });
  res.flushHeaders();
  res.write('retry: 3000\n\n');
  clients.add(res);
  const ping = setInterval(() => res.write(': ping\n\n'), 25000);
  req.on('close', () => { clearInterval(ping); clients.delete(res); });
});

// ---------- Hilfen ----------
const wrap = (fn) => (req, res, next) => Promise.resolve(fn(req, res, next)).catch(next);

function publicConfig(cfg) {
  const { settingsPin, ...rest } = cfg;
  return { ...rest, hasPin: !!settingsPin };
}

function requirePin(req, res, next) {
  const pin = getDb().config.settingsPin;
  if (!pin || req.get('x-pin') === pin) return next();
  res.status(403).json({ error: 'PIN falsch' });
}

function pick(obj, keys) {
  return Object.fromEntries(keys.filter((k) => obj[k] !== undefined).map((k) => [k, obj[k]]));
}

// Generisches CRUD für Listen-Sammlungen
function collection(name, fields, { guard = (req, res, next) => next() } = {}) {
  const base = `/api/${name}`;
  app.post(base, guard, (req, res) => {
    const item = { id: newId(), ...pick(req.body, fields) };
    getDb()[name].push(item);
    changed(name);
    res.status(201).json(item);
  });
  app.put(`${base}/:id`, guard, (req, res) => {
    const item = getDb()[name].find((x) => x.id === req.params.id);
    if (!item) return res.status(404).json({ error: 'Nicht gefunden' });
    Object.assign(item, pick(req.body, fields));
    changed(name);
    res.json(item);
  });
  app.delete(`${base}/:id`, guard, (req, res) => {
    const db = getDb();
    db[name] = db[name].filter((x) => x.id !== req.params.id);
    changed(name);
    res.status(204).end();
  });
}

// ---------- Zustand ----------
app.get('/api/state', (req, res) => {
  const db = getDb();
  res.json({
    config: publicConfig(db.config),
    members: db.members,
    tasks: db.tasks,
    meals: db.meals,
    lists: db.lists,
    ring: ring.ringStatus(),
  });
});

app.post('/api/pin/check', (req, res) => {
  const pin = getDb().config.settingsPin;
  res.json({ ok: !pin || req.body.pin === pin });
});

app.put('/api/config', requirePin, (req, res) => {
  const cfg = getDb().config;
  const allowed = ['familyName', 'location', 'calendars', 'screensaverMinutes', 'photoSeconds', 'nightMode', 'ring', 'settingsPin', 'weekStartsMonday', 'streaming'];
  if (req.body.streaming !== undefined) {
    const list = Array.isArray(req.body.streaming) ? req.body.streaming : [];
    const bad = list.find((s) => !/^https:\/\//i.test(String(s?.url || '')));
    if (bad) return res.status(400).json({ error: `Adresse muss mit https:// beginnen: ${bad?.name || ''}` });
    req.body.streaming = list.map((s) => ({
      id: String(s.id || newId()), name: String(s.name || 'Streaming').slice(0, 40), url: String(s.url),
      android: /^[\w.]*$/.test(s.android || '') ? s.android || '' : '', color: /^#[0-9a-f]{6}$/i.test(s.color || '') ? s.color : '#3d5a80',
      enabled: s.enabled !== false,
    }));
  }
  const before = JSON.stringify(cfg.calendars);
  Object.assign(cfg, pick(req.body, allowed));
  for (const c of cfg.calendars) if (!c.id) c.id = newId();
  if (JSON.stringify(cfg.calendars) !== before) clearCache();
  changed('config');
  res.json(publicConfig(cfg));
});

collection('members', ['name', 'color', 'emoji'], { guard: requirePin });
collection('tasks', ['title', 'memberId', 'routine', 'recurrence', 'due', 'points', 'emoji']);
collection('events', ['title', 'start', 'end', 'allDay', 'memberIds', 'notes', 'location']);

// ---------- Aufgaben abhaken ----------
app.post('/api/tasks/:id/toggle', (req, res) => {
  const task = getDb().tasks.find((t) => t.id === req.params.id);
  if (!task) return res.status(404).json({ error: 'Nicht gefunden' });
  const date = req.body.date || ymd(new Date());
  task.doneDates ||= {};
  if (task.doneDates[date]) delete task.doneDates[date];
  else task.doneDates[date] = new Date().toISOString();
  // alte Einträge (> 400 Tage) aufräumen
  const cutoff = ymd(new Date(Date.now() - 400 * 86400000));
  for (const d of Object.keys(task.doneDates)) if (d < cutoff) delete task.doneDates[d];
  changed('tasks');
  res.json(task);
});

// ---------- Essensplan ----------
app.put('/api/meals/:date', (req, res) => {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(req.params.date)) return res.status(400).json({ error: 'Datum ungültig' });
  const db = getDb();
  const entry = { ...(db.meals[req.params.date] || {}), ...pick(req.body, ['breakfast', 'lunch', 'dinner']) };
  for (const k of Object.keys(entry)) if (!entry[k]) delete entry[k];
  if (Object.keys(entry).length) db.meals[req.params.date] = entry;
  else delete db.meals[req.params.date];
  changed('meals');
  res.json(entry);
});

// ---------- Listen ----------
collection('lists', ['name', 'icon']);
function findList(req, res) {
  const list = getDb().lists.find((l) => l.id === req.params.id);
  if (!list) res.status(404).json({ error: 'Liste nicht gefunden' });
  return list;
}
app.post('/api/lists/:id/items', (req, res) => {
  const list = findList(req, res);
  if (!list) return;
  const text = String(req.body.text || '').trim();
  if (!text) return res.status(400).json({ error: 'Text fehlt' });
  list.items ||= [];
  const item = { id: newId(), text, done: false, by: req.body.by || null };
  list.items.unshift(item);
  changed('lists');
  res.status(201).json(item);
});
app.put('/api/lists/:id/items/:itemId', (req, res) => {
  const list = findList(req, res);
  if (!list) return;
  const item = list.items.find((i) => i.id === req.params.itemId);
  if (!item) return res.status(404).json({ error: 'Nicht gefunden' });
  Object.assign(item, pick(req.body, ['text', 'done']));
  changed('lists');
  res.json(item);
});
app.delete('/api/lists/:id/items/:itemId', (req, res) => {
  const list = findList(req, res);
  if (!list) return;
  list.items = list.items.filter((i) => i.id !== req.params.itemId);
  changed('lists');
  res.status(204).end();
});
app.post('/api/lists/:id/clear-done', (req, res) => {
  const list = findList(req, res);
  if (!list) return;
  list.items = list.items.filter((i) => !i.done);
  changed('lists');
  res.status(204).end();
});

// ---------- Kalender ----------
app.get('/api/calendar', wrap(async (req, res) => {
  const db = getDb();
  const from = new Date(req.query.from || Date.now() - 7 * 86400000);
  const to = new Date(req.query.to || Date.now() + 35 * 86400000);
  if (Number.isNaN(+from) || Number.isNaN(+to) || to - from > 400 * 86400000) {
    return res.status(400).json({ error: 'Zeitraum ungültig' });
  }
  const { events, status } = await getEvents(db.config.calendars, from, to, req.query.refresh === '1');
  const fromKey = ymd(from);
  const toKey = ymd(to);
  const local = db.events
    .filter((e) => {
      const s = e.allDay ? e.start : ymd(new Date(e.start));
      const en = e.allDay ? e.end || e.start : ymd(new Date(e.end || e.start));
      return en >= fromKey && s <= toKey;
    })
    .map((e) => ({ ...e, source: 'local', calendarName: 'Familie' }));
  res.json({ events: [...events, ...local], status });
}));

app.post('/api/calendar/test', requirePin, wrap(async (req, res) => {
  try {
    res.json(await testCalendar(req.body.url));
  } catch (err) {
    res.status(400).json({ error: err.message });
  }
}));

// Lokale Familientermine als abonnierbarer Kalender (für iPhone/Android im WLAN)
app.get('/familie.ics', (req, res) => {
  const db = getDb();
  const esc = (s) => String(s || '').replace(/[\\,;]/g, (m) => `\\${m}`).replace(/\n/g, '\\n');
  const stamp = (d) => d.toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, '');
  const dateOnly = (s) => s.replaceAll('-', '');
  const lines = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//familien-display//DE', `X-WR-CALNAME:${esc(db.config.familyName)}`];
  for (const e of db.events) {
    lines.push('BEGIN:VEVENT', `UID:${e.id}@familien-display`, `DTSTAMP:${stamp(new Date())}`, `SUMMARY:${esc(e.title)}`);
    if (e.allDay) {
      const end = new Date(`${e.end || e.start}T12:00:00`);
      end.setDate(end.getDate() + 1);
      lines.push(`DTSTART;VALUE=DATE:${dateOnly(e.start)}`, `DTEND;VALUE=DATE:${dateOnly(ymd(end))}`);
    } else {
      lines.push(`DTSTART:${stamp(new Date(e.start))}`, `DTEND:${stamp(new Date(e.end || e.start))}`);
    }
    const names = (e.memberIds || []).map((id) => db.members.find((m) => m.id === id)?.name).filter(Boolean);
    if (names.length || e.notes) lines.push(`DESCRIPTION:${esc([names.join(', '), e.notes].filter(Boolean).join('\n'))}`);
    if (e.location) lines.push(`LOCATION:${esc(e.location)}`);
    lines.push('END:VEVENT');
  }
  lines.push('END:VCALENDAR');
  res.type('text/calendar').send(lines.join('\r\n'));
});

// ---------- Wetter ----------
app.get('/api/weather', wrap(async (req, res) => {
  try {
    res.json(await getWeather(getDb().config.location));
  } catch (err) {
    res.status(503).json({ error: `Wetter nicht erreichbar: ${err.message}` });
  }
}));
app.get('/api/geocode', wrap(async (req, res) => {
  res.json(await geocode(String(req.query.q || '')));
}));

// ---------- Fotos ----------
app.get('/api/photos', (req, res) => {
  const files = fs.readdirSync(PHOTO_DIR).filter((f) => PHOTO_EXT.test(f)).sort();
  res.json(files.map((f) => `/photos/${encodeURIComponent(f)}`));
});
app.post('/api/photos', express.raw({ type: 'image/*', limit: '25mb' }), (req, res) => {
  const original = String(req.get('x-filename') || 'foto.jpg');
  const ext = (original.match(PHOTO_EXT) || ['.jpg'])[0].toLowerCase();
  if (!req.body?.length) return res.status(400).json({ error: 'Keine Bilddaten' });
  const name = `${Date.now()}-${newId()}${ext}`;
  fs.writeFileSync(path.join(PHOTO_DIR, name), req.body);
  broadcast({ type: 'changed', what: ['photos'] });
  res.status(201).json({ url: `/photos/${name}` });
});
app.delete('/api/photos/:name', requirePin, (req, res) => {
  const name = path.basename(req.params.name);
  if (!PHOTO_EXT.test(name)) return res.status(400).end();
  fs.rmSync(path.join(PHOTO_DIR, name), { force: true });
  broadcast({ type: 'changed', what: ['photos'] });
  res.status(204).end();
});
app.use('/photos', express.static(PHOTO_DIR, { maxAge: '7d' }));

// ---------- Ring ----------
app.get('/api/ring', (req, res) => res.json(ring.ringStatus()));
app.get('/api/ring/:id/snapshot', wrap(async (req, res) => {
  try {
    const buf = await ring.getSnapshot(req.params.id);
    res.set('Cache-Control', 'no-store');
    res.type(ring.isDemo() ? 'image/svg+xml' : 'image/jpeg').send(buf);
  } catch (err) {
    res.status(err.status || 502).json({ error: err.message });
  }
}));
app.post('/api/ring/:id/live', wrap(async (req, res) => {
  if (ring.isDemo()) return res.status(400).json({ error: 'Livebild im Demo-Modus nicht verfügbar' });
  try {
    res.json(await ring.startLive(req.params.id));
  } catch (err) {
    res.status(err.status || 502).json({ error: err.message });
  }
}));
app.delete('/api/ring/:id/live', (req, res) => {
  ring.stopLive(req.params.id);
  res.status(204).end();
});
app.post('/api/ring/:id/light', wrap(async (req, res) => {
  try {
    await ring.setLight(req.params.id, !!req.body.on);
    res.status(204).end();
  } catch (err) {
    res.status(err.status || 502).json({ error: err.message });
  }
}));
app.post('/api/ring/test', (req, res) => {
  ring.testRing(req.body.kind === 'motion' ? 'motion' : 'ding');
  res.status(204).end();
});
app.use('/hls', express.static(ring.hlsRoot(), {
  setHeaders: (res) => res.set('Cache-Control', 'no-store'),
}));

// ---------- Oberfläche ----------
app.use('/vendor/hls.min.js', express.static(path.join(ROOT, 'node_modules/hls.js/dist/hls.min.js')));
app.use(express.static(path.join(ROOT, 'public'), { index: 'index.html' }));

app.use((err, req, res, next) => {
  console.error('[server]', err);
  res.status(500).json({ error: err.message || 'Serverfehler' });
});

app.listen(PORT, '0.0.0.0', () => {
  console.log(`Familien-Display läuft auf http://localhost:${PORT}`);
  ring.initRing(broadcast);
});
