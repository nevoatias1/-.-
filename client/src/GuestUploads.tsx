import { useEffect, useRef, useState } from 'react';
import { ApiError } from './api';
import { compressPhoto } from './compressPhoto';
import { uploadPhoto } from './guestApi';

type Upload = {
  id: number; name: string; file?: File; progress: number;
  stage: 'queued' | 'compressing' | 'uploading' | 'done' | 'failed';
  error?: string;
};

type Props = {
  path: string; token: string; name: string; remaining: number; limit: number;
  onSuccess: (remaining: number) => void;
  onRejection: (reason: 'token' | 'quota' | 'closed') => void;
  onBatchComplete: () => void;
};

const stageText = {
  queued: 'ממתינה', compressing: 'מכינה תמונה…', uploading: 'מעלה…',
  done: 'הועלתה', failed: 'ההעלאה נכשלה',
};

function rejection(error: unknown) {
  if (!(error instanceof ApiError)) return;
  if (error.status === 401) return 'token';
  if (error.status === 409 && error.message === 'guest upload limit reached') return 'quota';
  if (error.status === 409 && error.message === 'event is not open') return 'closed';
}

export function GuestUploads({ path, token, name, remaining, limit, onSuccess, onRejection, onBatchComplete }: Props) {
  const [uploads, setUploads] = useState<Upload[]>([]);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const number = useRef(0);
  const active = useRef<AbortController | null>(null);
  const picker = useRef<HTMLInputElement>(null);
  useEffect(() => () => active.current?.abort(), []);

  function update(id: number, change: Partial<Upload>) {
    setUploads(current => current.map(item => item.id === id ? { ...item, ...change } : item));
  }

  async function run(batch: Upload[]) {
    if (active.current) return;
    const controller = new AbortController();
    active.current = controller;
    setBusy(true);
    let next = 0;
    let stop: ReturnType<typeof rejection>;
    let saved = false;

    async function worker() {
      while (!controller.signal.aborted && !stop && next < batch.length) {
        const item = batch[next++];
        update(item.id, { stage: 'compressing', error: undefined, progress: 0 });
        let jpeg: Blob;
        try {
          jpeg = await compressPhoto(item.file!, controller.signal);
        } catch {
          if (!controller.signal.aborted) update(item.id, {
            stage: 'failed', error: 'לא ניתן לקרוא את התמונה. אפשר לנסות קובץ JPEG או PNG אחר.',
          });
          continue;
        }
        if (controller.signal.aborted || stop) break;
        try {
          update(item.id, { stage: 'uploading' });
          const result = await uploadPhoto(path, token, jpeg, controller.signal, progress => update(item.id, { progress }));
          saved = true;
          onSuccess(result.remaining);
          update(item.id, { stage: 'done', progress: 100, file: undefined });
        } catch (error) {
          if (controller.signal.aborted) return;
          const reason = rejection(error);
          if (reason === 'closed' || reason === 'token' || !stop) stop = reason;
          const message = stop === 'closed' ? 'האירוע נסגר וההעלאה הופסקה.'
            : stop === 'quota' ? 'הגעת למגבלת התמונות לאירוע.'
            : stop === 'token' ? 'ההרשמה פגה. יש להירשם שוב.'
            : 'לא ניתן היה להעלות את התמונה. אפשר לנסות שוב.';
          update(item.id, { stage: 'failed', error: message });
        }
      }
    }

    try {
      await Promise.all(Array.from({ length: Math.min(2, batch.length) }, worker));
      if (controller.signal.aborted) return;
      if (stop) {
        const ids = new Set(batch.map(item => item.id));
        setUploads(current => current.map(item => ids.has(item.id)
          && (item.stage === 'queued' || item.stage === 'compressing')
          ? { ...item, stage: 'failed', error: 'ההעלאה הופסקה.' } : item));
        onRejection(stop);
      }
      if (saved) onBatchComplete();
    } finally {
      if (!controller.signal.aborted) setBusy(false);
      active.current = null;
    }
  }

  function select(files: FileList | null) {
    if (!files?.length || active.current || remaining <= 0) return;
    const kept = Array.from(files).slice(0, remaining);
    setNotice(files.length > kept.length ? 'רק התמונות הראשונות שמתאימות למכסה יועלו.' : '');
    const batch = kept.map(file => ({
      id: ++number.current, name: file.name, file, progress: 0, stage: 'queued' as const,
    }));
    setUploads(current => [...current, ...batch]);
    void run(batch);
  }

  return <section className="guest-card guest-upload">
    <p className="guest-salutation">שלום, <bdi>{name}</bdi></p>
    <h2>העלאת תמונות</h2>
    <p className="guest-counter" role="status">נותרו <strong>{remaining}</strong> מתוך {limit} תמונות</p>
    <input ref={picker} type="file" accept="image/*" multiple hidden disabled={busy || remaining <= 0}
      onChange={event => { select(event.currentTarget.files); event.currentTarget.value = ''; }} />
    <button type="button" className="guest-upload-button" disabled={busy || remaining <= 0}
      onClick={() => picker.current?.click()}>
      <span aria-hidden="true">＋</span> בחירת תמונות
    </button>
    {notice && <p role="status">{notice}</p>}
    {uploads.length > 0 && <ul className="cards upload-list">{uploads.map(item => <li key={item.id}>
      <bdi>{item.name}</bdi>
      <p>{stageText[item.stage]}</p>
      {(item.stage === 'uploading' || item.stage === 'done') &&
        <progress aria-label={item.name} max={100} value={item.progress} />}
      {item.error && <p className="error">{item.error}</p>}
      {item.stage === 'failed' && <button type="button" disabled={busy || remaining <= 0}
        onClick={() => void run([item])}>ניסיון חוזר</button>}
    </li>)}</ul>}
  </section>;
}
