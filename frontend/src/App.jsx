import { useCallback, useEffect, useState } from 'react';
import { setToken, setUnauthorizedHandler } from './api.js';
import AuthPage from './components/AuthPage.jsx';
import ChatPage from './components/ChatPage.jsx';

export default function App() {
  // Already logged in in this tab? Read it back from sessionStorage.
  const [session, setSession] = useState(() => {
    const token = sessionStorage.getItem('token');
    const username = sessionStorage.getItem('username');
    return token && username ? { token, username } : null;
  });
  const [authMessage, setAuthMessage] = useState('');

  const handleLogin = useCallback((token, username) => {
    sessionStorage.setItem('token', token);
    sessionStorage.setItem('username', username);
    setToken(token);
    setAuthMessage('');
    setSession({ token, username });
  }, []);

  const handleLogout = useCallback((reason) => {
    sessionStorage.clear();
    setToken(null);
    setSession(null);
    setAuthMessage(typeof reason === 'string' ? reason : '');
  }, []);

  // If any API call gets a 401, log out automatically
  useEffect(() => {
    setUnauthorizedHandler(() => handleLogout('Session expired, please log in again'));
  }, [handleLogout]);

  return session ? (
    <ChatPage session={session} onLogout={handleLogout} />
  ) : (
    <AuthPage onLogin={handleLogin} message={authMessage} />
  );
}
