import { useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { guestUrl } from './api';
import { mobileShareAvailable } from './downloads';
import { useGuestQr } from './useGuestQr';

export function GuestQr({ slug, eventId }: { slug: string; eventId: string }) {
  const qr = useGuestQr(guestUrl(slug));
  return <section className="host-panel" id="guest-qr">
    <h2>סריקה והדפסה</h2>
    <div className="host-qr-layout">
      {qr?.png && <img className="qr" src={qr.png} width={320} height={320} alt="קוד סריקה לקישור לאורחים" />}
      <div>
        <p>הדפיסו כרטיסים לשולחנות כדי שהאורחים יוכלו לסרוק את הקוד ולהגיע לאלבום.</p>
        <div className="actions">
          <Link className="button" to={`/events/${eventId}/print`}>הדפסת כרטיסי QR</Link>
          {qr?.png && <a className="button secondary-button" href={qr.png} download="event-qr.png">הורדת תמונת הקוד</a>}
        </div>
        {qr?.error && <p role="alert" className="error">לא הצלחנו ליצור את קוד הסריקה.</p>}
      </div>
    </div>
  </section>;
}

export function GuestShare({ slug, eventName }: { slug: string; eventName: string }) {
  const url = guestUrl(slug);
  const text = `אלבום התמונות של ${eventName}`;
  const whatsappUrl = 'https://wa.me/?text=' + encodeURIComponent(text + '\n' + url);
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

  return <div className="guest-share">
    <p className="guest-share-link"><a ref={link} href={url} dir="ltr">{url}</a></p>
    <div className="actions">
      <a className="button" href={whatsappUrl} target="_blank" rel="noopener noreferrer">שיתוף בוואטסאפ</a>
      {mobileShareAvailable() && <button type="button" onClick={() => void share()}>שיתוף אלבום</button>}
      <button type="button" className="secondary-button" onClick={() => void copy()}>העתקת קישור</button>
    </div>
    {notice && <p role="status">{notice}</p>}
  </div>;
}
