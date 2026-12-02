import { useEffect, useState } from 'react';
import { mobileShareAvailable, saveBlob } from './downloads';
import type { GalleryPhoto } from './guestApi';

const extensions: Record<string, string> = {
  'image/jpeg': 'jpg', 'image/png': 'png', 'image/webp': 'webp',
};

export function PhotoDownload({ photo }: { photo: GalleryPhoto }) {
  const [file, setFile] = useState<File | null>();
  const [sharing, setSharing] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    // Prepare the file before the tap so Web Share still has a user gesture.
    fetch(photo.url, { signal: controller.signal }).then(async response => {
      if (!response.ok) throw new Error('photo unavailable');
      const blob = await response.blob();
      const extension = extensions[blob.type];
      if (!extension || !blob.size) throw new Error('photo format unavailable');
      if (!controller.signal.aborted) setFile(new File([blob], 'photo-' + photo.id + '.' + extension, { type: blob.type }));
    }).catch(() => { if (!controller.signal.aborted) setFile(null); });
    return () => controller.abort();
  }, [photo.id, photo.url]);

  async function save() {
    if (!file) return;
    const share = { files: [file] };
    if (mobileShareAvailable() && navigator.canShare?.(share)) {
      setSharing(true);
      try {
        await navigator.share(share);
        return;
      } catch (error) {
        if (error instanceof DOMException && error.name === 'AbortError') return;
      } finally {
        setSharing(false);
      }
    }
    saveBlob(file, file.name);
  }

  if (file === null) return <a className="button" href={photo.url} target="_blank" rel="noopener noreferrer">פתיחת התמונה בלשונית חדשה</a>;
  return <button type="button" disabled={!file || sharing} onClick={() => void save()}>
    {file ? 'שמירת תמונה' : 'מכין תמונה לשמירה…'}
  </button>;
}
