package com.auroratms.match.manual;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/** API representation of a saved manual table assignment for an event round or bracket stage. */
@Getter
@Setter
@NoArgsConstructor
public class ManualScheduleAssignmentDto {
    private Long id;
    private long tournamentId;
    private long eventId;
    private int roundOrdinalNumber;
    private int divisionIdx;
    private String assignmentScope;
    private String assignmentTargetKey;
    private Integer groupNum;
    private Integer roundOf;
    private Integer day;
    private Double startTime;
    private List<Integer> tableNumbers;
}
