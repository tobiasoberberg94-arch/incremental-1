import { test } from 'node:test';
import assert from 'node:assert/strict';
import ical from 'node-ical';
import { expandCalendar, normalizeUrl } from '../server/calendar.js';

process.env.TZ = 'Europe/Berlin';

const ICS = `BEGIN:VCALENDAR
VERSION:2.0
BEGIN:VEVENT
UID:weekly
DTSTART;TZID=Europe/Berlin:20260105T163000
DTEND;TZID=Europe/Berlin:20260105T180000
RRULE:FREQ=WEEKLY;BYDAY=MO
EXDATE;TZID=Europe/Berlin:20260112T163000
SUMMARY:Training
END:VEVENT
BEGIN:VEVENT
UID:weekly
RECURRENCE-ID;TZID=Europe/Berlin:20260119T163000
DTSTART;TZID=Europe/Berlin:20260119T170000
DTEND;TZID=Europe/Berlin:20260119T183000
SUMMARY:Training (später)
END:VEVENT
BEGIN:VEVENT
UID:allday
DTSTART;VALUE=DATE:20260109
DTEND;VALUE=DATE:20260111
SUMMARY:Wochenende bei Oma
END:VEVENT
BEGIN:VEVENT
UID:cancelled
DTSTART;TZID=Europe/Berlin:20260107T100000
DTEND;TZID=Europe/Berlin:20260107T110000
STATUS:CANCELLED
SUMMARY:Abgesagt
END:VEVENT
END:VCALENDAR`;

const cal = { id: 'c1', name: 'Test', color: '#123456', memberId: 'm1' };
const data = ical.sync.parseICS(ICS);
const events = expandCalendar(data, cal, new Date('2026-01-01T00:00:00+01:00'), new Date('2026-01-31T23:59:59+01:00'));

test('wöchentliche Termine werden aufgelöst, EXDATE fällt weg', () => {
  const training = events.filter((e) => e.title.startsWith('Training')).map((e) => e.start).sort();
  assert.deepEqual(training, [
    '2026-01-05T15:30:00.000Z',
    '2026-01-19T16:00:00.000Z', // verschobene Ausnahme (RECURRENCE-ID)
    '2026-01-26T15:30:00.000Z',
  ]);
  assert.equal(events.find((e) => e.start === '2026-01-19T16:00:00.000Z').title, 'Training (später)');
});

test('ganztägige Termine: Ende ist inklusiv als Datum', () => {
  const oma = events.find((e) => e.title === 'Wochenende bei Oma');
  assert.equal(oma.allDay, true);
  assert.equal(oma.start, '2026-01-09');
  assert.equal(oma.end, '2026-01-10');
});

test('abgesagte Termine werden ausgeblendet', () => {
  assert.equal(events.some((e) => e.title === 'Abgesagt'), false);
});

test('Farbe & Person kommen vom Kalender', () => {
  assert.ok(events.every((e) => e.color === '#123456' && e.memberIds[0] === 'm1'));
});

test('webcal:// (iPhone) wird zu https://', () => {
  assert.equal(normalizeUrl(' webcal://p01-caldav.icloud.com/x.ics '), 'https://p01-caldav.icloud.com/x.ics');
});
