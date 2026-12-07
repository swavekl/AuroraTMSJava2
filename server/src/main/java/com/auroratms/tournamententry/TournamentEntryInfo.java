package com.auroratms.tournamententry;

import lombok.Data;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.auroratms.tournamentevententry.EventEntryStatus;

import java.util.List;
import java.util.Date;

@Data
public class TournamentEntryInfo {

    // tournament entry id
    private long entryId;

    // player profile id
    private String profileId;

    // last, first name
    private String firstName;
    private String lastName;

    // mobile number used by tournament staff to contact waiting-list players
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String mobilePhone;

    // player gender
    private String gender;

    // rating as of eligibility date
    private int eligibilityRating;

    // current rating
    private int seedRating;

    // ids of events player entered
    private List<Long> eventIds;

    // ids of events player is waiting on
    private List<Long> waitingListEventIds;

    // date when entered this event waiting list
    private List<Date> waitingListEnteredDates;

    // ids of events in pending confirmation state
    private List<Long> pendingEventIds;

    // number of confirmed events, used to help directors prioritize explicit offers
    private int confirmedEventCount;

    // event entry rows needed by waiting-list management actions and display
    private List<WaitingListEventEntryInfo> eventEntries;

    // event-specific partner information for doubles events; populated only when requested
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private List<DoublesPartnerInfo> doublesPartnerStatuses;

    // name of player's home club
    private String clubName;

    // state abbreviation
    private String state;

    @Data
    public static class DoublesPartnerInfo {
        private long eventId;
        private String partnerProfileId;
        private String partnerName;
        private Status status;

        public enum Status {
            CONFIRMED,
            REQUESTED
        }
    }

    @Data
    public static class WaitingListEventEntryInfo {
        private long eventEntryId;
        private long eventId;
        private EventEntryStatus status;
        private Date dateEntered;
        private Date paymentDeadline;
    }
}
