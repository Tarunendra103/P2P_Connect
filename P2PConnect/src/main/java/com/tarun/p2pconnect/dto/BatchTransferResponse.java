package com.tarun.p2pconnect.dto;

import java.util.List;

/**
 * One file sent to several people:
 *  - fileId:     the shared file record
 *  - uploadUrl:  ONE signed upload link if anyone was offline (null if everyone was online)
 *  - transfers:  one record per recipient, each with its own method and status
 */
public record BatchTransferResponse(
        Long fileId,
        String uploadUrl,
        List<TransferDto> transfers
) {}
