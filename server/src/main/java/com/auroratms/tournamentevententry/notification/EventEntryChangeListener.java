package com.auroratms.tournamentevententry.notification;

import com.auroratms.account.AccountEntity;
import com.auroratms.account.AccountService;
import com.auroratms.event.TournamentEvent;
import com.auroratms.event.TournamentEventEntityService;
import com.auroratms.notification.SystemPrincipalExecutor;
import com.auroratms.paymentrefund.CartSession;
import com.auroratms.paymentrefund.CartSessionService;
import com.auroratms.paymentrefund.PaymentRefundFor;
import com.auroratms.paymentrefund.PaymentRefundService;
import com.auroratms.profile.UserProfile;
import com.auroratms.profile.UserProfileService;
import com.auroratms.tournament.Tournament;
import com.auroratms.tournament.TournamentService;
import com.auroratms.tournamententry.TournamentEntry;
import com.auroratms.tournamententry.TournamentEntryService;
import com.auroratms.tournamententry.notification.EventEntryInfo;
import com.auroratms.tournamententry.notification.TournamentEventListener;
import com.auroratms.tournamentevententry.EventEntryStatus;
import com.auroratms.tournamentevententry.TournamentEventEntry;
import com.auroratms.tournamentevententry.TournamentEventEntryService;
import com.auroratms.tournamentevententry.notification.event.EventEntryChangeEvent;
import com.auroratms.tournamentevententry.notification.event.SelectedWaitingListOffersEvent;
import com.auroratms.utils.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.time.DateUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import jakarta.mail.MessagingException;
import java.util.*;

/**
 * Listener for handling tournament event withdrawal (manual or as a result of cleanup).
 * Moves the next person on the waiting list to the spot which opened up and informs them
 * to pay by email.
 */
@Component
@Slf4j
@RequiredArgsConstructor  // instead of autowired
public class EventEntryChangeListener {

    private final TournamentEventEntityService tournamentEventEntityService;

    private final TournamentEventEntryService tournamentEventEntryService;

    private final TournamentEntryService tournamentEntryService;

    private final TournamentService tournamentService;

    private final CartSessionService cartSessionService;

    private final EmailService emailService;

    private final UserProfileService userProfileService;

    private final AccountService accountService;

    private final PaymentRefundService paymentRefundService;

    @Value("${client.host.url}")
    private String clientHostUrl;

    @Value("${waiting-list.offer-response-hours:12}")
    private int offerResponseHours;

    @org.springframework.scheduling.annotation.Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, condition = "!#event.waitForCompletion")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handleEventEntryChangedEvent(EventEntryChangeEvent event) {
        executeEventChange(event);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, condition = "#event.waitForCompletion")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handleEventEntryChangedEventAndWait(EventEntryChangeEvent event) {
        executeEventChange(event);
    }

    @org.springframework.scheduling.annotation.Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handleSelectedWaitingListOffers(SelectedWaitingListOffersEvent event) {
        synchronized (this) {
            SystemPrincipalExecutor task = new SystemPrincipalExecutor() {
                @Override
                protected void taskBody() {
                    for (Long eventEntryId : event.getEventEntryIds()) {
                        try {
                            TournamentEventEntry eventEntry = tournamentEventEntryService.get(eventEntryId);
                            if (eventEntry.getTournamentEventFk() != event.getEventId() ||
                                    eventEntry.getStatus() != EventEntryStatus.PENDING_CONFIRMATION) {
                                log.warn("Skipping offer email for event entry {} because it is no longer pending confirmation",
                                        eventEntryId);
                                continue;
                            }
                            CartSession cartSession = cartSessionService.findSessionFor(
                                    PaymentRefundFor.TOURNAMENT_ENTRY, eventEntry.getTournamentEntryFk());
                            Date paymentDeadline = cartSessionService.getExpirationDate(cartSession);
                            sendEmail(eventEntry, paymentDeadline);
                        } catch (RuntimeException e) {
                            log.error("Unable to send notifications for selected waiting-list event entry {}", eventEntryId, e);
                        }
                    }
                }
            };
            task.execute();
        }
    }

    private void executeEventChange(EventEntryChangeEvent event) {
        // if a player is on the waiting for more than one event which was freed up
        // ensure only one event entry is processed at a time so only one card session is created
        synchronized (this) {
            // run this task as system principal, so we have access to various services
            SystemPrincipalExecutor task = new SystemPrincipalExecutor() {
                @Override
                protected void taskBody() {
                    handleEventEntryChangedEventInternal(event);
                }
            };
            task.execute();
        }
    }

    /**
     * @param event
     */
    @Transactional
    public void handleEventEntryChangedEventInternal(EventEntryChangeEvent event) {
        TournamentEvent tournamentEvent = tournamentEventEntityService.get(event.getEventId());
        log.info("Got tournament entry event of type " + event.getChangeType() + " for event " + tournamentEvent.getName() + " entry status " + event.getStatus());

        // check if anyone is on the waiting list in this event
        List<TournamentEventEntry> waitingListEntries = tournamentEventEntryService.listWaitingListEntriesForEvent(event.getEventId());
        log.info("There are " + waitingListEntries.size() + " players on the waiting list for event id (" + event.getEventId() + ") " + tournamentEvent.getName());
        if (!waitingListEntries.isEmpty()) {
            // check if there is room in this event
            long confirmedEntriesCount = tournamentEventEntryService.getCountValidEntriesInEvent(event.getEventId());
            log.info(confirmedEntriesCount + " spots are entered, pending confirmation or deletion");
            int maxEntries = tournamentEvent.getMaxEntries();
            long availableEventEntries = maxEntries - confirmedEntriesCount;
            log.info(availableEventEntries + " spots are available for people on the waiting list for event " + tournamentEvent.getName());
            // the first entry is the one we need
            for (int i = 0; i < availableEventEntries && i < waitingListEntries.size(); i++) {
                TournamentEventEntry waitingListEntry = waitingListEntries.get(i);
                // start a 'cart session' which will last 12 hours
                // this will give the player time to confirm entry by payment
                // if they don't confirm in 12 hours a cleanup job will
                // throw them out of the event
                Date paymentDeadline = DateUtils.addHours(new Date(), offerResponseHours);
                // If a player was already moved from one waiting list to pending payment there will be already a cart session
                // check it is the case, so we don't create multiple sessions and avoid one of them expiring and removing entries associated with it
                CartSession cartSession = cartSessionService.findSessionFor(PaymentRefundFor.TOURNAMENT_ENTRY, waitingListEntry.getTournamentEntryFk());
                if (cartSession.getSessionUUID() == null) {
                    log.info("Creating new cart session");
                    cartSession = cartSessionService.startSessionWithDeadline(
                            PaymentRefundFor.TOURNAMENT_ENTRY, waitingListEntry.getTournamentEntryFk(), paymentDeadline);
                } else {
                    log.info("Found existing cart session with id " + cartSession.getSessionUUID());
                    paymentDeadline = cartSessionService.getExpirationDate(cartSession);
                }
                waitingListEntry.setCartSessionId(cartSession.getSessionUUID());
                waitingListEntry.setStatus(EventEntryStatus.PENDING_CONFIRMATION);
                tournamentEventEntryService.update(waitingListEntry);

                String playerFullName = sendEmail(waitingListEntry, paymentDeadline);
                log.info("Moved player %s from waiting list to event entry pending payment".formatted(playerFullName));
            }
            // Moving a queue entry to PENDING_CONFIRMATION reserves capacity. Keep the
            // stored event count in sync for callers that use the configured numEntries.
            int updatedEntryCount = (int) tournamentEventEntryService.getCountValidEntriesInEvent(event.getEventId());
            if (tournamentEvent.getNumEntries() != updatedEntryCount) {
                tournamentEvent.setNumEntries(updatedEntryCount);
                tournamentEventEntityService.update(tournamentEvent);
            }
        }
    }

    private String sendEmail(TournamentEventEntry tournamentEventEntry, Date paymentDeadline) {
        String playerFullName = null;
        try {
            // get personal information of a person who was added to the event
            TournamentEntry tournamentEntry = tournamentEntryService.get(tournamentEventEntry.getTournamentEntryFk());
            String profileId = tournamentEntry.getProfileId();
            UserProfile userProfile = userProfileService.getProfile(profileId);
            String playerFirstName = userProfile.getFirstName();
            String playerLastName = userProfile.getLastName();
            String playerEmail = userProfile.getEmail();
            playerFullName = playerLastName + ", " + playerFirstName;

            // get tournament director for this tournament
            long tournamentFk = tournamentEntry.getTournamentFk();
            Tournament tournament = tournamentService.getByKey(tournamentFk);
            String tournamentName = tournament.getName();
            String contactEmail = tournament.getEmail();
            String contactName = tournament.getContactName();
            String contactPhone = tournament.getPhone();

            // get event name
            TournamentEvent tournamentEvent = tournamentEventEntityService.get(tournamentEventEntry.getTournamentEventFk());
            String eventName = tournamentEvent.getName();
            double feeAdult = tournamentEvent.getFeeAdult();
            double feeJunior = tournamentEvent.getFeeJunior();
            String eventDateAndTime = new EventEntryInfo(tournament.getStartDate(), tournamentEvent).getEventDayAndTime();

            // send the existing player offer email; the director receives a separate concise message below
            Map<String, Object> templateModel = new HashMap<>();
            templateModel.put("playerFirstName", playerFirstName);
            templateModel.put("playerLastName", playerLastName);
            templateModel.put("tournamentName", tournamentName);
            templateModel.put("tournamentDirectorName", contactName);
            templateModel.put("tournamentDirectorPhone", contactPhone);
            templateModel.put("tournamentDirectorEmail", contactEmail);

            templateModel.put("eventName", eventName);
            templateModel.put("eventPrice", feeAdult);
            templateModel.put("eventPriceJunior", feeJunior);
            templateModel.put("eventDateAndTime", eventDateAndTime);

            String currency = this.getTournamentCurrency(tournamentFk);
            templateModel.put("currency", currency);

            templateModel.put("cartSessionExpiration", paymentDeadline);
            templateModel.put("responseWindowHours", offerResponseHours);

            // get other events
            addEventsInformation(templateModel, tournament, tournamentEventEntry.getTournamentEntryFk());

            String eventEntryUrl = "%s/ui/entries/entrywizard/%d/edit/%d".formatted(
                    this.clientHostUrl, tournamentFk, tournamentEntry.getId());
            templateModel.put("eventEntryUrl", eventEntryUrl);

            String emailSubject = "%s - you were added to %s event".formatted(tournamentName, eventName);

//            try {
//                emailService.sendMessageUsingThymeleafTemplate(playerEmail, null, emailSubject,
//                        "tournament-entry/tournament-entry-waiting-to-pending.html", templateModel);
//            } catch (MessagingException e) {
//                log.error("Unable to send waiting-list offer email to player " + playerFullName, e);
//            }

            Map<String, Object> directorModel = new HashMap<>();
            directorModel.put("playerFullName", playerFirstName + " " + playerLastName);
            directorModel.put("eventName", eventName);
            String mobilePhone = userProfile.getMobilePhone();
            directorModel.put("mobilePhone", formatPhoneForDisplay(mobilePhone));
            directorModel.put("mobilePhoneTel", mobilePhone == null ? null : mobilePhone.replaceAll("[^+\\d]", ""));
            directorModel.put("eventEntryUrl", eventEntryUrl);
            directorModel.put("responseWindowHours", offerResponseHours);
            directorModel.put("enteredEvents", templateModel.get("enteredEvents"));
            String directorSubject = "Waiting list offer: %s — %s".formatted(eventName, playerFirstName + " " + playerLastName);
            if (contactEmail != null && !contactEmail.isBlank()) {
                try {
                    emailService.sendMessageUsingThymeleafTemplate(contactEmail, null, directorSubject,
                            "tournament-entry/waiting-list-offer-director.html", directorModel);
                } catch (MessagingException e) {
                    log.error("Unable to send waiting-list offer email to tournament director for " + playerFullName, e);
                }
            } else {
                log.warn("Unable to send waiting-list offer email to tournament director because no contact email is configured for tournament {}",
                        tournamentFk);
            }
        } catch (RuntimeException e) {
            log.error("Unable to prepare waiting-list offer email for " + playerFullName, e);
        }
        return playerFullName;
    }

    private String getTournamentCurrency(long tournamentId) {
        try {
            String tournamentOwnerLoginId = tournamentService.getTournamentOwner(tournamentId);
            if (tournamentOwnerLoginId != null) {
                String userProfileId = this.userProfileService.getProfileByLoginId(tournamentOwnerLoginId);
                if (userProfileId != null) {
                    AccountEntity accountEntity = this.accountService.findById(userProfileId);
                    String currency = this.paymentRefundService.getAccountCurrency(accountEntity.getAccountId());
                    if (currency != null && !currency.isBlank()) {
                        return currency.toUpperCase();
                    }
                }
            }
        } catch (RuntimeException e) {
            log.warn("Unable to retrieve tournament currency for tournament {}; using USD in waiting-list offer email",
                    tournamentId);
        }
        return "USD";
    }

    private String formatPhoneForDisplay(String phoneNumber) {
        if (phoneNumber == null) {
            return null;
        }
        return phoneNumber.replaceFirst("(\\d{3})[\\s-]?(\\d{3})[\\s-]?(\\d{4})", "$1 $2 $3");
    }

    /**
     * Adds events (confirmed and waited on) to the context
     *
     * @param templateModel
     * @param tournament
     * @param tournamentEntryId
     */
    private int addEventsInformation(Map<String, Object> templateModel, Tournament tournament, long tournamentEntryId) {
        PageRequest pageRequest = PageRequest.of(0, 200);
        Collection<TournamentEvent> eventEntityCollection = tournamentEventEntityService.list(tournament.getId(), pageRequest);
        Date tournamentStartDate = tournament.getStartDate();

        // get this player's entries in this tournament
        List<TournamentEventEntry> eventEntries = tournamentEventEntryService.getEntries(tournamentEntryId);
        List<EventEntryInfo> enteredEvents = new ArrayList<>();

        for (TournamentEventEntry eventEntry : eventEntries) {
            if (Objects.requireNonNull(eventEntry.getStatus()) == EventEntryStatus.ENTERED) {
                TournamentEvent tournamentEvent = getEvent(eventEntry.getTournamentEventFk(), eventEntityCollection);
                if (tournamentEvent != null) {
                    enteredEvents.add(new EventEntryInfo(tournamentStartDate, tournamentEvent));
                }
            }
        }

        templateModel.put("enteredEvents", enteredEvents);
        return enteredEvents.size();
    }

    private TournamentEvent getEvent(long tournamentEventFk, Collection<TournamentEvent> eventEntityCollection) {
        for (TournamentEvent tournamentEvent : eventEntityCollection) {
            if (tournamentEvent.getId().equals(tournamentEventFk)) {
                return tournamentEvent;
            }
        }
        return null;
    }
}
