import { sha256Hex } from './hash.js';

/*
 * Direct browser-to-browser file transfer with WebRTC.
 *
 *   SENDER                         SERVER (WebSocket)                  RECEIVER
 *   createOffer  --- offer --------->  forwards  ------- offer ------->  setRemote + createAnswer
 *   setRemote    <-- answer --------   forwards  <------ answer ------
 *   ICE candidates  <-------------- forwarded both ways -------------->  ICE candidates
 *   ======================= DataChannel opens (direct!) =========================
 *   16 KB chunks  =============================================>  collect chunks
 *   {"kind":"done"} ===========================================>  rebuild file, SHA-256, ack
 *
 * The server only forwards the small setup messages. The file never touches it.
 */

const ICE_SERVERS = [{ urls: 'stun:stun.l.google.com:19302' }];

const CHUNK_SIZE = 16 * 1024;      // 16 KB: safe size for every browser
const HIGH_WATER = 1024 * 1024;    // pause sending when 1 MB is waiting in the buffer...
const LOW_WATER = 256 * 1024;      // ...and continue when it drops below 256 KB

/** Shared setup for both sides: the connection + ICE candidate handling. */
function createPeer({ transferId, peerUsername, sendSignal, onFailed }) {
  const pc = new RTCPeerConnection({ iceServers: ICE_SERVERS });

  // ICE candidates can arrive BEFORE we know the other side's description.
  // Adding them too early throws an error, so we queue them until then.
  const queuedCandidates = [];
  let remoteReady = false;

  pc.onicecandidate = (event) => {
    if (event.candidate) {
      sendSignal({
        type: 'SIGNAL',
        to: peerUsername,
        transferId,
        signalType: 'ice',
        data: event.candidate.toJSON(),
      });
    }
  };

  pc.onconnectionstatechange = () => {
    if (pc.connectionState === 'failed') onFailed('Peer-to-peer connection failed');
  };

  async function setRemote(description) {
    await pc.setRemoteDescription(description);
    remoteReady = true;
    for (const candidate of queuedCandidates.splice(0)) {
      await pc.addIceCandidate(candidate).catch(() => {});
    }
  }

  async function addCandidate(candidate) {
    if (!remoteReady) {
      queuedCandidates.push(candidate);
      return;
    }
    await pc.addIceCandidate(candidate).catch(() => {});
  }

  return { pc, setRemote, addCandidate };
}

/** Calls onProgress only when the percentage changes, so React doesn't re-render 6000 times. */
function progressReporter(total, onProgress) {
  let lastPercent = -1;
  return (bytes) => {
    const percent = total ? Math.floor((bytes * 100) / total) : 100;
    if (percent !== lastPercent || bytes === total) {
      lastPercent = percent;
      onProgress(bytes);
    }
  };
}

// =====================================================================
// SENDER
// =====================================================================
export function createSender({ transfer, file, sendSignal, onProgress, onError }) {
  let closed = false;
  let finished = false;

  const fail = (message) => {
    if (closed || finished) return;
    onError(message);
  };

  const { pc, setRemote, addCandidate } = createPeer({
    transferId: transfer.id,
    peerUsername: transfer.to,
    sendSignal,
    onFailed: fail,
  });

  const channel = pc.createDataChannel('file', { ordered: true });
  channel.binaryType = 'arraybuffer';
  channel.bufferedAmountLowThreshold = LOW_WATER;
  const report = progressReporter(file.size, onProgress);

  channel.onopen = () => {
    sendFile().catch((err) => fail(`Sending failed: ${err.message}`));
  };
  channel.onclose = () => fail('Connection closed before the file was sent');

  // Backpressure: if the network is slower than the disk, wait instead of filling memory
  function waitForBufferToDrain() {
    return new Promise((resolve) => {
      channel.addEventListener('bufferedamountlow', resolve, { once: true });
      channel.addEventListener('close', resolve, { once: true });
    });
  }

  async function sendFile() {
    let offset = 0;
    while (offset < file.size) {
      if (closed) return;
      if (channel.readyState !== 'open') throw new Error('channel closed');
      if (channel.bufferedAmount > HIGH_WATER) {
        await waitForBufferToDrain();
        continue;
      }
      const chunk = await file.slice(offset, offset + CHUNK_SIZE).arrayBuffer();
      channel.send(chunk);
      offset += chunk.byteLength;
      report(offset);
    }
    channel.send(JSON.stringify({ kind: 'done' }));
    finished = true;
  }

  // The sender starts the WebRTC "conversation" with an offer
  (async () => {
    try {
      const offer = await pc.createOffer();
      await pc.setLocalDescription(offer);
      sendSignal({
        type: 'SIGNAL',
        to: transfer.to,
        transferId: transfer.id,
        signalType: 'offer',
        data: { type: offer.type, sdp: offer.sdp },
      });
    } catch (err) {
      fail(`Could not start the connection: ${err.message}`);
    }
  })();

  return {
    async handleSignal(signalType, data) {
      if (signalType === 'answer') await setRemote(data);
      else if (signalType === 'ice') await addCandidate(data);
    },
    close() {
      closed = true;
      try { channel.close(); } catch { /* already closed */ }
      pc.close();
    },
  };
}

// =====================================================================
// RECEIVER
// =====================================================================
export function createReceiver({ transfer, sendSignal, onOpen, onProgress, onComplete, onError }) {
  let closed = false;
  let done = false;
  const chunks = [];
  let received = 0;

  const fail = (message) => {
    if (closed || done) return;
    done = true;
    onError(message);
  };

  const { pc, setRemote, addCandidate } = createPeer({
    transferId: transfer.id,
    peerUsername: transfer.from,
    sendSignal,
    onFailed: fail,
  });

  const report = progressReporter(transfer.fileSize, onProgress);

  async function finish() {
    if (done) return;
    done = true;
    if (received !== transfer.fileSize) {
      onError(`Incomplete file: got ${received} of ${transfer.fileSize} bytes`);
      return;
    }
    const blob = new Blob(chunks, { type: transfer.contentType || 'application/octet-stream' });
    chunks.length = 0;
    const checksum = await sha256Hex(await blob.arrayBuffer());
    onComplete(blob, checksum);
  }

  // The sender created the DataChannel; we receive it here
  pc.ondatachannel = (event) => {
    const channel = event.channel;
    channel.binaryType = 'arraybuffer';

    channel.onopen = () => onOpen();

    channel.onmessage = (msg) => {
      if (typeof msg.data === 'string') {
        const control = JSON.parse(msg.data);
        if (control.kind === 'done') finish();
        return;
      }
      chunks.push(msg.data);
      received += msg.data.byteLength;
      report(received);
      if (received >= transfer.fileSize) finish();
    };

    channel.onclose = () => fail('Connection closed before the whole file arrived');
  };

  return {
    async handleSignal(signalType, data) {
      if (signalType === 'offer') {
        await setRemote(data);
        const answer = await pc.createAnswer();
        await pc.setLocalDescription(answer);
        sendSignal({
          type: 'SIGNAL',
          to: transfer.from,
          transferId: transfer.id,
          signalType: 'answer',
          data: { type: answer.type, sdp: answer.sdp },
        });
      } else if (signalType === 'ice') {
        await addCandidate(data);
      }
    },
    close() {
      closed = true;
      pc.close();
    },
  };
}
