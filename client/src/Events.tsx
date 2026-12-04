import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { api, ApiError } from './api';
import type { EventDetails, EventStatus } from './api';
import { GuestQr, GuestShare } from './GuestLink';
import { GuestPageEditor } from './GuestPageEditor';
import { HostPhotos } from './HostPhotos';
import type { EventStats } from './HostPhotos';
import { useToast } from './Toast';
import { displayEventDate, Loading, useResource } from './ui';

const statuses: Record<EventStatus, { label: string; explanation: string }> = {
  DRAFT: { label: 'טיוטה', explanation: 'האורחים יראו שהאירוע עדיין סגור להעלאות. תוכלו לפתוח אותו כשתהיו מוכנים.' },
  OPEN: { label: 'פתוח', explanation: 'האורחים יכולים להעלות תמונות ולצפות בגלריה.' },
  CLOSED: { label: 'סגור', explanation: 'האורחים יכולים לצפות באלבום. העלאת תמונות הסתיימה.' },
};

function StatusBadge({ status }: { status: EventStatus }) {
  return <span className={`status-badge status-${status.toLowerCase()}`}>{statuses[status].label}</span>;
}

function EventCard({ event }: { event: EventDetails }) {
  const { data, error } = useResource<EventStats>(`/events/${encodeURIComponent(event.id)}/stats`);
  return <li className="event-card">
    <div className="heading">
      <time dateTime={event.eventDate}>{displayEventDate(event.eventDate)}</time>
      <StatusBadge status={event.status} />
    </div>
    <h2><Link to={`/events/${event.id}`} dir="auto">{event.name}</Link></h2>
    {data ? <dl className="event-card-counts">
      <div><dt>אורחים</dt><dd>{data.guestCount}</dd></div>
      <div><dt>תמונות</dt><dd>{data.photoCount}</dd></div>
    </dl> : <small>{error ? 'לא הצלחנו לטעון את מספר האורחים והתמונות.' : 'טוענים את מספר האורחים והתמונות…'}</small>}
  </li>;
}

export function EventsPage() {
  const { data, error } = useResource<EventDetails[]>('/events');
  return <>
    <div className="heading host-page-heading"><h1>אירועים</h1>
      {!!data?.length && <Link className="button" to="/events/new">יצירת אירוע</Link>}
    </div>
    {error ? <p className="error" role="alert">לא הצלחנו לטעון את האירועים. אפשר לרענן את הדף ולנסות שוב.</p>
      : !data ? <Loading /> : data.length === 0
        ? <section className="host-panel host-empty">
          <img src="/favicon.svg" alt="" width="48" height="48" />
          <h2>עוד אין כאן אירועים</h2>
          <p>כאן תנהלו את עמוד האורחים ואת התמונות מכל אירוע.</p>
          <Link className="button" to="/events/new">יצירת האירוע הראשון</Link>
        </section>
        : <ul className="cards event-cards">{data.map(event => <EventCard key={event.id} event={event} />)}</ul>}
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

function EventForm({ initial, onSave }: {
  initial?: EventDetails;
  onSave: (fields: Partial<EventFields>) => Promise<void>;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const opensAt = initial?.opensAt ? localMinute(new Date(initial.opensAt)) : '';
  const closesAt = initial?.closesAt ? localMinute(new Date(initial.closesAt)) : '';

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    const open = String(fields.get('opensAt'));
    const close = String(fields.get('closesAt'));
    setBusy(true);
    setError('');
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
      setError(reason instanceof ApiError
        ? reason.message === 'closesAt must be after opensAt' ? 'מועד הסגירה צריך להיות אחרי מועד הפתיחה.'
          : 'לא הצלחנו לשמור את פרטי האירוע. בדקו את הפרטים ונסו שוב.'
        : reason instanceof TypeError ? 'לא הצלחנו להתחבר. אפשר לנסות שוב.'
          : reason instanceof Error ? reason.message : 'לא הצלחנו לשמור את פרטי האירוע.');
    } finally {
      setBusy(false);
    }
  }

  return <form className="host-form" onSubmit={submit}>
    <fieldset disabled={busy}>
      <label>שם האירוע<input name="name" required maxLength={160} defaultValue={initial?.name} dir="auto" /></label>
      <label>תאריך האירוע<input name="eventDate" type="date" required defaultValue={initial?.eventDate} /></label>
      <label>כמה תמונות כל אורח יכול להעלות?
        <input name="uploadLimitPerGuest" type="number" required min={1} max={50}
          defaultValue={initial?.uploadLimitPerGuest ?? 15} aria-describedby="upload-limit-help" />
      </label>
      <small id="upload-limit-help">ברירת המחדל היא 15 תמונות לאורח. אפשר לשנות אותה גם בהמשך.</small>
      <details className="host-schedule" open={opensAt || closesAt ? true : undefined}>
        <summary>מועדים מתוכננים (לא חובה)</summary>
        <label>מועד פתיחה מתוכנן<input name="opensAt" type="datetime-local" defaultValue={opensAt} /></label>
        <label>מועד סגירה מתוכנן<input name="closesAt" type="datetime-local" defaultValue={closesAt} /></label>
        <small>אלה מועדים לעיון. פתיחה וסגירה של האירוע נעשות בכפתורים בעמוד האירוע.</small>
      </details>
      <button>{busy ? 'שומרים…' : initial ? 'שמירת שינויים' : 'יצירת אירוע'}</button>
    </fieldset>
    {error && <p className="error" role="alert">{error}</p>}
  </form>;
}

export function NewEventPage() {
  const navigate = useNavigate();
  const notify = useToast();
  return <>
    <Link to="/events">חזרה לאירועים</Link>
    <h1>אירוע חדש</h1>
    <section className="host-panel">
      <p>האירוע נוצר כטיוטה. אחרי השמירה תוכלו לעצב את עמוד האורחים ולהכין כרטיסים לשיתוף.</p>
      <EventForm onSave={async fields => {
        const created = await api<EventDetails>('/events', { method: 'POST', body: fields });
        navigate(`/events/${created.id}`, { replace: true });
        notify('האירוע נוצר כטיוטה.');
      }} />
    </section>
  </>;
}

export function EventPage() {
  const { id = '' } = useParams();
  return <EventEditor key={id} path={'/events/' + encodeURIComponent(id)} />;
}

function EventEditor({ path }: { path: string }) {
  const { data: event, setData, error } = useResource<EventDetails>(path);
  const notify = useToast();
  const [transitioning, setTransitioning] = useState(false);

  async function changeStatus(action: 'open' | 'close') {
    const opening = action === 'open';
    if (!window.confirm(opening
      ? 'לפתוח את האירוע? האורחים יוכלו להעלות תמונות ולצפות בגלריה.'
      : 'לסגור את האירוע? האורחים יוכלו לצפות באלבום, והעלאת תמונות תסתיים.')) return;
    setTransitioning(true);
    try {
      const { status } = await api<EventDetails>(path + '/' + action, { method: 'POST' });
      setData(current => current && { ...current, status });
      notify(opening ? 'האירוע נפתח להעלאת תמונות.' : 'האירוע נסגר להעלאת תמונות.');
    } catch {
      notify('לא הצלחנו לשנות את מצב האירוע. אפשר לנסות שוב.', 'error');
    } finally {
      setTransitioning(false);
    }
  }

  if (error) return <p className="error" role="alert">לא הצלחנו לפתוח את פרטי האירוע. חזרו לרשימת האירועים ונסו שוב.</p>;
  if (!event) return <Loading />;
  const isOpen = event.status === 'OPEN';
  return <>
    <Link to="/events">חזרה לאירועים</Link>
    <div className="heading host-page-heading">
      <h1 dir="auto">{event.name}</h1>
      <time dateTime={event.eventDate}>{displayEventDate(event.eventDate)}</time>
    </div>
    <nav className="event-section-links" aria-label="ניווט בעמוד האירוע">
      <a href="#event-details">פרטים ומצב</a><a href="#guest-page">עמוד האורחים</a>
      <a href="#guest-qr">כרטיסים להדפסה</a><a href="#event-photos">תמונות</a><a href="#event-share">שיתוף ושליחה</a>
    </nav>
    <section className="host-panel" id="event-details">
      <h2>פרטי האירוע ומצבו</h2>
      <div className="event-status-panel">
        <div><StatusBadge status={event.status} /><p>{statuses[event.status].explanation}</p></div>
        <button disabled={transitioning} type="button" onClick={() => void changeStatus(isOpen ? 'close' : 'open')}>
          {transitioning ? 'מעדכנים…' : isOpen ? 'סגירת האירוע' : event.status === 'CLOSED' ? 'פתיחה מחדש' : 'פתיחת האירוע'}
        </button>
      </div>
      <EventForm initial={event} onSave={async fields => {
        const { name, eventDate, uploadLimitPerGuest, opensAt, closesAt } =
          await api<EventDetails>(path, { method: 'PATCH', body: fields });
        setData(current => current && { ...current, name, eventDate, uploadLimitPerGuest, opensAt, closesAt });
        notify('פרטי האירוע נשמרו.');
      }} />
    </section>
    <GuestPageEditor path={path} event={event} onChange={fields => setData(current => current && { ...current, ...fields })} />
    <GuestQr slug={event.publicSlug} eventId={event.id} />
    <HostPhotos path={path} event={event}>
      <GuestShare slug={event.publicSlug} eventName={event.name} />
    </HostPhotos>
  </>;
}
