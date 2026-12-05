/*
 * Offline delivery through cloud storage (S3 / S3-compatible).
 *
 * The browser talks to storage DIRECTLY using short-lived signed links from our server,
 * so the file bytes never pass through Spring Boot.
 *
 * XMLHttpRequest is used instead of fetch() because it reports upload/download progress.
 */

/** PUT the file to the signed upload link. Resolves when storage has it. */
export function uploadToCloud({ url, file, contentType, onProgress }) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('PUT', url);
    // Must be exactly the Content-Type the link was signed for, or storage rejects it
    xhr.setRequestHeader('Content-Type', contentType);
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable) onProgress(e.loaded);
    };
    xhr.onload = () => {
      if (xhr.status >= 200 && xhr.status < 300) resolve();
      else reject(new Error(`Upload failed (HTTP ${xhr.status})`));
    };
    xhr.onerror = () => reject(new Error('Upload failed (network or CORS error)'));
    xhr.send(file);
  });
}

/** GET the file from the signed download link. Resolves with a Blob. */
export function downloadFromCloud({ url, onProgress }) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('GET', url);
    xhr.responseType = 'blob';
    xhr.onprogress = (e) => {
      if (e.lengthComputable) onProgress(e.loaded);
    };
    xhr.onload = () => {
      if (xhr.status >= 200 && xhr.status < 300) resolve(xhr.response);
      else reject(new Error(`Download failed (HTTP ${xhr.status})`));
    };
    xhr.onerror = () => reject(new Error('Download failed (network or CORS error)'));
    xhr.send();
  });
}

/** Make the browser save a Blob as a file. */
export function saveBlob(blobUrl, fileName) {
  const a = document.createElement('a');
  a.href = blobUrl;
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  a.remove();
}
