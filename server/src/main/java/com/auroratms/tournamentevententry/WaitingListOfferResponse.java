package com.auroratms.tournamentevententry;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.Date;
import java.util.List;

@Data
@AllArgsConstructor
public class WaitingListOfferResponse {
    private long eventId;
    private List<OfferedEntry> offered;
    private int numEntries;
    private Integer openSpots;
    private boolean unlimited;

    @Data
    @AllArgsConstructor
    public static class OfferedEntry {
        private long eventEntryId;
        private String profileId;
        private String playerName;
        private Date paymentDeadline;
    }
}
