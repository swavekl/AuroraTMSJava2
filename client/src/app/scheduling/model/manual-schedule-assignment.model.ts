export type ManualScheduleAssignmentScope = 'RR_GROUP' | 'SE_EVENT_FROM';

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
