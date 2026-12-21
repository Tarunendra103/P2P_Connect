import { useState } from 'react';

export default function Sidebar({
  me,
  connStatus,
  contacts,        // { username: { online } }
  requests,        // [{ contactId, username }]
  unread,          // { username: count }
  active,
  onSelect,
  onAddContact,    // async (username) => throws on error
  onRespond,       // (contactId, accept)
  onLogout,
  onOpenMultiSend, // Task 4
}) {
  const [newContact, setNewContact] = useState('');
  const [addMessage, setAddMessage] = useState('');

  async function handleAdd(e) {
    e.preventDefault();
    const name = newContact.trim();
    if (!name) return;
    try {
      await onAddContact(name);
      setAddMessage(`Request sent to ${name}`);
      setNewContact('');
    } catch (err) {
      setAddMessage(err.message);
    }
  }

  // online first, then alphabetical
  const names = Object.keys(contacts).sort((a, b) => {
    const diff = Number(contacts[b].online) - Number(contacts[a].online);
    return diff !== 0 ? diff : a.localeCompare(b);
  });

  return (
    <aside className="sidebar">
      <div className="me">
        <div>
          <strong>{me}</strong>
          <span className={`conn ${connStatus}`}>{connStatus}</span>
        </div>
        <button type="button" onClick={() => onLogout()}>Logout</button>
      </div>

      <form className="add-contact" onSubmit={handleAdd}>
        <input
          placeholder="Add contact by username"
          value={newContact}
          onChange={(e) => setNewContact(e.target.value)}
          autoComplete="off"
        />
        <button type="submit">Add</button>
      </form>
      <p className="hint sidebar-msg">{addMessage}</p>

      <div className="multi-send">
        <button type="button" onClick={onOpenMultiSend}>📤 Send a file to several contacts</button>
      </div>

      {requests.length > 0 && (
        <>
          <h3>Requests</h3>
          <ul className="list">
            {requests.map((req) => (
              <li key={req.contactId}>
                <span className="name">{req.username}</span>
                <span className="req-actions">
                  <button type="button" className="primary" onClick={() => onRespond(req.contactId, true)}>
                    Accept
                  </button>
                  <button type="button" onClick={() => onRespond(req.contactId, false)}>
                    Reject
                  </button>
                </span>
              </li>
            ))}
          </ul>
        </>
      )}

      <h3>Contacts</h3>
      <ul className="list">
        {names.length === 0 && <li className="empty-item">No contacts yet. Add someone by username.</li>}
        {names.map((name) => (
          <li key={name} className={name === active ? 'active' : ''} onClick={() => onSelect(name)}>
            <span className={`dot ${contacts[name].online ? 'online' : ''}`} />
            <span className="name">{name}</span>
            {unread[name] > 0 && <span className="badge">{unread[name]}</span>}
          </li>
        ))}
      </ul>
    </aside>
  );
}
