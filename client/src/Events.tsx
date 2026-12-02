import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { api } from './api';
import type { EventDetails, EventStatus } from './api';
import { GuestLink } from './GuestLink';
import { HostPhotos } from './HostPhotos';
import { ErrorMessage, Loading, useResource } from './ui';

const statusLabel: Record<EventStatus, string> = { DRAFT: 'טיוטה', OPEN: 'פתוח', CLOSED: 'סגור' };

function displayDate(value: string) {
  return new Intl.DateTimeFormat('he-IL', { dateStyle: 'medium', timeZone: 'UTC' })
    .format(new Date(value + 'T00:00:00Z'));
}

export function EventsPage() {
  const { data, error } = useResource<EventDetails[]>('/events');
  return <>
    <div className="heading"><h1>אירועים</h1><Link to="/events/new">אירוע חדש</Link></div>
    {error ? <ErrorMessage error={error} /> : !data ? <Loading /> : data.length === 0
      ? <p>אין עדיין אירועים.</p>
      : <ul className="cards">{data.map(event => <li key={event.id}>
        <Link to={`/events/${event.id}`} dir="auto">{event.name}</Link>
        <p>{displayDate(event.eventDate)} · {statusLabel[event.status]}</p>
      </li>)}</ul>}
  </>;
}

const pad = (value: number) => String(value).padStart(2, '0');

function localMinute(date: Date) {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

function withLocalOffset(value: string) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime()) || localMinute(date) !== value) {
    throw new Error('השעה שנבחרה אינה קיימת באזור הזמן המקומי.');
  }
  const offset = -date.getTimezoneOffset();
  const hours = pad(Math.floor(Math.abs(offset) / 60));
  const minutes = pad(Math.abs(offset) % 60);
  return `${value}:00${offset < 0 ? '-' : '+'}${hours}:${minutes}`;
}

type EventFields = Pick<EventDetails, 'name' | 'eventDate' | 'uploadLimitPerGuest' | 'opensAt' | 'closesAt'>;

function EventForm({ initial, onSave, disabled = false }: {
  initial?: EventDetails;
  onSave: (fields: Partial<EventFields>) => Promise<void>;
  disabled?: boolean;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>();
  const opensAt = initial?.opensAt ? localMinute(new Date(initial.opensAt)) : '';
  const closesAt = initial?.closesAt ? localMinute(new Date(initial.closesAt)) : '';

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    const open = String(fields.get('opensAt'));
    const close = String(fields.get('closesAt'));
    setBusy(true);
    setError(undefined);
    try {
      const name = String(fields.get('name')).trim();
      if (!name) throw new Error('יש להזין שם לאירוע.');
      const update: Partial<EventFields> = {
        name,
        eventDate: String(fields.get('eventDate')),
        uploadLimitPerGuest: Number(fields.get('uploadLimitPerGuest')),
      };
      // Omit unchanged timestamps so editing another field preserves sub-minute precision.
      if (open !== opensAt) update.opensAt = open ? withLocalOffset(open) : null;
      if (close !== closesAt) update.closesAt = close ? withLocalOffset(close) : null;
      await onSave(update);
    } catch (reason) {
      setError(reason);
    } finally {
      setBusy(false);
    }
  }

  return <form onSubmit={submit}>
    <fieldset disabled={busy || disabled}>
      <label>שם האירוע<input name="name" required maxLength={160} defaultValue={initial?.name} dir="auto" /></label>
      <label>תאריך האירוע<input name="eventDate" type="date" required defaultValue={initial?.eventDate} /></label>
      <label>מגבלת העלאות לאורח<input name="uploadLimitPerGuest" type="number" required min={1} max={50}
        defaultValue={initial?.uploadLimitPerGuest ?? 15} /></label>
      <label>מועד פתיחה (אופציונלי)<input name="opensAt" type="datetime-local" defaultValue={opensAt} /></label>
      <label>מועד סגירה (אופציונלי)<input name="closesAt" type="datetime-local" defaultValue={closesAt} /></label>
      <button>{initial ? 'שמירת שינויים' : 'יצירת אירוע'}</button>
    </fieldset>
    <ErrorMessage error={error} />
  </form>;
}

export function NewEventPage() {
  const navigate = useNavigate();
  return <><h1>אירוע חדש</h1><EventForm onSave={async fields => {
    const created = await api<EventDetails>('/events', { method: 'POST', body: fields });
    navigate(`/events/${created.id}`, { replace: true });
  }} /></>;
}

export function EventPage() {
  const { id = '' } = useParams();
  return <EventEditor key={id} path={'/events/' + encodeURIComponent(id)} />;
}

function EventEditor({ path }: { path: string }) {
  const { data: event, setData, error } = useResource<EventDetails>(path);
  const [transitioning, setTransitioning] = useState(false);
  const [actionError, setActionError] = useState<unknown>();
  const [notice, setNotice] = useState('');

  async function changeStatus(action: 'open' | 'close') {
    setTransitioning(true);
    setActionError(undefined);
    setNotice('');
    try {
      setData(await api<EventDetails>(path + '/' + action, { method: 'POST' }));
    } catch (reason) {
      setActionError(reason);
    } finally {
      setTransitioning(false);
    }
  }

  if (error) return <ErrorMessage error={error} />;
  if (!event) return <Loading />;
  return <>
    <Link to="/events">חזרה לאירועים</Link>
    <h1 dir="auto">{event.name}</h1>
    <p>מצב האירוע: {statusLabel[event.status]}</p>
    <button disabled={transitioning} type="button" onClick={() => void changeStatus(event.status === 'OPEN' ? 'close' : 'open')}>
      {event.status === 'OPEN' ? 'סגירת האירוע' : 'פתיחת האירוע'}
    </button>
    <ErrorMessage error={actionError} />
    <section><h2>פרטי האירוע</h2><EventForm initial={event} disabled={transitioning} onSave={async fields => {
      setNotice('');
      setData(await api<EventDetails>(path, { method: 'PATCH', body: fields }));
      setNotice('השינויים נשמרו.');
    }} />{notice && <p role="status">{notice}</p>}</section>
    <HostPhotos path={path} event={event} />
    <GuestLink slug={event.publicSlug} eventName={event.name} />
  </>;
}
