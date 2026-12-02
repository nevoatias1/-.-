import { useEffect, useState } from 'react';
import { api, errorMessage } from './api';

export function useResource<T>(path: string, publicRequest = false) {
  const [data, setData] = useState<T>();
  const [error, setError] = useState<unknown>();
  useEffect(() => {
    const controller = new AbortController();
    api<T>(path, { public: publicRequest, signal: controller.signal })
      .then(result => { if (!controller.signal.aborted) setData(result); })
      .catch(reason => { if (!controller.signal.aborted) setError(reason); });
    return () => controller.abort();
  }, [path, publicRequest]);
  return { data, setData, error };
}

export function ErrorMessage({ error }: { error: unknown }) {
  return error ? <p className="error" role="alert" dir="auto">{errorMessage(error)}</p> : null;
}

export function Loading() {
  return <p role="status">טוען…</p>;
}
