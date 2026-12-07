package com.auroratms.tournamentevententry;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;

import java.util.List;

@RestController
@RequestMapping("api")
@PreAuthorize("isAuthenticated()")
public class TournamentEventEntryController {

    @Autowired
    private TournamentEventEntryService tournamentEventEntryService;

    @Autowired
    private WaitingListQueueService waitingListQueueService;

    @Autowired
    private WaitingListOfferService waitingListOfferService;

    @GetMapping("/tournamententry/{tournamentEntryId}/tournamentevententries")
    public List<TournamentEventEntry> getAllEntries (@PathVariable Long tournamentEntryId) {
        return tournamentEventEntryService.getEntries(tournamentEntryId);
    }

    @GetMapping("/tournamentevententries/{eventId}")
    public List<TournamentEventEntry> getAllEntriesForEvent (@PathVariable Long eventId) {
        return tournamentEventEntryService.listAllForEvent(eventId);
    }

    @PostMapping("/tournamententry/{tournamentEntryId}/tournamentevententry")
    public TournamentEventEntry create(@PathVariable Long tournamentEntryId,
                                        @RequestBody TournamentEventEntry tournamentEventEntry) {
        return tournamentEventEntryService.create(tournamentEventEntry);
    }

    @PutMapping("/tournamententry/{tournamentEntryId}/tournamentevententry/{eventEntryId}")
    public TournamentEventEntry update(@PathVariable Long tournamentEntryId,
                                        @PathVariable Long eventEntryId,
                                        @RequestBody TournamentEventEntry tournamentEventEntry) {
        return tournamentEventEntryService.update(tournamentEventEntry);
    }

    @DeleteMapping("/tournamententry/{tournamentEntryId}/tournamentevententry/{eventEntryId}")
    public void delete(@PathVariable Long tournamentEntryId,
                       @PathVariable Long eventId) {
        tournamentEventEntryService.delete(eventId);
    }

    @PostMapping("/tournamentevent/{eventId}/waitinglist/reorder")
    @PreAuthorize("hasAuthority('TournamentDirectors') or hasAuthority('Admins')")
    public ResponseEntity<Void> reorderWaitingList(@PathVariable Long eventId,
                                                    @RequestBody WaitingListReorderRequest request) {
        waitingListQueueService.reorder(eventId, request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/tournamentevent/{eventId}/waitinglist/offer")
    @PreAuthorize("hasAuthority('TournamentDirectors') or hasAuthority('Admins')")
    public WaitingListOfferResponse offerWaitingListEntries(@PathVariable Long eventId,
                                                             @RequestBody WaitingListOfferRequest request) {
        return waitingListOfferService.offerSelectedEntries(eventId, request);
    }
}
