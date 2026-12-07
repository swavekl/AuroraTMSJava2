package com.auroratms.tournamentevententry;

import lombok.Data;

import java.util.List;

@Data
public class WaitingListOfferRequest {
    private List<Long> eventEntryIds;
}
