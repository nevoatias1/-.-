import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, Navigate, NavLink, Outlet, Route, Routes, useNavigate } from 'react-router-dom';
import { api, ApiError, clearToken, getToken, saveToken } from './api';
import type { User } from './api';
import { EventPage, EventsPage, NewEventPage } from './Events';
import { GuestPage } from './GuestPage';
import { EventPrintPage } from './EventPrintPage';
import { HostsPage } from './Hosts';
import { ToastProvider, useToast } from './Toast';
import { Brand, ErrorMessage, Loading, useResource } from './ui';

function Login() {
  const navigate = useNavigate();
  const notify = useToast();
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    setBusy(true);
    try {
      const result = await api<{ token: string; user: User }>('/auth/login', {
        method: 'POST', public: true,
        body: { email: fields.get('email'), password: fields.get('password') },
      });
      saveToken(result.token);
      notify('נכנסתם בהצלחה.');
      navigate('/events', { replace: true });
    } catch (reason) {
      notify(reason instanceof ApiError && reason.status === 401
        ? 'כתובת הדוא״ל או הסיסמה שגויות.'
        : reason instanceof ApiError && reason.status === 429
          ? 'היו יותר מדי ניסיונות כניסה. נסו שוב בעוד כמה דקות.'
          : 'לא הצלחנו להיכנס. אפשר לנסות שוב.', 'error');
    } finally {
      setBusy(false);
    }
  }

  if (getToken()) return <Navigate to="/events" replace />;
  return <main className="login-page">
    <Brand />
    <h1>כניסה לניהול אירועים</h1>
    <form onSubmit={submit}>
      <label>כתובת דוא״ל<input name="email" type="email" autoComplete="username" required /></label>
      <label>סיסמה<input name="password" type="password" autoComplete="current-password" required /></label>
      <button disabled={busy}>{busy ? 'נכנסים…' : 'כניסה'}</button>
    </form>
  </main>;
}

function Workspace() {
  const { data: user, error } = useResource<User>('/auth/me');
  const navigate = useNavigate();

  function logout() {
    clearToken();
    navigate('/login', { replace: true });
  }

  return <>
    <header className="workspace-header"><nav aria-label="ניווט ראשי">
      <Link className="brand-link" to="/events"><Brand /></Link>
      <NavLink to="/events">אירועים</NavLink>
      {user?.role === 'SUPER_ADMIN' && <NavLink to="/admin/hosts">ניהול מארחים</NavLink>}
      <button type="button" onClick={logout}>יציאה</button>
    </nav></header>
    <main className="host-main">{error ? <ErrorMessage error={error} /> : user ? <Outlet context={user} /> : <Loading />}</main>
  </>;
}

function Protected() {
  return getToken() ? <Workspace /> : <Navigate to="/login" replace />;
}

export function App() {
  return <ToastProvider><Routes>
    <Route path="/" element={<Navigate to="/events" replace />} />
    <Route path="/login" element={<Login />} />
    <Route path="/e/:slug" element={<GuestPage />} />
    <Route element={<Protected />}>
      <Route path="/events" element={<EventsPage />} />
      <Route path="/events/new" element={<NewEventPage />} />
      <Route path="/events/:id" element={<EventPage />} />
      <Route path="/events/:id/print" element={<EventPrintPage />} />
      <Route path="/admin/hosts" element={<HostsPage />} />
    </Route>
    <Route path="*" element={<main><h1>הדף לא נמצא</h1><Link to="/">לדף הבית</Link></main>} />
  </Routes></ToastProvider>;
}
