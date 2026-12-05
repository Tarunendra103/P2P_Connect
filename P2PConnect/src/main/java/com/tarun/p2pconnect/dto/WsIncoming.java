package com.tarun.p2pconnect.dto;

/**
 * Shape of every JSON message a client sends over the WebSocket.
 * Not every field is used by every type:
 *
 *   CHAT              {"type":"CHAT","to":"rahul","content":"hi"}
 *   SIGNAL            {"type":"SIGNAL","to":"rahul","transferId":7,"signalType":"offer","data":{...}}
 *   TRANSFER_PROGRESS {"type":"TRANSFER_PROGRESS","transferId":7,"bytes":524288}
 *   PING              {"type":"PING"}
 */
public record WsIncoming(
        String type,
        String to,
        String content,
        Long transferId,
        String signalType,   // "offer" | "answer" | "ice"
        Object data,         // WebRTC payload - the server never looks inside, it only forwards it
        Long bytes
) {}
