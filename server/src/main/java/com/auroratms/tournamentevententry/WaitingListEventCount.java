package com.auroratms.tournamentevententry;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class WaitingListEventCount {
    private long eventId;
    private long count;
}
