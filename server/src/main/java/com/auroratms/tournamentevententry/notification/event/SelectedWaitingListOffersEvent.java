package com.auroratms.tournamentevententry.notification.event;

import java.util.List;

public class SelectedWaitingListOffersEvent {
    private final long eventId;
    private final List<Long> eventEntryIds;

    public SelectedWaitingListOffersEvent(long eventId, List<Long> eventEntryIds) {
        this.eventId = eventId;
        this.eventEntryIds = List.copyOf(eventEntryIds);
    }

    public long getEventId() {
        return eventId;
    }

    public List<Long> getEventEntryIds() {
        return eventEntryIds;
    }
}
