import { useEffect, useState } from 'react';
import QRCode from 'qrcode';

export function useGuestQr(url: string, width = 320) {
  const [result, setResult] = useState<{ url: string; png?: string; error?: boolean }>();
  useEffect(() => {
    let active = true;
    QRCode.toDataURL(url, { width, margin: 4, errorCorrectionLevel: 'M' }).then(png => {
      if (active) setResult({ url, png });
    }).catch(() => {
      if (active) setResult({ url, error: true });
    });
    return () => { active = false; };
  }, [url, width]);

  return result?.url === url ? result : undefined;
}
