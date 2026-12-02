import { useState } from 'react';
import type { FormEvent } from 'react';
import { Navigate, useOutletContext } from 'react-router-dom';
import { api } from './api';
import type { Host, User } from './api';
import { ErrorMessage, Loading, useResource } from './ui';

const path = '/admin/hosts';

export function HostsPage() {
  const user = useOutletContext<User>();
  return user.role === 'SUPER_ADMIN' ? <HostManager /> : <Navigate to="/events" replace />;
}

function HostManager() {
  const { data, setData, error } = useResource<Host[]>(path);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<unknown>();

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const fields = new FormData(form);
    setBusy(true);
    setActionError(undefined);
    try {
      const host = await api<Host>(path, {
        method: 'POST', body: { email: fields.get('email'), password: fields.get('password') },
      });
      setData(current => [...(current ?? []), host].sort((a, b) => a.email.localeCompare(b.email)));
      form.reset();
    } catch (reason) {
      setActionError(reason);
    } finally {
      setBusy(false);
    }
  }

  async function toggle(host: Host) {
    setBusy(true);
    setActionError(undefined);
    try {
      const updated = await api<Host>(`${path}/${host.id}/enabled`, {
        method: 'PATCH', body: { enabled: !host.enabled },
      });
      setData(current => current?.map(item => item.id === updated.id ? updated : item));
    } catch (reason) {
      setActionError(reason);
    } finally {
      setBusy(false);
    }
  }

  return <>
    <h1>ניהול מארחים</h1>
    <ErrorMessage error={error} />
    {!data && !error && <Loading />}
    {data && <>
      <section><h2>יצירת מארח</h2>
        <form onSubmit={create}>
          <fieldset disabled={busy}>
            <label>כתובת דוא״ל<input name="email" type="email" maxLength={320} required /></label>
            <label>סיסמה ראשונית<input name="password" type="password" autoComplete="new-password" minLength={8} required /></label>
            <button>יצירת מארח</button>
          </fieldset>
        </form>
      </section>
      <ErrorMessage error={actionError} />
      <section><h2>מארחים</h2>
        {data.length === 0 ? <p>אין עדיין מארחים.</p> : <ul className="cards">{data.map(host => <li key={host.id}>
          <bdi>{host.email}</bdi>
          <p>{host.enabled ? 'פעיל' : 'מושבת'}</p>
          <button type="button" disabled={busy} onClick={() => void toggle(host)}>
            {host.enabled ? 'השבתה' : 'הפעלה'}
          </button>
        </li>)}</ul>}
      </section>
    </>}
  </>;
}
