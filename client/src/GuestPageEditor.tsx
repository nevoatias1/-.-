import { useEffect, useRef, useState } from 'react';
import { api, ApiError, guestUrl } from './api';
import type { EventDetails } from './api';
import { compressPhoto } from './compressPhoto';
import { useToast } from './Toast';

const GREETING_LIMIT = 300;
const COVER_LIMITS = { maxSide: 2400, maxBytes: 1_500_000 };

type GuestPageFields = Pick<EventDetails, 'greeting' | 'coverUrl'>;

export function GuestPageEditor({ path, event, onChange }: {
  path: string; event: EventDetails; onChange: (fields: Partial<GuestPageFields>) => void;
}) {
  const notify = useToast();
  const [greeting, setGreeting] = useState(event.greeting ?? '');
  const [savingGreeting, setSavingGreeting] = useState(false);
  const [cover, setCover] = useState<{ file: Blob; url: string }>();
  const [coverBusy, setCoverBusy] = useState<'preparing' | 'uploading' | 'removing'>();
  const [brokenUrl, setBrokenUrl] = useState<string>();
  const active = useRef<AbortController | null>(null);

  useEffect(() => () => active.current?.abort(), []);
  useEffect(() => () => {
    if (cover) URL.revokeObjectURL(cover.url);
  }, [cover]);

  async function saveGreeting(value: string | null) {
    setSavingGreeting(true);
    try {
      const saved = await api<EventDetails>(path, { method: 'PATCH', body: { greeting: value } });
      onChange({ greeting: saved.greeting });
      setGreeting(saved.greeting ?? '');
      notify(saved.greeting ? 'הברכה נשמרה.' : 'הברכה הוסרה.');
    } catch {
      notify('לא הצלחנו לשמור את הברכה. אפשר לנסות שוב.', 'error');
    } finally {
      setSavingGreeting(false);
    }
  }

  async function prepareCover(file: File) {
    const controller = new AbortController();
    active.current = controller;
    setCoverBusy('preparing');
    try {
      const compressed = await compressPhoto(file, controller.signal, COVER_LIMITS);
      if (!controller.signal.aborted) setCover({ file: compressed, url: URL.createObjectURL(compressed) });
    } catch {
      if (!controller.signal.aborted) notify('לא הצלחנו לפתוח את התמונה. בחרו תמונה אחרת, למשל JPEG או PNG.', 'error');
    } finally {
      if (!controller.signal.aborted) setCoverBusy(undefined);
    }
  }

  async function saveCover(file: Blob | null) {
    const controller = new AbortController();
    active.current = controller;
    setCoverBusy(file ? 'uploading' : 'removing');
    try {
      let coverUrl = null;
      if (file) {
        const body = new FormData();
        body.append('file', file, 'cover.jpg');
        const saved = await api<{ coverUrl: string }>(path + '/cover', { method: 'PUT', body, signal: controller.signal });
        coverUrl = saved.coverUrl;
      } else {
        await api<void>(path + '/cover', { method: 'DELETE', signal: controller.signal });
      }
      onChange({ coverUrl });
      setCover(undefined);
      notify(file ? 'תמונת הכיסוי נשמרה.' : 'תמונת הכיסוי הוסרה.');
    } catch (error) {
      if (!controller.signal.aborted) notify(error instanceof ApiError && error.status === 413
        ? 'התמונה גדולה מדי. בחרו תמונה אחרת.'
        : 'לא הצלחנו לעדכן את תמונת הכיסוי. אפשר לנסות שוב.', 'error');
    } finally {
      if (!controller.signal.aborted) setCoverBusy(undefined);
    }
  }

  const image = cover?.url ?? event.coverUrl;
  return <section className="host-panel" id="guest-page">
    <div className="heading">
      <h2>עמוד האורחים</h2>
      <a className="button secondary-button" href={guestUrl(event.publicSlug)} target="_blank" rel="noopener noreferrer">
        צפייה כאורחים <span aria-hidden="true">↗</span><span className="sr-only"> (נפתח בלשונית חדשה)</span>
      </a>
    </div>
    <div className="host-editor-grid">
      <form onSubmit={e => { e.preventDefault(); void saveGreeting(greeting.trim() || null); }}>
        <label htmlFor="event-greeting">ברכה לאורחים</label>
        <textarea id="event-greeting" rows={4} dir="auto" value={greeting} disabled={savingGreeting}
          aria-describedby="greeting-help greeting-count"
          onChange={e => setGreeting(Array.from(e.target.value).slice(0, GREETING_LIMIT).join(''))} />
        <div className="heading field-note">
          <small id="greeting-help">הברכה תופיע מתחת לשם האירוע.</small>
          <small id="greeting-count" dir="ltr">{Array.from(greeting).length}/{GREETING_LIMIT}</small>
        </div>
        <div className="actions">
          <button disabled={savingGreeting || greeting === (event.greeting ?? '')}>שמירת ברכה</button>
          {(event.greeting || greeting) && <button type="button" className="secondary-button" disabled={savingGreeting}
            onClick={() => event.greeting ? void saveGreeting(null) : setGreeting('')}>ניקוי ברכה</button>}
        </div>
      </form>
      <div className="host-cover">
        <h3>תמונת כיסוי</h3>
        <div className="host-cover-preview">
          {image && image !== brokenUrl
            ? <img key={image} src={image} alt={cover ? 'תצוגה מקדימה של התמונה שנבחרה' : 'תמונת הכיסוי הנוכחית'}
              onError={() => setBrokenUrl(image)} />
            : <span>{image ? 'לא ניתן להציג את תמונת הכיסוי' : 'טרם נוספה תמונת כיסוי'}</span>}
        </div>
        <label htmlFor="cover-image">{event.coverUrl ? 'בחירת תמונה חלופית' : 'בחירת תמונת כיסוי'}</label>
        <input id="cover-image" type="file" accept="image/*" disabled={!!coverBusy}
          onChange={e => {
            const file = e.currentTarget.files?.[0];
            e.currentTarget.value = '';
            if (file) void prepareCover(file);
          }} />
        {coverBusy && <p role="status">{coverBusy === 'preparing' ? 'מכינים תצוגה מקדימה…'
          : coverBusy === 'uploading' ? 'מעלים את התמונה…' : 'מסירים את התמונה…'}</p>}
        <div className="actions">
          {cover && <>
            <button type="button" disabled={!!coverBusy} onClick={() => void saveCover(cover.file)}>שמירת תמונת כיסוי</button>
            <button type="button" className="secondary-button" disabled={!!coverBusy}
              onClick={() => setCover(undefined)}>ביטול בחירה</button>
          </>}
          {event.coverUrl && !cover && <button type="button" className="secondary-button" disabled={!!coverBusy}
            onClick={() => { if (window.confirm('להסיר את תמונת הכיסוי מעמוד האורחים?')) void saveCover(null); }}>
            הסרת תמונת כיסוי
          </button>}
        </div>
      </div>
    </div>
  </section>;
}
