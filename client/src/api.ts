/// <reference types="vite/client" />

export type User = { id: string; email: string; role: 'HOST' | 'SUPER_ADMIN' };
export type Host = User & { enabled: boolean };
export type EventStatus = 'DRAFT' | 'OPEN' | 'CLOSED';
export type PublicEvent = {
  name: string;
  eventDate: string;
  status: EventStatus;
  uploadLimitPerGuest: number;
  greeting: string | null;
  coverUrl: string | null;
};
export type EventDetails = PublicEvent & {
  id: string;
  publicSlug: string;
  opensAt: string | null;
  closesAt: string | null;
};

const apiUrl = (import.meta.env.VITE_API_URL ?? '').replace(/\/+$/, '');
const appUrl = (import.meta.env.VITE_PUBLIC_APP_URL || window.location.origin).replace(/\/+$/, '');
const tokenKey = 'eventshare.token';
export const apiEndpoint = (path: string) => apiUrl + '/api' + path;
export const getToken = () => localStorage.getItem(tokenKey);
export const saveToken = (token: string) => localStorage.setItem(tokenKey, token);
export const clearToken = () => localStorage.removeItem(tokenKey);
export const guestUrl = (slug: string) => appUrl + '/e/' + encodeURIComponent(slug);

export class ApiError extends Error {
  constructor(public readonly status: number, message: string) { super(message); }
}

export function errorMessage(error: unknown) {
  return error instanceof Error && (error instanceof ApiError || !(error instanceof TypeError))
    ? error.message : 'לא הצלחנו להתחבר לשרת. אפשר לנסות שוב.';
}

type ApiOptions = {
  method?: 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: object;
  public?: boolean;
  guestToken?: string;
  signal?: AbortSignal;
};

async function apiResponse(path: string, options: ApiOptions): Promise<Response> {
  const headers = new Headers();
  const token = options.public ? null : getToken();
  if (token) headers.set('Authorization', 'Bearer ' + token);
  if (options.guestToken) headers.set('X-Guest-Token', options.guestToken);
  const { body } = options;
  if (body && !(body instanceof FormData)) headers.set('Content-Type', 'application/json');

  const response = await fetch(apiEndpoint(path), {
    method: options.method,
    body: body instanceof FormData ? body : body && JSON.stringify(body),
    headers,
    signal: options.signal,
  });
  if (response.status === 401 && (!options.public || path === '/auth/login')) {
    clearToken();
    // Keep the login form visible so it can display the server's error.
    if (window.location.pathname !== '/login') window.location.replace('/login');
  }
  if (!response.ok) {
    const body = await response.json().catch(() => null);
    throw new ApiError(response.status, typeof body?.message === 'string'
      ? body.message : 'לא הצלחנו להשלים את הפעולה.');
  }
  return response;
}

export async function api<T>(path: string, options: ApiOptions = {}): Promise<T> {
  const response = await apiResponse(path, options);
  return response.status === 204 ? undefined as T : response.json();
}

export async function apiBlob(path: string, options: ApiOptions = {}): Promise<Blob> {
  return (await apiResponse(path, options)).blob();
}
