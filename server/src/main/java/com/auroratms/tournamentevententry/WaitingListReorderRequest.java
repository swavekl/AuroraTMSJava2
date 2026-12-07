package com.auroratms.tournamentevententry;

import lombok.Data;

@Data
public class WaitingListReorderRequest {
    private Long eventEntryId;
    private Long previousEntryId;
    private Long nextEntryId;
}
