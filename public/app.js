// Familien-Display – Oberfläche (ohne Build-Schritt, reines JavaScript)

// ============================================================
// Hilfsfunktionen
// ============================================================
const $ = (sel, root = document) => root.querySelector(sel);

/** Element bauen: h('div', {class:'x', onclick}, 'Text', child) */
function h(tag, props, ...children) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (v == null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
    else if (k.startsWith('--')) el.style.setProperty(k, v);
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'value') el.value = v;
    else if (k === 'checked' || k === 'selected' || k === 'disabled') el[k] = !!v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const c of children.flat(Infinity)) {
    if (c == null || c === false) continue;
    el.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return el;
}

/** Inhalt eines Elements ersetzen; null/false/Arrays werden sauber behandelt */
function put(el, ...kids) {
  el.replaceChildren(...kids.flat(Infinity).filter((k) => k != null && k !== false));
}

const pad = (n) => String(n).padStart(2, '0');
const ymd = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const parseYmd = (s) => { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); };
const addDays = (d, n) => { const x = new Date(d); x.setDate(x.getDate() + n); return x; };
const todayKey = () => ymd(new Date());
const fmtTime = (d) => `${pad(new Date(d).getHours())}:${pad(new Date(d).getMinutes())}`;
const DAY_SHORT = ['So', 'Mo', 'Di', 'Mi', 'Do', 'Fr', 'Sa'];
const DAY_LONG = ['Sonntag', 'Montag', 'Dienstag', 'Mittwoch', 'Donnerstag', 'Freitag', 'Samstag'];
const MONTHS = ['Januar', 'Februar', 'März', 'April', 'Mai', 'Juni', 'Juli', 'August', 'September', 'Oktober', 'November', 'Dezember'];
const COLORS = ['#e76f51', '#f4a261', '#e9c46a', '#8ab17d', '#2a9d8f', '#3d85c6', '#5e60ce', '#8e7dbe', '#d16ba5', '#6c757d'];
const EMOJIS = ['🌻', '🚲', '⚽', '🎨', '🦄', '🐻', '🦊', '🐱', '🐶', '🚀', '🎸', '📚', '🌈', '⭐', '🍀', '🧸', '🏀', '🎮', '👑', '🐢'];

function startOfWeek(d) {
  const monday = state.config?.weekStartsMonday !== false;
  const x = new Date(d.getFullYear(), d.getMonth(), d.getDate());
  const diff = monday ? (x.getDay() + 6) % 7 : x.getDay();
  return addDays(x, -diff);
}

function longDate(d) {
  return `${DAY_LONG[d.getDay()]}, ${d.getDate()}. ${MONTHS[d.getMonth()]}`;
}

async function api(method, url, body, extraHeaders = {}) {
  const headers = { ...extraHeaders };
  if (body !== undefined && !(body instanceof Blob)) headers['Content-Type'] = 'application/json';
  if (session.pin) headers['x-pin'] = session.pin;
  const res = await fetch(url, { method, headers, body: body instanceof Blob ? body : body !== undefined ? JSON.stringify(body) : undefined });
  if (res.status === 204) return null;
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || `Fehler ${res.status}`);
  return data;
}

function toast(content, ms = 3500) {
  const el = h('div', { class: 'toast' }, content);
  $('#toast-root').append(el);
  setTimeout(() => el.remove(), ms);
}

async function safe(fn) {
  try { return await fn(); } catch (err) { toast(`⚠️ ${err.message}`); }
}

// ============================================================
// Zustand
// ============================================================
const params = new URLSearchParams(location.search);
if (params.has('kiosk')) localStorage.setItem('kiosk', params.get('kiosk') === '0' ? '0' : '1');
const KIOSK = localStorage.getItem('kiosk') === '1';
const IS_ANDROID = /Android/i.test(navigator.userAgent);
const IS_IOS = /iPhone|iPad|iPod/i.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
// Eigene Bildschirmtastatur nur am Pi/PC – Tablets & Handys haben ihre eigene
const USE_OSK = KIOSK && !IS_ANDROID && !IS_IOS;
if (KIOSK) document.body.classList.add('kiosk');

const state = {
  config: null, members: [], tasks: [], meals: {}, lists: [], ring: { status: 'off', cameras: [], history: [] },
  weather: null, photos: [], events: [], eventsRange: '', calStatus: [],
};
const session = {
  view: localStorage.getItem('view') || 'calendar',
  calMode: localStorage.getItem('calMode') || 'week',
  cursor: new Date(),
  taskDay: new Date(),
  mealWeek: startOfWeekSafe(new Date()),
  listId: null,
  filter: new Set(JSON.parse(localStorage.getItem('filter') || '[]')),
  pin: sessionStorage.getItem('pin') || '',
  settingsUnlocked: false,
};
function startOfWeekSafe(d) { const x = new Date(d); const diff = (x.getDay() + 6) % 7; x.setHours(0, 0, 0, 0); return addDays(x, -diff); }

const memberById = (id) => state.members.find((m) => m.id === id);

async function loadState() {
  const s = await api('GET', '/api/state');
  Object.assign(state, s);
  document.title = `${state.config.familyName} – Familien-Display`;
}

async function loadEvents(force = false) {
  const from = addDays(startOfWeek(new Date(session.cursor.getFullYear(), session.cursor.getMonth(), 1)), -7);
  const to = addDays(from, 56);
  const key = `${ymd(from)}|${ymd(to)}`;
  if (!force && key === state.eventsRange) return false;
  const data = await api('GET', `/api/calendar?from=${from.toISOString()}&to=${to.toISOString()}${force ? '&refresh=1' : ''}`);
  state.events = data.events;
  state.calStatus = data.status;
  state.eventsRange = key;
  return true;
}

async function loadWeather() {
  try { state.weather = await api('GET', '/api/weather'); } catch { /* offline */ }
}
async function loadPhotos() {
  try { state.photos = await api('GET', '/api/photos'); } catch {}
}

// ============================================================
// Wetter
// ============================================================
function wIcon(code, day = 1) {
  if (code === 0) return day ? '☀️' : '🌙';
  if (code <= 2) return day ? '🌤️' : '☁️';
  if (code === 3) return '☁️';
  if (code <= 48) return '🌫️';
  if (code <= 57) return '🌦️';
  if (code <= 67) return '🌧️';
  if (code <= 77) return '🌨️';
  if (code <= 82) return '🌧️';
  if (code <= 86) return '🌨️';
  return '⛈️';
}
function weatherForDay(key) {
  const d = state.weather?.daily;
  if (!d) return null;
  const i = d.time.indexOf(key);
  if (i < 0) return null;
  return { icon: wIcon(d.weather_code[i]), max: Math.round(d.temperature_2m_max[i]), min: Math.round(d.temperature_2m_min[i]), rain: d.precipitation_probability_max?.[i] };
}

// ============================================================
// Termine
// ============================================================
function eventColor(e) {
  if (e.color) return e.color;
  const m = memberById(e.memberIds?.[0]);
  return m?.color || 'var(--accent)';
}
function eventOnDay(e, key) {
  if (e.allDay) return e.start <= key && (e.end || e.start) >= key;
  const s = ymd(new Date(e.start));
  const endD = new Date(new Date(e.end || e.start).getTime() - 1);
  const en = ymd(endD < new Date(e.start) ? new Date(e.start) : endD);
  return s <= key && en >= key;
}
function filteredEvents() {
  if (!session.filter.size) return state.events;
  return state.events.filter((e) => !e.memberIds?.length || e.memberIds.some((id) => session.filter.has(id)));
}
function eventsForDay(key) {
  return filteredEvents()
    .filter((e) => eventOnDay(e, key))
    .sort((a, b) => (b.allDay - a.allDay) || String(a.start).localeCompare(String(b.start)));
}
function whoLine(e) {
  return (e.memberIds || []).map((id) => memberById(id)).filter(Boolean).map((m) => m.emoji).join(' ');
}
function evTimeLabel(e, key) {
  if (e.allDay) return 'Ganztägig';
  const s = new Date(e.start); const en = new Date(e.end || e.start);
  if (ymd(s) !== key) return `bis ${fmtTime(en)}`;
  return `${fmtTime(s)}${+en > +s ? `–${fmtTime(en)}` : ''}`;
}

// ============================================================
// Gerüst: Navigation & Kopfzeile
// ============================================================
const VIEWS = [
  { id: 'calendar', ico: '📅', label: 'Kalender' },
  { id: 'tasks', ico: '✅', label: 'Aufgaben' },
  { id: 'meals', ico: '🍽️', label: 'Essen' },
  { id: 'lists', ico: '🛒', label: 'Listen' },
  { id: 'camera', ico: '🔔', label: 'Tür', when: () => state.ring.status !== 'off' },
  { id: 'tv', ico: '📺', label: 'Streaming', when: () => (state.config?.streaming || []).some((s) => s.enabled) },
  { id: 'photos', ico: '🖼️', label: 'Fotos' },
  { id: 'settings', ico: '⚙️', label: 'Optionen', bottom: true },
];

function renderNav() {
  const nav = $('#nav');
  put(nav, 
    h('div', { class: 'brand' }, '🏡'),
    ...VIEWS.filter((v) => !v.bottom && (!v.when || v.when())).map(navBtn),
    h('div', { class: 'spacer' }),
    ...VIEWS.filter((v) => v.bottom).map(navBtn),
  );
}
function navBtn(v) {
  return h('button', { class: session.view === v.id ? 'active' : '', onclick: () => go(v.id) },
    h('span', { class: 'ico' }, v.ico), v.label);
}
function go(view) {
  window.dispatchEvent(new Event('viewchange')); // z. B. laufende Livebilder stoppen
  session.view = view;
  localStorage.setItem('view', view);
  if (view !== 'settings') session.settingsUnlocked = false;
  renderNav();
  render();
}

function renderTopbar() {
  const now = new Date();
  const w = state.weather?.current;
  const alarm = state.ring.alarm;
  const alarmLabel = { all: '🔒 Alarm: Abwesend', some: '🏠 Alarm: Zuhause', none: '🔓 Alarm aus' }[alarm];
  put($('#topbar'), 
    h('div', { class: 'clock' },
      h('div', { class: 'time' }, `${pad(now.getHours())}:${pad(now.getMinutes())}`),
      h('div', { class: 'date' }, longDate(now))),
    h('div', { class: 'topbar-spacer' }),
    h('div', { class: 'member-filter' }, state.members.map((m) =>
      h('button', {
        class: `avatar ${session.filter.size && !session.filter.has(m.id) ? 'off' : ''}`,
        '--c': m.color, title: `${m.name} filtern`,
        onclick: () => {
          session.filter.has(m.id) ? session.filter.delete(m.id) : session.filter.add(m.id);
          localStorage.setItem('filter', JSON.stringify([...session.filter]));
          renderTopbar(); render();
        },
      }, m.emoji))),
    alarmLabel ? h('div', { class: `alarm-chip ${alarm !== 'none' ? 'armed' : ''}` }, alarmLabel) : null,
    w ? h('button', { class: 'weather-now', onclick: showWeatherModal },
      h('span', { class: 'w-ico' }, wIcon(w.weather_code, w.is_day)),
      h('div', {}, h('div', { class: 'w-temp' }, `${Math.round(w.temperature_2m)}°`),
        h('div', { class: 'w-place' }, state.config.location?.name?.split(',')[0] || ''))) : null,
  );
}

function showWeatherModal() {
  const d = state.weather?.daily;
  const hr = state.weather?.hourly;
  if (!d) return;
  const nowIdx = hr ? Math.max(0, hr.time.findIndex((t) => new Date(t) >= new Date()) ) : 0;
  openModal(`Wetter – ${state.config.location?.name || ''}`, (close) => [
    hr ? h('div', { class: 'forecast', style: { marginBottom: '14px' } }, hr.time.slice(nowIdx, nowIdx + 12).map((t, i) =>
      h('div', {}, `${new Date(t).getHours()} Uhr`, h('span', { class: 'f-ico' }, wIcon(hr.weather_code[nowIdx + i])),
        h('b', {}, `${Math.round(hr.temperature_2m[nowIdx + i])}°`)))) : null,
    h('div', { class: 'forecast' }, d.time.map((t, i) => h('div', {},
      DAY_SHORT[parseYmd(t).getDay()], h('span', { class: 'f-ico' }, wIcon(d.weather_code[i])),
      h('b', {}, `${Math.round(d.temperature_2m_max[i])}°`), ' ', h('span', { class: 'muted' }, `${Math.round(d.temperature_2m_min[i])}°`),
      d.precipitation_probability_max?.[i] ? h('div', { class: 'muted' }, `💧${d.precipitation_probability_max[i]}%`) : null))),
    h('div', { class: 'actions' }, h('button', { class: 'btn', onclick: close }, 'Schließen')),
  ]);
}

// ============================================================
// Rendering
// ============================================================
let pendingRender = false;
function render() {
  const active = document.activeElement;
  if (active && $('#view').contains(active) && /INPUT|TEXTAREA|SELECT/.test(active.tagName) && active.value) {
    pendingRender = true; // nicht beim Tippen dazwischenfunken
    return;
  }
  pendingRender = false;
  const view = $('#view');
  const scroll = view.scrollTop;
  const fn = { tv: renderStreaming, calendar: renderCalendar, tasks: renderTasks, meals: renderMeals, lists: renderLists, camera: renderCamera, photos: renderPhotos, settings: renderSettings }[session.view] || renderCalendar;
  put(view, ...[fn()].flat());
  view.scrollTop = scroll;
}
document.addEventListener('focusout', () => setTimeout(() => pendingRender && render(), 50));

// ------------------------------------------------------------
// Kalender
// ------------------------------------------------------------
function renderCalendar() {
  loadEvents().then((fetched) => fetched && render()).catch(() => {});
  const c = session.cursor;
  const mode = session.calMode;
  let title;
  if (mode === 'month') title = `${MONTHS[c.getMonth()]} ${c.getFullYear()}`;
  else if (mode === 'week') {
    const s = startOfWeek(c); const e = addDays(s, 6);
    title = s.getMonth() === e.getMonth() ? `${s.getDate()}.–${e.getDate()}. ${MONTHS[s.getMonth()]}` : `${s.getDate()}. ${MONTHS[s.getMonth()].slice(0, 3)} – ${e.getDate()}. ${MONTHS[e.getMonth()].slice(0, 3)}`;
  } else title = longDate(c);
  const step = (dir) => {
    if (mode === 'month') session.cursor = new Date(c.getFullYear(), c.getMonth() + dir, 1);
    else session.cursor = addDays(c, (mode === 'week' ? 7 : 1) * dir);
    loadEvents().then(render).catch((e) => toast(e.message));
    render();
  };
  const setMode = (m) => { session.calMode = m; localStorage.setItem('calMode', m); render(); };
  return [
    h('div', { class: 'toolbar' },
      h('h2', {}, title),
      h('button', { class: 'btn icon', onclick: () => step(-1), 'aria-label': 'Zurück' }, '‹'),
      h('button', { class: 'btn', onclick: () => { session.cursor = new Date(); loadEvents().then(render); render(); } }, 'Heute'),
      h('button', { class: 'btn icon', onclick: () => step(1), 'aria-label': 'Weiter' }, '›'),
      h('div', { style: { flex: 1 } }),
      h('div', { class: 'seg' }, [['day', 'Tag'], ['week', 'Woche'], ['month', 'Monat']].map(([m, l]) =>
        h('button', { class: mode === m ? 'on' : '', onclick: () => setMode(m) }, l)))),
    mode === 'week' ? renderWeek() : mode === 'month' ? renderMonth() : renderDay(),
    h('button', { class: 'fab', onclick: () => editEvent(null, ymd(mode === 'week' && ymd(new Date()) >= ymd(startOfWeek(c)) && ymd(new Date()) <= ymd(addDays(startOfWeek(c), 6)) ? new Date() : c)), 'aria-label': 'Termin hinzufügen' }, '+'),
  ];
}

function eventCard(e, key) {
  return h('button', { class: `ev ${e.allDay ? 'allday' : ''}`, '--c': eventColor(e), onclick: (ev) => { ev.stopPropagation(); showEvent(e); } },
    e.allDay ? null : h('span', { class: 'ev-time' }, evTimeLabel(e, key)),
    h('span', { class: 'ev-title' }, e.title),
    whoLine(e) ? h('span', { class: 'ev-who' }, whoLine(e)) : null);
}

const isPhone = () => matchMedia('(max-width: 820px)').matches;

function renderWeek() {
  let start = startOfWeek(session.cursor);
  // Am Handy: aktuelle Woche = die nächsten 7 Tage ab heute (statt leerer vergangener Tage)
  if (isPhone() && ymd(start) <= todayKey() && ymd(addDays(start, 6)) >= todayKey()) start = parseYmd(todayKey());
  const today = todayKey();
  return h('div', { class: 'week' }, Array.from({ length: 7 }, (_, i) => {
    const d = addDays(start, i); const key = ymd(d);
    const w = weatherForDay(key);
    const meal = state.meals[key]?.dinner;
    return h('div', { class: `day-col ${key === today ? 'today' : ''} ${key < today ? 'past' : ''}`, onclick: () => editEvent(null, key) },
      h('div', { class: 'day-head' },
        h('span', { class: 'dname' }, DAY_SHORT[d.getDay()]), h('span', { class: 'dnum' }, d.getDate()),
        w ? h('span', { class: 'dweather' }, `${w.icon} ${w.max}°/${w.min}°`) : null),
      h('div', { class: 'day-body' }, eventsForDay(key).map((e) => eventCard(e, key)),
        meal ? h('div', { class: 'meal-line' }, `🍽️ ${meal}`) : null));
  }));
}

function renderMonth() {
  const c = session.cursor;
  const first = new Date(c.getFullYear(), c.getMonth(), 1);
  const start = startOfWeek(first);
  const today = todayKey();
  const heads = Array.from({ length: 7 }, (_, i) => h('div', { class: 'mhead' }, DAY_SHORT[addDays(start, i).getDay()]));
  const cells = Array.from({ length: 42 }, (_, i) => {
    const d = addDays(start, i); const key = ymd(d);
    const evs = eventsForDay(key);
    return h('button', {
      class: `mcell ${d.getMonth() !== c.getMonth() ? 'other' : ''} ${key === today ? 'today' : ''}`,
      onclick: () => { session.cursor = d; session.calMode = 'day'; localStorage.setItem('calMode', 'day'); render(); },
    }, h('span', { class: 'mnum' }, d.getDate()),
    evs.slice(0, 3).map((e) => h('div', { class: 'mev', '--c': eventColor(e) }, e.allDay ? e.title : `${fmtTime(e.start)} ${e.title}`)),
    evs.length > 3 ? h('div', { class: 'mmore' }, `+${evs.length - 3} weitere`) : null);
  });
  return h('div', { class: 'month' }, heads, cells);
}

function renderDay() {
  const key = ymd(session.cursor);
  const evs = eventsForDay(key);
  const w = weatherForDay(key);
  const meals = state.meals[key] || {};
  const tasks = state.tasks.filter((t) => taskOnDay(t, key));
  return h('div', { class: 'agenda' },
    h('div', { class: 'agenda-list' },
      evs.length ? evs.map((e) => h('button', { class: 'card agenda-item', '--c': eventColor(e), onclick: () => showEvent(e) },
        h('div', { class: 'a-time' }, e.allDay ? 'Ganztags' : fmtTime(e.start), !e.allDay && e.end ? h('small', {}, `bis ${fmtTime(e.end)}`) : null),
        h('div', { class: 'a-bar' }),
        h('div', {}, h('div', { class: 'a-title' }, e.title),
          h('div', { class: 'a-sub' }, [whoLine(e), e.location, e.calendarName].filter(Boolean).join(' · ')))))
        : h('div', { class: 'card empty' }, 'Keine Termine an diesem Tag 🎉')),
    h('div', { style: { display: 'flex', flexDirection: 'column', gap: '14px' } },
      w ? h('div', { class: 'card side-card' }, h('h3', {}, 'Wetter'),
        h('div', { style: { fontSize: '40px' } }, w.icon, ' ', h('b', {}, `${w.max}°`), h('span', { class: 'muted', style: { fontSize: '22px' } }, ` / ${w.min}°`)),
        w.rain ? h('div', { class: 'muted' }, `Regenwahrscheinlichkeit ${w.rain}%`) : null) : null,
      h('div', { class: 'card side-card' }, h('h3', {}, '🍽️ Essen'),
        ['breakfast', 'lunch', 'dinner'].some((k) => meals[k])
          ? ['breakfast', 'lunch', 'dinner'].filter((k) => meals[k]).map((k) => h('div', {}, h('span', { class: 'muted' }, `${MEAL_LABEL[k]}: `), meals[k]))
          : h('div', { class: 'muted' }, 'Noch nichts geplant')),
      h('div', { class: 'card side-card' }, h('h3', {}, '✅ Aufgaben'),
        tasks.length ? tasks.map((t) => h('div', {}, isTaskDone(t, key) ? '✔️ ' : '◻️ ', t.title, h('span', { class: 'muted' }, memberById(t.memberId) ? ` · ${memberById(t.memberId).emoji}` : '')))
          : h('div', { class: 'muted' }, 'Keine Aufgaben'))));
}

function showEvent(e) {
  if (e.source === 'local') return editEvent(e);
  openModal(e.title, (close) => [
    h('p', {}, h('b', {}, e.allDay ? (e.start === e.end ? longDate(parseYmd(e.start)) : `${longDate(parseYmd(e.start))} – ${longDate(parseYmd(e.end))}`)
      : `${longDate(new Date(e.start))}, ${fmtTime(e.start)}–${fmtTime(e.end)}`)),
    e.location ? h('p', {}, '📍 ', e.location) : null,
    h('p', { class: 'muted' }, `Kalender: ${e.calendarName}`, whoLine(e) ? ` · ${whoLine(e)}` : ''),
    h('p', { class: 'muted', style: { fontSize: '14px' } }, 'Dieser Termin kommt aus einem verknüpften Kalender und wird dort bearbeitet (iPhone/Google/Outlook).'),
    h('div', { class: 'actions' }, h('button', { class: 'btn', onclick: close }, 'Schließen')),
  ]);
}

function editEvent(existing, dayKey) {
  const e = existing || { title: '', allDay: false, start: `${dayKey}T${pad(Math.min(new Date().getHours() + 1, 20))}:00`, memberIds: [] };
  const startD = e.allDay ? null : new Date(e.start);
  const endD = e.allDay ? null : new Date(e.end || +new Date(e.start) + 3600000);
  const f = {
    title: h('input', { value: e.title, placeholder: 'Was steht an?', required: true }),
    date: h('input', { type: 'date', value: e.allDay ? e.start : ymd(startD) }),
    endDate: h('input', { type: 'date', value: e.allDay ? e.end || e.start : ymd(endD) }),
    start: h('input', { type: 'time', value: startD ? fmtTime(startD) : '09:00' }),
    end: h('input', { type: 'time', value: endD ? fmtTime(endD) : '10:00' }),
    allDay: h('input', { type: 'checkbox', checked: e.allDay }),
    location: h('input', { value: e.location || '', placeholder: 'Ort (optional)' }),
    notes: h('textarea', { rows: 2, placeholder: 'Notiz (optional)' }, e.notes || ''),
  };
  const who = new Set(e.memberIds || []);
  const timeRow = h('div', { class: 'two' }, h('label', {}, h('span', {}, 'Von'), f.start), h('label', {}, h('span', {}, 'Bis'), f.end));
  const syncAllDay = () => { timeRow.hidden = f.allDay.checked; };
  f.allDay.addEventListener('change', syncAllDay);
  syncAllDay();
  f.date.addEventListener('change', () => { if (f.endDate.value < f.date.value) f.endDate.value = f.date.value; });
  openModal(existing ? 'Termin bearbeiten' : 'Neuer Termin', (close) => {
    const chips = h('div', { class: 'chips' });
    const drawChips = () => put(chips, ...state.members.map((m) => h('button', {
      type: 'button', class: `chip ${who.has(m.id) ? 'on' : ''}`, '--c': m.color,
      onclick: () => { who.has(m.id) ? who.delete(m.id) : who.add(m.id); drawChips(); },
    }, m.emoji, ' ', m.name)));
    drawChips();
    const submit = () => safe(async () => {
      if (!f.title.value.trim()) return f.title.focus();
      const body = { title: f.title.value.trim(), allDay: f.allDay.checked, memberIds: [...who], location: f.location.value.trim(), notes: f.notes.value.trim() };
      if (body.allDay) { body.start = f.date.value; body.end = f.endDate.value >= f.date.value ? f.endDate.value : f.date.value; }
      else {
        const s = new Date(`${f.date.value}T${f.start.value || '09:00'}`);
        let en = new Date(`${f.endDate.value || f.date.value}T${f.end.value || f.start.value}`);
        if (en <= s) en = new Date(+s + 3600000);
        body.start = s.toISOString(); body.end = en.toISOString();
      }
      if (existing) await api('PUT', `/api/events/${existing.id}`, body); else await api('POST', '/api/events', body);
      close();
      await loadEvents(true); render();
    });
    return [
      h('form', { class: 'form-grid', onsubmit: (ev) => { ev.preventDefault(); submit(); } },
        h('label', {}, h('span', {}, 'Titel'), f.title),
        h('div', { class: 'two' }, h('label', {}, h('span', {}, 'Datum'), f.date), h('label', {}, h('span', {}, 'Bis Datum'), f.endDate)),
        h('label', { class: 'chip', style: { width: 'fit-content' } }, f.allDay, 'Ganztägig'),
        timeRow,
        h('label', {}, h('span', {}, 'Wer?'), chips),
        f.location, f.notes),
      h('div', { class: 'actions' },
        existing ? h('button', { class: 'btn danger left', onclick: () => safe(async () => { if (await confirmBox('Termin löschen?')) { await api('DELETE', `/api/events/${existing.id}`); close(); await loadEvents(true); render(); } }) }, '🗑️ Löschen') : null,
        h('button', { class: 'btn', onclick: close }, 'Abbrechen'),
        h('button', { class: 'btn primary', onclick: submit }, 'Speichern')),
    ];
  });
  if (!existing) setTimeout(() => f.title.focus(), 50);
}

// ------------------------------------------------------------
// Aufgaben & Routinen
// ------------------------------------------------------------
const ROUTINES = [['morning', '🌅 Morgens'], ['day', '☀️ Tagsüber'], ['evening', '🌙 Abends']];

function isTaskDone(t, key) {
  const type = t.recurrence?.type || 'none';
  if (type === 'none') return Object.keys(t.doneDates || {}).length > 0;
  return !!t.doneDates?.[key];
}
function taskOnDay(t, key) {
  const type = t.recurrence?.type || 'none';
  if (type === 'daily') return true;
  if (type === 'weekly') return (t.recurrence.days || []).includes(parseYmd(key).getDay());
  const doneOn = Object.keys(t.doneDates || {})[0];
  const today = todayKey();
  if (t.due) {
    if (t.due === key) return true;
    // überfällige, offene Aufgaben wandern auf heute
    return key === today && t.due < today && !doneOn;
  }
  if (doneOn) return doneOn === key;
  return key === today;
}
function starsThisWeek(memberId) {
  const from = ymd(startOfWeek(new Date()));
  let n = 0;
  for (const t of state.tasks) {
    if (t.memberId !== memberId) continue;
    for (const d of Object.keys(t.doneDates || {})) if (d >= from) n += Number(t.points || 0);
  }
  return n;
}

function renderTasks() {
  const key = ymd(session.taskDay);
  const isToday = key === todayKey();
  const cols = [...state.members.map((m) => ({ m, id: m.id })), { m: { name: 'Alle', emoji: '🏠', color: '#6c757d' }, id: null }]
    .filter((c) => !session.filter.size || c.id === null || session.filter.has(c.id));
  return [
    h('div', { class: 'toolbar' },
      h('h2', {}, isToday ? 'Heute' : longDate(session.taskDay)),
      h('button', { class: 'btn icon', onclick: () => { session.taskDay = addDays(session.taskDay, -1); render(); } }, '‹'),
      h('button', { class: 'btn', onclick: () => { session.taskDay = new Date(); render(); } }, 'Heute'),
      h('button', { class: 'btn icon', onclick: () => { session.taskDay = addDays(session.taskDay, 1); render(); } }, '›')),
    h('div', { class: 'task-board' }, cols.map(({ m, id }) => {
      const tasks = state.tasks.filter((t) => (t.memberId || null) === id && taskOnDay(t, key));
      if (id === null && !tasks.length) return null;
      const done = tasks.filter((t) => isTaskDone(t, key)).length;
      return h('div', { class: 'card task-col', '--c': m.color },
        h('div', { class: 'task-col-head' }, h('div', { class: 'avatar', '--c': m.color }, m.emoji), h('div', { class: 'name' }, m.name),
          id ? h('div', { class: 'stars', title: 'Sterne diese Woche' }, `⭐ ${starsThisWeek(id)}`) : null),
        tasks.length ? h('div', { class: 'progress' }, h('i', { style: { width: `${(done / tasks.length) * 100}%` } })) : null,
        tasks.length ? ROUTINES.map(([r, label]) => {
          const list = tasks.filter((t) => (t.routine || 'day') === r);
          if (!list.length) return null;
          return [h('div', { class: 'routine-label' }, label), list.map((t) => taskRow(t, key, m.color))];
        }) : h('div', { class: 'empty' }, isToday ? 'Alles erledigt – oder noch nichts geplant 🙌' : 'Keine Aufgaben'),
        h('button', { class: 'btn ghost', style: { width: '100%', justifyContent: 'center' }, onclick: () => editTask(null, id) }, '+ Aufgabe'));
    })),
  ];
}

function taskRow(t, key, color) {
  const done = isTaskDone(t, key);
  const overdue = !done && t.due && t.due < key && (t.recurrence?.type || 'none') === 'none';
  const meta = [t.points ? `⭐${t.points}` : '', overdue ? 'überfällig' : '', t.recurrence?.type === 'daily' ? '🔁' : t.recurrence?.type === 'weekly' ? '🔁' : ''].filter(Boolean).join(' ');
  return h('div', { class: `task ${done ? 'done' : ''} ${overdue ? 'overdue' : ''}`, '--c': color, role: 'button',
    onclick: (ev) => safe(async () => {
      const row = ev.currentTarget;
      const date = (t.recurrence?.type || 'none') === 'none' ? (Object.keys(t.doneDates || {})[0] || key) : key;
      const updated = await api('POST', `/api/tasks/${t.id}/toggle`, { date });
      Object.assign(t, updated);
      if (!done) { row.classList.add('just-done'); if (t.points) celebrate(); }
      setTimeout(render, 180);
    }) },
  h('span', { class: 'check' }, done ? '✓' : ''),
  h('span', { class: 't-title' }, t.emoji ? `${t.emoji} ` : '', t.title),
  h('span', { class: 't-meta' }, meta),
  h('button', { class: 't-edit', 'aria-label': 'Bearbeiten', onclick: (ev) => { ev.stopPropagation(); editTask(t); } }, '✏️'));
}

function celebrate() {
  const n = 18;
  for (let i = 0; i < n; i++) {
    const s = h('div', { style: { position: 'fixed', left: `${50 + (Math.random() - 0.5) * 30}%`, top: '55%', fontSize: '28px', zIndex: 99, pointerEvents: 'none', transition: 'transform 1.2s ease-out, opacity 1.2s' } }, ['⭐', '✨', '🎉'][i % 3]);
    document.body.append(s);
    requestAnimationFrame(() => {
      s.style.transform = `translate(${(Math.random() - 0.5) * 600}px, ${-200 - Math.random() * 300}px) rotate(${Math.random() * 360}deg)`;
      s.style.opacity = '0';
    });
    setTimeout(() => s.remove(), 1300);
  }
}

function editTask(existing, memberId = null) {
  const t = existing || { title: '', memberId, routine: 'day', recurrence: { type: 'none', days: [] }, points: 1, due: todayKey() };
  const f = {
    title: h('input', { value: t.title, placeholder: 'z. B. Zähne putzen, Müll rausbringen' }),
    due: h('input', { type: 'date', value: t.due || '' }),
    points: h('input', { type: 'number', min: 0, max: 20, value: t.points ?? 1 }),
  };
  let member = t.memberId || null;
  let routine = t.routine || 'day';
  let rtype = t.recurrence?.type || 'none';
  const days = new Set(t.recurrence?.days || []);
  openModal(existing ? 'Aufgabe bearbeiten' : 'Neue Aufgabe', (close) => {
    const body = h('div', { class: 'form-grid' });
    const draw = () => put(body, 
      h('label', {}, h('span', {}, 'Aufgabe'), f.title),
      h('label', {}, h('span', {}, 'Für wen?'), h('div', { class: 'chips' },
        [...state.members, { id: null, name: 'Alle', emoji: '🏠', color: '#6c757d' }].map((m) =>
          h('button', { type: 'button', class: `chip ${member === m.id ? 'on' : ''}`, '--c': m.color, onclick: () => { member = m.id; draw(); } }, m.emoji, ' ', m.name)))),
      h('label', {}, h('span', {}, 'Tageszeit'), h('div', { class: 'chips' }, ROUTINES.map(([r, l]) =>
        h('button', { type: 'button', class: `chip ${routine === r ? 'on' : ''}`, onclick: () => { routine = r; draw(); } }, l)))),
      h('label', {}, h('span', {}, 'Wiederholen'), h('div', { class: 'chips' }, [['none', 'Einmalig'], ['daily', 'Täglich'], ['weekly', 'An Wochentagen']].map(([r, l]) =>
        h('button', { type: 'button', class: `chip ${rtype === r ? 'on' : ''}`, onclick: () => { rtype = r; draw(); } }, l)))),
      rtype === 'weekly' ? h('div', { class: 'chips' }, [1, 2, 3, 4, 5, 6, 0].map((d) =>
        h('button', { type: 'button', class: `chip ${days.has(d) ? 'on' : ''}`, onclick: () => { days.has(d) ? days.delete(d) : days.add(d); draw(); } }, DAY_SHORT[d]))) : null,
      rtype === 'none' ? h('label', {}, h('span', {}, 'Fällig am'), f.due) : null,
      h('label', {}, h('span', {}, 'Sterne als Belohnung'), f.points),
    );
    draw();
    const submit = () => safe(async () => {
      if (!f.title.value.trim()) return f.title.focus();
      const data = {
        title: f.title.value.trim(), memberId: member, routine, points: Number(f.points.value) || 0,
        recurrence: { type: rtype, days: [...days] }, due: rtype === 'none' ? f.due.value || null : null,
      };
      if (existing) await api('PUT', `/api/tasks/${existing.id}`, data); else await api('POST', '/api/tasks', data);
      close();
    });
    return [
      h('form', { onsubmit: (e) => { e.preventDefault(); submit(); } }, body),
      h('div', { class: 'actions' },
        existing ? h('button', { class: 'btn danger left', onclick: () => safe(async () => { if (await confirmBox('Aufgabe löschen?')) { await api('DELETE', `/api/tasks/${existing.id}`); close(); } }) }, '🗑️ Löschen') : null,
        h('button', { class: 'btn', onclick: close }, 'Abbrechen'),
        h('button', { class: 'btn primary', onclick: submit }, 'Speichern')),
    ];
  });
  if (!existing) setTimeout(() => f.title.focus(), 50);
}

// ------------------------------------------------------------
// Essensplan
// ------------------------------------------------------------
const MEAL_LABEL = { breakfast: 'Frühstück', lunch: 'Mittag', dinner: 'Abendessen' };

function renderMeals() {
  const start = session.mealWeek;
  const today = todayKey();
  const end = addDays(start, 6);
  return [
    h('div', { class: 'toolbar' },
      h('h2', {}, `Essensplan ${start.getDate()}.${start.getMonth() + 1}. – ${end.getDate()}.${end.getMonth() + 1}.`),
      h('button', { class: 'btn icon', onclick: () => { session.mealWeek = addDays(start, -7); render(); } }, '‹'),
      h('button', { class: 'btn', onclick: () => { session.mealWeek = startOfWeekSafe(new Date()); render(); } }, 'Diese Woche'),
      h('button', { class: 'btn icon', onclick: () => { session.mealWeek = addDays(start, 7); render(); } }, '›')),
    h('div', { class: 'meals' },
      h('div', { class: 'mh' }), Object.values(MEAL_LABEL).map((l) => h('div', { class: 'mh' }, l)),
      Array.from({ length: 7 }, (_, i) => {
        const d = addDays(start, i); const key = ymd(d); const m = state.meals[key] || {};
        return [
          h('div', { class: `card md ${key === today ? 'today' : ''}` }, h('b', {}, DAY_LONG[d.getDay()]), h('span', { class: 'muted' }, `${d.getDate()}. ${MONTHS[d.getMonth()]}`)),
          Object.keys(MEAL_LABEL).map((slot) => h('button', {
            class: `card meal-cell ${m[slot] ? '' : 'empty-cell'}`, 'data-label': MEAL_LABEL[slot], onclick: () => editMeal(key, slot),
          }, m[slot] || '+')),
        ];
      })),
  ];
}

function editMeal(key, slot) {
  const current = state.meals[key]?.[slot] || '';
  const input = h('input', { value: current, placeholder: 'z. B. Spaghetti Bolognese' });
  const recent = [...new Set(Object.values(state.meals).flatMap((m) => Object.values(m)))].filter(Boolean).slice(-24).reverse();
  openModal(`${MEAL_LABEL[slot]} – ${longDate(parseYmd(key))}`, (close) => {
    const save = (val) => safe(async () => {
      await api('PUT', `/api/meals/${key}`, { [slot]: val });
      close();
    });
    return [
      h('form', { onsubmit: (e) => { e.preventDefault(); save(input.value.trim()); } }, input),
      recent.length ? [h('p', { class: 'muted', style: { margin: '14px 0 8px', fontSize: '14px' } }, 'Zuletzt gegessen:'),
        h('div', { class: 'chips' }, recent.map((r) => h('button', { class: 'chip', onclick: () => save(r) }, r)))] : null,
      h('div', { class: 'actions' },
        current ? h('button', { class: 'btn danger left', onclick: () => save('') }, 'Leeren') : null,
        h('button', { class: 'btn', onclick: close }, 'Abbrechen'),
        h('button', { class: 'btn primary', onclick: () => save(input.value.trim()) }, 'Speichern')),
    ];
  });
  setTimeout(() => input.focus(), 50);
}

// ------------------------------------------------------------
// Listen
// ------------------------------------------------------------
function renderLists() {
  if (!state.lists.find((l) => l.id === session.listId)) session.listId = state.lists[0]?.id || null;
  const list = state.lists.find((l) => l.id === session.listId);
  const input = h('input', { placeholder: list ? `Zu „${list.name}“ hinzufügen …` : '', enterkeyhint: 'done' });
  const add = () => safe(async () => {
    const text = input.value.trim();
    if (!text || !list) return;
    input.value = '';
    const item = await api('POST', `/api/lists/${list.id}/items`, { text });
    list.items.unshift(item);
    render();
    setTimeout(() => $('#view .add-row input')?.focus(), 30);
  });
  const open = list ? list.items.filter((i) => !i.done) : [];
  const done = list ? list.items.filter((i) => i.done) : [];
  return [
    h('div', { class: 'toolbar' }, h('h2', {}, 'Listen')),
    h('div', { class: 'lists' },
      h('div', { class: 'list-tabs' },
        state.lists.map((l) => h('button', { class: `card list-tab ${l.id === session.listId ? 'on' : ''}`, onclick: () => { session.listId = l.id; render(); } },
          h('span', {}, l.icon || '📋'), l.name, h('span', { class: 'count' }, l.items.filter((i) => !i.done).length || ''))),
        h('button', { class: 'btn ghost', onclick: () => editList(null) }, '+ Neue Liste')),
      list ? h('div', { class: 'card list-panel' },
        h('form', { class: 'add-row', onsubmit: (e) => { e.preventDefault(); add(); } }, input, h('button', { class: 'btn primary', type: 'submit' }, 'Hinzufügen')),
        open.length || done.length ? null : h('div', { class: 'empty' }, 'Die Liste ist leer.'),
        open.map((i) => itemRow(list, i)),
        done.length ? [h('div', { class: 'routine-label' }, `Erledigt (${done.length})`), done.map((i) => itemRow(list, i))] : null,
        h('div', { class: 'actions', style: { display: 'flex', gap: '10px', marginTop: '16px' } },
          done.length ? h('button', { class: 'btn', onclick: () => safe(async () => { await api('POST', `/api/lists/${list.id}/clear-done`); list.items = open; render(); }) }, '🧹 Erledigte entfernen') : null,
          h('div', { style: { flex: 1 } }),
          h('button', { class: 'btn ghost', onclick: () => editList(list) }, '✏️ Liste bearbeiten')))
        : h('div', { class: 'card empty' }, 'Lege eine Liste an.')),
  ];
}

function itemRow(list, i) {
  return h('div', { class: `item ${i.done ? 'done' : ''}` },
    h('button', { class: 'item-main', onclick: () => safe(async () => { i.done = !i.done; render(); await api('PUT', `/api/lists/${list.id}/items/${i.id}`, { done: i.done }); }) },
      h('span', { class: 'box' }, i.done ? '✓' : ''), h('span', { class: 'item-text' }, i.text)),
    h('button', { class: 'del', 'aria-label': 'Löschen', onclick: () => safe(async () => { list.items = list.items.filter((x) => x !== i); render(); await api('DELETE', `/api/lists/${list.id}/items/${i.id}`); }) }, '✕'));
}

function editList(existing) {
  const name = h('input', { value: existing?.name || '', placeholder: 'Name der Liste' });
  let icon = existing?.icon || '📋';
  const icons = ['🛒', '📌', '🎁', '🧳', '🏠', '💊', '🎒', '📋', '🍰', '🌱', '🔧', '🎄'];
  openModal(existing ? 'Liste bearbeiten' : 'Neue Liste', (close) => {
    const chips = h('div', { class: 'chips' });
    const draw = () => put(chips, ...icons.map((ic) => h('button', { type: 'button', class: `chip ${icon === ic ? 'on' : ''}`, onclick: () => { icon = ic; draw(); } }, ic)));
    draw();
    const submit = () => safe(async () => {
      if (!name.value.trim()) return name.focus();
      if (existing) await api('PUT', `/api/lists/${existing.id}`, { name: name.value.trim(), icon });
      else { const l = await api('POST', '/api/lists', { name: name.value.trim(), icon }); session.listId = l.id; }
      close();
    });
    return [
      h('form', { class: 'form-grid', onsubmit: (e) => { e.preventDefault(); submit(); } }, name, chips),
      h('div', { class: 'actions' },
        existing ? h('button', { class: 'btn danger left', onclick: () => safe(async () => { if (await confirmBox(`Liste „${existing.name}“ löschen?`)) { await api('DELETE', `/api/lists/${existing.id}`); close(); } }) }, '🗑️ Löschen') : null,
        h('button', { class: 'btn', onclick: close }, 'Abbrechen'),
        h('button', { class: 'btn primary', onclick: submit }, 'Speichern')),
    ];
  });
}

// ------------------------------------------------------------
// Kamera / Ring
// ------------------------------------------------------------
let camTimer = null;
function renderCamera() {
  clearInterval(camTimer);
  const r = state.ring;
  const refresh = () => document.querySelectorAll('#view .cam img[data-cam]').forEach((img) => { img.src = `/api/ring/${img.dataset.cam}/snapshot?t=${Date.now()}`; });
  camTimer = setInterval(() => (session.view === 'camera' ? refresh() : clearInterval(camTimer)), 20000);
  return [
    h('div', { class: 'toolbar' }, h('h2', {}, 'Tür & Kameras'),
      r.status === 'error' ? h('span', { class: 'muted' }, `⚠️ ${r.error}`) : null,
      r.status === 'demo' ? h('span', { class: 'muted' }, 'Demo-Modus') : null),
    h('div', { class: 'cams' }, r.cameras.map((c) => {
      const shot = h('div', { class: 'shot' }, h('img', { 'data-cam': c.id, src: `/api/ring/${c.id}/snapshot?t=${Date.now()}`, alt: c.name, onerror: (e) => { e.target.style.opacity = 0.2; } }));
      return h('div', { class: 'card cam' }, shot,
        h('div', { class: 'cam-bar' },
          h('span', { class: 'name' }, c.doorbell ? '🔔 ' : '📷 ', c.name),
          c.battery != null ? h('span', { class: 'badge' }, `🔋 ${c.battery}%`) : null,
          h('div', { style: { flex: 1 } }),
          c.hasLight ? h('button', { class: 'btn', onclick: () => safe(async () => { c._light = !c._light; await api('POST', `/api/ring/${c.id}/light`, { on: c._light }); toast(c._light ? '💡 Licht an' : 'Licht aus'); }) }, '💡') : null,
          h('button', { class: 'btn primary', onclick: () => startLiveIn(shot, c) }, '▶ Live')));
    })),
    h('div', { class: 'card history' }, h('h3', { style: { margin: '0 0 8px' } }, 'Letzte Ereignisse'),
      r.history.length ? r.history.map((e) => h('div', { class: 'h-item' },
        h('span', {}, e.kind === 'ding' ? '🔔' : '🚶'),
        h('span', {}, h('b', {}, e.kind === 'ding' ? 'Klingel' : 'Bewegung'), ` · ${e.camera}`),
        h('span', { class: 'muted', style: { marginLeft: 'auto' } }, `${fmtTime(e.at)} · ${new Date(e.at).toLocaleDateString('de-DE')}`)))
        : h('div', { class: 'muted' }, 'Seit dem Start noch nichts passiert.')),
  ];
}

function attachHls(video, url) {
  if (video.canPlayType('application/vnd.apple.mpegurl')) { video.src = url; return null; }
  if (window.Hls?.isSupported()) {
    const hls = new window.Hls({ liveSyncDurationCount: 2, lowLatencyMode: true, manifestLoadingMaxRetry: 20, manifestLoadingRetryDelay: 700 });
    hls.loadSource(url); hls.attachMedia(video);
    return hls;
  }
  toast('Dieser Browser kann das Livebild nicht abspielen');
  return null;
}

async function waitForPlaylist(url, tries = 30) {
  for (let i = 0; i < tries; i++) {
    const r = await fetch(url, { cache: 'no-store' }).catch(() => null);
    if (r?.ok && (await r.text()).includes('.ts')) return true;
    await new Promise((res) => setTimeout(res, 700));
  }
  return false;
}

async function startLive(cameraId, container) {
  const loading = h('div', { style: { color: '#fff', display: 'grid', placeItems: 'center', height: '100%', fontSize: '20px' } }, 'Livebild wird verbunden …');
  put(container, loading);
  const { url } = await api('POST', `/api/ring/${cameraId}/live`);
  if (!(await waitForPlaylist(url))) throw new Error('Livebild startet nicht');
  const video = h('video', { autoplay: true, muted: true, playsinline: true, controls: !KIOSK });
  put(container, video);
  const hls = attachHls(video, url);
  video.play().catch(() => {});
  return () => { hls?.destroy(); video.remove(); api('DELETE', `/api/ring/${cameraId}/live`).catch(() => {}); };
}

function startLiveIn(shot, c) {
  safe(async () => {
    const stop = await startLive(c.id, shot).catch((e) => { render(); throw e; });
    const leave = () => { stop(); window.removeEventListener('viewchange', leave); };
    window.addEventListener('viewchange', leave);
  });
}

// Ring-Overlay beim Klingeln
let ringStop = null;
let ringCloseTimer = null;
function showRingOverlay(evt) {
  const ov = $('#ring-overlay');
  ringStop?.(); ringStop = null;
  clearTimeout(ringCloseTimer);
  const media = h('div', { class: 'ring-media' }, h('img', { src: `/api/ring/${evt.cameraId}/snapshot?t=${Date.now()}`, alt: '' }));
  const close = () => { ov.hidden = true; ringStop?.(); ringStop = null; clearTimeout(ringCloseTimer); };
  const canLive = state.ring.status === 'ok';
  put(ov, 
    h('div', { class: 'bell' }, '🔔'),
    h('h2', {}, `Es klingelt – ${evt.camera}`),
    media,
    h('div', { class: 'actions' },
      canLive ? h('button', { class: 'btn primary', onclick: () => safe(async () => { ringStop = await startLive(evt.cameraId, media); clearTimeout(ringCloseTimer); ringCloseTimer = setTimeout(close, 3 * 60 * 1000); }) }, '▶ Livebild') : null,
      h('button', { class: 'btn', onclick: close }, 'Schließen')),
    h('div', { class: 'muted', style: { color: '#bbb' } }, 'Sprechen & Öffnen weiterhin über die Ring-App auf dem Handy.'),
  );
  ov.hidden = false;
  hideScreensaver();
  // Schnappschuss nach ein paar Sekunden aktualisieren (Ring braucht kurz für ein frisches Bild)
  setTimeout(() => { const img = media.querySelector('img'); if (img) img.src = `/api/ring/${evt.cameraId}/snapshot?t=${Date.now()}`; }, 6000);
  ringCloseTimer = setTimeout(close, 90 * 1000);
}

function chime() {
  try {
    const ctx = new (window.AudioContext || window.webkitAudioContext)();
    [[659.25, 0], [523.25, 0.45], [659.25, 1.2], [523.25, 1.65]].forEach(([f, t]) => {
      const o = ctx.createOscillator(); const g = ctx.createGain();
      o.type = 'sine'; o.frequency.value = f;
      g.gain.setValueAtTime(0.0001, ctx.currentTime + t);
      g.gain.exponentialRampToValueAtTime(0.5, ctx.currentTime + t + 0.02);
      g.gain.exponentialRampToValueAtTime(0.0001, ctx.currentTime + t + 1.1);
      o.connect(g).connect(ctx.destination); o.start(ctx.currentTime + t); o.stop(ctx.currentTime + t + 1.2);
    });
    setTimeout(() => ctx.close(), 3500);
  } catch {}
}

function onRingEvent(evt) {
  state.ring.history.unshift(evt);
  if (session.view === 'camera') render();
  if (evt.kind === 'ding') {
    if (KIOSK) {
      if (state.config.ring?.chime !== false) chime();
      showRingOverlay(evt);
    } else {
      toast(h('span', {}, `🔔 Es klingelt an der ${evt.camera}`), 8000);
    }
  } else if (state.config.ring?.showMotion !== false) {
    toast([h('img', { src: `/api/ring/${evt.cameraId}/snapshot?t=${Date.now()}`, alt: '' }), `🚶 Bewegung: ${evt.camera}`], 6000);
  }
}

// ------------------------------------------------------------
// Streaming (YouTube, Netflix, Prime Video, Twitch …)
// ------------------------------------------------------------
function streamingHref(s) {
  // Android: direkt die installierte App öffnen, sonst Webseite
  if (IS_ANDROID && s.android) {
    const u = new URL(s.url);
    return `intent://${u.host}${u.pathname}${u.search}#Intent;scheme=https;package=${s.android};S.browser_fallback_url=${encodeURIComponent(s.url)};end`;
  }
  return s.url;
}

function openStreaming(s) {
  if (IS_ANDROID || IS_IOS) {
    location.href = streamingHref(s); // öffnet die App (zurück mit der Zurück-Geste)
  } else if (KIOSK) {
    // Wanddisplay (Pi/PC): im selben Fenster öffnen – die Kiosk-Erweiterung blendet
    // einen 🏠-Knopf ein und springt beim Klingeln automatisch zurück
    location.href = s.url;
  } else {
    window.open(s.url, '_blank', 'noopener');
  }
}

function renderStreaming() {
  const list = (state.config.streaming || []).filter((s) => s.enabled);
  const extMissing = USE_OSK && document.documentElement.dataset.kioskExt !== '1';
  return [
    h('div', { class: 'toolbar' }, h('h2', {}, 'Streaming')),
    extMissing ? h('div', { class: 'card', style: { padding: '14px 18px', marginBottom: '16px' } },
      '⚠️ Die Kiosk-Erweiterung ist nicht aktiv. Ohne sie fehlt in Netflix & Co. der 🏠-Knopf zurück zum Kalender. Siehe README → Streaming.') : null,
    h('div', { class: 'stream-grid' }, list.map((s) => h('button', { class: 'stream-tile', '--c': s.color, onclick: () => openStreaming(s) },
      h('span', { class: 'st-name' }, s.name),
      h('span', { class: 'st-host' }, new URL(s.url).host.replace(/^www\./, ''))))),
    h('p', { class: 'muted', style: { marginTop: '18px', fontSize: '14px' } },
      IS_ANDROID ? 'Die Kacheln öffnen die installierten Apps. Zurück zum Kalender: Zurück-Geste bzw. Zurück-Taste.'
        : KIOSK ? 'Zurück zum Kalender über den 🏠-Knopf oben links. Klingelt es, springt das Display automatisch zurück und zeigt die Kamera.'
          : 'Öffnet den Dienst in einem neuen Tab.'),
  ];
}

// ------------------------------------------------------------
// Fotos
// ------------------------------------------------------------
function uploadPhotos(files) {
  return safe(async () => {
    let n = 0;
    for (const file of files) {
      const blob = await shrinkImage(file);
      await api('POST', '/api/photos', blob, { 'x-filename': file.name.replace(/\.(heic|heif)$/i, '.jpg') });
      n++;
    }
    toast(`📸 ${n} Foto(s) hochgeladen`);
    await loadPhotos(); render();
  });
}

// Fotos vor dem Hochladen verkleinern (spart Platz auf dem Pi, wandelt iPhone-HEIC via Browser in JPEG)
async function shrinkImage(file, max = 2560) {
  try {
    const bmp = await createImageBitmap(file);
    const scale = Math.min(1, max / Math.max(bmp.width, bmp.height));
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(bmp.width * scale); canvas.height = Math.round(bmp.height * scale);
    canvas.getContext('2d').drawImage(bmp, 0, 0, canvas.width, canvas.height);
    return await new Promise((res) => canvas.toBlob(res, 'image/jpeg', 0.86));
  } catch {
    return file;
  }
}

function renderPhotos() {
  const picker = h('input', { type: 'file', accept: 'image/*', multiple: true, hidden: true, onchange: (e) => uploadPhotos([...e.target.files]) });
  return [
    h('div', { class: 'toolbar' }, h('h2', {}, 'Fotos'),
      h('button', { class: 'btn primary', onclick: () => picker.click() }, '📤 Fotos hochladen'),
      h('button', { class: 'btn', onclick: () => showScreensaver(true) }, '▶ Diashow'), picker),
    h('p', { class: 'muted' }, 'Die Fotos laufen als Diashow, wenn das Display eine Weile nicht benutzt wird. Hochladen geht am bequemsten vom Handy.'),
    state.photos.length
      ? h('div', { class: 'photo-grid' }, state.photos.map((src) => h('div', { class: 'ph' }, h('img', { src, loading: 'lazy', alt: '' }),
        h('button', { 'aria-label': 'Löschen', onclick: () => safe(async () => { if (await confirmBox('Foto löschen?')) { await api('DELETE', `/api/photos/${decodeURIComponent(src.split('/').pop())}`); await loadPhotos(); render(); } }) }, '✕'))))
      : h('div', { class: 'card empty' }, 'Noch keine Fotos. Lade ein paar Lieblingsbilder hoch! 📷'),
  ];
}

// ------------------------------------------------------------
// Einstellungen
// ------------------------------------------------------------
function renderSettings() {
  if (state.config.hasPin && !session.settingsUnlocked) {
    const pin = h('input', { type: 'password', inputmode: 'numeric', placeholder: 'PIN', class: 'field', style: { maxWidth: '240px' } });
    const check = () => safe(async () => {
      const r = await api('POST', '/api/pin/check', { pin: pin.value });
      if (!r.ok) return toast('PIN falsch');
      session.pin = pin.value; sessionStorage.setItem('pin', pin.value); session.settingsUnlocked = true; render();
    });
    setTimeout(() => pin.focus(), 50);
    return h('div', { class: 'card', style: { padding: '30px', maxWidth: '460px' } }, h('h2', { style: { marginTop: 0 } }, '🔒 Einstellungen gesperrt'),
      h('form', { class: 'add-row', onsubmit: (e) => { e.preventDefault(); check(); } }, pin, h('button', { class: 'btn primary' }, 'Entsperren')));
  }
  const cfg = state.config;
  const saveCfg = (patch) => safe(async () => { state.config = await api('PUT', '/api/config', patch); render(); });
  return [
    h('div', { class: 'toolbar' }, h('h2', {}, 'Einstellungen')),
    h('div', { class: 'settings' },
      settingsFamily(cfg, saveCfg),
      settingsCalendars(cfg, saveCfg),
      settingsRing(),
      settingsDisplay(cfg, saveCfg),
      settingsStreaming(cfg, saveCfg),
      settingsPhones()),
  ];
}

function settingsFamily(cfg, saveCfg) {
  const name = h('input', { class: 'field', value: cfg.familyName });
  return h('section', { class: 'card' },
    h('h3', {}, '👨‍👩‍👧‍👦 Familie'),
    h('p', { class: 'help' }, 'Jede Person bekommt eine Farbe und ein Symbol – so siehst du im Kalender und bei den Aufgaben sofort, wer dran ist.'),
    h('div', { class: 'row' }, h('div', { class: 'grow' }, name), h('button', { class: 'btn', onclick: () => saveCfg({ familyName: name.value.trim() || 'Familie' }) }, 'Speichern')),
    state.members.map((m) => h('div', { class: 'member-item' }, h('div', { class: 'avatar', '--c': m.color }, m.emoji), h('b', { class: 'grow', style: { flex: 1 } }, m.name),
      h('button', { class: 'btn', onclick: () => editMember(m) }, 'Bearbeiten'))),
    h('button', { class: 'btn primary', onclick: () => editMember(null) }, '+ Person hinzufügen'));
}

function editMember(existing) {
  const name = h('input', { value: existing?.name || '', placeholder: 'Name' });
  let color = existing?.color || COLORS[state.members.length % COLORS.length];
  let emoji = existing?.emoji || EMOJIS[state.members.length % EMOJIS.length];
  openModal(existing ? 'Person bearbeiten' : 'Neue Person', (close) => {
    const sw = h('div', { class: 'swatches' }); const em = h('div', { class: 'chips' });
    const draw = () => {
      put(sw, ...COLORS.map((c) => h('button', { type: 'button', class: `swatch ${c === color ? 'on' : ''}`, '--c': c, onclick: () => { color = c; draw(); } })));
      put(em, ...EMOJIS.map((e) => h('button', { type: 'button', class: `chip ${e === emoji ? 'on' : ''}`, '--c': color, onclick: () => { emoji = e; draw(); } }, e)));
    };
    draw();
    const submit = () => safe(async () => {
      if (!name.value.trim()) return name.focus();
      const body = { name: name.value.trim(), color, emoji };
      if (existing) await api('PUT', `/api/members/${existing.id}`, body); else await api('POST', '/api/members', body);
      close();
    });
    return [
      h('form', { class: 'form-grid', onsubmit: (e) => { e.preventDefault(); submit(); } },
        h('label', {}, h('span', {}, 'Name'), name), h('label', {}, h('span', {}, 'Farbe'), sw), h('label', {}, h('span', {}, 'Symbol'), em)),
      h('div', { class: 'actions' },
        existing ? h('button', { class: 'btn danger left', onclick: () => safe(async () => { if (await confirmBox(`${existing.name} entfernen?`)) { await api('DELETE', `/api/members/${existing.id}`); close(); } }) }, 'Entfernen') : null,
        h('button', { class: 'btn', onclick: close }, 'Abbrechen'),
        h('button', { class: 'btn primary', onclick: submit }, 'Speichern')),
    ];
  });
}

function settingsCalendars(cfg, saveCfg) {
  const statusFor = (id) => state.calStatus.find((s) => s.id === id);
  return h('section', { class: 'card' },
    h('h3', {}, '📅 Kalender verknüpfen'),
    h('p', { class: 'help' }, 'Füge die Kalender eurer Handys über ihre ICS-Adresse hinzu. Sie werden alle 10 Minuten aktualisiert. Termine, die hier am Display angelegt werden, landen im gemeinsamen Familienkalender.'),
    cfg.calendars.map((c, idx) => {
      const st = statusFor(c.id);
      return h('div', { class: 'cal-item' },
        h('span', { class: 'swatch', '--c': c.color || memberById(c.memberId)?.color || '#3d5a80', style: { width: '22px', height: '22px', flexShrink: 0 } }),
        h('div', { class: 'grow', style: { flex: 1 } }, h('b', {}, c.name, memberById(c.memberId) ? ` · ${memberById(c.memberId).emoji}` : ''), h('div', { class: 'url' }, c.url)),
        st ? h('span', { class: `status-dot ${st.error ? 'err' : 'ok'}`, title: st.error || `${st.count} Termine` }) : null,
        h('button', { class: 'btn', onclick: () => editCalendar(c, idx, cfg, saveCfg) }, 'Bearbeiten'));
    }),
    h('button', { class: 'btn primary', onclick: () => editCalendar(null, -1, cfg, saveCfg) }, '+ Kalender hinzufügen'),
    h('details', { style: { marginTop: '14px' } }, h('summary', { style: { fontWeight: 700, cursor: 'pointer' } }, 'Wo finde ich die ICS-Adresse?'),
      h('ol', {},
        h('li', {}, h('b', {}, 'iPhone / iCloud: '), 'Kalender-App → unten „Kalender“ → ⓘ neben dem Kalender → „Öffentlicher Kalender“ einschalten → Link teilen. (webcal://… wird automatisch umgewandelt.)'),
        h('li', {}, h('b', {}, 'Google (Android): '), 'calendar.google.com am PC → Einstellungen → Kalender auswählen → „Privatadresse im iCal-Format“ kopieren.'),
        h('li', {}, h('b', {}, 'Outlook: '), 'outlook.com → Einstellungen → Kalender → Freigegebene Kalender → „Kalender veröffentlichen“ → ICS-Link kopieren.'))));
}

function editCalendar(existing, idx, cfg, saveCfg) {
  const name = h('input', { value: existing?.name || '', placeholder: 'z. B. Mamas iPhone' });
  const url = h('input', { value: existing?.url || '', placeholder: 'https://… oder webcal://…' });
  let memberId = existing?.memberId || null;
  let color = existing?.color || '';
  openModal(existing ? 'Kalender bearbeiten' : 'Kalender hinzufügen', (close) => {
    const who = h('div', { class: 'chips' }); const sw = h('div', { class: 'swatches' });
    const draw = () => {
      put(who, ...[{ id: null, name: 'Alle', emoji: '🏠', color: '#6c757d' }, ...state.members].map((m) =>
        h('button', { type: 'button', class: `chip ${memberId === m.id ? 'on' : ''}`, '--c': m.color, onclick: () => { memberId = m.id; draw(); } }, m.emoji, ' ', m.name)));
      put(sw, h('button', { type: 'button', class: `chip ${!color ? 'on' : ''}`, onclick: () => { color = ''; draw(); } }, 'Personenfarbe'),
        ...COLORS.map((c) => h('button', { type: 'button', class: `swatch ${c === color ? 'on' : ''}`, '--c': c, onclick: () => { color = c; draw(); } })));
    };
    draw();
    const test = () => safe(async () => {
      const r = await api('POST', '/api/calendar/test', { url: url.value.trim() });
      if (!name.value && r.name) name.value = r.name;
      toast(`✅ Kalender gefunden: ${r.count} Termine`);
    });
    const submit = () => safe(async () => {
      if (!url.value.trim()) return url.focus();
      const entry = { ...(existing || {}), name: name.value.trim() || 'Kalender', url: url.value.trim(), memberId, color };
      const calendars = [...cfg.calendars];
      if (idx >= 0) calendars[idx] = entry; else calendars.push(entry);
      await saveCfg({ calendars });
      close();
      await loadEvents(true); render();
    });
    return [
      h('form', { class: 'form-grid', onsubmit: (e) => { e.preventDefault(); submit(); } },
        h('label', {}, h('span', {}, 'Name'), name), h('label', {}, h('span', {}, 'ICS-Adresse'), url),
        h('label', {}, h('span', {}, 'Gehört zu'), who), h('label', {}, h('span', {}, 'Farbe'), sw)),
      h('div', { class: 'actions' },
        existing ? h('button', { class: 'btn danger left', onclick: () => safe(async () => {
          if (!(await confirmBox('Kalender entfernen?'))) return;
          await saveCfg({ calendars: cfg.calendars.filter((_, i) => i !== idx) }); close(); await loadEvents(true); render();
        }) }, 'Entfernen') : null,
        h('button', { class: 'btn', onclick: test }, 'Testen'),
        h('button', { class: 'btn', onclick: close }, 'Abbrechen'),
        h('button', { class: 'btn primary', onclick: submit }, 'Speichern')),
    ];
  });
}

function settingsRing() {
  const r = state.ring;
  const label = { off: 'Nicht verbunden', connecting: 'Verbinde …', ok: `Verbunden – ${r.cameras.length} Gerät(e)`, error: `Fehler: ${r.error}`, demo: 'Demo-Modus' }[r.status];
  return h('section', { class: 'card' },
    h('h3', {}, '🔔 Ring Türklingel'),
    h('p', { class: 'help' }, 'Wenn es klingelt, zeigt das Display sofort das Kamerabild – mit Gong. Bewegungen erscheinen als kleiner Hinweis.'),
    h('div', { class: 'row' }, h('span', { class: `status-dot ${r.status === 'ok' || r.status === 'demo' ? 'ok' : r.status === 'error' ? 'err' : ''}` }), h('b', {}, label)),
    r.status === 'off' || r.status === 'error' ? h('ol', {},
      h('li', {}, 'Am Pi ein Terminal öffnen (oder per SSH) und im Ordner ', h('code', {}, '~/familien-display'), ' ausführen: ', h('code', {}, 'npm run ring-login')),
      h('li', {}, 'Ring-E-Mail, Passwort und den Bestätigungscode eingeben – der Schlüssel wird automatisch gespeichert.'),
      h('li', {}, 'Dienst neu starten: ', h('code', {}, 'sudo systemctl restart familien-display'))) : null,
    h('label', { class: 'inline' }, h('input', { type: 'checkbox', checked: state.config.ring?.chime !== false, onchange: (e) => safe(async () => { state.config = await api('PUT', '/api/config', { ring: { ...state.config.ring, chime: e.target.checked } }); }) }), 'Gong am Display abspielen'),
    h('label', { class: 'inline' }, h('input', { type: 'checkbox', checked: state.config.ring?.showMotion !== false, onchange: (e) => safe(async () => { state.config = await api('PUT', '/api/config', { ring: { ...state.config.ring, showMotion: e.target.checked } }); }) }), 'Bewegungen anzeigen'),
    h('div', { class: 'row' },
      h('button', { class: 'btn', onclick: () => api('POST', '/api/ring/test', { kind: 'ding' }) }, '🔔 Testklingel'),
      h('button', { class: 'btn', onclick: () => api('POST', '/api/ring/test', { kind: 'motion' }) }, '🚶 Test-Bewegung')));
}

function settingsDisplay(cfg, saveCfg) {
  const place = h('input', { class: 'field', placeholder: 'Ort suchen …', value: '' });
  const results = h('div', { class: 'chips', style: { marginBottom: '10px' } });
  const search = () => safe(async () => {
    const list = await api('GET', `/api/geocode?q=${encodeURIComponent(place.value)}`);
    put(results, ...(list.length ? list.map((p) => h('button', { class: 'chip', onclick: async () => { await saveCfg({ location: p }); await loadWeather(); renderTopbar(); } }, p.name)) : [h('span', { class: 'muted' }, 'Nichts gefunden')]));
  });
  const ss = h('input', { type: 'number', class: 'field', min: 0, max: 120, value: cfg.screensaverMinutes, style: { width: '110px' } });
  const ps = h('input', { type: 'number', class: 'field', min: 3, max: 120, value: cfg.photoSeconds, style: { width: '110px' } });
  const nmOn = h('input', { type: 'checkbox', checked: cfg.nightMode?.enabled });
  const nmFrom = h('input', { type: 'time', class: 'field', value: cfg.nightMode?.from || '22:00', style: { width: '140px' } });
  const nmTo = h('input', { type: 'time', class: 'field', value: cfg.nightMode?.to || '06:30', style: { width: '140px' } });
  const pin = h('input', { type: 'password', class: 'field', inputmode: 'numeric', placeholder: cfg.hasPin ? 'PIN gesetzt – neu eingeben zum Ändern' : 'Keine PIN', style: { flex: 1 } });
  const monday = h('input', { type: 'checkbox', checked: cfg.weekStartsMonday !== false });
  return h('section', { class: 'card' },
    h('h3', {}, '🖥️ Display & Wetter'),
    h('p', { class: 'help' }, `Wetter-Ort: ${cfg.location?.name || '–'}`),
    h('form', { class: 'row', onsubmit: (e) => { e.preventDefault(); search(); } }, h('div', { class: 'grow' }, place), h('button', { class: 'btn' }, 'Suchen')),
    results,
    h('div', { class: 'row' }, h('span', { class: 'grow' }, 'Diashow nach Minuten ohne Berührung (0 = aus)'), ss),
    h('div', { class: 'row' }, h('span', { class: 'grow' }, 'Sekunden pro Foto'), ps),
    h('label', { class: 'inline' }, nmOn, 'Nachtmodus (dunkel & gedimmt)'),
    h('div', { class: 'row' }, 'von', nmFrom, 'bis', nmTo),
    h('label', { class: 'inline' }, monday, 'Woche beginnt am Montag'),
    h('div', { class: 'row' }, pin, h('button', { class: 'btn', type: 'button', onclick: () => saveCfg({ settingsPin: '' }) }, 'PIN entfernen')),
    h('button', { class: 'btn primary', onclick: () => {
      const patch = {
        screensaverMinutes: Number(ss.value) || 0, photoSeconds: Math.max(3, Number(ps.value) || 12),
        nightMode: { enabled: nmOn.checked, from: nmFrom.value, to: nmTo.value }, weekStartsMonday: monday.checked,
      };
      if (pin.value) { patch.settingsPin = pin.value; session.pin = pin.value; sessionStorage.setItem('pin', pin.value); }
      saveCfg(patch).then(applyNight);
    } }, 'Speichern'),
    h('p', { class: 'help', style: { marginTop: '14px' } }, KIOSK ? 'Dieses Gerät läuft im Display-Modus.' : 'Dieses Gerät ist kein Wanddisplay.', ' ',
      h('a', { href: KIOSK ? '/?kiosk=0' : '/?kiosk=1' }, KIOSK ? 'Display-Modus beenden' : 'Als Wanddisplay nutzen')));
}

function settingsStreaming(cfg, saveCfg) {
  const list = cfg.streaming || [];
  const update = (i, patch) => saveCfg({ streaming: list.map((s, j) => (j === i ? { ...s, ...patch } : s)) });
  const name = h('input', { class: 'field', placeholder: 'Name, z. B. Spotify' });
  const url = h('input', { class: 'field', placeholder: 'https://…' });
  return h('section', { class: 'card' },
    h('h3', {}, '📺 Streaming'),
    h('p', { class: 'help' }, 'Welche Dienste als Kachel erscheinen. Angemeldet wird man einmalig im jeweiligen Dienst bzw. in der App.'),
    list.map((s, i) => h('label', { class: 'inline' },
      h('input', { type: 'checkbox', checked: s.enabled, onchange: (e) => update(i, { enabled: e.target.checked }) }),
      h('span', { class: 'swatch', '--c': s.color, style: { width: '18px', height: '18px' } }), s.name,
      ['youtube', 'netflix', 'prime', 'twitch', 'disney', 'ard', 'zdf'].includes(s.id) ? null
        : h('button', { class: 'btn ghost', style: { marginLeft: 'auto', minHeight: '36px' }, onclick: (e) => { e.preventDefault(); saveCfg({ streaming: list.filter((_, j) => j !== i) }); } }, '🗑️'))),
    h('form', { class: 'row', onsubmit: (e) => {
      e.preventDefault();
      if (!name.value.trim() || !url.value.trim()) return;
      saveCfg({ streaming: [...list, { name: name.value.trim(), url: url.value.trim(), color: COLORS[list.length % COLORS.length], enabled: true }] });
    } }, h('div', { class: 'grow' }, name), h('div', { class: 'grow' }, url), h('button', { class: 'btn' }, '+')));
}

function settingsPhones() {
  const base = location.origin;
  return h('section', { class: 'card' },
    h('h3', {}, '📱 Auf den Handys nutzen'),
    h('p', { class: 'help' }, 'Alle im WLAN können Termine, Aufgaben und den Einkaufszettel vom Handy aus bearbeiten – Änderungen erscheinen sofort am Display.'),
    h('ol', {},
      h('li', {}, 'Im Browser öffnen: ', h('code', {}, base), ' (oder ', h('code', {}, 'http://familie.local:8080'), ')'),
      h('li', {}, h('b', {}, 'iPhone: '), 'Safari → Teilen → „Zum Home-Bildschirm“.'),
      h('li', {}, h('b', {}, 'Android: '), 'Chrome → ⋮ → „Zum Startbildschirm hinzufügen“.'),
      h('li', {}, 'Familientermine im Handy-Kalender abonnieren: ', h('code', {}, `${base}/familie.ics`))),
    h('p', { class: 'help' }, 'Von unterwegs (außerhalb des WLANs) klappt das mit Tailscale – siehe Anleitung im README.'));
}

// ============================================================
// Modal & Bestätigung
// ============================================================
function openModal(title, build) {
  const root = $('#modal-root');
  let bg;
  const close = () => { bg.remove(); hideOsk(); if (pendingRender) render(); };
  bg = h('div', { class: 'modal-bg', onclick: (e) => { if (e.target === bg) close(); } },
    h('div', { class: 'modal', role: 'dialog' }, h('h2', {}, title), build(close)));
  root.append(bg);
  return close;
}
function confirmBox(text) {
  return new Promise((resolve) => {
    const close = openModal(text, (c) => [h('div', { class: 'actions' },
      h('button', { class: 'btn', onclick: () => { c(); resolve(false); } }, 'Abbrechen'),
      h('button', { class: 'btn primary', onclick: () => { c(); resolve(true); } }, 'Ja'))]);
    void close;
  });
}

// ============================================================
// Bildschirmschoner (Diashow) & Nachtmodus – nur im Display-Modus
// ============================================================
let idleTimer = null;
let ssTimer = null;
let ssIndex = 0;

function isNight() {
  const nm = state.config?.nightMode;
  if (!nm?.enabled) return false;
  const now = new Date(); const cur = `${pad(now.getHours())}:${pad(now.getMinutes())}`;
  return nm.from > nm.to ? cur >= nm.from || cur < nm.to : cur >= nm.from && cur < nm.to;
}
function applyNight() {
  document.body.classList.toggle('night', KIOSK && isNight());
}

function resetIdle() {
  clearTimeout(idleTimer);
  const mins = Number(state.config?.screensaverMinutes || 0);
  if (!KIOSK || !mins) return;
  idleTimer = setTimeout(() => showScreensaver(), mins * 60 * 1000);
}

function nextEventText() {
  const now = new Date();
  const upcoming = state.events
    .filter((e) => (e.allDay ? e.end >= ymd(now) : new Date(e.end || e.start) > now))
    .sort((a, b) => String(a.start).localeCompare(String(b.start)))[0];
  if (!upcoming) return '';
  const when = upcoming.allDay ? (upcoming.start <= ymd(now) ? 'Heute' : longDate(parseYmd(upcoming.start)))
    : ymd(new Date(upcoming.start)) === ymd(now) ? `Heute ${fmtTime(upcoming.start)}` : `${DAY_LONG[new Date(upcoming.start).getDay()]} ${fmtTime(upcoming.start)}`;
  return `Als Nächstes: ${upcoming.title} · ${when}`;
}

function showScreensaver(manual = false) {
  const ss = $('#screensaver');
  if (!$('#ring-overlay').hidden) return;
  const night = isNight() && !manual;
  ss.className = night || !state.photos.length ? 'dim' : '';
  const info = h('div', { class: 'ss-info' }, h('div', { class: 'ss-time' }), h('div', { class: 'ss-date' }), h('div', { class: 'ss-next' }));
  const bg = h('div', { class: 'ss-img bg' }); const img = h('div', { class: 'ss-img' });
  const bg2 = h('div', { class: 'ss-img bg' }); const img2 = h('div', { class: 'ss-img' });
  put(ss, bg, img, bg2, img2, info);
  ss.hidden = false;
  hideOsk();
  let flip = false;
  const tick = () => {
    const now = new Date();
    info.querySelector('.ss-time').textContent = `${pad(now.getHours())}:${pad(now.getMinutes())}`;
    info.querySelector('.ss-date').textContent = longDate(now);
    info.querySelector('.ss-next').textContent = nextEventText();
  };
  const nextPhoto = () => {
    tick();
    if (ss.className === 'dim' || !state.photos.length) return;
    const src = state.photos[ssIndex++ % state.photos.length];
    const pre = new Image();
    pre.onload = () => {
      const [b, i, ob, oi] = flip ? [bg, img, bg2, img2] : [bg2, img2, bg, img];
      b.style.backgroundImage = i.style.backgroundImage = `url("${src}")`;
      b.classList.add('show'); i.classList.add('show'); ob.classList.remove('show'); oi.classList.remove('show');
      flip = !flip;
    };
    pre.src = src;
  };
  nextPhoto();
  clearInterval(ssTimer);
  let ticks = 0;
  const per = Math.max(3, Number(state.config.photoSeconds || 12));
  ssTimer = setInterval(() => { ticks++; if (ticks % per === 0) nextPhoto(); else tick(); }, 1000);
}
function hideScreensaver() {
  const ss = $('#screensaver');
  if (ss.hidden) return;
  ss.hidden = true; put(ss, );
  clearInterval(ssTimer);
}
$('#screensaver').addEventListener('pointerdown', (e) => { e.preventDefault(); e.stopPropagation(); hideScreensaver(); resetIdle(); });

// ============================================================
// Bildschirmtastatur (QWERTZ) – nur im Display-Modus
// ============================================================
let oskTarget = null;
let oskShift = false;
let oskNum = false;
const OSK_LETTERS = [['q', 'w', 'e', 'r', 't', 'z', 'u', 'i', 'o', 'p', 'ü'], ['a', 's', 'd', 'f', 'g', 'h', 'j', 'k', 'l', 'ö', 'ä'], ['⇧', 'y', 'x', 'c', 'v', 'b', 'n', 'm', 'ß', '⌫']];
const OSK_NUMS = [['1', '2', '3', '4', '5', '6', '7', '8', '9', '0'], ['-', '/', ':', ';', '(', ')', '€', '&', '@', '"'], ['#', '.', ',', '?', '!', "'", '+', '=', '%', '⌫']];

function drawOsk() {
  const rows = oskNum ? OSK_NUMS : OSK_LETTERS;
  const key = (k) => {
    const label = upper(k);
    return h('button', { class: k === '⇧' || k === '⌫' ? `wide ${k === '⇧' && oskShift ? 'on' : ''}` : '', onpointerdown: (e) => { e.preventDefault(); press(k); } }, label);
  };
  put($('#osk'), 
    ...rows.map((r) => h('div', { class: 'osk-row' }, r.map(key))),
    h('div', { class: 'osk-row' },
      h('button', { class: 'wide', onpointerdown: (e) => { e.preventDefault(); oskNum = !oskNum; drawOsk(); } }, oskNum ? 'ABC' : '123'),
      h('button', { class: 'wide', onpointerdown: (e) => { e.preventDefault(); press(','); } }, ','),
      h('button', { class: 'space', onpointerdown: (e) => { e.preventDefault(); press(' '); } }, 'Leerzeichen'),
      h('button', { class: 'wide', onpointerdown: (e) => { e.preventDefault(); press('.'); } }, '.'),
      h('button', { class: 'wide', onpointerdown: (e) => { e.preventDefault(); press('⏎'); } }, '⏎ OK'),
      h('button', { class: 'wide', onpointerdown: (e) => { e.preventDefault(); oskTarget?.blur(); hideOsk(); } }, '⌨︎ ✕')),
  );
}

// ß hat keinen Großbuchstaben auf der Tastatur
function upper(k) {
  return !oskNum && oskShift && k.length === 1 && k !== 'ß' ? k.toUpperCase() : k;
}

function press(k) {
  const el = oskTarget;
  if (!el) return;
  if (k === '⇧') { oskShift = !oskShift; return drawOsk(); }
  if (k === '⏎') {
    if (el.tagName === 'TEXTAREA') return insert('\n');
    const form = el.form;
    el.blur(); hideOsk();
    if (form) form.requestSubmit();
    return;
  }
  if (k === '⌫') {
    const s = el.selectionStart ?? el.value.length; const e = el.selectionEnd ?? s;
    if (s === e && s > 0) el.setRangeText('', s - 1, s, 'end'); else el.setRangeText('', s, e, 'end');
    el.dispatchEvent(new Event('input', { bubbles: true }));
    return;
  }
  insert(upper(k));
  if (oskShift) { oskShift = false; drawOsk(); }
}
function insert(text) {
  const el = oskTarget;
  const s = el.selectionStart ?? el.value.length; const e = el.selectionEnd ?? s;
  el.setRangeText(text, s, e, 'end');
  el.dispatchEvent(new Event('input', { bubbles: true }));
}
function hideOsk() {
  $('#osk').hidden = true; document.body.classList.remove('osk-open'); oskTarget = null;
}
if (USE_OSK) {
  document.addEventListener('focusin', (e) => {
    const el = e.target;
    const textLike = (el.tagName === 'INPUT' && /^(text|search|password|number|email|url|)$/.test(el.type)) || el.tagName === 'TEXTAREA';
    if (!textLike) return;
    oskTarget = el;
    oskNum = el.type === 'number' || el.inputMode === 'numeric';
    oskShift = !el.value && el.type !== 'password' && !oskNum;
    drawOsk();
    $('#osk').hidden = false; document.body.classList.add('osk-open');
    setTimeout(() => el.scrollIntoView({ block: 'center', behavior: 'smooth' }), 50);
  });
  // Text-Inputs nicht von der System-Tastatur bedienen lassen
  document.addEventListener('pointerdown', (e) => {
    if (!$('#osk').hidden && !$('#osk').contains(e.target) && e.target !== oskTarget && !/INPUT|TEXTAREA/.test(e.target.tagName)) hideOsk();
  }, true);
}

// ============================================================
// Live-Verbindung zum Server
// ============================================================
function connectStream() {
  const es = new EventSource('/api/stream');
  es.onmessage = async (msg) => {
    const data = JSON.parse(msg.data);
    if (data.type === 'ring') return onRingEvent(data);
    if (data.type === 'ring-status') { state.ring = await api('GET', '/api/ring'); renderTopbar(); return; }
    if (data.type === 'changed') {
      if (data.what.includes('photos')) await loadPhotos();
      if (data.what.includes('events') || data.what.includes('config')) await loadEvents(true).catch(() => {});
      if (data.what.some((w) => ['config', 'members', 'tasks', 'meals', 'lists'].includes(w))) await loadState();
      if (data.what.includes('config')) { loadWeather().then(renderTopbar); applyNight(); }
      renderNav(); renderTopbar(); render();
    }
  };
  let wasDown = false;
  es.onerror = () => { wasDown = true; };
  es.onopen = async () => {
    if (!wasDown) return;
    wasDown = false;
    // nach Verbindungsabbruch alles neu laden
    await loadState().catch(() => {}); await loadEvents(true).catch(() => {});
    renderNav(); renderTopbar(); render();
  };
}

// ============================================================
// Start
// ============================================================
async function boot() {
  try {
    await loadState();
  } catch {
    put($('#view'), h('div', { class: 'card empty', style: { marginTop: '40px' } }, 'Server nicht erreichbar – neuer Versuch in 5 Sekunden …'));
    return setTimeout(boot, 5000);
  }
  renderNav(); renderTopbar(); render();
  if (params.get('ring') === '1') {
    history.replaceState(null, '', location.pathname);
    const last = state.ring.history.find((e) => e.kind === 'ding');
    if (last && Date.now() - new Date(last.at) < 3 * 60 * 1000) { if (KIOSK) chime(); showRingOverlay(last); }
  }
  await Promise.all([loadWeather(), loadPhotos(), loadEvents().catch((e) => toast(e.message))]);
  renderTopbar(); render();
  connectStream();
  applyNight();
  resetIdle();
  ['pointerdown', 'keydown'].forEach((ev) => document.addEventListener(ev, resetIdle, { passive: true }));

  let lastMinute = -1; let lastDay = todayKey();
  setInterval(() => {
    const now = new Date();
    if (now.getMinutes() === lastMinute) return;
    lastMinute = now.getMinutes();
    renderTopbar();
    applyNight();
    if (todayKey() !== lastDay) { lastDay = todayKey(); session.cursor = new Date(); session.taskDay = new Date(); render(); }
  }, 5000);
  setInterval(() => loadEvents(true).then(render).catch(() => {}), 5 * 60 * 1000);
  setInterval(() => loadWeather().then(renderTopbar), 15 * 60 * 1000);
}

boot();
