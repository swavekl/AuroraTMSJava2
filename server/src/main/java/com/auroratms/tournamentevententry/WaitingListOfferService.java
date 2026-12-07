package com.auroratms.tournamentevententry;

import com.auroratms.event.TournamentEvent;
import com.auroratms.event.TournamentEventEntityService;
import com.auroratms.paymentrefund.CartSession;
import com.auroratms.paymentrefund.CartSessionService;
import com.auroratms.paymentrefund.PaymentRefundFor;
import com.auroratms.profile.UserProfile;
import com.auroratms.profile.UserProfileService;
import com.auroratms.tournamententry.TournamentEntry;
import com.auroratms.tournamententry.TournamentEntryService;
import com.auroratms.tournamentevententry.notification.EventEntryChangePublisher;
import com.auroratms.users.UserRolesHelper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.time.DateUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class WaitingListOfferService {

    private final TournamentEventEntityService tournamentEventService;
    private final TournamentEventEntryService eventEntryService;
    private final TournamentEntryService tournamentEntryService;
    private final UserProfileService userProfileService;
    private final CartSessionService cartSessionService;
    private final EventEntryChangePublisher eventEntryChangePublisher;

    @Value("${waiting-list.offer-response-hours:12}")
    private int offerResponseHours;

    @Transactional
    public WaitingListOfferResponse offerSelectedEntries(long eventId, WaitingListOfferRequest request) {
        requireDirectorAccess();
        if (request == null || request.getEventEntryIds() == null || request.getEventEntryIds().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select at least one waiting-list player.");
        }

        List<Long> requestedIds = request.getEventEntryIds();
        if (requestedIds.stream().anyMatch(Objects::isNull) || new HashSet<>(requestedIds).size() != requestedIds.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The selected event-entry IDs must be unique and non-null.");
        }

        // Lock the event and its queue so concurrent director offers and reorders serialize.
        TournamentEvent tournamentEvent = tournamentEventService.getForUpdate(eventId);
        List<TournamentEventEntry> queue = eventEntryService.listWaitingListEntriesForEvent(eventId);
        Map<Long, TournamentEventEntry> queueById = queue.stream()
                .collect(Collectors.toMap(TournamentEventEntry::getId, Function.identity()));
        List<TournamentEventEntry> selectedEntries = new ArrayList<>(requestedIds.size());
        for (Long eventEntryId : requestedIds) {
            TournamentEventEntry selectedEntry = queueById.get(eventEntryId);
            if (selectedEntry == null || selectedEntry.getStatus() != EventEntryStatus.ENTERED_WAITING_LIST ||
                    selectedEntry.getTournamentFk() != tournamentEvent.getTournamentFk()) {
                throw conflict("One or more selected players are no longer waiting for this event. Refresh the waiting list and try again.");
            }
            selectedEntries.add(selectedEntry);
        }

        long occupiedSpots = eventEntryService.getCountValidEntriesInEvent(eventId);
        boolean unlimited = tournamentEvent.getMaxEntries() == 0;
        int openSpots = unlimited ? Integer.MAX_VALUE :
                (int) Math.max(0L, (long) tournamentEvent.getMaxEntries() - occupiedSpots);
        if (!unlimited && selectedEntries.size() > openSpots) {
            throw conflict("There are no longer enough open spots for all selected players. Refresh the waiting list and try again.");
        }

        Date now = new Date();
        List<WaitingListOfferResponse.OfferedEntry> offered = new ArrayList<>(selectedEntries.size());
        for (TournamentEventEntry selectedEntry : selectedEntries) {
            Date paymentDeadline = DateUtils.addHours(now, offerResponseHours);
            CartSession cartSession = cartSessionService.findSessionFor(
                    PaymentRefundFor.TOURNAMENT_ENTRY, selectedEntry.getTournamentEntryFk());
            if (cartSession.getSessionUUID() == null) {
                cartSession = cartSessionService.startSessionWithDeadline(
                        PaymentRefundFor.TOURNAMENT_ENTRY, selectedEntry.getTournamentEntryFk(), paymentDeadline);
            } else {
                Date existingDeadline = cartSessionService.getExpirationDate(cartSession);
                if (existingDeadline != null) {
                    paymentDeadline = existingDeadline;
                }
            }

            selectedEntry.setStatus(EventEntryStatus.PENDING_CONFIRMATION);
            selectedEntry.setCartSessionId(cartSession.getSessionUUID());
            eventEntryService.update(selectedEntry);

            TournamentEntry tournamentEntry = tournamentEntryService.get(selectedEntry.getTournamentEntryFk());
            UserProfile profile = userProfileService.getProfile(tournamentEntry.getProfileId());
            String firstName = profile != null && profile.getFirstName() != null ? profile.getFirstName() : "";
            String lastName = profile != null && profile.getLastName() != null ? profile.getLastName() : "";
            String playerName = (firstName + " " + lastName).trim();
            if (playerName.isEmpty()) {
                playerName = "Unknown player";
            }
            offered.add(new WaitingListOfferResponse.OfferedEntry(
                    selectedEntry.getId(), tournamentEntry.getProfileId(), playerName, paymentDeadline));
        }

        int updatedEntryCount = (int) eventEntryService.getCountValidEntriesInEvent(eventId);
        tournamentEvent.setNumEntries(updatedEntryCount);
        tournamentEventService.update(tournamentEvent);

        List<Long> offeredIds = selectedEntries.stream().map(TournamentEventEntry::getId).toList();
        eventEntryChangePublisher.publishSelectedWaitingListOffers(eventId, offeredIds);
        log.info("Tournament director {} offered spots in event {} (tournament {}) to event entries {}",
                UserRolesHelper.getCurrentUsername(), eventId, tournamentEvent.getTournamentFk(), offeredIds);

        Integer remainingOpenSpots = unlimited ? null : Math.max(0, tournamentEvent.getMaxEntries() - updatedEntryCount);
        return new WaitingListOfferResponse(eventId, offered, updatedEntryCount, remainingOpenSpots, unlimited);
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
