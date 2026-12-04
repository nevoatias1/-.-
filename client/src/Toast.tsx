import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import type { ReactNode } from 'react';

type Notify = (message: string, kind?: 'success' | 'error') => void;
const ToastContext = createContext<Notify>(() => {});

export function useToast() {
  return useContext(ToastContext);
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toast, setToast] = useState<{ message: string; kind: 'success' | 'error' }>();
  const notify = useCallback<Notify>((message, kind = 'success') => setToast({ message, kind }), []);

  useEffect(() => {
    if (toast?.kind !== 'success') return;
    const timer = window.setTimeout(() => setToast(undefined), 5000);
    return () => window.clearTimeout(timer);
  }, [toast]);

  return <ToastContext.Provider value={notify}>
    {children}
    <div className="toast-region">
      <div role="status">{toast?.kind === 'success' && <p className="toast">{toast.message}</p>}</div>
      <div role="alert">{toast?.kind === 'error' && <p className="toast toast-error">{toast.message}</p>}</div>
      {toast?.kind === 'error' && <button type="button" className="toast-close" aria-label="סגירת ההודעה"
        onClick={() => setToast(undefined)}>×</button>}
      {toast?.kind === 'error' && <button className="toast-dismiss secondary-button" type="button"
        onClick={() => setToast(undefined)}>סגירה</button>}
    </div>
  </ToastContext.Provider>;
}
