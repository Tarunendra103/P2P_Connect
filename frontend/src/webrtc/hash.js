/**
 * SHA-256 of some bytes, as 64 hex characters.
 * Same input -> always the same 64 characters. Change ONE byte -> a completely different result.
 * That's how the receiver proves the file arrived exactly as it was sent.
 *
 * crypto.subtle only works on "secure" pages: https or http://localhost (so use localhost, not your IP).
 */
export async function sha256Hex(arrayBuffer) {
  const digest = await crypto.subtle.digest('SHA-256', arrayBuffer);
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

export function formatSize(bytes) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}
