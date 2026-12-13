package com.auroratms.match.manual;

import com.auroratms.AbstractServiceTest;
import com.auroratms.event.TournamentEvent;
import com.auroratms.event.TournamentEventEntityService;
import com.auroratms.event.TournamentEventRound;
import com.auroratms.event.TournamentEventRoundDivision;
import com.auroratms.event.TournamentRoundsConfiguration;
import com.auroratms.match.MatchCardRepository;
import com.auroratms.tournament.Tournament;
import com.auroratms.tournament.TournamentConfiguration;
import com.auroratms.tournament.TournamentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit coverage for listing, creating, and deleting manual schedule assignments. */
@ExtendWith(MockitoExtension.class)
@TestPropertySource(properties = "spring.hazelcast.config=classpath:hazelcast-test.yaml")
class TournamentManualScheduleAssignmentServiceTest extends AbstractServiceTest {

    private static final long TOURNAMENT_ID = 930L;
    private static final long EVENT_ID = 42L;

    @Mock
    private TournamentManualScheduleAssignmentRepository repository;
    @Mock
    private TournamentEventEntityService eventService;
    @Mock
    private TournamentService tournamentService;
    @Mock
    private MatchCardRepository matchCardRepository;

    private TournamentManualScheduleAssignmentService service;

    /** Builds the service with mocked collaborators before each test. */
    @BeforeEach
    void setUp() {
        service = new TournamentManualScheduleAssignmentService(repository, eventService, tournamentService, matchCardRepository);
    }

    /** Confirms saved rows are mapped into the tournament-wide assignment response. */
    @Test
    void listForTournamentMapsPersistedRowsToDtos() {
        TournamentManualScheduleAssignmentEntity entity = assignmentEntity(501L);
        when(repository.findAllByTournamentFkOrderByEventFkAscRoundOrdinalNumberAscDivisionIdxAscGroupNumAsc(TOURNAMENT_ID))
                .thenReturn(List.of(entity));

        List<ManualScheduleAssignmentDto> result = service.listForTournament(TOURNAMENT_ID);

        assertEquals(1, result.size());
        ManualScheduleAssignmentDto dto = result.get(0);
        assertEquals(501L, dto.getId());
        assertEquals(TOURNAMENT_ID, dto.getTournamentId());
        assertEquals(EVENT_ID, dto.getEventId());
        assertEquals("RR_GROUP:1:0:7", dto.getAssignmentTargetKey());
        assertEquals(List.of(11, 12), dto.getTableNumbers());
    }

    /** Confirms an RR group request is normalized, validated, and persisted. */
    @Test
    void upsertAllCreatesAnRrGroupAssignmentBeforeTheDrawContainsIt() {
        TournamentEvent event = qualifyingEvent();
        Tournament tournament = tournamentWithTwoDaysAndTwelveTables();

        when(eventService.get(EVENT_ID)).thenReturn(event);
        when(tournamentService.getByKey(TOURNAMENT_ID)).thenReturn(tournament);
        when(repository.findByTournamentFkAndEventFkAndAssignmentTargetKey(TOURNAMENT_ID, EVENT_ID, "RR_GROUP:1:0:7"))
                .thenReturn(Optional.empty());
        when(repository.save(any(TournamentManualScheduleAssignmentEntity.class))).thenAnswer(invocation -> {
            TournamentManualScheduleAssignmentEntity entity = invocation.getArgument(0);
            entity.setId(501L);
            return entity;
        });

        ManualScheduleAssignmentDto request = new ManualScheduleAssignmentDto();
        request.setEventId(EVENT_ID);
        request.setRoundOrdinalNumber(1);
        request.setDivisionIdx(0);
        request.setAssignmentScope("RR_GROUP");
        request.setGroupNum(7);
        request.setDay(2);
        request.setStartTime(13.5);
        request.setTableNumbers(List.of(11, 12));

        List<ManualScheduleAssignmentDto> result = service.upsertAll(TOURNAMENT_ID, List.of(request));

        assertEquals(1, result.size());
        assertEquals(501L, result.get(0).getId());
        assertEquals(TOURNAMENT_ID, result.get(0).getTournamentId());
        assertEquals("RR_GROUP:1:0:7", result.get(0).getAssignmentTargetKey());
        assertEquals(List.of(11, 12), result.get(0).getTableNumbers());

        ArgumentCaptor<TournamentManualScheduleAssignmentEntity> captor = ArgumentCaptor.forClass(TournamentManualScheduleAssignmentEntity.class);
        verify(repository).save(captor.capture());
        TournamentManualScheduleAssignmentEntity saved = captor.getValue();
        assertEquals(TOURNAMENT_ID, saved.getTournamentFk());
        assertEquals(EVENT_ID, saved.getEventFk());
        assertEquals("RR_GROUP:1:0:7", saved.getAssignmentTargetKey());
        assertEquals("11,12", saved.getAssignedTables());
        assertEquals(2, saved.getDay());
        assertEquals(13.5, saved.getStartTime());
    }

    /** Confirms editing an RR assignment can move its group from 6 to 7 and update its target key. */
    @Test
    void upsertAllAllowsChangingTheAssignedRrGroup() {
        TournamentEvent event = qualifyingEvent();
        Tournament tournament = tournamentWithTwoDaysAndTwelveTables();
        TournamentManualScheduleAssignmentEntity existing = assignmentEntity(501L, 6);

        when(eventService.get(EVENT_ID)).thenReturn(event);
        when(tournamentService.getByKey(TOURNAMENT_ID)).thenReturn(tournament);
        when(repository.findByTournamentFkAndEventFkAndAssignmentTargetKey(TOURNAMENT_ID, EVENT_ID, "RR_GROUP:1:0:7"))
                .thenReturn(Optional.empty());
        when(repository.findByIdAndTournamentFk(501L, TOURNAMENT_ID)).thenReturn(Optional.of(existing));
        when(repository.save(any(TournamentManualScheduleAssignmentEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ManualScheduleAssignmentDto request = new ManualScheduleAssignmentDto();
        request.setId(501L);
        request.setEventId(EVENT_ID);
        request.setRoundOrdinalNumber(1);
        request.setDivisionIdx(0);
        request.setAssignmentScope("RR_GROUP");
        request.setGroupNum(7);
        request.setDay(2);
        request.setStartTime(14.0);
        request.setTableNumbers(List.of(5, 6));

        ManualScheduleAssignmentDto result = service.upsertAll(TOURNAMENT_ID, List.of(request)).get(0);

        assertEquals(7, result.getGroupNum());
        assertEquals("RR_GROUP:1:0:7", result.getAssignmentTargetKey());
        assertEquals(7, existing.getGroupNum());
        assertEquals("RR_GROUP:1:0:7", existing.getAssignmentTargetKey());
    }

    /** Confirms deletion returns the removed assignment and deletes its entity. */
    @Test
    void deleteReturnsTheDeletedAssignmentAndRemovesItFromRepository() {
        TournamentManualScheduleAssignmentEntity entity = assignmentEntity(501L);
        when(repository.findByIdAndTournamentFk(501L, TOURNAMENT_ID)).thenReturn(Optional.of(entity));

        ManualScheduleAssignmentDto result = service.delete(TOURNAMENT_ID, 501L);

        assertEquals(501L, result.getId());
        assertEquals(EVENT_ID, result.getEventId());
        assertEquals("RR_GROUP:1:0:7", result.getAssignmentTargetKey());
        assertEquals(List.of(11, 12), result.getTableNumbers());
        verify(repository).delete(entity);
    }

    /**
     * Builds a representative persisted RR group assignment for test cases.
     * @param id database id assigned to the fixture
     */
    private TournamentManualScheduleAssignmentEntity assignmentEntity(long id) {
        return assignmentEntity(id, 7);
    }

    /** Builds an RR assignment fixture for the specified group. */
    private TournamentManualScheduleAssignmentEntity assignmentEntity(long id, int groupNum) {
        TournamentManualScheduleAssignmentEntity entity = new TournamentManualScheduleAssignmentEntity();
        entity.setId(id);
        entity.setTournamentFk(TOURNAMENT_ID);
        entity.setEventFk(EVENT_ID);
        entity.setRoundOrdinalNumber(1);
        entity.setDivisionIdx(0);
        entity.setAssignmentScope("RR_GROUP");
        entity.setAssignmentTargetKey("RR_GROUP:1:0:" + groupNum);
        entity.setGroupNum(groupNum);
        entity.setDay(2);
        entity.setStartTime(13.5);
        entity.setAssignedTables("11,12");
        return entity;
    }

    /** Builds a qualifying RR event configuration with one division. */
    private TournamentEvent qualifyingEvent() {
        TournamentEventRoundDivision division = new TournamentEventRoundDivision();
        division.setDivisionIdx(0);
        division.setDivisionName("Qualifying");
        division.setPlayersPerGroup(4);

        TournamentEventRound round = new TournamentEventRound();
        round.setOrdinalNum(1);
        round.setRoundName("Qualifying RR");
        round.setSingleElimination(false);
        round.setDivisions(List.of(division));

        TournamentRoundsConfiguration roundsConfiguration = new TournamentRoundsConfiguration();
        roundsConfiguration.setRounds(List.of(round));

        TournamentEvent event = new TournamentEvent();
        event.setId(EVENT_ID);
        event.setTournamentFk(TOURNAMENT_ID);
        event.setMaxEntries(32);
        event.setPlayersPerGroup(4);
        event.setRoundsConfiguration(roundsConfiguration);
        return event;
    }

    /** Builds a two-day tournament configuration with twelve available tables. */
    private Tournament tournamentWithTwoDaysAndTwelveTables() {
        TournamentConfiguration configuration = new TournamentConfiguration();
        configuration.setNumberOfTables(12);

        Tournament tournament = new Tournament();
        tournament.setId(TOURNAMENT_ID);
        tournament.setConfiguration(configuration);
        tournament.setStartDate(Date.from(Instant.parse("2027-06-05T00:00:00Z")));
        tournament.setEndDate(Date.from(Instant.parse("2027-06-06T00:00:00Z")));
        return tournament;
    }
}
