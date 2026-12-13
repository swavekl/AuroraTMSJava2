package com.auroratms.match.manual;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Database record for a manual RR group placement or SE show-court constraint.
 *
 * <p>{@code assignmentScope} tells the scheduler what kind of target the row describes. The
 * {@code assignmentTargetKey} uniquely identifies that target within its event, so saving an existing
 * target updates its row instead of creating a duplicate.
 *
 * <p>Examples (configured round ordinal, division index, then target):
 * <ul>
 *   <li>RR group 7 in configured round 1, division 0:
 *       {@code assignmentScope = "RR_GROUP"}, {@code assignmentTargetKey = "RR_GROUP:1:0:7"}</li>
 *   <li>SE matches from the quarterfinals in configured round 2, division 0:
 *       {@code assignmentScope = "SE_EVENT_FROM"}, {@code assignmentTargetKey = "SE_EVENT_FROM:2:0:8"}</li>
 * </ul>
 * For SE, the final key component is the match-card {@code roundOf} value (8 for quarterfinals),
 * not the configured round ordinal.
 */
@Entity
@Table(name = "tournament_manual_schedule_assignment", uniqueConstraints = {
        @UniqueConstraint(name = "uk_manual_schedule_target", columnNames = {"tournamentFk", "eventFk", "assignmentTargetKey"})
}, indexes = {
        @Index(name = "idx_manual_schedule_tournament", columnList = "tournamentFk"),
        @Index(name = "idx_manual_schedule_event", columnList = "eventFk")
})
@Getter
@Setter
@NoArgsConstructor
public class TournamentManualScheduleAssignmentEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private long tournamentFk;

    @Column(nullable = false)
    private long eventFk;

    @Column(nullable = false)
    private int roundOrdinalNumber;

    @Column(nullable = false)
    private int divisionIdx;

    @Column(nullable = false, length = 20)
    private String assignmentScope;

    @Column(nullable = false, length = 80)
    private String assignmentTargetKey;

    private Integer groupNum;
    private Integer roundOf;
    private Integer day;
    private Double startTime;

    // Numeric array is exposed by the API; comma separated storage keeps this independent of DB JSON support.
    @Column(nullable = false, length = 120)
    private String assignedTables;
}
