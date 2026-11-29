// Holt ICS-Kalender (Google, iCloud/Apple, Outlook, ...) und wandelt sie in eine
// einheitliche Terminliste um. Wiederkehrende Termine werden aufgelöst.
import ical from 'node-ical';

const REFRESH_MS = 10 * 60 * 1000;
const cache = new Map(); // url -> { fetchedAt, data, error }

export function normalizeUrl(url) {
  return String(url || '').trim().replace(/^webcals?:\/\//i, 'https://');
}

async function fetchCalendar(url) {
  const res = await fetch(normalizeUrl(url), {
    headers: { 'User-Agent': 'familien-display/1.0' },
    signal: AbortSignal.timeout(20000),
  });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  return ical.async.parseICS(await res.text());
}

async function getCalendar(url, force = false) {
  const hit = cache.get(url);
  if (!force && hit && Date.now() - hit.fetchedAt < REFRESH_MS) return hit;
  try {
    const data = await fetchCalendar(url);
    const entry = { fetchedAt: Date.now(), data, error: null };
    cache.set(url, entry);
    return entry;
  } catch (err) {
    console.warn(`[calendar] ${url.slice(0, 60)}…: ${err.message}`);
    // alte Daten behalten, wenn das Netz kurz weg ist
    const entry = { fetchedAt: Date.now(), data: hit?.data || {}, error: err.message };
    cache.set(url, entry);
    return entry;
  }
}

export function ymd(d) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function toItem(inst, cal) {
  const ev = inst.event;
  const start = new Date(inst.start);
  let end = new Date(inst.end || inst.start);
  const item = {
    id: `${cal.id}:${ev.uid}:${start.getTime()}`,
    title: String(inst.summary?.val ?? inst.summary ?? '(ohne Titel)'),
    location: ev.location ? String(ev.location?.val ?? ev.location) : '',
    allDay: !!inst.isFullDay,
    calendarId: cal.id,
    calendarName: cal.name,
    color: cal.color,
    memberIds: cal.memberId ? [cal.memberId] : [],
    source: 'ics',
  };
  if (item.allDay) {
    // Ganztägig: Enddatum im ICS ist exklusiv -> als Datumsstrings senden
    if (end <= start) end = new Date(start.getTime() + 86400000);
    const last = new Date(end.getTime() - 1);
    item.start = ymd(start);
    item.end = ymd(last);
  } else {
    item.start = start.toISOString();
    item.end = end.toISOString();
  }
  return item;
}

export function expandCalendar(data, cal, from, to) {
  const out = [];
  for (const ev of Object.values(data)) {
    if (!ev || ev.type !== 'VEVENT' || ev.status === 'CANCELLED') continue;
    // Overrides einzelner Wiederholungen werden über das Basis-Event behandelt
    if (ev.recurrenceid && !ev.rrule) {
      const base = Object.values(data).find((e) => e?.type === 'VEVENT' && e.uid === ev.uid && e.rrule);
      if (base) continue;
    }
    try {
      const instances = ical.expandRecurringEvent(ev, { from, to, expandOngoing: true });
      for (const inst of instances) {
        if (inst.event?.status === 'CANCELLED') continue;
        out.push(toItem(inst, cal));
      }
    } catch (err) {
      console.warn(`[calendar] Termin übersprungen (${ev.summary}): ${err.message}`);
    }
  }
  return out;
}

export async function getEvents(calendars, from, to, force = false) {
  const results = await Promise.all(
    calendars.filter((c) => c.url).map(async (cal) => {
      const { data, error } = await getCalendar(cal.url, force);
      return { cal, events: expandCalendar(data, cal, from, to), error };
    }),
  );
  return {
    events: results.flatMap((r) => r.events),
    status: results.map((r) => ({ id: r.cal.id, name: r.cal.name, error: r.error, count: r.events.length })),
  };
}

export async function testCalendar(url) {
  const data = await fetchCalendar(url);
  const count = Object.values(data).filter((e) => e?.type === 'VEVENT').length;
  const name = Object.values(data).find((e) => e?.type === 'VCALENDAR')?.['WR-CALNAME'] || '';
  return { count, name: String(name) };
}

export function clearCache() {
  cache.clear();
}
