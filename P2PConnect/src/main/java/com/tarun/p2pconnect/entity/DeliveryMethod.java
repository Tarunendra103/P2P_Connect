package com.tarun.p2pconnect.entity;

public enum DeliveryMethod {
    WEBRTC,   // direct peer-to-peer, the server never sees the file (Task 1)
    S3        // temporary cloud storage for offline receivers (Task 2, Phase 4)
}
