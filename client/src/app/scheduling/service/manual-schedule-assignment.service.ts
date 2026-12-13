import {Injectable} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {Observable} from 'rxjs';
import {ManualScheduleAssignment} from '../model/manual-schedule-assignment.model';

/** Calls the API that manages tournament manual schedule assignments. */
@Injectable({providedIn: 'root'})
export class ManualScheduleAssignmentService {
  /**
   * Creates the API client with Angular's configured HTTP transport.
   * @param http Angular HTTP client used for API requests
   */
  constructor(private http: HttpClient) {}

  /**
   * Fetches all manual assignments saved for a tournament.
   * @param tournamentId tournament whose assignments are requested
   */
  list(tournamentId: number): Observable<ManualScheduleAssignment[]> {
    return this.http.get<ManualScheduleAssignment[]>(`/api/tournament/${tournamentId}/manualassignments`);
  }

  /**
   * Creates or updates the supplied tournament assignments.
   * @param tournamentId tournament that owns the assignments
   * @param assignments manual assignments to save
   */
  save(tournamentId: number, assignments: ManualScheduleAssignment[]): Observable<ManualScheduleAssignment[]> {
    return this.http.put<ManualScheduleAssignment[]>(`/api/tournament/${tournamentId}/manualassignments`, assignments);
  }

  /**
   * Deletes one saved assignment from a tournament.
   * @param tournamentId tournament that owns the assignment
   * @param assignmentId id of the assignment to delete
   */
  delete(tournamentId: number, assignmentId: number): Observable<ManualScheduleAssignment> {
    return this.http.delete<ManualScheduleAssignment>(`/api/tournament/${tournamentId}/manualassignments/${assignmentId}`);
  }
}
