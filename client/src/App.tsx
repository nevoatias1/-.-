import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, Navigate, NavLink, Outlet, Route, Routes, useNavigate } from 'react-router-dom';
import { api, clearToken, getToken, saveToken } from './api';
import type { User } from './api';
import { EventPage, EventsPage, NewEventPage } from './Events';
import { GuestPage } from './GuestPage';
import { HostsPage } from './Hosts';
import { ErrorMessage, Loading, useResource } from './ui';

function Login() {
  const navigate = useNavigate();
  const [error, setError] = useState<unknown>();
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    setBusy(true);
    setError(undefined);
    try {
      const result = await api<{ token: string; user: User }>('/auth/login', {
        method: 'POST', public: true,
        body: { email: fields.get('email'), password: fields.get('password') },
      });
      saveToken(result.token);
      navigate('/events', { replace: true });
    } catch (reason) {
      setError(reason);
    } finally {
      setBusy(false);
    }
  }

  if (getToken()) return <Navigate to="/events" replace />;
  return <main>
    <h1>כניסה</h1>
    <form onSubmit={submit}>
      <label>כתובת דוא״ל<input name="email" type="email" autoComplete="username" required /></label>
      <label>סיסמה<input name="password" type="password" autoComplete="current-password" required /></label>
      <button disabled={busy}>כניסה</button>
      <ErrorMessage error={error} />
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
    <header><nav aria-label="ניווט ראשי">
      <NavLink to="/events">אירועים</NavLink>
      {user?.role === 'SUPER_ADMIN' && <NavLink to="/admin/hosts">ניהול מארחים</NavLink>}
      <button type="button" onClick={logout}>יציאה</button>
    </nav></header>
    <main>{error ? <ErrorMessage error={error} /> : user ? <Outlet context={user} /> : <Loading />}</main>
  </>;
}

function Protected() {
  return getToken() ? <Workspace /> : <Navigate to="/login" replace />;
}

export function App() {
  return <Routes>
    <Route path="/" element={<Navigate to="/events" replace />} />
    <Route path="/login" element={<Login />} />
    <Route path="/e/:slug" element={<GuestPage />} />
    <Route element={<Protected />}>
      <Route path="/events" element={<EventsPage />} />
      <Route path="/events/new" element={<NewEventPage />} />
      <Route path="/events/:id" element={<EventPage />} />
      <Route path="/admin/hosts" element={<HostsPage />} />
    </Route>
    <Route path="*" element={<main><h1>הדף לא נמצא</h1><Link to="/">לדף הבית</Link></main>} />
  </Routes>;
}
