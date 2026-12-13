package com.auroratms.match.manual;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** HTTP endpoints for listing, saving, and removing tournament manual schedule assignments. */
@RestController
@RequestMapping("/api/tournament/{tournamentId}/manualassignments")
@PreAuthorize("isAuthenticated()")
@Transactional
public class TournamentManualScheduleAssignmentController {
    private final TournamentManualScheduleAssignmentService service;

    /**
     * Creates the controller with the assignment persistence and validation service.
     * @param service validates and persists manual schedule assignments
     */
    public TournamentManualScheduleAssignmentController(TournamentManualScheduleAssignmentService service) {
        this.service = service;
    }

    /**
     * Returns all manual assignments for the requested tournament.
     * @param tournamentId tournament whose assignments are requested
     */
    @GetMapping
    @PreAuthorize("hasAuthority('TournamentDirectors') or hasAuthority('Admins')")
    public ResponseEntity<List<ManualScheduleAssignmentDto>> list(@PathVariable long tournamentId) {
        return ResponseEntity.ok(service.listForTournament(tournamentId));
    }

    /**
     * Creates or updates the supplied manual assignments.
     * @param tournamentId tournament that owns the assignments
     * @param assignments assignments to validate and save
     */
    @PutMapping
    @PreAuthorize("hasAuthority('TournamentDirectors') or hasAuthority('Admins')")
    public ResponseEntity<List<ManualScheduleAssignmentDto>> upsert(@PathVariable long tournamentId,
                                                                    @RequestBody List<ManualScheduleAssignmentDto> assignments) {
        return ResponseEntity.ok(service.upsertAll(tournamentId, assignments));
    }

    /**
     * Deletes one assignment belonging to the requested tournament.
     * @param tournamentId tournament that owns the assignment
     * @param assignmentId id of the assignment to remove
     */
    @DeleteMapping("/{assignmentId}")
    @PreAuthorize("hasAuthority('TournamentDirectors') or hasAuthority('Admins')")
    public ResponseEntity<ManualScheduleAssignmentDto> delete(@PathVariable long tournamentId,
                                                               @PathVariable long assignmentId) {
        return ResponseEntity.ok(service.delete(tournamentId, assignmentId));
    }

    /**
     * Converts assignment validation errors into a client-readable bad-request response.
     * @param exception validation failure to report
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleInvalidAssignment(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("message", exception.getMessage()));
    }
}
