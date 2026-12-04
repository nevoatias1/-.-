import { useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { guestUrl } from './api';
import { mobileShareAvailable } from './downloads';
import { useGuestQr } from './useGuestQr';

export function GuestLink({ slug, eventName, eventId }: { slug: string; eventName: string; eventId: string }) {
  const url = guestUrl(slug);
  const text = `אלבום התמונות של ${eventName}`;
  const whatsappUrl = 'https://wa.me/?text=' + encodeURIComponent(text + '\n' + url);
  const qr = useGuestQr(url);
  const [notice, setNotice] = useState('');
  const link = useRef<HTMLAnchorElement>(null);

  async function share() {
    try {
      await navigator.share({ text, url });
    } catch (error) {
      if (!(error instanceof DOMException && error.name === 'AbortError')) {
        setNotice('לא הצלחנו לשתף. אפשר להעתיק את הקישור.');
      }
    }
  }

  async function copy() {
    try {
      await navigator.clipboard.writeText(url);
      setNotice('הקישור הועתק.');
    } catch {
      if (link.current) {
        const range = document.createRange();
        range.selectNodeContents(link.current);
        const selection = window.getSelection();
        selection?.removeAllRanges();
        selection?.addRange(range);
      }
      setNotice('אפשר להעתיק ידנית את הקישור המסומן.');
    }
  }

  return <section>
    <h2>קישור לאורחים</h2>
    <p><a ref={link} href={url} dir="ltr">{url}</a></p>
    <div className="actions">
      <a className="button" href={whatsappUrl} target="_blank" rel="noopener noreferrer">שיתוף בוואטסאפ</a>
      {mobileShareAvailable() && <button type="button" onClick={() => void share()}>שיתוף אלבום</button>}
      <button type="button" onClick={() => void copy()}>העתקת קישור</button>
      {qr?.png && <a className="button" href={qr.png} download="event-qr.png">הורדת QR כ־PNG</a>}
      <Link className="button" to={`/events/${eventId}/print`}>הדפסת כרטיסי QR</Link>
    </div>
    {notice && <p role="status">{notice}</p>}
    {qr?.error && <p role="alert">לא הצלחנו ליצור את קוד ה־QR.</p>}
    {qr?.png && <img className="qr" src={qr.png} width={320} height={320} alt="קוד QR לקישור לאורחים" />}
  </section>;
}
