import { useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { useParams } from 'react-router-dom';
import { api, ApiError } from './api';
import type { PublicEvent } from './api';
import { GuestGallery } from './GuestGallery';
import { GuestUploads } from './GuestUploads';
import { guestPath, guestProfile, guestTokenKey } from './guestApi';
import type { Guest } from './guestApi';
import { Brand, displayEventDate, Loading, useResource } from './ui';
import './guest.css';

const NETWORK_ERROR = 'לא הצלחנו להתחבר לשרת. אפשר לנסות שוב.';
const GUEST_REFRESH_MS = 20_000;

export function GuestPage() {
  const { slug = '' } = useParams();
  const [attempt, setAttempt] = useState(0);
  return <div className="guest-site">
    <header className="guest-header"><Brand /></header>
    <GuestEvent key={`${slug}:${attempt}`} slug={slug} onRetry={() => setAttempt(value => value + 1)} />
  </div>;
}

function GuestHero({ event }: { event: PublicEvent }) {
  const [failedUrl, setFailedUrl] = useState<string | null>(null);
  const cover = event.coverUrl && event.coverUrl !== failedUrl ? event.coverUrl : null;
  return <section className={`guest-hero${cover ? ' guest-hero-covered' : ''}`}>
    {cover && <img className="guest-cover" src={cover} alt="" fetchPriority="high" onError={() => setFailedUrl(cover)} />}
    <div className="guest-hero-copy">
      <time dateTime={event.eventDate}>{displayEventDate(event.eventDate)}</time>
      <h1 dir="auto">{event.name}</h1>
      {event.greeting && <p className="guest-greeting" dir="auto">{event.greeting}</p>}
    </div>
  </section>;
}

function GuestEvent({ slug, onRetry }: { slug: string; onRetry: () => void }) {
  const path = guestPath(slug);
  const { data: event, setData, error } = useResource<PublicEvent>(path, true);
  const [revision, setRevision] = useState(0);
  const [notice, setNotice] = useState('');
  const open = event?.status === 'OPEN';

  useEffect(() => {
    if (!open) return;
    let request: AbortController | undefined;
    const timer = window.setInterval(async () => {
      request?.abort();
      const controller = new AbortController();
      request = controller;
      try {
        const fresh = await api<PublicEvent>(path, { public: true, signal: controller.signal });
        if (!controller.signal.aborted) setData(fresh);
      } catch {
        // Keep the last event state when a background refresh fails.
      }
    }, GUEST_REFRESH_MS);
    return () => { window.clearInterval(timer); request?.abort(); };
  }, [open, path, setData]);

  if (error instanceof ApiError && error.status === 404) return <main className="guest-main">
    <section className="guest-card guest-state"><h1>האירוע לא נמצא</h1><p>כדאי לבדוק שקיבלתם את הקישור הנכון.</p></section>
  </main>;
  if (error) return <main className="guest-main">
    <section className="guest-card guest-state">
      <h1>לא הצלחנו לטעון את האירוע</h1><p role="alert">{NETWORK_ERROR}</p>
      <button type="button" onClick={onRetry}>ניסיון חוזר</button>
    </section>
  </main>;
  if (!event) return <main className="guest-main"><div className="guest-hero skeleton" aria-hidden="true" /><Loading /></main>;

  return <main className="guest-main">
    <GuestHero event={event} />
    {event.status === 'DRAFT' && <section className="guest-card guest-state">
      <h2>האירוע עוד לא נפתח</h2><p>כשהאירוע ייפתח, תוכלו להעלות כאן תמונות.</p>
    </section>}
    {event.status === 'CLOSED' && <section className="guest-card guest-state">
      <h2>האלבום של האירוע</h2><p>תודה שחגגתם איתנו ושיתפתם את הרגעים היפים.</p>
    </section>}
    {notice && <p role="alert" className="guest-card error">{notice}</p>}
    {open && <GuestSession slug={slug} path={path} limit={event.uploadLimitPerGuest}
      onBatchComplete={() => setRevision(value => value + 1)} onClosed={() => {
        setNotice('האירוע נסגר ולא ניתן להעלות תמונות נוספות.');
        setData(current => current && { ...current, status: 'CLOSED' });
      }} />}
    {event.status !== 'DRAFT' && <GuestGallery path={path} live={open} revision={revision} />}
  </main>;
}

function GuestSession({ slug, path, limit, onBatchComplete, onClosed }: {
  slug: string; path: string; limit: number; onBatchComplete: () => void; onClosed: () => void;
}) {
  const key = guestTokenKey(slug);
  const [token, setToken] = useState(() => localStorage.getItem(key));
  const [guest, setGuest] = useState<Guest>();
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (!token) return;
    const controller = new AbortController();
    guestProfile(path, token, controller.signal).then(profile => {
      if (!controller.signal.aborted) setGuest(profile);
    }).catch((reason: unknown) => {
      if (controller.signal.aborted) return;
      if (reason instanceof ApiError && reason.status === 401) {
        if (localStorage.getItem(key) === token) localStorage.removeItem(key);
        setGuest(undefined);
        setToken(null);
        setNotice('ההרשמה פגה. יש להירשם שוב.');
      } else {
        setError(NETWORK_ERROR);
      }
    });
    return () => controller.abort();
  }, [attempt, key, path, token]);

  function onRejection(reason: 'token' | 'quota' | 'closed') {
    if (reason === 'closed') onClosed();
    if (reason === 'quota') {
      setGuest(current => current && { ...current, remaining: 0 });
      setNotice('הגעת למגבלת התמונות לאירוע.');
      setAttempt(value => value + 1);
    }
    if (reason === 'token') {
      if (localStorage.getItem(key) === token) localStorage.removeItem(key);
      setGuest(undefined);
      setToken(null);
      setNotice('ההרשמה פגה. יש להירשם שוב.');
    }
  }

  return <>
    {notice && <p className="guest-card" role="status">{notice}</p>}
    {!token ? <Registration path={path} onRegister={value => {
      localStorage.setItem(key, value);
      setNotice('');
      setError('');
      setToken(value);
    }} /> : !guest ? error ? <section className="guest-card guest-state">
      <p role="alert" className="error">{error}</p>
      <button type="button" onClick={() => { setError(''); setAttempt(value => value + 1); }}>ניסיון חוזר</button>
    </section> : <Loading /> : <>
      <GuestUploads path={path} token={token} name={guest.name} remaining={guest.remaining} limit={limit}
        onSuccess={remaining => setGuest(current => current && {
          ...current, remaining: Math.min(current.remaining, remaining),
        })}
        onRejection={onRejection} onBatchComplete={onBatchComplete} />
    </>}
  </>;
}

function Registration({ path, onRegister }: { path: string; onRegister: (token: string) => void }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  async function register(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    const name = String(fields.get('name')).trim();
    const email = String(fields.get('email')).trim();
    if (!name) { setError('יש להזין שם.'); return; }
    setBusy(true);
    setError('');
    try {
      const result = await api<{ guestToken: string }>(path + '/guests', {
        method: 'POST', public: true, body: { name, ...(email && { email }) },
      });
      onRegister(result.guestToken);
    } catch (reason) {
      setError(reason instanceof ApiError && reason.status === 400
        ? 'יש לבדוק שהשם וכתובת הדוא״ל תקינים.' : NETWORK_ERROR);
    } finally {
      setBusy(false);
    }
  }
  return <section className="guest-card guest-register">
    <h2>מצטרפים לאלבום</h2>
    <form onSubmit={register}>
      <fieldset disabled={busy}>
        <label>שם<input name="name" autoComplete="name" maxLength={60} required dir="auto" /></label>
        <label>כתובת דוא״ל (רשות)
          <input name="email" type="email" autoComplete="email" maxLength={320} aria-describedby="album-note" />
        </label>
        <small id="album-note">לקבלת האלבום בסוף האירוע.</small>
        <button>הרשמה</button>
      </fieldset>
      {error && <p role="alert" className="error">{error}</p>}
    </form>
  </section>;
}
