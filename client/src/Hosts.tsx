import { useState } from 'react';
import type { FormEvent } from 'react';
import { Navigate, useOutletContext } from 'react-router-dom';
import { api, ApiError } from './api';
import type { Host, User } from './api';
import { Loading, useResource } from './ui';
import { useToast } from './Toast';

const path = '/admin/hosts';

export function HostsPage() {
  const user = useOutletContext<User>();
  return user.role === 'SUPER_ADMIN' ? <HostManager /> : <Navigate to="/events" replace />;
}

function HostManager() {
  const { data, setData, error } = useResource<Host[]>(path);
  const [busy, setBusy] = useState(false);
  const notify = useToast();

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const fields = new FormData(form);
    setBusy(true);
    try {
      const password = String(fields.get('password'));
      if (new TextEncoder().encode(password).length > 72) {
        notify('הסיסמה ארוכה מדי. בחרו סיסמה קצרה יותר.', 'error');
        return;
      }
      const host = await api<Host>(path, {
        method: 'POST', body: { email: fields.get('email'), password },
      });
      setData(current => [...(current ?? []), host].sort((a, b) => a.email.localeCompare(b.email)));
      form.reset();
      notify('חשבון המארח נוצר בהצלחה.');
    } catch (reason) {
      notify(reason instanceof ApiError && reason.message === 'email already in use'
        ? 'כבר קיים חשבון עם כתובת הדוא״ל הזו.'
        : 'לא הצלחנו ליצור את החשבון. בדקו את הפרטים ונסו שוב.', 'error');
    } finally {
      setBusy(false);
    }
  }

  async function toggle(host: Host) {
    setBusy(true);
    try {
      const updated = await api<Host>(`${path}/${host.id}/enabled`, {
        method: 'PATCH', body: { enabled: !host.enabled },
      });
      setData(current => current?.map(item => item.id === updated.id ? updated : item));
      notify(updated.enabled ? 'הגישה לחשבון הופעלה.' : 'הגישה לחשבון הושבתה.');
    } catch {
      notify('לא הצלחנו לעדכן את החשבון. אפשר לנסות שוב.', 'error');
    } finally {
      setBusy(false);
    }
  }

  return <>
    <h1>ניהול מארחים</h1>
    {error && <p className="error" role="alert">לא הצלחנו לטעון את חשבונות המארחים. אפשר לרענן ולנסות שוב.</p>}
    {!data && !error && <Loading />}
    {data && <>
      <section className="host-panel"><h2>הוספת מארח</h2>
        <form className="host-form" onSubmit={create}>
          <fieldset disabled={busy}>
            <label>כתובת דוא״ל<input name="email" type="email" maxLength={320} required /></label>
            <label>סיסמה ראשונית<input name="password" type="password" autoComplete="new-password" minLength={8} required
              aria-describedby="host-password-help" /></label>
            <small id="host-password-help">לפחות 8 תווים. המארח ייכנס עם כתובת הדוא״ל והסיסמה שתבחרו.</small>
            <button>יצירת חשבון מארח</button>
          </fieldset>
        </form>
      </section>
      <section className="host-panel"><h2>חשבונות מארחים</h2>
        {data.length === 0 ? <p>אין עדיין מארחים.</p> : <ul className="cards">{data.map(host => <li key={host.id}>
          <div className="heading">
            <bdi>{host.email}</bdi>
            <span className={`status-badge ${host.enabled ? 'status-open' : 'status-closed'}`}>{host.enabled ? 'פעיל' : 'מושבת'}</span>
            <button className="secondary-button" type="button" disabled={busy} onClick={() => void toggle(host)}
              aria-label={`${host.enabled ? 'השבתת גישה' : 'הפעלת גישה'} עבור ${host.email}`}>
              {host.enabled ? 'השבתת גישה' : 'הפעלת גישה'}
            </button>
          </div>
        </li>)}</ul>}
      </section>
    </>}
  </>;
}
