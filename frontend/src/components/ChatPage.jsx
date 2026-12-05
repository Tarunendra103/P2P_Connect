import { useCallback, useEffect, useRef, useState } from 'react';
import { api } from '../api.js';
import { useChatSocket } from '../hooks/useChatSocket.js';
import { createReceiver, createSender } from '../webrtc/peerTransfer.js';
import { sha256Hex } from '../webrtc/hash.js';
import Sidebar from './Sidebar.jsx';
import ChatWindow from './ChatWindow.jsx';
import Toast from './Toast.jsx';

// The whole file is held in browser memory (for hashing and on the receiving side),
// so keep test files reasonable.
const MAX_FILE_SIZE = 200 * 1024 * 1024;   // 200 MB

const FINAL_STATUSES = ['DELIVERED', 'FAILED', 'INTERRUPTED'];

/**
 * The main screen. Holds ALL chat data and reacts to live events from the server.
 * Sidebar and ChatWindow only display what they are given.
 */
export default function ChatPage({ session, onLogout }) {
  const me = session.username;

  const [contacts, setContacts] = useState({});           // { username: { online } }
  const [requests, setRequests] = useState([]);           // incoming contact requests
  const [conversations, setConversations] = useState({}); // { username: [messages] }
  const [transfers, setTransfers] = useState({});         // { transferId: transfer + local info }
  const [unread, setUnread] = useState({});               // { username: count }
  const [active, setActive] = useState(null);             // username of the open chat
  const [preparing, setPreparing] = useState(false);      // hashing a file before sending
  const [toast, setToast] = useState('');

  const activeRef = useRef(null);       // latest "active", readable inside async code
  const toastTimer = useRef(null);
  const peersRef = useRef(new Map());   // transferId -> WebRTC sender/receiver
  const filesRef = useRef(new Map());   // transferId -> original File (sender keeps it until delivered)
  const serverProgressRef = useRef(new Map()); // transferId -> last % reported to the server
  const finalizedRef = useRef(new Set());      // transferIds the server has already decided

  const showToast = useCallback((message) => {
    setToast(message);
    clearTimeout(toastTimer.current);
    toastTimer.current = setTimeout(() => setToast(''), 3500);
  }, []);

  // ---------------- loading data (REST) ----------------
  const loadContacts = useCallback(async () => {
    const list = await api('/api/contacts');
    const map = {};
    list.forEach((c) => { map[c.username] = { online: c.online }; });
    setContacts(map);
  }, []);

  const loadRequests = useCallback(async () => {
    setRequests(await api('/api/contacts/requests'));
  }, []);

  useEffect(() => {
    Promise.all([loadContacts(), loadRequests()]).catch((err) => showToast(err.message));
  }, [loadContacts, loadRequests, showToast]);

  // Close every WebRTC connection when leaving the page (logout)
  useEffect(() => {
    const peers = peersRef.current;
    return () => {
      peers.forEach((peer) => peer.close());
      peers.clear();
    };
  }, []);

  // ---------------- message helpers ----------------
  function bumpUnread(other) {
    if (other !== activeRef.current) {
      setUnread((prev) => ({ ...prev, [other]: (prev[other] || 0) + 1 }));
    }
  }

  function upsertMessage(msg) {
    const other = msg.from === me ? msg.to : msg.from;
    setConversations((prev) => {
      const list = prev[other];
      if (!list) return prev;   // chat never opened: history loads fresh when it is opened
      const exists = list.some((m) => m.id === msg.id);
      const next = exists ? list.map((m) => (m.id === msg.id ? msg : m)) : [...list, msg];
      return { ...prev, [other]: next };
    });
    if (msg.from !== me) bumpUnread(other);
  }

  function updateMessageStatus(messageId, status) {
    setConversations((prev) => {
      const next = {};
      for (const [user, list] of Object.entries(prev)) {
        next[user] = list.map((m) => (m.id === messageId ? { ...m, status } : m));
      }
      return next;
    });
  }

  // ---------------- transfer helpers ----------------
  /** Merge server data and/or local data (progress, download link) into one transfer. */
  function upsertTransfer(id, changes) {
    setTransfers((prev) => ({ ...prev, [id]: { ...prev[id], ...changes } }));
  }

  function closePeer(id) {
    const peer = peersRef.current.get(id);
    if (peer) {
      peer.close();
      peersRef.current.delete(id);
    }
    serverProgressRef.current.delete(id);
  }

  /**
   * Something went wrong in the browser (connection closed, incomplete file...) -> tell the server.
   * We wait 1.5 s first: if the other person simply disconnected, the server's own
   * INTERRUPTED update usually arrives in that time, and that is the more accurate status.
   */
  function reportFailure(id, reason) {
    closePeer(id);
    setTimeout(() => {
      if (finalizedRef.current.has(id)) return;
      upsertTransfer(id, { localError: reason });
      api(`/api/transfers/${id}/fail`, { method: 'POST', body: { reason } }).catch(() => {});
    }, 1500);
  }

  // RECEIVER: a contact wants to send me a file -> answer automatically
  function handleFileOffer(transfer) {
    upsertTransfer(transfer.id, { ...transfer, progress: 0 });
    bumpUnread(transfer.from);

    const receiver = createReceiver({
      transfer,
      sendSignal: send,
      onOpen: () => {
        // DataChannel open = IN_PROGRESS on the server
        send({ type: 'TRANSFER_PROGRESS', transferId: transfer.id, bytes: 0 });
      },
      onProgress: (bytes) => {
        upsertTransfer(transfer.id, { progress: bytes });
        // Tell the server every 10% (enough for transferred_bytes, without flooding it)
        const percent = Math.floor((bytes * 100) / transfer.fileSize);
        const last = serverProgressRef.current.get(transfer.id) ?? 0;
        if (percent >= last + 10) {
          serverProgressRef.current.set(transfer.id, percent);
          send({ type: 'TRANSFER_PROGRESS', transferId: transfer.id, bytes });
        }
      },
      onComplete: async (blob, checksum) => {
        try {
          // The SERVER compares our checksum with the sender's and decides DELIVERED / FAILED
          const result = await api(`/api/transfers/${transfer.id}/ack`, {
            method: 'POST',
            body: { checksum },
          });
          const changes = { ...result, progress: transfer.fileSize };
          if (result.status === 'DELIVERED') changes.blobUrl = URL.createObjectURL(blob);
          else showToast(`${transfer.fileName}: checksum mismatch, file rejected`);
          upsertTransfer(transfer.id, changes);
        } catch (err) {
          upsertTransfer(transfer.id, { localError: err.message });
        } finally {
          closePeer(transfer.id);
        }
      },
      onError: (reason) => reportFailure(transfer.id, reason),
    });
    peersRef.current.set(transfer.id, receiver);
  }

  // Server says a transfer changed (DELIVERED / FAILED / INTERRUPTED)
  function handleTransferUpdate(transfer) {
    upsertTransfer(transfer.id, transfer);
    if (FINAL_STATUSES.includes(transfer.status)) {
      finalizedRef.current.add(transfer.id);
      closePeer(transfer.id);
      // The sender can forget the file once it's delivered. If INTERRUPTED we keep it:
      // the original is needed to retry (Task 3, Phase 5).
      if (transfer.status === 'DELIVERED') filesRef.current.delete(transfer.id);
    }
  }

  function handleSignal(ev) {
    const peer = peersRef.current.get(ev.transferId);
    if (!peer) return;
    peer.handleSignal(ev.signalType, ev.data).catch((err) =>
      reportFailure(ev.transferId, `Connection setup failed: ${err.message}`)
    );
  }

  // ---------------- live events (WebSocket) ----------------
  function handleEvent(ev) {
    switch (ev.type) {
      case 'PRESENCE':
        setContacts((prev) =>
          prev[ev.username] ? { ...prev, [ev.username]: { online: ev.online } } : prev
        );
        break;
      case 'MESSAGE':        // someone sent me a message
      case 'MESSAGE_SENT':   // server confirms MY message was saved
        upsertMessage(ev.message);
        break;
      case 'MESSAGE_STATUS': // my older message finally reached the other person
        updateMessageStatus(ev.messageId, ev.status);
        break;
      case 'FILE_OFFER':     // someone is sending me a file
        handleFileOffer(ev.transfer);
        break;
      case 'SIGNAL':         // WebRTC setup message forwarded by the server
        handleSignal(ev);
        break;
      case 'TRANSFER_UPDATE':
        handleTransferUpdate(ev.transfer);
        break;
      case 'CONTACT_REQUEST':
        showToast(`${ev.from} wants to connect`);
        loadRequests().catch(() => {});
        break;
      case 'CONTACT_ACCEPTED':
        showToast(`${ev.username} accepted your request`);
        loadContacts().catch(() => {});
        break;
      case 'REPLACED':
        showToast('You logged in from another tab');
        break;
      case 'ERROR':
        showToast(ev.message);
        break;
      default:
        break;      // CONNECTED, PONG...
    }
  }

  const { status: connStatus, send } = useChatSocket(session.token, handleEvent);

  // ---------------- user actions ----------------
  async function openChat(name) {
    activeRef.current = name;
    setActive(name);
    setUnread((prev) => {
      const next = { ...prev };
      delete next[name];
      return next;
    });
    try {
      const [history, fileHistory] = await Promise.all([
        api(`/api/messages/${encodeURIComponent(name)}`),
        api(`/api/transfers/with/${encodeURIComponent(name)}`),
      ]);
      setConversations((prev) => ({ ...prev, [name]: history }));
      // keep local info (progress, download links) for transfers we already know
      setTransfers((prev) => {
        const next = { ...prev };
        fileHistory.forEach((t) => { next[t.id] = { ...prev[t.id], ...t }; });
        return next;
      });
    } catch (err) {
      showToast(err.message);
    }
  }

  function sendMessage(content) {
    const ok = send({ type: 'CHAT', to: active, content });
    if (!ok) showToast('Not connected to the server');
    return ok;
  }

  // SENDER: user picked a file
  async function sendFile(file) {
    const to = active;
    if (!to) return;
    if (file.size === 0) {
      showToast('That file is empty');
      return;
    }
    if (file.size > MAX_FILE_SIZE) {
      showToast('For this demo, files must be under 200 MB');
      return;
    }

    setPreparing(true);
    try {
      // 1) Fingerprint the file BEFORE sending, so the receiver can verify it
      const checksum = await sha256Hex(await file.arrayBuffer());

      // 2) Tell the server ABOUT the file (no bytes!) -> server notifies the receiver
      const transfer = await api('/api/transfers', {
        method: 'POST',
        body: {
          receiver: to,
          fileName: file.name,
          fileSize: file.size,
          contentType: file.type || 'application/octet-stream',
          checksum,
        },
      });

      filesRef.current.set(transfer.id, file);   // keep the original until it's delivered
      upsertTransfer(transfer.id, { ...transfer, progress: 0 });

      // 3) Open the direct connection and stream the file
      const sender = createSender({
        transfer,
        file,
        sendSignal: send,
        onProgress: (bytes) => upsertTransfer(transfer.id, { progress: bytes }),
        onError: (reason) => reportFailure(transfer.id, reason),
      });
      peersRef.current.set(transfer.id, sender);
    } catch (err) {
      showToast(err.message);
    } finally {
      setPreparing(false);
    }
  }

  async function addContact(username) {
    await api('/api/contacts/request', { method: 'POST', body: { username } });
  }

  async function respondToRequest(contactId, accept) {
    try {
      await api(`/api/contacts/${contactId}/${accept ? 'accept' : 'reject'}`, { method: 'POST' });
      await loadRequests();
      if (accept) await loadContacts();
    } catch (err) {
      showToast(err.message);
    }
  }

  // ---------------- what the open chat shows: messages + files, in time order ----------------
  const chatItems = active
    ? [
        ...(conversations[active] || []).map((m) => ({ kind: 'message', key: `m${m.id}`, time: m.createdAt, data: m })),
        ...Object.values(transfers)
          .filter((t) => t.id && ((t.from === active && t.to === me) || (t.to === active && t.from === me)))
          .map((t) => ({ kind: 'file', key: `f${t.id}`, time: t.createdAt, data: t })),
      ].sort((a, b) => new Date(a.time) - new Date(b.time))
    : [];

  const activeOnline = Boolean(active && contacts[active]?.online);

  return (
    <div className="app">
      <Sidebar
        me={me}
        connStatus={connStatus}
        contacts={contacts}
        requests={requests}
        unread={unread}
        active={active}
        onSelect={openChat}
        onAddContact={addContact}
        onRespond={respondToRequest}
        onLogout={onLogout}
      />

      <main className="chat">
        {active ? (
          <ChatWindow
            me={me}
            contact={active}
            online={activeOnline}
            items={chatItems}
            onSend={sendMessage}
            onSendFile={sendFile}
            canSendFile={activeOnline && !preparing}
            preparing={preparing}
          />
        ) : (
          <div className="empty">Select a contact to start chatting</div>
        )}
      </main>

      <Toast message={toast} />
    </div>
  );
}
