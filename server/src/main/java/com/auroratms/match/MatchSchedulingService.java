package com.auroratms.match;

import com.auroratms.draw.DrawType;
import com.auroratms.event.*;
import com.auroratms.match.exception.MatchSchedulingException;
import com.auroratms.match.manual.TournamentManualScheduleAssignmentEntity;
import com.auroratms.match.manual.TournamentManualScheduleAssignmentService;
import com.auroratms.tournament.Tournament;
import com.auroratms.tournament.TournamentService;
import io.micrometer.core.instrument.util.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.util.*;
import java.util.stream.Stream;

/**
 * Generates tournament match-card schedules using configured rounds plus saved manual table constraints.
 *
 * <p>For a full-day generation, the service builds one availability matrix, loads constraints for the day's
 * events, and places manual RR group locks first. For each configured round ordinal, it schedules in two passes:
 * events with manual assignments first so their constrained tables are reserved before ordinary events, then
 * events without manual assignments. Completing each ordinal across both passes ensures all RR rounds are placed
 * before SE rounds begin. RR lock cards handled before the passes are tracked by id and skipped during normal
 * placement. SE matches are visited in bracket order and use
 * configured show-court tables from the selected round onward. If an RR lock cannot fit, its card is saved
 * without a table assignment so the normal unscheduled-card flow can report it.
 *
 * <p>The same constrained two-pass flow is used when regenerating selected events surgically; other events'
 * existing table reservations remain in the availability matrix.
 */
@Service
@Transactional
public class MatchSchedulingService {

    private static final Logger log = LoggerFactory.getLogger(MatchSchedulingService.class);
    @Autowired
    private MatchCardService matchCardService;

    @Autowired
    private TournamentEventEntityService tournamentEventEntityService;

    @Autowired
    private TournamentService tournamentService;

    @Autowired
    private TournamentManualScheduleAssignmentService manualAssignmentService;


    /**
     * Clears match schedule for all events in a day
     * @param tournamentId
     * @param day
     * @return
     */
    public List<MatchCard> clearScheduleForDay(long tournamentId, int day) {
        List<MatchCard> daysMatchCards = matchCardService.findAllForTournamentAndDay(tournamentId, day);
        for (MatchCard matchCard : daysMatchCards) {
            matchCard.setAssignedTables(null);
        }
        matchCardService.saveAllAndFlush(daysMatchCards);

        return daysMatchCards;
    }


    /**
     * Generates schedule for all events for the specified day by assigning tables to all round robin
     * and single elimination rounds
     *
     * @param tournamentId tournament id
     * @param day          day of the tournament to generate schedule for
     * @return all match cards for this day with table numbers and starting times assigned
     * @throws MatchSchedulingException when automatic placement cannot find an available table
     */
    public List<MatchCard> generateScheduleForDay(long tournamentId, int day) throws MatchSchedulingException {
        // make a matrix for marking which time slots are not available as we are filling up the schedule
        Tournament tournament = this.tournamentService.getByKey(tournamentId);
        int totalAvailableTables = tournament.getConfiguration().getNumberOfTables();
        TableAvailabilityMatrix matrix = new TableAvailabilityMatrix(totalAvailableTables);
        // generate them
        List<TournamentEvent> daysEvents = listEventsScheduledOnDay(tournamentId, day);
        int startingTableNumber = 1;
        double previousEventStartTime = 8.0d;
        Comparator<TournamentEvent> comparator = Comparator
                .comparing(TournamentEvent::getStartTime);
        Collections.sort(daysEvents, comparator);

        // Load only this day's constraints and partition events so constrained tables are claimed first.
        List<Long> dayEventIds = daysEvents.stream().map(TournamentEvent::getId).toList();
        List<TournamentManualScheduleAssignmentEntity> manualAssignments = manualAssignmentService.findSchedulerConstraints(tournamentId, dayEventIds);
        Set<Long> manualEventIds = new HashSet<>();
        manualAssignments.forEach(assignment -> manualEventIds.add(assignment.getEventFk()));
        Set<Long> firstPassMatchCardIds = new HashSet<>();
        // Reserve RR group locks before automatic placement, including cards that normal RR scheduling must skip.
        applyRoundRobinLocks(day, daysEvents, manualAssignments, matrix, firstPassMatchCardIds);
        int maximumRoundOrdinalNumber = findMaximumRoundOrdinalNumber(daysEvents);
        // Finish each round across both event passes before advancing, so no SE round takes tables ahead of another event's RR round.
        for (int ordinalNumber = 1; ordinalNumber <= maximumRoundOrdinalNumber; ordinalNumber++) {
          for (int pass = 1; pass <= 2; pass++) {
            log.info("Scheduling pass " + pass + " round " + ordinalNumber + " matches");
            for (TournamentEvent event : daysEvents) {
                boolean eventHasManualAssignment = manualEventIds.contains(event.getId());
                // Keep every event in exactly one pass, ensuring locked tables are reserved before other events use them.
                if ((pass == 1) != eventHasManualAssignment) { continue; }
                // start scheduling this event's matches from the 1st table if it is starting later
                if (event.getStartTime() != previousEventStartTime) {
                    startingTableNumber = 1;
                }
                previousEventStartTime = event.getStartTime();
                TournamentRoundsConfiguration roundsConfiguration = event.getRoundsConfiguration();
                if (roundsConfiguration != null) {
                    List<TournamentEventRound> rounds = roundsConfiguration.getRounds();
                    for (TournamentEventRound round : rounds) {
                        if (round.getOrdinalNum() != ordinalNumber) { continue; }
                        if (!isRoundScheduledOnDay(event, round, day, manualAssignments)) { continue; }
                        log.info("Scheduling round " + ordinalNumber + " matches for event " + event.getName());
                        List<TournamentEventRoundDivision> divisions = round.getDivisions();
                        for (TournamentEventRoundDivision division : divisions) {
                            DrawType drawType = round.isSingleElimination() ? DrawType.SINGLE_ELIMINATION : DrawType.ROUND_ROBIN;
                            List<MatchCard> divisionMatchCards = matchCardService.findAllForEventAndDrawTypeAndRoundAndDivision(
                                    event.getId(), drawType, round.getOrdinalNum(), division.getDivisionIdx());
                            if (!divisionMatchCards.isEmpty()) {
                                if (round.isSingleElimination()) {
                                    scheduleSingleEliminationMatches(totalAvailableTables, event, round, division, matrix,
                                            manualAssignments, firstPassMatchCardIds, pass == 1);
                                } else {
                                    startingTableNumber = scheduleRoundRobinMatches(startingTableNumber, totalAvailableTables, event, round, division, matrix,
                                            firstPassMatchCardIds, pass == 1,
                                            new TournamentEventConfigAdapter(event, round.getOrdinalNum(), division.getDivisionIdx()).getDay() == day);
                                }
                            }
                        }
                    }
                } else {
                    log.warn("No rounds configuration found for event " + event.getName());
                }
            }
          }
        }

        log.info("Finished scheduling second round matches");
        // get them
        return this.matchCardService.findAllForTournamentAndDay(tournamentId, day);
    }

    /**
     * Finds the maxium round number in the specified list of events
     * @param events
     * @return
     */
    private int findMaximumRoundOrdinalNumber(List<TournamentEvent> events) {
        int maxOrdinalNumber = 0;
        for (TournamentEvent event : events) {
            TournamentRoundsConfiguration roundsConfiguration = event.getRoundsConfiguration();
            if (roundsConfiguration == null) {
                log.error("No rounds configuration found for event " + event.getName());
                continue;
            }
            int ordinalNumber = roundsConfiguration.getRounds().stream()
                    .map(TournamentEventRound::getOrdinalNum)
                    .max(Integer::compareTo)
                    .orElse(0);
            maxOrdinalNumber = Math.max(maxOrdinalNumber, ordinalNumber);
        }
        return maxOrdinalNumber;
    }

    /**
     * Returns events that have at least one configured round or manual RR assignment on the requested day.
     * Round configurations can move later phases to a different tournament day
     * than the event's original day.
     * @param tournamentId tournament whose events are considered
     * @param day one-based tournament day to include
     */
    private List<TournamentEvent> listEventsScheduledOnDay(long tournamentId, int day) {
        List<TournamentEvent> allEvents = new ArrayList<>(tournamentEventEntityService.list(tournamentId, Pageable.unpaged()));
        Set<Long> manuallyScheduledEventIds = manualAssignmentService.findSchedulerConstraints(tournamentId,
                        allEvents.stream().map(TournamentEvent::getId).toList()).stream()
                .filter(assignment -> "RR_GROUP".equals(assignment.getAssignmentScope()))
                .filter(assignment -> assignment.getDay() != null && assignment.getDay() == day)
                .map(TournamentManualScheduleAssignmentEntity::getEventFk).collect(java.util.stream.Collectors.toSet());
        return new ArrayList<>(allEvents.stream()
                .filter(event -> event.getDay() == day ||
                        manuallyScheduledEventIds.contains(event.getId()) ||
                        (event.getRoundsConfiguration() != null &&
                                event.getRoundsConfiguration().getRounds() != null &&
                                event.getRoundsConfiguration().getRounds().stream()
                                        .anyMatch(round -> new TournamentEventConfigAdapter(
                                                event, round.getOrdinalNum(), 0).getDay() == day)))
                .sorted(Comparator.comparing(TournamentEvent::getStartTime))
                .toList());
    }

    /**
     * Checks whether a configured round runs on the requested day by configuration or RR manual override.
     * @param event event containing the configured round
     * @param round configured round whose day is checked
     * @param day one-based tournament day being scheduled
     * @param assignments manual constraints available for this scheduling run
     */
    private boolean isRoundScheduledOnDay(TournamentEvent event, TournamentEventRound round, int day,
                                          List<TournamentManualScheduleAssignmentEntity> assignments) {
        if (new TournamentEventConfigAdapter(event, round.getOrdinalNum(), 0).getDay() == day) { return true; }
        return assignments.stream().anyMatch(assignment -> "RR_GROUP".equals(assignment.getAssignmentScope())
                && assignment.getEventFk() == event.getId()
                && assignment.getRoundOrdinalNumber() == round.getOrdinalNum()
                && assignment.getDay() != null && assignment.getDay() == day);
    }

    /**
     * Reserves the assigned tables and time for each matching RR group before automatic placement begins.
     * Cards with a lock are tracked even when the lock is for another day, preventing automatic placement from
     * overwriting their saved manual values while this event is processed.
     * @param schedulingDay day currently being generated
     * @param events events included in this generation
     * @param assignments manual constraints loaded for the included events
     * @param matrix availability matrix shared by both scheduling passes
     * @param firstPassMatchCardIds ids of cards already processed before the normal passes
     */
    private void applyRoundRobinLocks(int schedulingDay,
                                      List<TournamentEvent> events,
                                      List<TournamentManualScheduleAssignmentEntity> assignments,
                                      TableAvailabilityMatrix matrix,
                                      Set<Long> firstPassMatchCardIds) {
        Map<Long, TournamentEvent> eventsById = new HashMap<>();
        events.forEach(event -> eventsById.put(event.getId(), event));
        for (TournamentManualScheduleAssignmentEntity assignment : assignments) {
            if (!"RR_GROUP".equals(assignment.getAssignmentScope())) { continue; }
            TournamentEvent event = eventsById.get(assignment.getEventFk());
            if (event == null) { continue; }
            List<MatchCard> groupCards = matchCardService.findAllForEventAndDrawTypeAndRoundAndDivision(
                            event.getId(), DrawType.ROUND_ROBIN, assignment.getRoundOrdinalNumber(), assignment.getDivisionIdx()).stream()
                    .filter(card -> Objects.equals(assignment.getGroupNum(), card.getGroupNum())).toList();
            TournamentEventRound round = Optional.ofNullable(event.getRoundsConfiguration())
                    .map(TournamentRoundsConfiguration::getRounds).orElse(List.of()).stream()
                    .filter(configuredRound -> configuredRound.getOrdinalNum() == assignment.getRoundOrdinalNumber())
                    .findFirst().orElse(null);
            TournamentEventRoundDivision division = round == null ? null : Optional.ofNullable(round.getDivisions()).orElse(List.of()).stream()
                    .filter(configuredDivision -> configuredDivision.getDivisionIdx() == assignment.getDivisionIdx())
                    .findFirst().orElse(null);
            if (round == null || division == null) { continue; }
            TournamentEventConfigAdapter adapter = new TournamentEventConfigAdapter(event, round.getOrdinalNum(), division.getDivisionIdx());
            List<Integer> tables = Arrays.stream(assignment.getAssignedTables().split(",")).map(Integer::parseInt).toList();
            for (MatchCard card : groupCards) {
                firstPassMatchCardIds.add(card.getId());
                boolean cardIsOnThisDay = card.getDay() == schedulingDay;
                boolean lockIsOnThisDay = Objects.equals(assignment.getDay(), schedulingDay);
                if (!cardIsOnThisDay && !lockIsOnThisDay) { continue; }
                card.setDay(assignment.getDay());
                card.setStartTime(assignment.getStartTime());
                card.setAssignedTables(null);
                if (lockIsOnThisDay) {
                    int allMatchesDuration = calculateAllMatchesDuration(adapter.getNumberOfGames(), card.getMatches().size(), adapter.getPointsPerGame());
                    int durationOnTable = roundedDuration(allMatchesDuration, tables.size());
                    card.setDuration(durationOnTable);
                    if (matrix.areTablesAvailable(tables, assignment.getStartTime(), durationOnTable)) {
                        tables.forEach(table -> matrix.markTableAsUnavailable(table, assignment.getStartTime(), durationOnTable));
                        card.setAssignedTables(assignment.getAssignedTables());
                    } else {
                        log.warn("Manual RR assignment cannot fit for event " + event.getName() + " group " + card.getGroupNum()
                                + "; leaving its match card unassigned");
                    }
                }
                matchCardService.save(card);
            }
        }
    }

    /**
     * Regenerates selected events while preserving table reservations for all other events on the day.
     * Constrained events are processed first, with RR locks reserved before either pass begins.
     *
     * @param tournamentId tournament id
     * @param day          day in which these events take place
     * @param matchCardIds match cards to generate schedule for
     * @return all match cards for the requested day after the selected events are rescheduled
     * @throws MatchSchedulingException when automatic placement cannot find an available table
     */
    public List<MatchCard> generateScheduleForMatchCards(long tournamentId, int day, List<Long> matchCardIds) throws MatchSchedulingException {
        Tournament tournament = this.tournamentService.getByKey(tournamentId);
        int totalAvailableTables = tournament.getConfiguration().getNumberOfTables();
        TableAvailabilityMatrix matrix = new TableAvailabilityMatrix(totalAvailableTables);

        // get all events played on this day at once
        List<TournamentEvent> dayTournamentEvents = listEventsScheduledOnDay(tournamentId, day);
        // make a map of id to name for easy lookup
        Map<Long, String> eventIdToNameMap = new HashMap<>();
        dayTournamentEvents.forEach(event -> {eventIdToNameMap.put(event.getId(), event.getName());});
        // fill the table availability matrix with all other match cards for that day
        // so that we know which tables are available.
        List<MatchCard> allTodaysMatchCards = this.matchCardService.findAllForTournamentAndDay(tournamentId, day);
        Set<Long> eventIdsToFix = new HashSet<>();
        List<MatchCard> matchCardsToFix = new ArrayList<>();
        // This method reschedules all match cards for each selected event. Do not
        // reserve tables held by other cards in those events, since the scheduling
        // methods below will assign those cards again as part of the same pass.
        for (MatchCard matchCard : allTodaysMatchCards) {
            if (matchCardIds.contains(matchCard.getId())) {
                eventIdsToFix.add(matchCard.getEventFk());
                matchCardsToFix.add(matchCard);
            }
        }
        for (MatchCard matchCard : allTodaysMatchCards) {
            if (!eventIdsToFix.contains(matchCard.getEventFk())) {
                String strAssignedTables = matchCard.getAssignedTables();
                String eventName = eventIdToNameMap.get(matchCard.getEventFk());
                log.info("Marking assigned tables " + strAssignedTables + " for event '" + eventName + "' as unavailable");
                if (StringUtils.isEmpty(strAssignedTables)) {
                    continue;
                }
                String[] assignedTables = strAssignedTables.split(",");
                int duration = matchCard.getDuration();
                for (int i = 0; i < assignedTables.length; i++) {
                    Integer assignedTable = Integer.parseInt(assignedTables[i]);
                    matrix.markTableAsUnavailable(assignedTable, matchCard.getStartTime(), duration);
                }
            }
        }

        // get list of event definitions that the match cards are for
        List<TournamentEvent> eventsToFix = dayTournamentEvents.stream()
                .filter(event -> {return eventIdsToFix.contains(event.getId());})
                .toList();
        for (TournamentEvent tournamentEvent : eventsToFix) {
            log.info("Need to fix match cards for event " + tournamentEvent.getName() + " eventId: " + tournamentEvent.getId());
        }

        log.info("State of table occupation before assignment");
        matrix.prettyPrint();

        // Load constraints only for selected events and reserve their RR locks before either pass starts.
        List<Long> targetEventIds = eventsToFix.stream().map(TournamentEvent::getId).toList();
        List<TournamentManualScheduleAssignmentEntity> manualAssignments = manualAssignmentService.findSchedulerConstraints(tournamentId, targetEventIds);
        Set<Long> manualEventIds = new HashSet<>();
        manualAssignments.forEach(assignment -> manualEventIds.add(assignment.getEventFk()));
        Set<Long> firstPassMatchCardIds = new HashSet<>();
        applyRoundRobinLocks(day, eventsToFix, manualAssignments, matrix, firstPassMatchCardIds);

        // schedule all match cards for these events - both RR and SE type
        int startingTableNumber = 1;
        double previousEventStartTime = 8.0d;
        int maximumRoundOrdinalNumber = findMaximumRoundOrdinalNumber(eventsToFix);
        // Keep the surgical regeneration order consistent with full-day generation.
        for (int ordinalNumber = 1; ordinalNumber <= maximumRoundOrdinalNumber; ordinalNumber++) {
          for (int pass = 1; pass <= 2; pass++) {
            for (TournamentEvent event : eventsToFix) {
                boolean eventHasManualAssignment = manualEventIds.contains(event.getId());
                // Do not let an unconstrained event reserve tables before selected constrained events.
                if ((pass == 1) != eventHasManualAssignment) { continue; }
                // start scheduling this event's matches from the 1st table if it is starting later
                if (event.getStartTime() != previousEventStartTime) {
                    startingTableNumber = 1;
                }
                previousEventStartTime = event.getStartTime();

                TournamentRoundsConfiguration roundsConfiguration = event.getRoundsConfiguration();
                if (roundsConfiguration != null) {
                    List<TournamentEventRound> rounds = roundsConfiguration.getRounds();
                    for (TournamentEventRound round : rounds) {
                        if (round.getOrdinalNum() != ordinalNumber) {
                            continue;
                        }
                        // Honor RR manual day overrides while selecting rounds for this surgical run.
                        if (!isRoundScheduledOnDay(event, round, day, manualAssignments)) {
                            continue;
                        }

                        log.info("Scheduling match cards for event " + event.getName() + " roundOrdinalNumber: " + round.getOrdinalNum());
                        List<TournamentEventRoundDivision> divisions = round.getDivisions();
                        for (TournamentEventRoundDivision division : divisions) {
                            long matchCardCount = matchCardsToFix.stream()
                                    .filter(matchCard -> matchCard.getEventFk() == event.getId())
                                    .filter(matchCard -> matchCardService.isConfiguredMatchCard(event, matchCard))
                                    .filter(matchCard -> matchCard.getRoundOrdinalNumber() == round.getOrdinalNum())
                                    .filter(matchCard -> matchCard.getDivisionIdx() == division.getDivisionIdx())
                                    .count();
                            log.info("Found " + matchCardCount + " in round " + round.getRoundName() + " division " + division.getDivisionName() + " in event " + event.getName());
                            if (matchCardCount > 0) {
                                if (round.isSingleElimination()) {
                                    scheduleSingleEliminationMatches(totalAvailableTables, event, round, division, matrix,
                                            manualAssignments, firstPassMatchCardIds, pass == 1);
                                } else {
                                    startingTableNumber = scheduleRoundRobinMatches(startingTableNumber, totalAvailableTables, event, round, division, matrix,
                                            firstPassMatchCardIds, pass == 1,
                                            new TournamentEventConfigAdapter(event, round.getOrdinalNum(), division.getDivisionIdx()).getDay() == day);
                                }
                            }
                        }
                    }
                }
            }
          }
        }


        // get them
        return this.matchCardService.findAllForTournamentAndDay(tournamentId, day);
    }

    /**
     * Schedules RR groups automatically, skipping cards already placed by a manual lock or earlier pass.
     * Automatic groups are processed only when their configured round day matches the scheduling day.
     * @param startingTableNumber first table considered for automatic RR groups
     * @param totalAvailableTables number of tables available in the tournament
     * @param event event definition containing the round
     * @param round configured RR round being scheduled
     * @param division division containing the RR groups
     * @param matrix table availability shared across events and passes
     * @param firstPassMatchCardIds ids already placed by the manual pre-pass or earlier scheduling pass
     * @param firstPass whether this invocation belongs to the constrained event pass
     * @param processAutomaticGroups whether this configured round is scheduled on the current day
     * @return next table number to try for the following RR group
     * @throws MatchSchedulingException when a group cannot be assigned an available table
     */
    private int scheduleRoundRobinMatches(int startingTableNumber,
                                          int totalAvailableTables,
                                          TournamentEvent event,
                                          TournamentEventRound round,
                                          TournamentEventRoundDivision division,
                                          TableAvailabilityMatrix matrix,
                                          Set<Long> firstPassMatchCardIds,
                                          boolean firstPass,
                                          boolean processAutomaticGroups) throws MatchSchedulingException {
        // calculate number of required tables to play this event if it were completely full
        TournamentEventConfigAdapter adapter = new TournamentEventConfigAdapter(event, round.getOrdinalNum(), division.getDivisionIdx());
        int numTablesPerGroup = adapter.getNumTablesPerGroup();
        int maxEntries = event.getMaxEntries();
        maxEntries = (maxEntries == 0) ? 16 : maxEntries;
        maxEntries = (event.isDoubles()) ? maxEntries / 2 : maxEntries;
        int playersPerGroup = adapter.getPlayersPerGroup();
        int maxNumGroups = maxEntries / playersPerGroup;
        int maxTablesNeeded = maxNumGroups * numTablesPerGroup;
        int playersToAdvance = adapter.getPlayersToAdvance();
        int numberOfGames = adapter.getNumberOfGames();
        int pointsPerGame = adapter.getPointsPerGame();
        double roundStartTime = adapter.getStartTime();
        log.info("-----------------------------------------------------------------------");
        log.info("Scheduling round robin matches for " + event.getName() + " round: " + round.getRoundName() + " division: " + division.getDivisionName() + " startTime: " + roundStartTime);
        log.info("-----------------------------------------------------------------------");
        log.info("numTablesPerGroup: " + numTablesPerGroup + " playersPerGroup: " + playersPerGroup + " maxNumGroups: " + maxNumGroups + " maxTablesNeeded: " + maxTablesNeeded);

        // assign tables to each match card
        int currentTableNum = startingTableNumber;
        List<MatchCard> divisionMatchCards = matchCardService.findAllForEventAndDrawTypeAndRoundAndDivision(
                event.getId(), DrawType.ROUND_ROBIN, round.getOrdinalNum(), division.getDivisionIdx());
        // if we need more tables to play all matches then are available then, push some matches to start later
        // this happens in Giant Round Robin events that schedule play in two parts (morning and afternoon)
        boolean mustStartAtStartTime = ((maxNumGroups * numTablesPerGroup) <= totalAvailableTables);
        for (MatchCard matchCard : divisionMatchCards) {
            // Manual locks already own their slot; ids also protect preprocessed cards from another pass.
            if (firstPassMatchCardIds.contains(matchCard.getId())) { continue; }
            // An RR manual day override may schedule only its locked group on this day.
            if (!processAutomaticGroups) { continue; }
            // Record pass-1 cards so a later pass cannot assign them a second time.
            if (firstPass) { firstPassMatchCardIds.add(matchCard.getId()); }
            log.info("Looking for table for group " + matchCard.getGroupNum());
            matchCard.setAssignedTables(null);
            // can't assign more tables than we have
            if (currentTableNum <= totalAvailableTables) {
                // calculate duration
                int numMatchesToPlay = matchCard.getMatches().size();
                int allMatchesDuration = calculateAllMatchesDuration(numberOfGames, numMatchesToPlay, pointsPerGame);
                int tablesToAssign = getNumTablesToAssign(numTablesPerGroup, numMatchesToPlay, playersPerGroup, playersToAdvance);
                log.info ("Found numMatchesToPlay: " + numMatchesToPlay + " allMatchesDuration: " + allMatchesDuration + " tablesToAssign: " + tablesToAssign);
                // assign tables and mark them as used - one at a time
                String assignedTables = "";
                int durationOnOneTable = Math.floorDiv(allMatchesDuration, tablesToAssign);
                // round up to the nearest 30 minutes, so it is nicely fitting into the matrix which is also 30 minutes based
                if (durationOnOneTable % TableAvailabilityMatrix.TIME_SLOT_SIZE_INT > 0) {
                    int numSlotsNeeded = (durationOnOneTable / TableAvailabilityMatrix.TIME_SLOT_SIZE_INT) + 1;
                    durationOnOneTable = numSlotsNeeded * TableAvailabilityMatrix.TIME_SLOT_SIZE_INT;
                }

                double assignedStartTime = roundStartTime;
                List<TableAvailabilityMatrix.AvailableTableInfo> reservationsForCard = new ArrayList<>();
                boolean assignmentComplete = true;
                for (int i = 0; i < tablesToAssign; i++) {
                    TableAvailabilityMatrix.AvailableTableInfo availableTable = matrix.findAvailableTable(roundStartTime, durationOnOneTable, currentTableNum, mustStartAtStartTime);
                    if (availableTable != null) {
                        matrix.markTableAsUnavailable(availableTable.tableNum, availableTable.startTime, durationOnOneTable);
                        reservationsForCard.add(availableTable);
                        assignedStartTime = availableTable.startTime;
                        assignedTables += (StringUtils.isEmpty(assignedTables)) ? "" : ",";
                        assignedTables += (availableTable.tableNum);

                        currentTableNum = availableTable.tableNum + 1;
                        // start over from first table if we got to the end
                        if (currentTableNum > totalAvailableTables) {
                            currentTableNum = startingTableNumber;
                        }
                    } else {
                        String message = "Unable to assign table number to group " + matchCard.getGroupNum() + " in '"
                                + event.getName() + "' event " + round.getRoundName() + " RR round " + division.getDivisionName() + " which starts at " + roundStartTime +
                                " due to lack of available table time.  You can assign a later starting time to this event or configure more tables to the prior event so it completes sooner.";
                        for (TableAvailabilityMatrix.AvailableTableInfo reservation : reservationsForCard) {
                            matrix.markTableAsAvailable(reservation.tableNum, reservation.startTime, durationOnOneTable);
                        }
                        log.warn(message + " Leaving this match card unassigned for the Fix flow.");
                        matrix.prettyPrint();
                        assignmentComplete = false;
                        break;
                    }
                }
                if (!assignmentComplete) {
                    matchCard.setAssignedTables(null);
                    matchCard.setStartTime(roundStartTime);
                    matchCard.setDuration(durationOnOneTable);
                    matchCard.setDay(adapter.getDay());
                    continue;
                }
                log.info("Assigned tables = " + assignedTables + " assignedStartTime = " + assignedStartTime + " for group " + matchCard.getGroupNum());
                log.info("--------------------------------------");

                matchCard.setAssignedTables(assignedTables);
                matchCard.setStartTime(assignedStartTime);
                matchCard.setDuration(durationOnOneTable);
            }

            matchCard.setDay(adapter.getDay());
        }
        log.info ("Saving match cards");
        matchCardService.saveAllAndFlush(divisionMatchCards);
        log.info ("Saved match cards");

        // even when all tables are not used 'reserve' them by skipping unused tables
        return startingTableNumber; // + maxTablesNeeded;
    }

    /**
     * Divides a lock's total match duration across its assigned tables and rounds up to the matrix slot size.
     * @param totalDuration duration of all group matches when played on one table
     * @param tableCount number of tables sharing the group matches
     * @return per-table duration rounded up to a scheduling slot boundary
     */
    private int roundedDuration(int totalDuration, int tableCount) {
        int duration = (int) Math.ceil((double) totalDuration / Math.max(1, tableCount));
        return (int) (Math.ceil((double) duration / TableAvailabilityMatrix.TIME_SLOT_SIZE_INT)
                * TableAvailabilityMatrix.TIME_SLOT_SIZE_INT);
    }

    /**
     * @param numTablesPerGroup
     * @param numMatchesToPlay
     * @param playersToAdvance
     * @return
     */
    private int getNumTablesToAssign(int numTablesPerGroup, int numMatchesToPlay, int playersPerGroup, int playersToAdvance) {
        // max matches if group was full
        List<MatchOpponents> matchesInOrder = MatchOrderGenerator.generateOrderOfMatches(playersPerGroup, playersToAdvance);
        int maxMatchesToPlay = matchesInOrder.size();

        int tablesToAssign = numTablesPerGroup;
        if (numMatchesToPlay < maxMatchesToPlay) {
            int matchesPerTable = Math.floorDiv(maxMatchesToPlay, numTablesPerGroup);
            int matchesPlayed = 0;
            tablesToAssign = 0;
            while (matchesPlayed < numMatchesToPlay) {
                tablesToAssign++;
                matchesPlayed += matchesPerTable;
            }
        }

        return tablesToAssign;
    }

    /**
     * @param numberOfGames
     * @param numMatchesToPlay
     * @param pointsPerGame
     * @return
     */
    private int calculateAllMatchesDuration(int numberOfGames, int numMatchesToPlay, int pointsPerGame) {
        int singleMatchDuration = 0;
        switch (numberOfGames) {
            case 3:
                singleMatchDuration = (pointsPerGame == 11) ? 20 : 25;
                break;
            case 5:
                singleMatchDuration = (pointsPerGame == 11) ? 25 : 30;
                break;
            case 7:
                singleMatchDuration = 40;
                break;
            default:
                singleMatchDuration = 20;
                break;
        }

        return (numMatchesToPlay * singleMatchDuration);
    }

    /**
     * Schedules SE cards in bracket order, preferring the prior round's tables and applying show-court limits.
     * A show-court assignment restricts each covered card to its configured table list from the selected round onward.
     * @param totalAvailableTables number of tables available in the tournament
     * @param event event definition containing the bracket
     * @param round configured SE round being scheduled
     * @param division division containing the bracket
     * @param matrix table availability shared across events and passes
     * @param manualAssignments constraints loaded for this scheduling run
     * @param firstPassMatchCardIds ids already processed by a previous step or pass
     * @param firstPass whether this invocation belongs to the constrained event pass
     */
    private void scheduleSingleEliminationMatches(int totalAvailableTables,
                                                  TournamentEvent event,
                                                  TournamentEventRound round,
                                                  TournamentEventRoundDivision division,
                                                  TableAvailabilityMatrix matrix,
                                                  List<TournamentManualScheduleAssignmentEntity> manualAssignments,
                                                  Set<Long> firstPassMatchCardIds,
                                                  boolean firstPass) {
        // schedule the single elimination round matches on the same tables where the round robin round matches were played
        TournamentEventConfigAdapter adapter = new TournamentEventConfigAdapter(event, round.getOrdinalNum(), division.getDivisionIdx());
        double eventStart = adapter.getStartTime();
        // range of tables the matches are played on in this event.
        log.info("-----------------------------------------------------------------------");
        log.info("Scheduling matches for '" + event.getName() + "' round: '" + round.getRoundName() + "' division: '" + division.getDivisionName() + "' startTime: " + eventStart);
        log.info("-----------------------------------------------------------------------");
        log.info("Finding the prior round's table range to prefer those tables");
        // Find the prior round's table range to prefer those tables and its
        // actual finish time for a same-day changeover.
        int previousDivisionIdx = division.getPreviousDivisionIdx();
        int previousRoundOrdinalNumber = round.getOrdinalNum() - 1;
        DrawType previousRoundDrawType = getPreviousRoundDrawType(event, previousRoundOrdinalNumber);
        int previousRoundDay = new TournamentEventConfigAdapter(
                event, previousRoundOrdinalNumber, previousDivisionIdx).getDay();
        boolean previousRoundIsSameDay = previousRoundDay == adapter.getDay();
        int eventFirstTableNum = totalAvailableTables;
        int eventLastTableNum = 1;
        Set<Integer> previousRoundTables = new TreeSet<>();
        double previousRoundEndTime = eventStart;
        boolean foundAssignedPreviousMatch = false;
        List<MatchCard> previousRoundMatchCards = matchCardService.findAllForEventAndDrawTypeAndRoundAndDivision(event.getId(), previousRoundDrawType, previousRoundOrdinalNumber, previousDivisionIdx);
        for (MatchCard matchCard : previousRoundMatchCards) {
            String assignedTables = matchCard.getAssignedTables();
            if (StringUtils.isEmpty(assignedTables)) {
                continue;
            }
            if (matchCard.getStartTime() >= TableAvailabilityMatrix.FIRST_TIME_SLOT) {
                double matchEndTime = matchCard.getStartTime() + ((double) matchCard.getDuration() / 60.0d);
                previousRoundEndTime = foundAssignedPreviousMatch
                        ? Math.max(previousRoundEndTime, matchEndTime)
                        : matchEndTime;
                foundAssignedPreviousMatch = true;
            }
            String[] tableNumbers = assignedTables.split(",");
            for (String tableNumber : tableNumbers) {
                if (StringUtils.isNotEmpty(tableNumber)) {
                    int iTableNumber = Integer.parseInt(tableNumber);
                    previousRoundTables.add(iTableNumber);
                    eventFirstTableNum = Math.min(eventFirstTableNum, iTableNumber);
                    eventLastTableNum = Math.max(eventLastTableNum, iTableNumber);
                }
            }
        }
        if (eventFirstTableNum == totalAvailableTables && eventLastTableNum == 1) {
            // There were no usable table assignments in the prior round.
            eventFirstTableNum = 1;
            for (int tableNumber = 1; tableNumber <= totalAvailableTables; tableNumber++) {
                previousRoundTables.add(tableNumber);
            }
        }
        log.info("Prior round firstTableNum = " + eventFirstTableNum + " lastTableNum = " + eventLastTableNum);
        double changeoverTime = previousRoundIsSameDay && foundAssignedPreviousMatch && previousRoundMatchCards.size() >= 8
                ? TableAvailabilityMatrix.TIME_SLOT_SIZE : 0;
        double currentRoundEarliestStart = previousRoundIsSameDay && foundAssignedPreviousMatch
                ? Math.max(eventStart, previousRoundEndTime + changeoverTime)
                : eventStart;
        log.info("Prior round ends at " + previousRoundEndTime + ", configured start time = " + eventStart +
                ", changeover = " + changeoverTime + ", using start time = " + currentRoundEarliestStart);

        // schedule this round matches on the same tables where the previous round matches were played
        int currentTableNum = eventFirstTableNum;
        DrawType currentRoundDrawType = (round.isSingleElimination()) ? DrawType.SINGLE_ELIMINATION : DrawType.ROUND_ROBIN;
        List<MatchCard> currentRoundMatchCards = matchCardService.findAllForEventAndDrawTypeAndRoundAndDivision(event.getId(),
                currentRoundDrawType, round.getOrdinalNum(), division.getDivisionIdx());
        // Process larger roundOf values first (for example 8, then 4, then 2) so each bracket stage follows its predecessor.
        currentRoundMatchCards.sort(Comparator.comparingInt(MatchCard::getRound).reversed()
                .thenComparingInt(MatchCard::getGroupNum));
        double currentRoundStartTime = currentRoundEarliestStart;
        double previousRoundStartTime = currentRoundStartTime;
        int previousRoundDuration = TableAvailabilityMatrix.TIME_SLOT_SIZE_INT;
        int currentRound = event.getMaxEntries();
        boolean firstMatch = true;
        for (MatchCard matchCard : currentRoundMatchCards) {
            // Skip cards placed by the RR pre-pass or an earlier scheduling pass.
            if (firstPassMatchCardIds.contains(matchCard.getId())) { continue; }
            if (firstPass) { firstPassMatchCardIds.add(matchCard.getId()); }
            // Find a matching show-court constraint for this event, configured round, division, and bracket stage.
            TournamentManualScheduleAssignmentEntity showCourtAssignment = manualAssignments.stream()
                    .filter(assignment -> "SE_EVENT_FROM".equals(assignment.getAssignmentScope()))
                    .filter(assignment -> assignment.getEventFk() == event.getId())
                    .filter(assignment -> assignment.getRoundOrdinalNumber() == round.getOrdinalNum())
                    .filter(assignment -> assignment.getDivisionIdx() == division.getDivisionIdx())
                    .filter(assignment -> matchCard.getRound() <= (assignment.getRoundOf() == null ? Integer.MIN_VALUE : assignment.getRoundOf()))
                    .findFirst().orElse(null);
            int duration = calculateAllMatchesDuration(matchCard.getNumberOfGames(), 1, adapter.getPointsPerGame());
            log.info("----------------------------------------------------");
            log.info("groupNum = " + matchCard.getGroupNum() + " current assigned tables " + matchCard.getAssignedTables() + " startTime " + matchCard.getStartTime());
            log.info("match duration = " + duration);
            // get the first match round and duration
            if (firstMatch) {
                firstMatch = false;
                currentRound = matchCard.getRound();
                previousRoundDuration = duration;
                log.info("+++ round = " + currentRound + ", currentRoundStartTime = " + currentRoundStartTime + ", currentTableNum = " + currentTableNum);
            }

            // all matches in the same round of (8, 4, or 2) should have the same starting time and duration
            if (matchCard.getRound() != currentRound) {
                currentRound = matchCard.getRound();
                double numTimeSlots = Math.ceil((double) previousRoundDuration / (double) TableAvailabilityMatrix.TIME_SLOT_SIZE_INT);
                log.info("numTimeSlots = " + numTimeSlots);
                currentRoundStartTime = previousRoundStartTime + ((int) numTimeSlots * TableAvailabilityMatrix.TIME_SLOT_SIZE);
                previousRoundDuration = duration;
                // try finding a table starting with the first one that this event is played on
                currentTableNum = eventFirstTableNum;
                log.info("+++ round = " + currentRound + ", currentRoundStartTime = " + currentRoundStartTime + ", currentTableNum = " + currentTableNum);
            }

            TableAvailabilityMatrix.AvailableTableInfo availableTable;
            if (showCourtAssignment != null) {
                // Restrict lookup to the locked court list; if none is free, this match card remains unassigned.
                List<Integer> showTables = Arrays.stream(showCourtAssignment.getAssignedTables().split(","))
                        .map(Integer::parseInt).toList();
                availableTable = matrix.findAvailableTableOnTables(currentRoundStartTime, duration, currentTableNum, false, showTables);
            } else {
                // Keep all SE stages on the prior round's table set, waiting for a free slot there when needed.
                availableTable = matrix.findAvailableTableOnTables(currentRoundStartTime, duration, currentTableNum, false, previousRoundTables);
            }
            if (availableTable != null) {
                matrix.markTableAsUnavailable(availableTable.tableNum, availableTable.startTime, duration);
                currentTableNum = availableTable.tableNum + 1;
                // if we fail because we reached the last available table, start from first table for this event again
                currentTableNum = (currentTableNum <= totalAvailableTables) ? currentTableNum : eventFirstTableNum;

                // save the latest start number so next round starts after that match
                previousRoundStartTime = Math.max(previousRoundStartTime, availableTable.startTime);
                log.info("previousRoundStartTime = " + previousRoundStartTime);

                String assignedTables = Integer.toString(availableTable.tableNum);
                log.info("Assigning startTime = " + availableTable.startTime + ", on table # " + assignedTables + " with duration " + duration);
                matchCard.setAssignedTables(assignedTables);
                matchCard.setDay(adapter.getDay());
                matchCard.setStartTime(availableTable.startTime);
                matchCard.setDuration(duration);
            } else {
                matchCard.setAssignedTables(null);
                matchCard.setDay(adapter.getDay());
                log.info("Unable to find table for matchCard = " + matchCard.getGroupNum() + " assigned tables " + matchCard.getAssignedTables() + " startTime " + matchCard.getStartTime());
            }
        }
        matchCardService.saveAllAndFlush(currentRoundMatchCards);
        log.info ("Saved single elimination match cards");
    }

    /**
     * Gets previous round draw type
     * @param event
     * @param previousRoundOrdinalNumber
     * @return
     */
    private DrawType getPreviousRoundDrawType(TournamentEvent event, int previousRoundOrdinalNumber) {
        DrawType previousRoundDrawType = DrawType.ROUND_ROBIN;
        TournamentRoundsConfiguration roundsConfiguration = event.getRoundsConfiguration();
        if (roundsConfiguration != null) {
            previousRoundDrawType = roundsConfiguration.getRounds().stream()
                    .filter(tournamentEventRound -> {
                        return tournamentEventRound.getOrdinalNum() == previousRoundOrdinalNumber;
                    })
                    .map(tournamentEventRound -> tournamentEventRound.isSingleElimination() ? DrawType.SINGLE_ELIMINATION : DrawType.ROUND_ROBIN)
                    .findFirst()
                    .orElse(DrawType.ROUND_ROBIN);
        }
        return previousRoundDrawType;
    }

    /**
     * Updates existing match card start time and table numbers only
     *
     * @param matchCards
     */
    public void updateMatches(List<MatchCard> matchCards) {
        // Validate the whole request before saving any card so an invalid drag
        // cannot leave the schedule partially updated.
        Map<Long, Integer> tableCountsByTournament = new HashMap<>();
        for (MatchCard matchCard : matchCards) {
            MatchCard existingMatchCard = matchCardService.getMatchCard(matchCard.getId());
            long tournamentId = tournamentEventEntityService.get(existingMatchCard.getEventFk()).getTournamentFk();
            int numberOfTables = tableCountsByTournament.computeIfAbsent(tournamentId, id ->
                    tournamentService.getByKey(id).getConfiguration().getNumberOfTables());
            validateAssignedTables(matchCard.getAssignedTables(), numberOfTables, matchCard.getId());
        }

        for (MatchCard matchCard : matchCards) {
            MatchCard existingMatchCard = matchCardService.getMatchCard(matchCard.getId());
            existingMatchCard.setDay(matchCard.getDay());
            existingMatchCard.setStartTime(matchCard.getStartTime());
            existingMatchCard.setAssignedTables(matchCard.getAssignedTables());
            matchCardService.save(existingMatchCard);
        }
    }

    private void validateAssignedTables(String assignedTables, int numberOfTables, long matchCardId) {
        if (StringUtils.isEmpty(assignedTables)) {
            return;
        }
        for (String value : assignedTables.split(",")) {
            try {
                int tableNumber = Integer.parseInt(value.trim());
                if (tableNumber < 1 || tableNumber > numberOfTables) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Match card " + matchCardId + " has table " + tableNumber +
                                    " outside the configured range 1-" + numberOfTables);
                }
            } catch (NumberFormatException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Match card " + matchCardId + " has an invalid table assignment", e);
            }
        }
    }

    /**
     * Gets matches to be played on a given day at the specified tournament
     *
     * @param tournamentId
     * @param day
     * @param tableNumber
     * @return
     */
    public List<MatchCard> getScheduleForTable(long tournamentId, int day, int tableNumber) {
        // get all match cards for this tournament and day which use a tableNumber
        List<MatchCard> allForTournamentAndDay = matchCardService.findAllForTournamentAndDayAndAssignedTable(tournamentId, day, tableNumber);

        // since assigned table numbers are stored as a string e.g. '20,21' request for table '2' would also match
        // because we are using CONTAINS query clause
        // filter them by matching assigned table exactly
        List<MatchCard> filteredMatchCards = new ArrayList<>(allForTournamentAndDay.size());
        for (MatchCard matchCard : allForTournamentAndDay) {
            String assignedTables = matchCard.getAssignedTables();
            String[] tableNumbers = assignedTables.split(",");
            for (int i = 0; i < tableNumbers.length; i++) {
                try {
                    int assignedTableNumber = Integer.parseInt(tableNumbers[i]);
                    if (assignedTableNumber == tableNumber) {
                        filteredMatchCards.add(matchCard);
                        break;
                    }
                } catch (NumberFormatException e) {

                }
            }
        }

        // retrieve player names
        for (MatchCard matchChard : filteredMatchCards) {
            Map<String, String> profileIdToNameMap = this.matchCardService.buildProfileIdToNameMap(matchChard.getMatches());
            matchChard.setProfileIdToNameMap(profileIdToNameMap);
        }

        return filteredMatchCards;
    }
}
