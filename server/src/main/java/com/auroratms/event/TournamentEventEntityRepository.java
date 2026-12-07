package com.auroratms.event;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

import jakarta.persistence.LockModeType;

import java.util.List;

@RepositoryRestResource
public interface TournamentEventEntityRepository extends JpaRepository<TournamentEventEntity, Long>  {

    // find page worth of events
    Page<TournamentEventEntity> findByTournamentFk(Long tournamentId, Pageable pageable);

    // get list of doubles events for this tournament
    List<TournamentEventEntity> findByTournamentFkAndDoublesIsTrue(Long tournamentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select tournamentEvent from TournamentEventEntity tournamentEvent where tournamentEvent.id = ?1")
    java.util.Optional<TournamentEventEntity> findByIdForUpdate(Long eventId);

}
