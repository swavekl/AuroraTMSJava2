package com.auroratms.match.manual;

import com.auroratms.draw.DrawType;
import com.auroratms.event.TournamentEvent;
import com.auroratms.event.TournamentEventConfigAdapter;
import com.auroratms.event.TournamentEventEntityService;
import com.auroratms.event.TournamentEventRound;
import com.auroratms.match.MatchCardRepository;
import com.auroratms.tournament.Tournament;
import com.auroratms.tournament.TournamentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/** Validates manual scheduling rules and reads or writes their persisted assignments. */
@Service
@Transactional
public class TournamentManualScheduleAssignmentService {
    private static final String RR_GROUP = "RR_GROUP";
    private static final String SE_EVENT_FROM = "SE_EVENT_FROM";

    private final TournamentManualScheduleAssignmentRepository repository;
    private final TournamentEventEntityService eventService;
    private final TournamentService tournamentService;
    private final MatchCardRepository matchCardRepository;

    /**
     * Supplies the repositories and domain services used to validate assignments.
     * @param repository persistence access for manual assignment records
     * @param eventService event lookup used to validate event configuration
     * @param tournamentService tournament lookup used to validate days and tables
     * @param matchCardRepository match-card lookup used to validate groups and SE stages
     */
    public TournamentManualScheduleAssignmentService(TournamentManualScheduleAssignmentRepository repository,
                                                     TournamentEventEntityService eventService,
                                                     TournamentService tournamentService,
                                                     MatchCardRepository matchCardRepository) {
        this.repository = repository;
        this.eventService = eventService;
        this.tournamentService = tournamentService;
        this.matchCardRepository = matchCardRepository;
    }

    /**
     * Lists the tournament's saved manual assignments as API DTOs.
     * @param tournamentId tournament whose assignments are listed
     */
    @Transactional(readOnly = true)
    public List<ManualScheduleAssignmentDto> listForTournament(long tournamentId) {
        return repository.findAllByTournamentFkOrderByEventFkAscRoundOrdinalNumberAscDivisionIdxAscGroupNumAsc(tournamentId)
                .stream().map(this::toDto).toList();
    }

    /**
     * Validates and creates or updates each assignment in the supplied batch.
     * @param tournamentId tournament that owns the assignments
     * @param assignments assignment DTOs to validate and save
     */
    public List<ManualScheduleAssignmentDto> upsertAll(long tournamentId, List<ManualScheduleAssignmentDto> assignments) {
        if (assignments == null) {
            throw new IllegalArgumentException("Assignment list is required");
        }
        List<TournamentManualScheduleAssignmentEntity> saved = new ArrayList<>();
        for (ManualScheduleAssignmentDto dto : assignments) {
            validateAndNormalize(tournamentId, dto);
            TournamentManualScheduleAssignmentEntity entity = repository
                    .findByTournamentFkAndEventFkAndAssignmentTargetKey(tournamentId, dto.getEventId(), dto.getAssignmentTargetKey())
                    .orElseGet(TournamentManualScheduleAssignmentEntity::new);
            if (dto.getId() != null) {
                TournamentManualScheduleAssignmentEntity byId = repository.findByIdAndTournamentFk(dto.getId(), tournamentId)
                        .orElseThrow(() -> new IllegalArgumentException("Manual assignment does not exist in this tournament"));
                boolean sameIdentity = Objects.equals(byId.getAssignmentTargetKey(), dto.getAssignmentTargetKey())
                        && byId.getEventFk() == dto.getEventId();
                boolean changingOnlyRrGroup = "RR_GROUP".equals(byId.getAssignmentScope())
                        && "RR_GROUP".equals(dto.getAssignmentScope())
                        && byId.getEventFk() == dto.getEventId()
                        && byId.getRoundOrdinalNumber() == dto.getRoundOrdinalNumber()
                        && byId.getDivisionIdx() == dto.getDivisionIdx()
                        && !Objects.equals(byId.getGroupNum(), dto.getGroupNum());
                if (!sameIdentity && !changingOnlyRrGroup) {
                    throw new IllegalArgumentException("Assignment identity cannot be changed while editing");
                }
                if (changingOnlyRrGroup && entity.getId() != null && !Objects.equals(entity.getId(), byId.getId())) {
                    throw new IllegalArgumentException("An assignment already exists for the selected RR group");
                }
                entity = byId;
            }
            entity.setTournamentFk(tournamentId);
            entity.setEventFk(dto.getEventId());
            entity.setRoundOrdinalNumber(dto.getRoundOrdinalNumber());
            entity.setDivisionIdx(dto.getDivisionIdx());
            entity.setAssignmentScope(dto.getAssignmentScope());
            entity.setAssignmentTargetKey(dto.getAssignmentTargetKey());
            entity.setGroupNum(dto.getGroupNum());
            entity.setRoundOf(dto.getRoundOf());
            entity.setDay(dto.getDay());
            entity.setStartTime(dto.getStartTime());
            entity.setAssignedTables(dto.getTableNumbers().stream().map(String::valueOf).collect(Collectors.joining(",")));
            saved.add(repository.save(entity));
        }
        return saved.stream().map(this::toDto).toList();
    }

    /**
     * Removes one assignment and returns its former API representation.
     * @param tournamentId tournament that owns the assignment
     * @param assignmentId id of the assignment to remove
     */
    public ManualScheduleAssignmentDto delete(long tournamentId, long assignmentId) {
        TournamentManualScheduleAssignmentEntity entity = repository.findByIdAndTournamentFk(assignmentId, tournamentId)
                .orElseThrow(() -> new IllegalArgumentException("Manual assignment does not exist in this tournament"));
        ManualScheduleAssignmentDto removed = toDto(entity);
        repository.delete(entity);
        return removed;
    }

    /**
     * Loads the saved constraints for events included in a scheduler pass.
     * @param tournamentId tournament whose constraints are loaded
     * @param eventIds event ids to include in the scheduler result
     */
    @Transactional(readOnly = true)
    public List<TournamentManualScheduleAssignmentEntity> findSchedulerConstraints(long tournamentId, Collection<Long> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return List.of();
        }
        return repository.findAllByTournamentFkOrderByEventFkAscRoundOrdinalNumberAscDivisionIdxAscGroupNumAsc(tournamentId)
                .stream().filter(row -> eventIds.contains(row.getEventFk())).toList();
    }

    /**
     * Checks tournament, event, round, division, table, and scope-specific values, then builds the stable target key.
     * @param tournamentId tournament that must own the requested event
     * @param dto assignment values to validate and normalize
     */
    private void validateAndNormalize(long tournamentId, ManualScheduleAssignmentDto dto) {
        if (dto.getEventId() <= 0 || dto.getRoundOrdinalNumber() <= 0 || dto.getDivisionIdx() < 0) {
            throw new IllegalArgumentException("Event, configured round, and division are required");
        }
        TournamentEvent event = eventService.get(dto.getEventId());
        if (event.getTournamentFk() != tournamentId) {
            throw new IllegalArgumentException("Event does not belong to this tournament");
        }
        TournamentEventRound round = Optional.ofNullable(event.getRoundsConfiguration())
                .map(configuration -> configuration.getRounds())
                .orElse(List.of()).stream()
                .filter(configuredRound -> configuredRound.getOrdinalNum() == dto.getRoundOrdinalNumber())
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Configured event round was not found"));
        boolean divisionExists = Optional.ofNullable(round.getDivisions()).orElse(List.of()).stream()
                .anyMatch(division -> division.getDivisionIdx() == dto.getDivisionIdx());
        if (!divisionExists) {
            throw new IllegalArgumentException("Configured event division was not found");
        }

        Tournament tournament = tournamentService.getByKey(tournamentId);
        int numberOfTables = tournament.getConfiguration().getNumberOfTables();
        long tournamentDays = ChronoUnit.DAYS.between(tournament.getStartDate().toInstant().atZone(ZoneOffset.UTC).toLocalDate(),
                (tournament.getEndDate() == null ? tournament.getStartDate() : tournament.getEndDate()).toInstant().atZone(ZoneOffset.UTC).toLocalDate()) + 1;
        List<Integer> tables = dto.getTableNumbers();
        if (tables == null || tables.isEmpty() || tables.stream().anyMatch(table -> table == null || table < 1 || table > numberOfTables)
                || new HashSet<>(tables).size() != tables.size()) {
            throw new IllegalArgumentException("Table numbers must be unique and between 1 and " + numberOfTables);
        }

        if (RR_GROUP.equals(dto.getAssignmentScope())) {
            if (round.isSingleElimination() || dto.getGroupNum() == null || dto.getGroupNum() < 1
                    || dto.getDay() == null || dto.getDay() < 1 || dto.getDay() > tournamentDays
                    || dto.getStartTime() == null || dto.getStartTime() < 8 || dto.getStartTime() > 22
                    || Math.abs(dto.getStartTime() * 2 - Math.rint(dto.getStartTime() * 2)) > 0.000001
                    || dto.getRoundOf() != null) {
                throw new IllegalArgumentException("RR assignments require an RR group, day, and start time");
            }
            int maxGroupNumber = getMaxGroupNumber(event, round, dto.getDivisionIdx());
            if (dto.getGroupNum() > maxGroupNumber) {
                throw new IllegalArgumentException("Group number must be between 1 and " + maxGroupNumber);
            }
            dto.setAssignmentTargetKey(RR_GROUP + ":" + dto.getRoundOrdinalNumber() + ":" + dto.getDivisionIdx() + ":" + dto.getGroupNum());
            dto.setRoundOf(null);
        } else if (SE_EVENT_FROM.equals(dto.getAssignmentScope())) {
            if (!round.isSingleElimination() || dto.getGroupNum() != null || dto.getDay() != null || dto.getStartTime() != null
                    || dto.getRoundOf() == null || dto.getRoundOf() < 2) {
                throw new IllegalArgumentException("Show Court assignments require an SE bracket stage and no group/day/time override");
            }
            boolean stageExists = matchCardRepository.findMatchCardByEventFkAndDrawTypeAndRoundOrdinalNumberAndDivisionIdxOrderByRoundDescGroupNumAsc(
                            dto.getEventId(), DrawType.SINGLE_ELIMINATION, dto.getRoundOrdinalNumber(), dto.getDivisionIdx()).stream()
                    .anyMatch(card -> card.getRound() == dto.getRoundOf());
            if (!stageExists) {
                throw new IllegalArgumentException("Selected SE bracket stage was not found in the current draws");
            }
            dto.setAssignmentTargetKey(SE_EVENT_FROM + ":" + dto.getRoundOrdinalNumber() + ":" + dto.getDivisionIdx() + ":" + dto.getRoundOf());
            dto.setDay(null);
            dto.setStartTime(null);
        } else {
            throw new IllegalArgumentException("Unsupported manual assignment scope");
        }
        dto.setTournamentId(tournamentId);
    }

    /**
     * Calculates the theoretical RR group count from event capacity and the configured group size.
     * This allows assignments to be saved before current draw cards include the group.
     * @param event event whose maximum entry capacity determines the number of spots
     * @param round configured RR round supplying its group division settings
     * @param divisionIdx division whose players-per-group setting is used
     * @return largest valid RR group number for the event configuration
     */
    private int getMaxGroupNumber(TournamentEvent event, TournamentEventRound round, int divisionIdx) {
        int configuredSpots = event.getMaxEntries() == 0 ? 16 : event.getMaxEntries();
        int entrantSpots = event.isDoubles() ? (int) Math.ceil(configuredSpots / 2.0) : configuredSpots;
        int playersPerGroup = new TournamentEventConfigAdapter(event, round.getOrdinalNum(), divisionIdx).getPlayersPerGroup();
        if (playersPerGroup <= 0) {
            playersPerGroup = event.getPlayersPerGroup() > 0 ? event.getPlayersPerGroup() : 4;
        }
        return Math.max(1, (int) Math.ceil((double) entrantSpots / playersPerGroup));
    }

    /**
     * Converts the entity's compact stored table list into the public DTO shape.
     * @param entity persisted assignment to convert
     */
    private ManualScheduleAssignmentDto toDto(TournamentManualScheduleAssignmentEntity entity) {
        ManualScheduleAssignmentDto dto = new ManualScheduleAssignmentDto();
        dto.setId(entity.getId());
        dto.setTournamentId(entity.getTournamentFk());
        dto.setEventId(entity.getEventFk());
        dto.setRoundOrdinalNumber(entity.getRoundOrdinalNumber());
        dto.setDivisionIdx(entity.getDivisionIdx());
        dto.setAssignmentScope(entity.getAssignmentScope());
        dto.setAssignmentTargetKey(entity.getAssignmentTargetKey());
        dto.setGroupNum(entity.getGroupNum());
        dto.setRoundOf(entity.getRoundOf());
        dto.setDay(entity.getDay());
        dto.setStartTime(entity.getStartTime());
        dto.setTableNumbers(Arrays.stream(entity.getAssignedTables().split(",")).map(Integer::valueOf).toList());
        return dto;
    }
}
