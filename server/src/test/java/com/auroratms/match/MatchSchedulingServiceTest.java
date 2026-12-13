package com.auroratms.match;

import com.auroratms.AbstractServiceTest;
import com.auroratms.draw.DrawType;
import com.auroratms.event.TournamentEvent;
import com.auroratms.event.TournamentEventEntityService;
import com.auroratms.match.manual.ManualScheduleAssignmentDto;
import com.auroratms.match.manual.TournamentManualScheduleAssignmentService;
import com.auroratms.tournament.Tournament;
import com.auroratms.tournament.TournamentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.jdbc.Sql;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class MatchSchedulingServiceTest extends AbstractServiceTest {

    private static final long AURORA_FALL_OPEN_ID = 900900L;
    private static final long AURORA_FALL_OPEN_WITH_GROUP_7_ID = 910900L;

    @Autowired
    private MatchSchedulingService matchSchedulingService;

    @Autowired
    private TournamentEventEntityService tournamentEventEntityService;

    @Autowired
    private TournamentService tournamentService;

    @Autowired
    private MatchCardService matchCardService;

    @Autowired
    private TournamentManualScheduleAssignmentService manualScheduleAssignmentService;


    @Test
    public void testThreeDayTournamentScheduleGeneration() {
        long previousEventFk = 0L;
        TournamentEvent tournamentEvent = null;
        int numTablesPerGroup = 2;
        for (int day = 1; day <= 3; day++) {
            List<MatchCard> matchCards = matchSchedulingService.generateScheduleForDay(153L, day);
            for (MatchCard matchCard : matchCards) {
                long eventFk = matchCard.getEventFk();
                if (eventFk != previousEventFk) {
                    tournamentEvent = tournamentEventEntityService.get(eventFk);
                    numTablesPerGroup = tournamentEvent.getNumTablesPerGroup();
                    System.out.println("event = " + tournamentEvent.getName() + " numTablesPerGroup = " + numTablesPerGroup);
                    previousEventFk = eventFk;
                }
            }
        }
    }

    /** Loads the exported Aurora Fall Open data, retrieves it through services, and checks generated day schedules. */
    @Test
    @Sql("classpath:match/2026-aurora-fall-open-scheduling.sql")
    public void schedulesImportedAuroraFallOpenDaysWithoutTableCollisions() {
        Tournament tournament = tournamentService.getByKey(AURORA_FALL_OPEN_ID);
        assertEquals("2026 Aurora Fall Open", tournament.getName());

        List<TournamentEvent> events = (List<TournamentEvent>) tournamentEventEntityService
                .list(AURORA_FALL_OPEN_ID, Pageable.unpaged());
        assertEquals(12, events.size(), "all exported event configurations should be available through the event service");

        List<MatchCard> exportedMatchCards = events.stream()
                .flatMap(event -> matchCardService.findAllForEvent(event.getId()).stream())
                .toList();
        assertEquals(136, exportedMatchCards.size(), "all exported match cards should be available through MatchCardService");

        for (String eventName : List.of("U-1000", "U-1800")) {
            TournamentEvent event = events.stream().filter(item -> eventName.equals(item.getName())).findFirst().orElseThrow();
            assertFalse(matchCardService.findAllForEvent(event.getId()).stream()
                            .anyMatch(card -> card.getDrawType() == DrawType.ROUND_ROBIN && card.getGroupNum() == 7),
                    eventName + " old draw should not contain RR group 7");
        }

        for (int day = 1; day <= 2; day++) {
            List<MatchCard> scheduledCards = matchSchedulingService.generateScheduleForDay(AURORA_FALL_OPEN_ID, day);
            assertFalse(scheduledCards.isEmpty(), "the exported tournament should have scheduled cards on day " + day);
            assertNoTableOverlaps(scheduledCards, tournament.getConfiguration().getNumberOfTables());
        }
    }

    /** Confirms a saved RR group lock is used by full-day scheduling with the exported U-1000 draw. */
    @Test
    @Sql("classpath:match/2026-aurora-fall-open-scheduling.sql")
    public void appliesManualRoundRobinGroupAssignmentToExportedDraw() {
        TournamentEvent event = tournamentEventEntityService.list(AURORA_FALL_OPEN_ID, Pageable.unpaged()).stream()
                .filter(item -> "U-1000".equals(item.getName()))
                .findFirst().orElseThrow();
        assertTrue(matchCardService.findAllForEvent(event.getId()).stream()
                .anyMatch(card -> card.getDrawType() == DrawType.ROUND_ROBIN && card.getGroupNum() == 6));

        ManualScheduleAssignmentDto assignment = new ManualScheduleAssignmentDto();
        assignment.setEventId(event.getId());
        assignment.setRoundOrdinalNumber(1);
        assignment.setDivisionIdx(0);
        assignment.setAssignmentScope("RR_GROUP");
        assignment.setGroupNum(6);
        assignment.setDay(2);
        assignment.setStartTime(14.0);
        assignment.setTableNumbers(List.of(11, 12));
        manualScheduleAssignmentService.upsertAll(AURORA_FALL_OPEN_ID, List.of(assignment));

        List<MatchCard> scheduledCards = matchSchedulingService.generateScheduleForDay(AURORA_FALL_OPEN_ID, 2);
        MatchCard lockedGroup = scheduledCards.stream()
                .filter(card -> card.getEventFk() == event.getId())
                .filter(card -> card.getDrawType() == DrawType.ROUND_ROBIN && card.getGroupNum() == 6)
                .findFirst().orElseThrow();
        assertEquals("11,12", lockedGroup.getAssignedTables());
        assertEquals(14.0, lockedGroup.getStartTime());
        assertEquals(90, lockedGroup.getDuration());
        assertNoTableOverlaps(scheduledCards, tournamentService.getByKey(AURORA_FALL_OPEN_ID)
                .getConfiguration().getNumberOfTables());
    }

    /** Applies the two Sunday group 7 locks to U-1000 and U-1800 from the redone export. */
    @Test
    @Sql("classpath:match/2026-aurora-fall-open-scheduling-with-group-7.sql")
    public void appliesManualAssignmentsToNewGroupSevenInBothEvents() {
        List<TournamentEvent> events = (List<TournamentEvent>) tournamentEventEntityService
                .list(AURORA_FALL_OPEN_WITH_GROUP_7_ID, Pageable.unpaged());
        TournamentEvent u1000 = events.stream().filter(item -> "U-1000".equals(item.getName())).findFirst().orElseThrow();
        TournamentEvent u1800 = events.stream().filter(item -> "U-1800".equals(item.getName())).findFirst().orElseThrow();

        assertGroupSevenExists(u1000);
        assertGroupSevenExists(u1800);

        ManualScheduleAssignmentDto u1000Assignment = createGroupAssignment(u1000.getId(), 7, List.of(5, 6));
        ManualScheduleAssignmentDto u1800Assignment = createGroupAssignment(u1800.getId(), 7, List.of(11, 12));
        manualScheduleAssignmentService.upsertAll(AURORA_FALL_OPEN_WITH_GROUP_7_ID, List.of(u1000Assignment, u1800Assignment));

        List<MatchCard> scheduledCards = matchSchedulingService.generateScheduleForDay(
                AURORA_FALL_OPEN_WITH_GROUP_7_ID, 2);
        assertAssignedGroup(scheduledCards, u1000.getId(), "5,6");
        assertAssignedGroup(scheduledCards, u1800.getId(), "11,12");
        TournamentEvent u1900 = events.stream().filter(item -> "U-1900".equals(item.getName())).findFirst().orElseThrow();
        MatchCard u1900GroupFive = scheduledCards.stream()
                .filter(card -> card.getEventFk() == u1900.getId())
                .filter(card -> card.getDrawType() == DrawType.ROUND_ROBIN && card.getGroupNum() == 5)
                .findFirst().orElseThrow();
        assertNotNull(u1900GroupFive.getAssignedTables(),
                "U-1900 RR should be scheduled before the manually constrained events' SE rounds reserve tables");
        assertEquals(15.5, u1900GroupFive.getStartTime(),
                "U-1900 RR group 5 should be able to start at its configured 3:30 PM time");
        assertNoTableOverlaps(scheduledCards, tournamentService.getByKey(AURORA_FALL_OPEN_WITH_GROUP_7_ID)
                .getConfiguration().getNumberOfTables());
    }

    /** Confirms surgical Fix scheduling places all selected RR cards before either selected event's SE round. */
    @Test
    @Sql("classpath:match/2026-aurora-fall-open-scheduling-with-group-7.sql")
    public void surgicalFixSchedulesU1900RoundRobinBeforeU1000AndU1800Elimination() {
        List<TournamentEvent> events = (List<TournamentEvent>) tournamentEventEntityService
                .list(AURORA_FALL_OPEN_WITH_GROUP_7_ID, Pageable.unpaged());
        TournamentEvent u1000 = events.stream().filter(item -> "U-1000".equals(item.getName())).findFirst().orElseThrow();
        TournamentEvent u1800 = events.stream().filter(item -> "U-1800".equals(item.getName())).findFirst().orElseThrow();
        TournamentEvent u1900 = events.stream().filter(item -> "U-1900".equals(item.getName())).findFirst().orElseThrow();
        manualScheduleAssignmentService.upsertAll(AURORA_FALL_OPEN_WITH_GROUP_7_ID, List.of(
                createGroupAssignment(u1000.getId(), 7, List.of(5, 6)),
                createGroupAssignment(u1800.getId(), 7, List.of(11, 12))));

        List<Long> selectedCardIds = List.of(
                findGroupCard(u1000, 7).getId(),
                findGroupCard(u1800, 7).getId(),
                findGroupCard(u1900, 5).getId());
        List<MatchCard> scheduledCards = matchSchedulingService.generateScheduleForMatchCards(
                AURORA_FALL_OPEN_WITH_GROUP_7_ID, 2, selectedCardIds);

        assertAssignedGroup(scheduledCards, u1000.getId(), "5,6");
        assertAssignedGroup(scheduledCards, u1800.getId(), "11,12");
        MatchCard u1900GroupFive = scheduledCards.stream()
                .filter(card -> card.getEventFk() == u1900.getId())
                .filter(card -> card.getDrawType() == DrawType.ROUND_ROBIN && card.getGroupNum() == 5)
                .findFirst().orElseThrow();
        assertEquals(15.5, u1900GroupFive.getStartTime());
        assertNotNull(u1900GroupFive.getAssignedTables());
        assertNoTableOverlaps(scheduledCards, tournamentService.getByKey(AURORA_FALL_OPEN_WITH_GROUP_7_ID)
                .getConfiguration().getNumberOfTables());
    }

    /** Confirms an event's redone draw contains the requested RR group 7 match card. */
    private void assertGroupSevenExists(TournamentEvent event) {
        assertTrue(matchCardService.findAllForEvent(event.getId()).stream()
                .anyMatch(card -> card.getDrawType() == DrawType.ROUND_ROBIN && card.getGroupNum() == 7),
                event.getName() + " redone draw should contain RR group 7");
    }

    /** Finds an RR group card by group number for surgical scheduling test input. */
    private MatchCard findGroupCard(TournamentEvent event, int groupNum) {
        return matchCardService.findAllForEvent(event.getId()).stream()
                .filter(card -> card.getDrawType() == DrawType.ROUND_ROBIN && card.getGroupNum() == groupNum)
                .findFirst().orElseThrow();
    }

    /** Builds a Sunday 2 PM manual assignment for one RR group. */
    private ManualScheduleAssignmentDto createGroupAssignment(long eventId, int groupNum, List<Integer> tables) {
        ManualScheduleAssignmentDto assignment = new ManualScheduleAssignmentDto();
        assignment.setEventId(eventId);
        assignment.setRoundOrdinalNumber(1);
        assignment.setDivisionIdx(0);
        assignment.setAssignmentScope("RR_GROUP");
        assignment.setGroupNum(groupNum);
        assignment.setDay(2);
        assignment.setStartTime(14.0);
        assignment.setTableNumbers(tables);
        return assignment;
    }

    /** Checks the assigned tables and Sunday 2 PM start time for an event's RR group 7 card. */
    private void assertAssignedGroup(List<MatchCard> cards, long eventId, String assignedTables) {
        MatchCard groupCard = cards.stream()
                .filter(card -> card.getEventFk() == eventId)
                .filter(card -> card.getDrawType() == DrawType.ROUND_ROBIN && card.getGroupNum() == 7)
                .findFirst().orElseThrow();
        assertEquals(assignedTables, groupCard.getAssignedTables());
        assertEquals(14.0, groupCard.getStartTime());
        assertEquals(90, groupCard.getDuration());
        assertEquals(2, groupCard.getDay());
    }

    /** Checks that cards assigned to the same table have no overlapping scheduled intervals. */
    private void assertNoTableOverlaps(List<MatchCard> matchCards, int tableCount) {
        Map<Integer, List<MatchCard>> cardsByTable = new HashMap<>();
        for (MatchCard matchCard : matchCards) {
            if (matchCard.getAssignedTables() == null || matchCard.getAssignedTables().isBlank()) { continue; }
            for (String tableText : matchCard.getAssignedTables().split(",")) {
                int tableNumber = Integer.parseInt(tableText.trim());
                assertTrue(tableNumber >= 1 && tableNumber <= tableCount,
                        "assigned table must be in range: " + matchCard);
                cardsByTable.computeIfAbsent(tableNumber, ignored -> new ArrayList<>()).add(matchCard);
            }
        }

        for (Map.Entry<Integer, List<MatchCard>> entry : cardsByTable.entrySet()) {
            List<MatchCard> tableCards = entry.getValue().stream()
                    .sorted(java.util.Comparator.comparingDouble(MatchCard::getStartTime)).toList();
            for (int index = 1; index < tableCards.size(); index++) {
                MatchCard previous = tableCards.get(index - 1);
                MatchCard current = tableCards.get(index);
                double previousEnd = previous.getStartTime() + previous.getDuration() / 60.0;
                assertTrue(previousEnd <= current.getStartTime(),
                        "table " + entry.getKey() + " has overlapping cards: " + previous + " and " + current);
            }
        }
    }

    private void checkMatchCard(TournamentEvent tournamentEvent, int numTablesPerGroup, MatchCard matchCard, long eventFk) {
        String assignedTables = matchCard.getAssignedTables();
        int groupNum = matchCard.getGroupNum();
        assertNotEquals("", assignedTables, "tables are not assigned for match for group " + groupNum + " in event " + tournamentEvent.getName());
        String[] tableNumbers = assignedTables.split(",");
        int numMatches = matchCard.getMatches().size();
        System.out.println("groupNum " + groupNum + " numMatches " + numMatches);
        if (matchCard.getDrawType() == DrawType.ROUND_ROBIN) {
            int expectedAssignedTablesCount = (numMatches == 6) ? ((numTablesPerGroup == 2) ? 2 : 1) : 1;
            assertEquals(expectedAssignedTablesCount, tableNumbers.length, "wrong number of tables for group " + groupNum + " in event " + tournamentEvent.getName());
            int expectedDuration = (numMatches == 6) ? ((numTablesPerGroup == 2) ? 90 : 180) : 90;
            assertEquals(expectedDuration, matchCard.getDuration(), "wrong matches duration for group " + groupNum);
        } else {
            assertEquals(1, tableNumbers.length, "wrong number of tables for group " + groupNum);
            int numberOfGames = matchCard.getNumberOfGames();
            int expectedDuration = (numberOfGames == 3) ? 20 : ((numberOfGames == 5) ? 30 : 60);
            assertEquals(expectedDuration, matchCard.getDuration(), "wrong matches duration for group " + groupNum);
        }
    }
}
