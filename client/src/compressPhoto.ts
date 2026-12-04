const MAX_SIDE = 1920;
const MAX_BYTES = 1024 * 1024;

export async function compressPhoto(file: File, signal: AbortSignal,
                                    { maxSide = MAX_SIDE, maxBytes = MAX_BYTES } = {}): Promise<Blob> {
  const url = URL.createObjectURL(file);
  const image = new Image();
  try {
    image.src = url;
    await image.decode();
    if (!image.naturalWidth || !image.naturalHeight) throw new Error('empty image');
    const canvas = document.createElement('canvas');
    const context = canvas.getContext('2d');
    if (!context) throw new Error('canvas unavailable');

    let scale = Math.min(1, maxSide / Math.max(image.naturalWidth, image.naturalHeight));
    while (true) {
      signal.throwIfAborted();
      canvas.width = Math.max(1, Math.round(image.naturalWidth * scale));
      canvas.height = Math.max(1, Math.round(image.naturalHeight * scale));
      context.fillStyle = '#fff';
      context.fillRect(0, 0, canvas.width, canvas.height);
      context.drawImage(image, 0, 0, canvas.width, canvas.height);
      for (const quality of [0.85, 0.72, 0.58]) {
        signal.throwIfAborted();
        const blob = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, 'image/jpeg', quality));
        if (!blob || blob.type !== 'image/jpeg') throw new Error('JPEG encoding failed');
        if (blob.size <= maxBytes) return blob;
      }
      if (canvas.width === 1 && canvas.height === 1) throw new Error('size target unavailable');
      scale *= 0.75;
    }
  } finally {
    URL.revokeObjectURL(url);
  }
}
