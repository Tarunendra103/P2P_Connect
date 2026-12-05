package com.tarun.p2pconnect.dto;

/** A short-lived, signed link to download one file directly from cloud storage. */
public record DownloadUrlResponse(
        String url,
        long expiresInSeconds
) {}
