import { useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { guestUrl } from './api';
import type { EventDetails } from './api';
import { Brand, ErrorMessage, Loading, useResource } from './ui';
import { useGuestQr } from './useGuestQr';
import './qr-print.css';

export function EventPrintPage() {
  const { id = '' } = useParams();
  return <EventPrint key={id} path={'/events/' + encodeURIComponent(id)} />;
}

function EventPrint({ path }: { path: string }) {
  const { data: event, error } = useResource<EventDetails>(path);
  if (error) return <ErrorMessage error={error} />;
  return event ? <PrintSheet event={event} path={path} /> : <Loading />;
}

function shortGreeting(greeting: string | null) {
  const characters = Array.from((greeting ?? '').replace(/\s+/g, ' ').trim());
  return characters.length > 96 ? characters.slice(0, 95).join('').trimEnd() + '…' : characters.join('');
}

function PrintSheet({ event, path }: { event: EventDetails; path: string }) {
  const [count, setCount] = useState(4);
  const sheet = useRef<HTMLDivElement>(null);
  const qr = useGuestQr(guestUrl(event.publicSlug), 768);
  const greeting = shortGreeting(event.greeting) || 'איזה כיף שחוגגים יחד!';

  async function print() {
    const images = sheet.current?.querySelectorAll('img') ?? [];
    await Promise.all([document.fonts.ready, ...Array.from(images, image => image.decode().catch(() => {}))]);
    window.print();
  }

  return <div className="print-view">
    <div className="print-controls">
      <Link to={path}>חזרה לפרטי האירוע</Link>
      <h1>הדפסת כרטיסי QR</h1>
      <fieldset>
        <legend>כרטיסים בדף A4</legend>
        <div className="actions">
          <label><input type="radio" name="cards" checked={count === 4} onChange={() => setCount(4)} /> ארבעה כרטיסים</label>
          <label><input type="radio" name="cards" checked={count === 1} onChange={() => setCount(1)} /> כרטיס אחד</label>
        </div>
      </fieldset>
      <button type="button" disabled={!qr?.png} onClick={() => void print()}>הדפסה או שמירה כ־PDF</button>
      {qr?.error && <p className="error" role="alert">לא הצלחנו ליצור את קוד ה־QR.</p>}
      {!qr && <Loading />}
    </div>
    {qr?.png && <div ref={sheet} className="qr-sheet" data-count={count} aria-label="תצוגה מקדימה של הכרטיסים">
      {Array.from({ length: count }, (_, index) => <article className="qr-card" key={index}>
        <div className="qr-card-heading">
          <h2 dir="auto">{event.name}</h2>
          <p dir="auto">{greeting}</p>
        </div>
        <img className="qr-card-code" src={qr.png} alt="קוד QR לקישור לאורחים" width={768} height={768} />
        <p className="qr-card-instruction">סרקו והעלו עד {event.uploadLimitPerGuest} תמונות מהאירוע</p>
        <footer><Brand /></footer>
      </article>)}
    </div>}
  </div>;
}
