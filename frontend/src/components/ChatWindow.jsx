import { useEffect, useRef, useState } from 'react';
import FileCard from './FileCard.jsx';

function formatTime(iso) {
  return new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

export default function ChatWindow({ me, contact, online, items, onSend, onSendFile, onDownloadFile, onRetryFile, canSendFile, preparing }) {
  const [text, setText] = useState('');
  const bottomRef = useRef(null);
  const inputRef = useRef(null);
  const fileInputRef = useRef(null);

  // Scroll to the newest item whenever the list changes
  useEffect(() => {
    bottomRef.current?.scrollIntoView({ block: 'end' });
  }, [items.length]);

  // Focus the input when switching chats
  useEffect(() => {
    inputRef.current?.focus();
  }, [contact]);

  function handleSubmit(e) {
    e.preventDefault();
    const content = text.trim();
    if (!content) return;
    if (onSend(content)) setText('');
  }

  function handleFilePicked(e) {
    const file = e.target.files?.[0];
    e.target.value = '';           // so picking the same file again still triggers onChange
    if (file) onSendFile(file);
  }

  const attachTitle = preparing
    ? 'Preparing file…'
    : online
      ? 'Send a file directly (WebRTC)'
      : 'Contact is offline: the file will wait in cloud storage until they come online';

  return (
    <div className="chat-panel">
      <header className="chat-header">
        <span className={`dot ${online ? 'online' : ''}`} />
        <strong>{contact}</strong>
        <span className="hint">{online ? 'online' : 'offline'}</span>
      </header>

      <div className="messages">
        {items.map((item) => {
          if (item.kind === 'file') {
            return <FileCard key={item.key} transfer={item.data} me={me} onDownload={onDownloadFile} onRetry={onRetryFile} />;
          }
          const m = item.data;
          const mine = m.from === me;
          const delivered = m.status === 'DELIVERED';
          return (
            <div key={item.key} className={`msg ${mine ? 'mine' : ''}`}>
              {/* React escapes text automatically -> no HTML injection */}
              <div>{m.content}</div>
              <div className="meta">
                {formatTime(m.createdAt)}{' '}
                {/* ✓ = saved on server (SENT), ✓✓ = reached the other person (DELIVERED) */}
                {mine && <span className={`tick ${delivered ? 'delivered' : ''}`}>{delivered ? '✓✓' : '✓'}</span>}
              </div>
            </div>
          );
        })}
        <div ref={bottomRef} />
      </div>

      <form className="composer" onSubmit={handleSubmit}>
        <input type="file" ref={fileInputRef} onChange={handleFilePicked} hidden />
        <button
          type="button"
          title={attachTitle}
          disabled={!canSendFile}
          onClick={() => fileInputRef.current?.click()}
        >
          {preparing ? '⏳' : '📎'}
        </button>
        <input
          ref={inputRef}
          placeholder="Type a message…"
          value={text}
          onChange={(e) => setText(e.target.value)}
          maxLength={2000}
          autoComplete="off"
        />
        <button type="submit" className="primary">Send</button>
      </form>
    </div>
  );
}
