import { createRoot } from 'react-dom/client';
import App from './App.jsx';
import './styles.css';

// Note: <StrictMode> is left out on purpose. In development it runs effects twice,
// which would open and close the WebSocket twice and make the server logs confusing.
createRoot(document.getElementById('root')).render(<App />);
