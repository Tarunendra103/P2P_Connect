import { formatSize } from '../webrtc/hash.js';

const STATUS_LABEL = {
  INITIATED: 'Connecting…',
  IN_PROGRESS: 'Transferring',
  DELIVERED: 'Delivered',
  INTERRUPTED: 'Interrupted',
  FAILED: 'Failed',
};

function formatTime(iso) {
  return iso ? new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : '';
}

/** One file transfer shown inside the chat. */
export default function FileCard({ transfer: t, me }) {
  const mine = t.from === me;
  const moving = t.status === 'INITIATED' || t.status === 'IN_PROGRESS';
  const bytes = t.progress ?? t.transferredBytes ?? 0;
  const percent = t.fileSize ? Math.min(100, Math.floor((bytes * 100) / t.fileSize)) : 0;
  const problem = t.status === 'FAILED' || t.status === 'INTERRUPTED' ? t.failureReason || t.localError : null;

  return (
    <div className={`msg file-card ${mine ? 'mine' : ''}`}>
      <div className="file-name">📄 {t.fileName}</div>
      <div className="file-info">
        {formatSize(t.fileSize)} · {t.method === 'S3' ? 'via cloud (S3)' : 'direct (WebRTC)'}
      </div>

      {moving && (
        <div className="progress">
          <div className="progress-bar" style={{ width: `${percent}%` }} />
        </div>
      )}

      <div className="file-status">
        <span className={`status-pill ${t.status?.toLowerCase()}`}>{STATUS_LABEL[t.status] || t.status}</span>
        {moving && <span className="hint"> {percent}%</span>}
      </div>

      {t.status === 'DELIVERED' && <div className="verified">SHA-256 verified ✓</div>}
      {problem && <div className="file-error">{problem}</div>}

      {!mine && t.blobUrl && (
        <a className="download" href={t.blobUrl} download={t.fileName}>Download</a>
      )}
      {!mine && t.status === 'DELIVERED' && !t.blobUrl && (
        <div className="hint small">Received earlier. Files are never stored on the server.</div>
      )}

      <div className="meta">{formatTime(t.createdAt)}</div>
    </div>
  );
}
