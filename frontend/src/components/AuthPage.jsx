import { useState } from 'react';
import { api } from '../api.js';

export default function AuthPage({ onLogin, message }) {
  const [tab, setTab] = useState('login');
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState(message || '');
  const [loading, setLoading] = useState(false);

  function switchTab(next) {
    setTab(next);
    setError('');
  }

  async function login(user, pass) {
    const data = await api('/api/auth/login', {
      method: 'POST',
      body: { username: user, password: pass },
    });
    onLogin(data.token, data.username);
  }

  async function handleSubmit(e) {
    e.preventDefault();
    setError('');
    setLoading(true);
    try {
      if (tab === 'register') {
        await api('/api/auth/register', {
          method: 'POST',
          body: { username: username.trim(), email: email.trim(), password },
        });
      }
      await login(username.trim(), password);   // after register, log straight in
    } catch (err) {
      setError(err.message);
      setLoading(false);
    }
  }

  return (
    <div className="auth">
      <div className="card">
        <h1>P2PConnect</h1>
        <p className="sub">Test client</p>

        <div className="tabs">
          <button type="button" className={tab === 'login' ? 'active' : ''} onClick={() => switchTab('login')}>
            Login
          </button>
          <button type="button" className={tab === 'register' ? 'active' : ''} onClick={() => switchTab('register')}>
            Register
          </button>
        </div>

        <form onSubmit={handleSubmit}>
          <input
            placeholder={tab === 'register' ? 'Username (3-50 characters)' : 'Username'}
            value={username}
            onChange={(e) => setUsername(e.target.value)}
            autoComplete="username"
            required
          />
          {tab === 'register' && (
            <input
              type="email"
              placeholder="Email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              required
            />
          )}
          <input
            type="password"
            placeholder={tab === 'register' ? 'Password (min 6 characters)' : 'Password'}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete={tab === 'register' ? 'new-password' : 'current-password'}
            required
          />
          <button type="submit" className="primary" disabled={loading}>
            {loading ? 'Please wait…' : tab === 'login' ? 'Login' : 'Create account'}
          </button>
        </form>

        <p className="error">{error}</p>
      </div>
    </div>
  );
}
