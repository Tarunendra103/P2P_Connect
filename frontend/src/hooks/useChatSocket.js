import { useCallback, useEffect, useRef, useState } from 'react';
import { api } from '../api.js';

/**
 * Opens ONE WebSocket to the backend for the logged-in user and keeps it alive.
 *
 *  - Browsers can't send an Authorization header on a WebSocket,
 *    so the JWT goes in the URL: /ws?token=...
 *  - If the connection drops, it checks the token is still valid and reconnects after 3s.
 *  - Close code 4000 = the server says "you logged in from another tab" -> don't reconnect.
 *
 * onEvent is called with every JSON event the server sends ({ type: 'MESSAGE', ... }).
 * Returns { status, send } where send(obj) sends JSON to the server.
 */
export function useChatSocket(token, onEvent) {
  const [status, setStatus] = useState('connecting');
  const wsRef = useRef(null);

  // Always call the LATEST onEvent, without reconnecting when it changes
  const onEventRef = useRef(onEvent);
  useEffect(() => {
    onEventRef.current = onEvent;
  });

  useEffect(() => {
    if (!token) return undefined;

    let stopped = false;
    let retryTimer = null;

    function connect() {
      const protocol = window.location.protocol === 'https:' ? 'wss' : 'ws';
      const ws = new WebSocket(
        `${protocol}://${window.location.host}/ws?token=${encodeURIComponent(token)}`
      );
      wsRef.current = ws;
      setStatus('connecting');

      ws.onopen = () => setStatus('online');

      ws.onmessage = (event) => {
        try {
          onEventRef.current(JSON.parse(event.data));
        } catch (err) {
          console.error('Bad event from server', err);
        }
      };

      ws.onclose = (event) => {
        if (wsRef.current !== ws) return;   // an old connection, ignore it
        wsRef.current = null;
        setStatus('offline');
        if (stopped) return;

        if (event.code === 4000) {
          onEventRef.current({ type: 'REPLACED' });
          return;
        }
        // api() logs us out if the token is no longer valid; otherwise reconnect
        retryTimer = setTimeout(() => {
          api('/api/users/me').then(() => !stopped && connect()).catch(() => {});
        }, 3000);
      };
    }

    connect();

    // Cleanup: runs on logout / when the component disappears
    return () => {
      stopped = true;
      clearTimeout(retryTimer);
      if (wsRef.current) wsRef.current.close();
      wsRef.current = null;
    };
  }, [token]);

  const send = useCallback((payload) => {
    const ws = wsRef.current;
    if (!ws || ws.readyState !== WebSocket.OPEN) return false;
    ws.send(JSON.stringify(payload));
    return true;
  }, []);

  return { status, send };
}
