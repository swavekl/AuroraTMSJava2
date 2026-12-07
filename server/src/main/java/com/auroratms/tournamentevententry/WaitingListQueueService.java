package com.auroratms.tournamentevententry;

import com.auroratms.event.TournamentEvent;
import com.auroratms.event.TournamentEventEntityService;
import com.auroratms.users.UserRolesHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class WaitingListQueueService {

    private static final long FIVE_MINUTES_MILLIS = 5L * 60L * 1000L;

    private final TournamentEventEntryRepository repository;
    private final TournamentEventEntryService eventEntryService;
    private final TournamentEventEntityService tournamentEventService;

    @Transactional
    public void reorder(long eventId, WaitingListReorderRequest request) {
        if (request == null || request.getEventEntryId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An event-entry ID is required.");
        }
        TournamentEvent tournamentEvent = tournamentEventService.get(eventId);
        requireDirectorAccess();

        List<TournamentEventEntry> queue = repository.lockWaitingListForEvent(eventId, EventEntryStatus.ENTERED_WAITING_LIST);
        TournamentEventEntry movedEntry = eventEntryService.getForUpdate(request.getEventEntryId());
        if (movedEntry.getTournamentEventFk() != eventId || movedEntry.getStatus() != EventEntryStatus.ENTERED_WAITING_LIST) {
            throw conflict("This player is no longer waiting for this event.");
        }
        if (tournamentEvent.getTournamentFk() != movedEntry.getTournamentFk()) {
            throw conflict("The event entry does not belong to this tournament event.");
        }

        boolean foundInQueue = queue.removeIf(entry -> entry.getId().equals(movedEntry.getId()));
        if (!foundInQueue) {
            throw conflict("The player's queue entry changed. Refresh the waiting list and try again.");
        }

        int insertionIndex = findInsertionIndex(queue, request);
        queue.add(insertionIndex, movedEntry);
        List<Date> previousTimestamps = new ArrayList<>(queue.size());
        for (TournamentEventEntry entry : queue) {
            previousTimestamps.add(entry.getDateEntered());
        }
        assignDateEntered(queue, insertionIndex);
        for (int i = 0; i < queue.size(); i++) {
            Date oldTimestamp = previousTimestamps.get(i);
            Date newTimestamp = queue.get(i).getDateEntered();
            if (!java.util.Objects.equals(oldTimestamp, newTimestamp)) {
                eventEntryService.update(queue.get(i));
            }
        }

        log.info("Tournament director {} reordered waiting-list entry {} for event {} in tournament {}",
                UserRolesHelper.getCurrentUsername(), movedEntry.getId(), eventId, tournamentEvent.getTournamentFk());
    }

    private int findInsertionIndex(List<TournamentEventEntry> queue, WaitingListReorderRequest request) {
        Long previousId = request.getPreviousEntryId();
        Long nextId = request.getNextEntryId();

        if (previousId == null) {
            if (queue.isEmpty() && nextId == null) {
                return 0;
            }
            if (queue.isEmpty() || !queue.get(0).getId().equals(nextId)) {
                throw conflict("The queue changed. Refresh the waiting list and try again.");
            }
            return 0;
        }

        int previousIndex = indexOf(queue, previousId);
        if (previousIndex < 0) {
            throw conflict("The queue changed. Refresh the waiting list and try again.");
        }

        if (nextId == null) {
            if (previousIndex != queue.size() - 1) {
                throw conflict("The queue changed. Refresh the waiting list and try again.");
            }
            return queue.size();
        }

        if (previousIndex + 1 >= queue.size() || !queue.get(previousIndex + 1).getId().equals(nextId)) {
            throw conflict("The queue changed. Refresh the waiting list and try again.");
        }
        return previousIndex + 1;
    }

    private int indexOf(List<TournamentEventEntry> queue, Long entryId) {
        for (int i = 0; i < queue.size(); i++) {
            if (queue.get(i).getId().equals(entryId)) {
                return i;
            }
        }
        return -1;
    }

    private void assignDateEntered(List<TournamentEventEntry> queue, int index) {
        if (queue.size() == 1) {
            if (queue.get(0).getDateEntered() == null) {
                queue.get(0).setDateEntered(new Date());
            }
            return;
        }

        if (index == 0) {
            Date next = queue.get(1).getDateEntered();
            if (next == null) {
                reSpaceSmallestRange(queue, index);
            } else {
                queue.get(index).setDateEntered(new Date(next.getTime() - FIVE_MINUTES_MILLIS));
            }
            return;
        }
        if (index == queue.size() - 1) {
            Date previous = queue.get(index - 1).getDateEntered();
            if (previous == null) {
                reSpaceSmallestRange(queue, index);
            } else {
                queue.get(index).setDateEntered(new Date(previous.getTime() + FIVE_MINUTES_MILLIS));
            }
            return;
        }

        Date previous = queue.get(index - 1).getDateEntered();
        Date next = queue.get(index + 1).getDateEntered();
        if (previous != null && next != null && next.getTime() - previous.getTime() > 1L) {
            queue.get(index).setDateEntered(new Date(previous.getTime() + (next.getTime() - previous.getTime()) / 2L));
        } else {
            reSpaceSmallestRange(queue, index);
        }
    }

    private void reSpaceSmallestRange(List<TournamentEventEntry> queue, int insertedIndex) {
        int start = insertedIndex;
        int end = insertedIndex;
        int size = queue.size();

        while (true) {
            int count = end - start + 1;
            Date left = start > 0 ? queue.get(start - 1).getDateEntered() : null;
            Date right = end < size - 1 ? queue.get(end + 1).getDateEntered() : null;

            if (left != null && right != null) {
                long span = right.getTime() - left.getTime();
                if (span > count) {
                    long step = span / (count + 1L);
                    for (int i = 0; i < count; i++) {
                        queue.get(start + i).setDateEntered(new Date(left.getTime() + step * (i + 1L)));
                    }
                    return;
                }
            } else if (left != null) {
                for (int i = 0; i < count; i++) {
                    queue.get(start + i).setDateEntered(new Date(left.getTime() + FIVE_MINUTES_MILLIS * (i + 1L)));
                }
                return;
            } else if (right != null) {
                for (int i = count - 1; i >= 0; i--) {
                    queue.get(start + i).setDateEntered(new Date(right.getTime() - FIVE_MINUTES_MILLIS * (count - i)));
                }
                return;
            } else {
                long anchor = System.currentTimeMillis();
                for (int i = 0; i < count; i++) {
                    queue.get(start + i).setDateEntered(new Date(anchor + FIVE_MINUTES_MILLIS * i));
                }
                return;
            }

            if (start > 0) {
                start--;
            }
            if (end < size - 1) {
                end++;
            }
            if (start == 0 && end == size - 1) {
                long anchor = System.currentTimeMillis();
                long first = anchor - FIVE_MINUTES_MILLIS * (size / 2L);
                for (int i = 0; i < size; i++) {
                    queue.get(i).setDateEntered(new Date(first + FIVE_MINUTES_MILLIS * i));
                }
                return;
            }
        }
    }

    private void requireDirectorAccess() {
        if (!UserRolesHelper.isTournamentDirector() && !UserRolesHelper.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tournament director access is required.");
        }
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
