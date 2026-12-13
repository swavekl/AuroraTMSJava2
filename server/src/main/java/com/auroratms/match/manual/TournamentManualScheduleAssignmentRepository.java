package com.auroratms.match.manual;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Persistence queries for manual assignments, including tournament and target-key lookups. */
public interface TournamentManualScheduleAssignmentRepository extends JpaRepository<TournamentManualScheduleAssignmentEntity, Long> {
    /**
     * Lists a tournament's assignments in stable event and round order.
     * @param tournamentFk id of the tournament to list
     */
    List<TournamentManualScheduleAssignmentEntity> findAllByTournamentFkOrderByEventFkAscRoundOrdinalNumberAscDivisionIdxAscGroupNumAsc(long tournamentFk);
    /**
     * Lists assignments for a specific event within a tournament.
     * @param tournamentFk id of the owning tournament
     * @param eventFk id of the event to list
     */
    List<TournamentManualScheduleAssignmentEntity> findAllByTournamentFkAndEventFk(long tournamentFk, long eventFk);
    /**
     * Finds the existing row for an event assignment target, if present.
     * @param tournamentFk id of the owning tournament
     * @param eventFk id of the event
     * @param assignmentTargetKey stable key identifying the assignment target
     */
    Optional<TournamentManualScheduleAssignmentEntity> findByTournamentFkAndEventFkAndAssignmentTargetKey(long tournamentFk, long eventFk, String assignmentTargetKey);
    /**
     * Finds an assignment by id while ensuring it belongs to the given tournament.
     * @param id assignment id
     * @param tournamentFk id of the owning tournament
     */
    Optional<TournamentManualScheduleAssignmentEntity> findByIdAndTournamentFk(long id, long tournamentFk);
}
