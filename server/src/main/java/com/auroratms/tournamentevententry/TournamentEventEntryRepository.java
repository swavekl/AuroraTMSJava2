package com.auroratms.tournamentevententry;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface TournamentEventEntryRepository extends JpaRepository<TournamentEventEntry, Long> {

    // gets all event entries for one tournament entry
    List<TournamentEventEntry> findByTournamentEntryFk(Long tournamentEntryFk);

    // gets all entries which were not finalized
    List<TournamentEventEntry> findAllByCartSessionId(String cartSessionUUID);

    // gets all event entries in all events of a tournament with one of specified statuses
    List<TournamentEventEntry> findAllByTournamentFkAndStatusInOrderByTournamentEntryFkAscTournamentEventFkAsc(Long tournamentFk, List<EventEntryStatus> statusList);

    // gets all event entries in one particular event that are ready for draws - i.e. confirmed
    List<TournamentEventEntry> findAllByTournamentEventFkEqualsAndStatusEquals(Long tournamentEventFk, EventEntryStatus eventEntryStatus);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select tee from TournamentEventEntry tee where tee.tournamentEventFk = ?1 and tee.status = ?2 " +
            "order by tee.dateEntered asc, tee.id asc")
    List<TournamentEventEntry> lockWaitingListForEvent(Long tournamentEventFk, EventEntryStatus eventEntryStatus);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select tee from TournamentEventEntry tee where tee.id = ?1")
    Optional<TournamentEventEntry> findByIdForUpdate(Long eventEntryId);

    // gets all event entries for a particular tournament entry i.e. player
    List<TournamentEventEntry> findAllByTournamentEntryFk(Long tournamentEntryId);

    // get entry by in given event
    TournamentEventEntry getTournamentEventEntryByTournamentEventFkEqualsAndTournamentEntryFkEquals(Long tournamentEventFk, Long TournamentEntryFk);

    List<TournamentEventEntry> findAllByTournamentEntryFkInAndStatusEquals(List<Long> tournamentEntryFks,
                                                                           EventEntryStatus status);

    // count of all event entries in one particular event that are in several different statuses
    long countByTournamentEventFkEqualsAndStatusIn(Long tournamentEventFk, List<EventEntryStatus> statusList);

    @Query("select tee.tournamentEventFk, count(tee.id) from TournamentEventEntry tee " +
            "where tee.tournamentFk = ?1 and tee.status = ?2 group by tee.tournamentEventFk")
    List<Object[]> countWaitingListEntriesByEvent(Long tournamentFk, EventEntryStatus status);

    @Query("select tee.tournamentEventFk, count(tee.id) from TournamentEventEntry tee " +
            "where tee.tournamentFk = ?1 and tee.status in (?2) group by tee.tournamentEventFk")
    List<Object[]> countCapacityEntriesByEvent(Long tournamentFk, List<EventEntryStatus> statusList);

    // gets count of all event entries in all events of a tournament
    int countByTournamentFkEqualsAndStatusIn(Long tournamentEventFk, List<EventEntryStatus> statusList);

    @Query("select count(distinct tee.tournamentEntryFk) from TournamentEventEntry tee " +
            "where tee.tournamentFk = ?1 and tee.status in (?2)")
    int countTournamentEntries(Long tournamentFk, List<EventEntryStatus> statusList);

    // find all entries for players who have an event entry with given status (e.g. waiting list)
    @Query("from TournamentEventEntry tee2" +
            " where tee2.tournamentEntryFk in (" +
            "   select distinct tee.tournamentEntryFk" +
            "   from TournamentEventEntry tee" +
            "   where tee.tournamentFk = ?1 and tee.status = ?2" +
            ")"
    )
    List<TournamentEventEntry> findAllEntriesByTournamentFkWithEventStatus(Long tournamentFk, EventEntryStatus status);

    @Query("from TournamentEventEntry tee2 where tee2.tournamentFk = ?1 and tee2.tournamentEntryFk in (" +
            "select distinct tee.tournamentEntryFk from TournamentEventEntry tee " +
            "where tee.tournamentFk = ?1 and tee.status in (?2)) " +
            "order by tee2.tournamentEntryFk asc, tee2.tournamentEventFk asc")
    List<TournamentEventEntry> findAllEntriesByTournamentFkWithAnyEventStatus(Long tournamentFk, List<EventEntryStatus> statuses);

    @Query("select distinct tee.tournamentEntryFk from TournamentEventEntry tee " +
            "where tee.tournamentFk = ?1 order by tee.tournamentEntryFk")
    List<Long> findAllTournamentEntryIds(Long tournamentFk);

    /**
     * Counts distinct entry ids for this tournament.  Those entries which have no events anymore will be skipped
     * @param tournamentEntryFk
     * @return
     */
    @Query("select count(distinct tee.tournamentEntryFk) " +
            "from TournamentEventEntry tee where tee.tournamentFk = ?1")
    int countDistinctByTournamentEntryFk(long tournamentEntryFk);
}
