import { api, apiEndpoint, ApiError } from './api';

export type Guest = { name: string; uploadedCount: number; remaining: number };
export type GalleryPhoto = { id: string; url: string; guestName: string; createdAt: string };
export type GalleryPage = { items: GalleryPhoto[]; hasNext: boolean };

export const guestPath = (slug: string) => '/public/events/' + encodeURIComponent(slug);
export const guestTokenKey = (slug: string) => 'eventshare.guest.' + slug;

export function guestProfile(path: string, token: string, signal?: AbortSignal) {
  return api<Guest>(path + '/guests/me', { public: true, guestToken: token, signal });
}

export function uploadPhoto(path: string, token: string, file: Blob, signal: AbortSignal,
                            onProgress: (value: number) => void) {
  return new Promise<{ remaining: number }>((resolve, reject) => {
    signal.throwIfAborted();
    const xhr = new XMLHttpRequest();
    const abort = () => xhr.abort();
    xhr.open('POST', apiEndpoint(path + '/photos'));
    xhr.setRequestHeader('X-Guest-Token', token);
    xhr.responseType = 'json';
    xhr.timeout = 120_000;
    xhr.upload.onprogress = event => {
      if (event.lengthComputable) onProgress(Math.min(99, Math.round(100 * event.loaded / event.total)));
    };
    xhr.onload = () => {
      if (xhr.status === 201 && typeof xhr.response?.remaining === 'number') resolve(xhr.response);
      else reject(new ApiError(xhr.status, xhr.response?.message ?? ''));
    };
    xhr.onerror = xhr.ontimeout = () => reject(new Error('upload connection failed'));
    xhr.onabort = () => reject(signal.reason);
    xhr.onloadend = () => signal.removeEventListener('abort', abort);
    signal.addEventListener('abort', abort, { once: true });
    const body = new FormData();
    body.append('file', file, 'photo.jpg');
    xhr.send(body);
  });
}
