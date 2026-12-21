import { formatSize } from '../webrtc/hash.js';

function statusLabel(t, mine) {
  if (t.downloading) return 'Downloading';
  switch (t.status) {
    case 'INITIATED': return 'Connecting…';
    case 'UPLOADING': return 'Uploading to cloud';
    case 'IN_PROGRESS': return 'Transferring';
    case 'PENDING': return mine ? 'Waiting for receiver' : 'Ready to download';
    case 'DELIVERED': return 'Delivered';
    case 'INTERRUPTED': return 'Interrupted';
    case 'FAILED': return 'Failed';
    case 'EXPIRED': return 'Expired';
    default: return t.status;
  }
}

function formatTime(iso) {
  return iso ? new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : '';
}

/** One file transfer shown inside the chat. */
export default function FileCard({ transfer: t, me, onDownload, onRetry }) {
  const mine = t.from === me;
  const cloud = t.method === 'S3';
  const moving = t.downloading || ['INITIATED', 'UPLOADING', 'IN_PROGRESS'].includes(t.status);
  const bytes = t.progress ?? t.transferredBytes ?? 0;
  const percent = t.fileSize ? Math.min(100, Math.floor((bytes * 100) / t.fileSize)) : 0;
  const problem = ['FAILED', 'INTERRUPTED', 'EXPIRED'].includes(t.status)
    ? t.failureReason || t.localError
    : t.localError;
  const pillClass = t.downloading ? 'in_progress' : t.status?.toLowerCase();

  return (
    <div className={`msg file-card ${mine ? 'mine' : ''}`}>
      <div className="file-name">📄 {t.fileName}</div>
      <div className="file-info">
        {formatSize(t.fileSize)} · {cloud ? 'via cloud (temporary S3)' : 'direct (WebRTC)'}
      </div>

      {moving && (
        <div className="progress">
          <div className="progress-bar" style={{ width: `${percent}%` }} />
        </div>
      )}

      <div className="file-status">
        <span className={`status-pill ${pillClass}`}>{statusLabel(t, mine)}</span>
        {moving && <span className="hint"> {percent}%</span>}
      </div>

      {t.status === 'DELIVERED' && <div className="verified">SHA-256 verified ✓</div>}
      {problem && <div className="file-error">{problem}</div>}

      {/* Receiver: cloud file waiting -> download it */}
      {!mine && cloud && t.status === 'PENDING' && !t.downloading && (
        <button type="button" className="download" onClick={() => onDownload(t)}>Download</button>
      )}

      {/* Receiver: file is in this browser -> save it again */}
      {!mine && t.blobUrl && (
        <a className="download" href={t.blobUrl} download={t.fileName}>Save again</a>
      )}

      {t.status === 'DELIVERED' && !t.blobUrl && (
        <div className="hint small">
          {cloud
            ? 'Delivered. The temporary cloud copy has been deleted.'
            : mine ? 'Sent directly. The file was never stored on the server.'
                   : 'Received earlier. Files are never stored on the server.'}
        </div>
      )}
      {/* Task 3: the sender can retry an interrupted or failed transfer */}
      {mine && ['INTERRUPTED', 'FAILED'].includes(t.status) && !t.retriedAsId && (
        <button type="button" className="download" onClick={() => onRetry(t)}>Retry</button>
      )}
      {t.retriedAsId && (
        <div className="hint small">Retried. See the newer card below.</div>
      )}

      {mine && cloud && t.status === 'PENDING' && (
        <div className="hint small">Stored temporarily until {t.to} downloads it</div>
      )}

      <div className="meta">{formatTime(t.createdAt)}</div>
    </div>
  );
}
