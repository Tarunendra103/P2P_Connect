# P2PConnect – React test client

## Run
1. Start the Spring Boot backend first (http://localhost:8080)
2. In this folder:
   ```
   npm install      (first time only)
   npm run dev
   ```
3. Open http://localhost:5173

Use a normal window + an incognito window to log in as two different users.

## Structure
```
src/
  main.jsx               entry point, mounts <App/>
  App.jsx                logged in? -> ChatPage, otherwise AuthPage
  api.js                 fetch helper (adds JWT, turns errors into messages)
  hooks/useChatSocket.js WebSocket connection + auto-reconnect
  components/
    AuthPage.jsx         login / register
    ChatPage.jsx         holds all chat state, handles live events
    Sidebar.jsx          me, add contact, requests, contacts list
    ChatWindow.jsx       header, messages, message box
    Toast.jsx            small popup notifications
  styles.css
```
