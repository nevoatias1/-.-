import { useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { api, apiBlob, ApiError } from './api';
import type { EventDetails } from './api';
import { saveBlob } from './downloads';
import { GalleryImage } from './GuestGallery';
import type { GalleryPhoto } from './guestApi';
import { Loading } from './ui';

export type EventStats = { guestCount: number; photoCount: number; guestsWithEmail: number; emailsSent: number };
type HostPhoto = GalleryPhoto & { deleted: boolean };
type PhotoPage = { items: HostPhoto[]; hasNext: boolean };

const statLabels: Record<keyof EventStats, string> = {
  guestCount: 'אורחים', photoCount: 'תמונות', guestsWithEmail: 'אורחים עם דוא״ל', emailsSent: 'הודעות שנשלחו',
};
const statKeys = Object.keys(statLabels) as (keyof EventStats)[];

export function HostPhotos({ path, event, children }: { path: string; event: EventDetails; children: ReactNode }) {
  const [stats, setStats] = useState<EventStats>();
  const [statsError, setStatsError] = useState(false);
  const [revision, setRevision] = useState(0);
  const [trackEmail, setTrackEmail] = useState(false);
  const refresh = () => setRevision(value => value + 1);

  useEffect(() => {
    const controller = new AbortController();
    let pending = false;
    async function load() {
      if (pending) return;
      pending = true;
      try {
        const result = await api<EventStats>(path + '/stats', { signal: controller.signal });
        if (!controller.signal.aborted) { setStats(result); setStatsError(false); }
      } catch {
        if (!controller.signal.aborted) setStatsError(true);
      } finally { pending = false; }
    }
    void load();
    const timer = trackEmail && event.status === 'CLOSED' ? window.setInterval(() => void load(), 10_000) : undefined;
    return () => { controller.abort(); window.clearInterval(timer); };
  }, [path, revision, trackEmail, event.status]);

  return <>
    <section className="host-panel" id="event-photos">
      <h2>ניהול תמונות</h2>
      {stats ? <dl className="event-stats">{statKeys.map(key => <div key={key}>
        <dt>{statLabels[key]}</dt><dd>{stats[key]}</dd>
      </div>)}</dl> : !statsError && <Loading />}
      {statsError && <p className="error" role="alert">לא הצלחנו לטעון את נתוני האלבום.{' '}
        <button type="button" className="secondary-button" onClick={refresh}>ניסיון חוזר</button>
      </p>}
      <ModerationGrid path={path} onChanged={refresh} />
    </section>
    <section className="host-panel" id="event-share">
      <h2>שיתוף ושליחה</h2>
      {children}
      <AlbumActions path={path} event={event} stats={stats} onQueued={count => {
        if (count > 0) setTrackEmail(true);
        refresh();
      }} />
    </section>
  </>;
}

function AlbumActions({ path, event, stats, onQueued }: {
  path: string; event: EventDetails; stats?: EventStats; onQueued: (count: number) => void;
}) {
  const [zipBusy, setZipBusy] = useState(false);
  const [zipError, setZipError] = useState('');
  const [mailBusy, setMailBusy] = useState(false);
  const [mailError, setMailError] = useState('');
  const [queued, setQueued] = useState<number>();

  async function download() {
    setZipBusy(true);
    setZipError('');
    try {
      const file = await apiBlob(path + '/photos.zip');
      const name = event.name.replace(/[<>:"/\\|?*]/g, '_').trim() || 'תמונות';
      saveBlob(file, name + '.zip');
    } catch {
      setZipError('לא הצלחנו להוריד את קובץ ה־ZIP.');
    } finally {
      setZipBusy(false);
    }
  }

  async function mail() {
    if (!stats || !window.confirm(`ל־${stats.guestsWithEmail} אורחים יש כתובת דוא״ל. לשלוח את האלבום למי שטרם קיבל אותו?`)) return;
    setMailBusy(true);
    setMailError('');
    setQueued(undefined);
    try {
      const result = await api<{ queued: number }>(path + '/send-album', { method: 'POST' });
      setQueued(result.queued);
      onQueued(result.queued);
    } catch (error) {
      setMailError(error instanceof ApiError && error.status === 503
        ? error.message.includes('queue is full') ? 'תור הדוא״ל מלא. אפשר לנסות שוב מאוחר יותר.'
          : 'שליחת האלבום בדוא״ל אינה זמינה כרגע.'
        : 'לא הצלחנו להתחיל את שליחת האלבום. אפשר לנסות שוב.');
    } finally {
      setMailBusy(false);
    }
  }

  return <>
    <div className="actions">
      <button type="button" className="secondary-button" disabled={zipBusy} onClick={() => void download()}>
        {zipBusy ? 'מכינים את התמונות להורדה…' : 'הורדת כל התמונות (ZIP)'}
      </button>
      <button type="button" className="secondary-button" disabled={event.status !== 'CLOSED' || !stats || mailBusy} onClick={() => void mail()}>
        {mailBusy ? 'מכינים את השליחה…' : 'שליחת האלבום בדוא״ל'}
      </button>
    </div>
    {event.status !== 'CLOSED' && <p>אפשר לשלוח את האלבום לאחר סגירת האירוע.</p>}
    {zipError && <p className="error" role="alert">{zipError}</p>}
    {mailError && <p className="error" role="alert">{mailError}</p>}
    {queued !== undefined && <p role="status">{queued ? `האלבום יישלח בדוא״ל ל־${queued} אורחים.` : 'אין אורחים שממתינים לקבלת האלבום.'}</p>}
  </>;
}

function ModerationGrid({ path, onChanged }: { path: string; onChanged: () => void }) {
  const [includeDeleted, setIncludeDeleted] = useState(false);
  const [page, setPage] = useState(0);
  const [data, setData] = useState<PhotoPage>();
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(true);
  const [mutating, setMutating] = useState(false);
  const [loadError, setLoadError] = useState(false);
  const [actionError, setActionError] = useState('');
  const [notice, setNotice] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    setBusy(true);
    setLoadError(false);
    api<PhotoPage>(path + `/photos?page=${page}&size=20&includeDeleted=${includeDeleted}`, { signal: controller.signal })
      .then(result => {
        if (controller.signal.aborted) return;
        if (!result.items.length && page > 0) setPage(page - 1);
        else setData(result);
      }).catch(() => { if (!controller.signal.aborted) setLoadError(true); })
      .finally(() => { if (!controller.signal.aborted) setBusy(false); });
    return () => controller.abort();
  }, [includeDeleted, page, path, revision]);

  async function moderate(photo: HostPhoto) {
    if (!photo.deleted && !window.confirm('להסיר את התמונה מהגלריה? אפשר לשחזר אותה אחר כך.')) return;
    setMutating(true);
    setActionError('');
    setNotice('');
    const endpoint = path + '/photos/' + encodeURIComponent(photo.id);
    try {
      await api<void>(photo.deleted ? endpoint + '/restore' : endpoint, { method: photo.deleted ? 'POST' : 'DELETE' });
      setBusy(true);
      setRevision(value => value + 1);
      onChanged();
      setNotice(photo.deleted ? 'התמונה שוחזרה.' : 'התמונה הוסרה מהגלריה.');
    } catch {
      setActionError('לא הצלחנו לעדכן את התמונה.');
    } finally {
      setMutating(false);
    }
  }

  return <>
    <label className="deleted-toggle"><input type="checkbox" checked={includeDeleted} disabled={mutating}
      onChange={e => { setBusy(true); setIncludeDeleted(e.target.checked); setPage(0); }} /> הצגת תמונות שהוסרו מהגלריה</label>
    {notice && <p role="status">{notice}</p>}
    {actionError && <p role="alert" className="error">{actionError}</p>}
    {busy ? <Loading /> : loadError ? <p role="alert">לא הצלחנו לטעון את התמונות.{' '}
      <button type="button" onClick={() => setRevision(value => value + 1)}>ניסיון חוזר</button>
    </p> : data?.items.length ? <ul className="guest-grid moderation-grid">{data.items.map(photo => <li key={photo.id}>
      <div className="moderation-image"><GalleryImage photo={photo} /></div>
      <bdi>{photo.guestName}</bdi>
      {photo.deleted && <p>הוסרה מהגלריה</p>}
      <button type="button" disabled={mutating} onClick={() => void moderate(photo)}>
        {photo.deleted ? 'שחזור תמונה' : 'הסרה מהגלריה'}
      </button>
    </li>)}</ul> : <p>אין תמונות להצגה.</p>}
    {!busy && !loadError && (page > 0 || data?.hasNext) && <div className="actions">
      <button type="button" disabled={page === 0 || mutating} onClick={() => { setBusy(true); setPage(page - 1); }}>העמוד הקודם</button>
      <span>עמוד {page + 1}</span>
      <button type="button" disabled={!data?.hasNext || mutating} onClick={() => { setBusy(true); setPage(page + 1); }}>העמוד הבא</button>
    </div>}
  </>;
}
