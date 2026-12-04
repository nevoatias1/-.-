import { useEffect, useRef, useState } from 'react';
import { api } from './api';
import type { GalleryPage, GalleryPhoto } from './guestApi';
import { PhotoDownload } from './PhotoDownload';

const PAGE_SIZE = 20;
const REFRESH_MS = 20_000;

export function GuestGallery({ path, live, revision }: { path: string; live: boolean; revision: number }) {
  const [photos, setPhotos] = useState<GalleryPhoto[]>();
  const [hasNext, setHasNext] = useState(false);
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState(false);
  const [selected, setSelected] = useState<GalleryPhoto>();
  const [retry, setRetry] = useState(0);
  const pages = useRef(1);
  const [requested, setRequested] = useState(1);
  useEffect(() => {
    const controller = new AbortController();
    let fetching = false;
    async function refresh(count: number) {
      if (fetching) return;
      fetching = true;
      setBusy(true);
      try {
        const items = new Map<string, GalleryPhoto>();
        for (let page = 0; page < count; page++) {
          const result = await api<GalleryPage>(path + '/photos?page=' + page + '&size=' + PAGE_SIZE,
            { public: true, signal: controller.signal });
          if (controller.signal.aborted) return;
          for (const photo of result.items) items.set(photo.id, photo);
          if (!result.hasNext || page === count - 1) {
            pages.current = page + 1;
            setHasNext(result.hasNext);
            setPhotos([...items.values()]);
            setError(false);
            break;
          }
        }
      } catch {
        if (!controller.signal.aborted) setError(true);
      } finally {
        fetching = false;
        if (!controller.signal.aborted) setBusy(false);
      }
    }
    void refresh(requested);
    const timer = live ? window.setInterval(() => void refresh(pages.current), REFRESH_MS) : undefined;
    return () => { controller.abort(); window.clearInterval(timer); };
  }, [live, path, requested, revision, retry]);

  return <section className="guest-gallery" aria-label="גלריית תמונות">
    <h2>גלריית תמונות</h2>
    {error && <p className="error" role="alert">לא ניתן לטעון את התמונות.{' '}
      <button type="button" disabled={busy} onClick={() => setRetry(value => value + 1)}>ניסיון חוזר</button>
    </p>}
    {!photos && busy && <div role="status" aria-label="טוענים תמונות">
      <div className="guest-grid" aria-hidden="true">
        {Array.from({ length: 4 }, (_, index) => <div className="gallery-skeleton skeleton" key={index} />)}
      </div>
    </div>}
    {photos?.length === 0 && <div className="guest-card guest-state gallery-empty">
      <img src="/favicon.svg" width="44" height="44" alt="" />
      <p>אין עדיין תמונות.</p>
      {live && <p>התמונות שתעלו יופיעו כאן.</p>}
    </div>}
    {!!photos?.length && <ul className="guest-grid">{photos.map(photo => <li key={photo.id}>
      <button type="button" aria-label={`תמונה מאת ${photo.guestName}`} onClick={() => setSelected(photo)}>
        <GalleryImage photo={photo} />
      </button>
      <bdi>{photo.guestName}</bdi>
    </li>)}</ul>}
    {hasNext && <button type="button" disabled={busy} onClick={() => setRequested(pages.current + 1)}>טעינת תמונות נוספות</button>}
    {selected && <PhotoDialog photo={selected} onClose={() => setSelected(undefined)} />}
  </section>;
}

export function GalleryImage({ photo }: { photo: GalleryPhoto }) {
  const [failed, setFailed] = useState(false);
  return failed ? <span className="guest-image-unavailable">התמונה אינה זמינה</span>
    : <img src={photo.url} alt={`תמונה מאת ${photo.guestName}`} loading="lazy" onError={() => setFailed(true)} />;
}

function PhotoDialog({ photo, onClose }: { photo: GalleryPhoto; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const element = dialog.current;
    element?.showModal();
    return () => element?.close();
  }, []);
  return <dialog ref={dialog} className="guest-photo-dialog" aria-label={`תמונה מאת ${photo.guestName}`}
    onCancel={event => { event.preventDefault(); onClose(); }}>
    <div className="actions">
      <button type="button" onClick={onClose}>סגירה</button>
      <PhotoDownload key={photo.id} photo={photo} />
    </div>
    <GalleryImage photo={photo} />
    <bdi>{photo.guestName}</bdi>
  </dialog>;
}
