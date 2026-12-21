import { useState } from 'react';
import { formatSize } from '../webrtc/hash.js';

const STATUS_LABEL = {
  INITIATED: 'Connecting…',
  UPLOADING: 'Uploading to cloud',
  IN_PROGRESS: 'Transferring',
  PENDING: 'Waiting for receiver',
  DELIVERED: 'Delivered',
  INTERRUPTED: 'Interrupted',
  FAILED: 'Failed',
  EXPIRED: 'Expired',
};

/**
 * Task 4: send ONE file to several contacts.
 * After sending, the dialog shows every recipient's own status and delivery method,
 * updating live (online ones go direct with WebRTC, offline ones share one cloud copy).
 */
export default function MultiSendDialog({ contacts, transfers, preparing, onSend, onClose }) {
  const [file, setFile] = useState(null);
  const [selected, setSelected] = useState([]);
  const [sentIds, setSentIds] = useState(null);   // transfer ids, once sent

  // online first, then alphabetical
  const names = Object.keys(contacts).sort((a, b) => {
    const diff = Number(contacts[b].online) - Number(contacts[a].online);
    return diff !== 0 ? diff : a.localeCompare(b);
  });

  function toggle(name) {
    setSelected((prev) => (prev.includes(name) ? prev.filter((n) => n !== name) : [...prev, name]));
  }

  function toggleAll() {
    setSelected((prev) => (prev.length === names.length ? [] : names));
  }

  async function handleSend() {
    if (!file || selected.length === 0) return;
    const batch = await onSend(file, selected);
    if (batch) setSentIds(batch.transfers.map((t) => t.id));
  }

  return (
    <div className="dialog-backdrop" onClick={onClose}>
      <div className="dialog" onClick={(e) => e.stopPropagation()}>
        <div className="dialog-head">
          <strong>Send a file to several contacts</strong>
          <button type="button" onClick={onClose}>Close</button>
        </div>

        {sentIds === null ? (
          <>
            <label className="file-pick">
              <input type="file" onChange={(e) => setFile(e.target.files?.[0] || null)} />
            </label>
            {file && <p className="hint">{file.name} · {formatSize(file.size)}</p>}

            <div className="dialog-list-head">
              <span className="hint">Recipients ({selected.length} selected)</span>
              {names.length > 0 && (
                <button type="button" className="link-button" onClick={toggleAll}>
                  {selected.length === names.length ? 'Clear all' : 'Select all'}
                </button>
              )}
            </div>

            <ul className="dialog-list">
              {names.length === 0 && <li className="hint">No contacts yet.</li>}
              {names.map((name) => (
                <li key={name}>
                  <label>
                    <input type="checkbox" checked={selected.includes(name)} onChange={() => toggle(name)} />
                    <span className={`dot ${contacts[name].online ? 'online' : ''}`} />
                    <span className="name">{name}</span>
                    <span className="hint">{contacts[name].online ? 'online: direct' : 'offline: via cloud'}</span>
                  </label>
                </li>
              ))}
            </ul>

            <button
              type="button"
              className="primary wide"
              disabled={!file || selected.length === 0 || preparing}
              onClick={handleSend}
            >
              {preparing ? 'Preparing…' : `Send to ${selected.length || ''} ${selected.length === 1 ? 'person' : 'people'}`}
            </button>
          </>
        ) : (
          <>
            <p className="hint">Each recipient is tracked on its own. This table updates live.</p>
            <table className="status-table">
              <thead>
                <tr><th>Recipient</th><th>Method</th><th>Status</th></tr>
              </thead>
              <tbody>
                {sentIds.map((id) => {
                  const t = transfers[id];
                  if (!t) return null;
                  const moving = ['INITIATED', 'UPLOADING', 'IN_PROGRESS'].includes(t.status);
                  const percent = moving && t.fileSize
                    ? ` ${Math.min(100, Math.floor(((t.progress ?? 0) * 100) / t.fileSize))}%`
                    : '';
                  return (
                    <tr key={id}>
                      <td>{t.to}</td>
                      <td>{t.method === 'S3' ? 'Cloud (S3)' : 'WebRTC'}</td>
                      <td>
                        <span className={`status-pill ${t.status?.toLowerCase()}`}>{STATUS_LABEL[t.status] || t.status}</span>
                        {percent}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
            <p className="hint small">Offline recipients share one cloud copy. It's deleted after the last one downloads it.</p>
          </>
        )}
      </div>
    </div>
  );
}
