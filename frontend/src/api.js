/*
 * One place for all REST calls.
 *  - adds "Authorization: Bearer <token>" automatically
 *  - turns error responses into readable messages
 *  - on 401 (token expired/invalid) calls the handler App registered -> back to login
 *
 * The token lives in sessionStorage: separate for every tab/window,
 * so two windows can be logged in as two different users.
 */

let token = sessionStorage.getItem('token');
let onUnauthorized = () => {};

export function setToken(newToken) {
  token = newToken;
}

export function setUnauthorizedHandler(handler) {
  onUnauthorized = handler;
}

export async function api(path, { method = 'GET', body } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers['Authorization'] = `Bearer ${token}`;

  const res = await fetch(path, {
    method,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });

  const text = await res.text();
  let data = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = null;
  }

  if (!res.ok) {
    if (res.status === 401 && token && !path.startsWith('/api/auth')) {
      onUnauthorized();
    }
    const message = data?.errors
      ? Object.values(data.errors).join(', ')       // validation errors: one per field
      : data?.message || `Request failed (${res.status})`;
    throw new Error(message);
  }
  return data;
}
