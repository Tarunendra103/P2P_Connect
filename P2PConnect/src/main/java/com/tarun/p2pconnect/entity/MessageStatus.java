package com.tarun.p2pconnect.entity;

public enum MessageStatus {
    SENT,       // saved on the server, receiver hasn't got it yet
    DELIVERED   // pushed to the receiver's open connection
}
