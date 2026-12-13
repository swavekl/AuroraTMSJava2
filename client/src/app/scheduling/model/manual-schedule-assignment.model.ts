export type ManualScheduleAssignmentScope = 'RR_GROUP' | 'SE_EVENT_FROM';

/** Identifies the schedule target affected by a saved or removed manual assignment. */
export interface ManualScheduleAssignmentChange {
  eventId: number;
  assignmentScope: ManualScheduleAssignmentScope;
  roundOrdinalNumber: number;
  divisionIdx: number;
  groupNum?: number;
  roundOf?: number;
}

/** Client model for a group placement or an SE show-court stage constraint. */
export class ManualScheduleAssignment {
  id?: number;
  tournamentId: number;
  eventId: number;
  roundOrdinalNumber: number;
  divisionIdx: number;
  assignmentScope: ManualScheduleAssignmentScope;
  assignmentTargetKey?: string;
  groupNum?: number;
  roundOf?: number;
  day?: number;
  startTime?: number;
  tableNumbers: number[];
}
