import {Component, Inject, OnInit} from '@angular/core';
import {MAT_DIALOG_DATA, MatDialogRef} from '@angular/material/dialog';
import {Tournament} from '../../tournament/tournament-config/tournament.model';
import {TournamentEvent} from '../../tournament/tournament-config/tournament-event.model';
import {TournamentEventRound} from '../../tournament/tournament-config/model/tournament-event-round.model';
import {ManualScheduleAssignment, ManualScheduleAssignmentChange, ManualScheduleAssignmentScope} from '../model/manual-schedule-assignment.model';
import {ManualScheduleAssignmentService} from '../service/manual-schedule-assignment.service';
import {DateUtils} from '../../shared/date-utils';
import {MatchCard} from '../../matches/model/match-card.model';
import {MatchCardService} from '../../matches/service/match-card.service';
import {DrawType} from '../../draws/draws-common/model/draw-type.enum';
import {first} from 'rxjs/operators';

interface ManualAssignmentDialogData { tournament: Tournament; events: TournamentEvent[]; }

/** Dialog for editing the tournament-wide list of manual schedule assignments. */
@Component({
  selector: 'app-manual-assignments-dialog',
  template: `
    <h2 mat-dialog-title cdkDrag cdkDragRootElement=".cdk-overlay-pane" cdkDragHandle class="dialog-title">Manual Assignments</h2>
    <div mat-dialog-content class="manual-dialog">
      <div class="toolbar">
        <mat-form-field appearance="fill" subscriptSizing="dynamic" class="search-field">
          <mat-label>Filter by event, round, group, day, or table</mat-label>
          <input matInput type="search" [(ngModel)]="searchText">
        </mat-form-field>
        <span class="spacer"></span>
        <button mat-raised-button color="primary" type="button" (click)="beginAdd()">Add</button>
      </div>

      <section class="edit-panel" *ngIf="editing">
        <p class="error" *ngIf="errorMessage">{{errorMessage}}</p>
        <div class="form-grid">
          <mat-form-field appearance="fill" subscriptSizing="dynamic">
            <mat-label>Event</mat-label>
            <mat-select [(ngModel)]="editModel.eventId" (ngModelChange)="onEventChanged()" [disabled]="!!editModel.id">
              <mat-option *ngFor="let event of sortedEvents" [value]="event.id">{{event.name}}</mat-option>
            </mat-select>
          </mat-form-field>
          <mat-form-field appearance="fill" subscriptSizing="dynamic">
            <mat-label>Round</mat-label>
            <mat-select [(ngModel)]="editModel.assignmentScope" (ngModelChange)="onScopeChanged($event)" [disabled]="!!editModel.id">
              <mat-option value="RR_GROUP">Round Robin</mat-option>
              <mat-option value="SE_EVENT_FROM">Single Elimination</mat-option>
            </mat-select>
          </mat-form-field>
          <mat-form-field appearance="fill" subscriptSizing="dynamic">
            <mat-label>Round / Division</mat-label>
            <mat-select [(ngModel)]="roundDivisionKey" (ngModelChange)="onRoundDivisionChanged()" [disabled]="!!editModel.id">
              <mat-option *ngFor="let option of roundDivisionOptions" [value]="option.key">{{option.label}}</mat-option>
            </mat-select>
          </mat-form-field>
          <mat-form-field appearance="fill" subscriptSizing="dynamic" *ngIf="editModel.assignmentScope === 'RR_GROUP'">
            <mat-label>Group</mat-label>
            <input matInput type="number" min="1" [max]="maxGroupNumber" [(ngModel)]="editModel.groupNum">
          </mat-form-field>
          <mat-form-field appearance="fill" subscriptSizing="dynamic" *ngIf="editModel.assignmentScope === 'SE_EVENT_FROM'">
            <mat-label>Start at round</mat-label>
            <mat-select [(ngModel)]="editModel.roundOf" [disabled]="!!editModel.id">
              <mat-option *ngFor="let stage of seStages" [value]="stage.value">{{stage.label}}</mat-option>
            </mat-select>
          </mat-form-field>
          <mat-form-field appearance="fill" subscriptSizing="dynamic" *ngIf="editModel.assignmentScope === 'RR_GROUP'">
            <mat-label>Day</mat-label>
            <mat-select [(ngModel)]="editModel.day">
              <mat-option *ngFor="let day of days" [value]="day.value">{{day.label}}</mat-option>
            </mat-select>
          </mat-form-field>
          <mat-form-field appearance="fill" subscriptSizing="dynamic" *ngIf="editModel.assignmentScope === 'RR_GROUP'">
            <mat-label>Start time</mat-label>
            <mat-select [(ngModel)]="editModel.startTime">
              <mat-option *ngFor="let time of times" [value]="time.value">{{time.label}}</mat-option>
            </mat-select>
          </mat-form-field>
          <mat-form-field appearance="fill" subscriptSizing="dynamic">
            <mat-label>Table numbers</mat-label>
            <input matInput type="text" [(ngModel)]="tableNumbersText" (input)="onTableNumbersInput($event)" placeholder="e.g. 11, 12">
          </mat-form-field>
          <div class="form-actions">
            <button mat-button type="button" (click)="cancelEdit()">Cancel</button>
            <button mat-raised-button color="primary" type="button" (click)="save()" [disabled]="saving">{{editModel.id ? 'Save' : 'Add'}}</button>
          </div>
          <p class="hint" *ngIf="editModel.assignmentScope === 'SE_EVENT_FROM'">Uses these courts from the selected SE bracket stage through the final placement matches. Match times follow each round's configuration.</p>
        </div>
      </section>

      <div class="table-scroll">
        <table>
          <thead><tr><th>Event</th><th>Round / Division</th><th>Assignment</th><th>Day</th><th>Start Time</th><th>Tables</th><th>Actions</th></tr></thead>
          <tbody>
          <tr *ngFor="let row of filteredAssignments()">
            <td>{{eventName(row.eventId)}}</td>
            <td>{{roundName(row)}}</td>
            <td class="group">{{assignmentName(row)}}</td>
            <td>{{row.assignmentScope === 'RR_GROUP' ? dayName(row.day) : 'Per round'}}</td>
            <td>{{row.assignmentScope === 'RR_GROUP' ? timeName(row.startTime) : 'Per round'}}</td>
            <td>{{row.tableNumbers.join(', ')}}</td>
            <td class="actions">
              <button mat-icon-button type="button" aria-label="Edit assignment" title="Edit" (click)="edit(row)">
                <mat-icon aria-hidden="true">edit</mat-icon>
              </button>
              <button mat-icon-button class="delete-action" type="button" aria-label="Delete assignment" title="Delete" (click)="remove(row)">
                <mat-icon aria-hidden="true">delete</mat-icon>
              </button>
            </td>
          </tr>
          <tr *ngIf="!loading && filteredAssignments().length === 0"><td colspan="7" class="empty">No manual assignments found.</td></tr>
          </tbody>
        </table>
      </div>
    </div>
    <div mat-dialog-actions align="end" class="dialog-toolbar"><button mat-raised-button color="primary" type="button" (click)="close()">Close</button></div>
  `,
  styles: [`
    .manual-dialog {
      width: 100%;
      box-sizing: border-box;
      height: 480px;
      max-height: min(calc(100vh - 120px), 700px) !important;
      display: flex;
      flex-direction: column;
      overflow: hidden;
    }
    .dialog-title { cursor: move; user-select: none; }
    .toolbar { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; }
    .search-field { width: min(360px, 45%); margin: 0; }
    .spacer { flex: 1; }
    .edit-panel { margin: 0 0 14px; padding: 14px; border: 1px solid #dedbe5; border-radius: 6px; background: #fbfaff; }
    .form-grid { display: grid; grid-template-columns: repeat(4, minmax(130px, 1fr)); gap: 10px; }
    .form-grid mat-form-field { width: 100%; }
    .hint { grid-column: 1 / -1; margin: 0; color: #686570; font-size: 12px; }
    .form-actions { display: flex; justify-content: flex-end; align-items: center; min-height: 56px; gap: 8px; }
    .table-scroll { flex: 1; min-height: 0; overflow: auto; border: 1px solid #dedbe5; border-radius: 5px; }
    table { width: 100%; min-width: 800px; border-collapse: collapse; font-size: 15px; }
    th {
      position: sticky;
      top: 0;
      z-index: 1;
      text-align: left;
      padding: 10px 8px;
      background: #fff;
      color: rgba(0, 0, 0, 0.87);
      font-size: 16px;
      font-weight: 500;
      border-bottom: 1px solid rgba(0, 0, 0, 0.12);
    }
    td { padding: 9px 8px; border-top: 1px solid #e9e7ec; white-space: nowrap; }
    th:first-child, td:first-child { min-width: 180px; }
    th:last-child, td:last-child { width: 96px; }
    .group { font-weight: 600; }
    .actions { display: flex; align-items: center; gap: 2px; }
    .delete-action { color: #000; }
    .empty { text-align: center; color: #686570; }
    .error { color: #b3261e; font-size: 13px; margin: 0 0 9px; }
    .dialog-toolbar { padding: 16px 24px !important; border-top: 1px solid #eee; }
    @media (max-width: 800px) { .manual-dialog { width: 100%; } .form-grid { grid-template-columns: repeat(2, minmax(120px, 1fr)); } .form-actions { grid-column: 1 / -1; } .toolbar { flex-wrap: wrap; } }
  `],
  standalone: false
})
export class ManualAssignmentsDialogComponent implements OnInit {
  assignments: ManualScheduleAssignment[] = [];
  sortedEvents: TournamentEvent[] = [];
  searchText = '';
  loading = true;
  saving = false;
  errorMessage = '';
  editing = false;
  editModel: ManualScheduleAssignment;
  tableNumbersText = '';
  roundDivisionKey = '';
  roundDivisionOptions: Array<{key: string; label: string; round: TournamentEventRound; divisionIdx: number}> = [];
  maxGroupNumber = 1;
  seStages: Array<{value: number; label: string}> = [];
  days: Array<{value: number; label: string}> = [];
  times: Array<{value: number; label: string}> = [];
  private affectedAssignments = new Map<string, ManualScheduleAssignmentChange>();
  private editingOriginal: ManualScheduleAssignment | null = null;

  /** Removes characters other than table digits, commas, and spacing from the table input. */
  onTableNumbersInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    const sanitizedValue = input.value.replace(/[^\d,\s]/g, '');
    if (input.value !== sanitizedValue) {
      input.value = sanitizedValue;
      this.tableNumbersText = sanitizedValue;
    }
  }

  /**
   * Initializes the dialog with tournament data and the services needed to edit assignments.
   * @param data tournament details and the events shown in the editor
   * @param service API client for reading and saving assignments
   * @param matchCardService loads current draws for available SE stages
   * @param dialogRef dialog handle used to close with modified event ids
   */
  constructor(@Inject(MAT_DIALOG_DATA) public data: ManualAssignmentDialogData,
              private service: ManualScheduleAssignmentService,
              private matchCardService: MatchCardService,
              private dialogRef: MatDialogRef<ManualAssignmentsDialogComponent>) {
    this.sortedEvents = [...data.events].sort((left, right) => left.ordinalNumber - right.ordinalNumber);
    this.days = this.makeDays();
    this.times = this.makeTimes();
  }

  /** Loads saved assignments and prepares the event, day, and time choices. */
  ngOnInit(): void {
    this.service.list(this.data.tournament.id).subscribe(rows => {
      this.assignments = rows ?? [];
      this.loading = false;
    }, () => { this.loading = false; this.errorMessage = 'Manual assignments could not be loaded.'; });
  }

  /** Returns assignments matching the current event filter. */
  filteredAssignments(): ManualScheduleAssignment[] {
    const query = this.searchText.trim().toLowerCase();
    return this.assignments.filter(row => !query || [this.eventName(row.eventId), this.roundName(row), this.assignmentName(row),
      this.dayName(row.day), this.timeName(row.startTime), ...(row.tableNumbers ?? []).map(String)].join(' ').toLowerCase().includes(query));
  }

  /** Starts a new RR group assignment. */
  beginAdd(): void { this.openNew('RR_GROUP'); }

  /**
   * Switches the editor between RR group and SE show-court fields.
   * @param scope assignment type selected by the user
   */
  onScopeChanged(scope: ManualScheduleAssignmentScope): void {
    this.editModel.assignmentScope = scope;
    this.editModel.assignmentTargetKey = undefined;
    this.editModel.groupNum = scope === 'RR_GROUP' ? 1 : null;
    this.editModel.roundOf = scope === 'SE_EVENT_FROM' ? 8 : null;
    this.errorMessage = '';
    this.onEventChanged();
  }

  /**
   * Resets the form for a new assignment of the selected scope.
   * @param scope assignment type for the new record
   */
  private openNew(scope: ManualScheduleAssignmentScope): void {
    const event = this.data.events[0];
    if (!event) { return; }
    const isRrGroup = scope === 'RR_GROUP';
    this.editModel = {tournamentId: this.data.tournament.id, eventId: event.id, roundOrdinalNumber: 1, divisionIdx: 0,
      assignmentScope: scope, groupNum: isRrGroup ? 1 : null, day: isRrGroup ? 1 : null,
      startTime: isRrGroup ? 13.5 : null, roundOf: isRrGroup ? null : 8, tableNumbers: []};
    this.editing = true;
    this.editingOriginal = null;
    this.tableNumbersText = '';
    this.onEventChanged();
    this.setDefaultRound();
  }

  /** Refreshes available configured rounds when the event changes. */
  onEventChanged(): void {
    const event = this.data.events.find(item => item.id === Number(this.editModel?.eventId));
    const isSe = this.editModel?.assignmentScope === 'SE_EVENT_FROM';
    if (!isSe && event?.day != null && this.days.some(day => day.value === event.day)) {
      this.editModel.day = event.day;
    }
    this.roundDivisionOptions = (event?.roundsConfiguration?.rounds ?? [])
      .filter(round => round.singleElimination === isSe)
      .reduce((options, round) => {
        (round.divisions ?? []).forEach(division => options.push({
          key: `${round.ordinalNum}:${division.divisionIdx}`,
          label: division.divisionName,
          round,
          divisionIdx: division.divisionIdx
        }));
        return options;
      }, [] as Array<{key: string; label: string; round: TournamentEventRound; divisionIdx: number}>);
    this.setDefaultRound();
  }

  /** Applies round and division selections to the edit model. */
  onRoundDivisionChanged(): void {
    const option = this.roundDivisionOptions.find(item => item.key === this.roundDivisionKey);
    if (option) {
      this.editModel.roundOrdinalNumber = option.round.ordinalNum;
      this.editModel.divisionIdx = option.divisionIdx;
      this.updateMaxGroupNumber(option.round, option.divisionIdx);
      if (this.editModel.assignmentScope === 'RR_GROUP') {
        const event = this.data.events.find(item => item.id === Number(this.editModel.eventId));
        const configuredDay = this.days.some(day => day.value === option.round.day) ? option.round.day : event?.day;
        if (configuredDay != null && this.days.some(day => day.value === configuredDay)) {
          this.editModel.day = configuredDay;
        }
      } else {
        this.loadStagesFromMatchCards();
      }
    }
  }

  /** Selects the first compatible configured round and division by default. */
  private setDefaultRound(): void {
    if (!this.editing || !this.editModel) { return; }
    const existing = this.roundDivisionOptions.find(option => option.round.ordinalNum === this.editModel.roundOrdinalNumber
      && option.divisionIdx === this.editModel.divisionIdx);
    const option = existing ?? this.roundDivisionOptions[0];
    this.roundDivisionKey = option?.key ?? '';
    this.onRoundDivisionChanged();
  }

  /** Loads current match cards to populate available SE bracket stages. */
  private loadStagesFromMatchCards(): void {
    const eventId = this.editModel.eventId;
    const roundOrdinalNumber = this.editModel.roundOrdinalNumber;
    const divisionIdx = this.editModel.divisionIdx;
    this.matchCardService.loadForEvent(eventId, this.data.tournament.id, false).pipe(first()).subscribe(cards => {
      if (!this.editing || this.editModel.eventId !== eventId || this.editModel.roundOrdinalNumber !== roundOrdinalNumber
          || this.editModel.divisionIdx !== divisionIdx) { return; }
      const stages = Array.from(new Set((cards ?? [])
        .filter(card => card.drawType === DrawType.SINGLE_ELIMINATION && card.roundOrdinalNumber === roundOrdinalNumber
          && card.divisionIdx === divisionIdx)
        .map(card => card.round))).sort((a, b) => b - a);
      this.seStages = stages.map(value => ({value, label: MatchCard.getRoundName(value, 1)}));
      if (!this.seStages.some(stage => stage.value === this.editModel.roundOf)) {
        this.editModel.roundOf = this.seStages[0]?.value;
      }
    });
  }

  /**
   * Copies a saved assignment into the editor for modification.
   * @param row saved assignment selected from the tournament list
   */
  edit(row: ManualScheduleAssignment): void {
    this.editModel = {...row, tableNumbers: [...row.tableNumbers]};
    this.editingOriginal = {...row, tableNumbers: [...row.tableNumbers]};
    this.editing = true;
    this.tableNumbersText = row.tableNumbers.join(', ');
    this.onEventChanged();
    this.roundDivisionKey = `${row.roundOrdinalNumber}:${row.divisionIdx}`;
    this.onRoundDivisionChanged();
  }

  /** Validates and persists the current assignment form. */
  save(): void {
    this.errorMessage = '';
    if (this.editModel.assignmentScope === 'RR_GROUP'
        && (!Number.isInteger(this.editModel.groupNum) || this.editModel.groupNum < 1 || this.editModel.groupNum > this.maxGroupNumber)) {
      this.errorMessage = `Group number must be between 1 and ${this.maxGroupNumber}.`;
      return;
    }
    const tableCount = this.data.tournament.configuration?.numberOfTables ?? 0;
    const validListFormat = /^\s*\d+(?:\s*,\s*\d+)*\s*$/.test(this.tableNumbersText);
    if (!validListFormat) {
      this.errorMessage = 'Enter table numbers as a comma-separated list, for example 11, 12.';
      return;
    }
    const numbers = this.tableNumbersText.split(',').map(value => Number(value.trim()));
    const invalidNumbers = numbers.filter(number => !Number.isInteger(number) || number < 1 || number > tableCount);
    if (invalidNumbers.length) {
      this.errorMessage = `Table numbers must be between 1 and ${tableCount}.`;
      return;
    }
    if (new Set(numbers).size !== numbers.length) {
      this.errorMessage = 'Each table number can only be listed once.';
      return;
    }
    this.editModel.tableNumbers = numbers;
    if (this.editModel.assignmentScope === 'SE_EVENT_FROM') {
      this.editModel.groupNum = null;
      this.editModel.day = null;
      this.editModel.startTime = null;
    } else {
      // RR rows do not use the SE bracket-stage field; clear it before sending the request.
      this.editModel.roundOf = null;
    }
    this.saving = true;
    this.service.save(this.data.tournament.id, [this.editModel]).subscribe(rows => {
      const saved = rows[0];
      const index = this.assignments.findIndex(row => row.id === saved.id);
      if (index >= 0) { this.assignments[index] = saved; } else { this.assignments.push(saved); }
      if (this.editingOriginal) { this.markAssignmentChanged(this.editingOriginal); }
      this.markAssignmentChanged(saved);
      this.editingOriginal = null;
      this.saving = false;
      this.editing = false;
    }, error => {
      this.saving = false;
      this.errorMessage = error.error?.message ?? 'The assignment could not be saved.';
    });
  }

  /**
   * Deletes the selected assignment and records its event as changed.
   * @param row saved assignment selected for removal
   */
  remove(row: ManualScheduleAssignment): void {
    if (row.id == null) { return; }
    this.service.delete(this.data.tournament.id, row.id).subscribe(removed => {
      this.assignments = this.assignments.filter(item => item.id !== removed.id);
      this.markAssignmentChanged(removed);
    }, error => this.errorMessage = error.error?.message ?? 'The assignment could not be removed.');
  }

  /** Leaves edit mode without saving changes. */
  cancelEdit(): void { this.editing = false; }
  /** Closes the dialog and returns event ids that were modified. */
  close(): void { this.dialogRef.close(Array.from(this.affectedAssignments.values())); }

  private markAssignmentChanged(assignment: ManualScheduleAssignment): void {
    const change: ManualScheduleAssignmentChange = {
      eventId: assignment.eventId,
      assignmentScope: assignment.assignmentScope,
      roundOrdinalNumber: assignment.roundOrdinalNumber,
      divisionIdx: assignment.divisionIdx,
      groupNum: assignment.groupNum,
      roundOf: assignment.roundOf
    };
    const key = `${change.eventId}:${change.assignmentScope}:${change.roundOrdinalNumber}:${change.divisionIdx}:` +
      `${change.groupNum ?? ''}:${change.roundOf ?? ''}`;
    this.affectedAssignments.set(key, change);
  }
  /**
   * Resolves an event name for display, falling back to its id.
   * @param id event id to look up
   */
  eventName(id: number): string { return this.data.events.find(event => event.id === id)?.name ?? `Event ${id}`; }
  /**
   * Formats the configured round and division, or the selected SE bracket stage.
   * @param row assignment whose round label is formatted
   */
  roundName(row: ManualScheduleAssignment): string {
    if (row.assignmentScope === 'SE_EVENT_FROM') { return `${MatchCard.getRoundName(row.roundOf, 1)} onward`; }
    const round = this.findRound(row);
    const division = round?.divisions?.find(item => item.divisionIdx === row.divisionIdx);
    return division?.divisionName ?? `Division ${row.divisionIdx}`;
  }
  /**
   * Returns the group label for RR assignments.
   * @param row assignment whose group label is requested
   */
  assignmentName(row: ManualScheduleAssignment): string { return row.assignmentScope === 'RR_GROUP' ? `Group ${row.groupNum}` : ''; }
  /**
   * Converts a tournament-relative day number into its weekday label.
   * @param day one-based tournament day number
   */
  dayName(day: number): string { return this.days.find(item => item.value === day)?.label ?? (day == null ? '' : `Day ${day}`); }
  /**
   * Formats a fractional-hour start time for display.
   * @param time start time represented as hours after midnight
   */
  timeName(time: number): string {
    if (time == null) { return ''; }
    const hour = Math.floor(time); const minute = time % 1 ? '30' : '00';
    return `${hour % 12 || 12}:${minute} ${hour >= 12 ? 'PM' : 'AM'}`;
  }

  /**
   * Finds the event round configuration referenced by an assignment.
   * @param row assignment containing the event and round identity
   */
  private findRound(row: ManualScheduleAssignment): TournamentEventRound {
    return this.data.events.find(event => event.id === row.eventId)?.roundsConfiguration?.rounds
      ?.find(round => round.ordinalNum === row.roundOrdinalNumber);
  }

  /**
   * Calculates the largest group number possible from the event capacity and configured RR group size.
   * @param round selected RR round containing division configuration
   * @param divisionIdx selected division whose group size is used
   */
  private updateMaxGroupNumber(round: TournamentEventRound, divisionIdx: number): void {
    const event = this.data.events.find(item => item.id === this.editModel.eventId);
    const division = round.divisions?.find(item => item.divisionIdx === divisionIdx);
    const configuredSpots = event?.maxEntries || 16;
    const entrantSpots = event?.doubles ? Math.ceil(configuredSpots / 2) : configuredSpots;
    const configuredGroupSize = division?.playersPerGroup || event?.playersPerGroup || 4;
    this.maxGroupNumber = Math.max(1, Math.ceil(entrantSpots / configuredGroupSize));
  }

  /** Builds tournament-relative day options for the editor. */
  private makeDays(): Array<{value: number; label: string}> {
    const start = new DateUtils().convertFromString(this.data.tournament.startDate);
    const end = new DateUtils().convertFromString(this.data.tournament.endDate || this.data.tournament.startDate);
    const count = start && end ? new DateUtils().daysBetweenDates(start, end) + 1 : 2;
    return Array.from({length: Math.max(1, count)}, (_, index) => ({value: index + 1, label: new DateUtils().getDayAsString(start || new Date(), index + 1)}));
  }
  /** Builds half-hour start-time options from 8 AM through 10 PM. */
  private makeTimes(): Array<{value: number; label: string}> {
    return Array.from({length: 29}, (_, index) => {
      const value = 8 + index * .5; const hour = Math.floor(value); const min = value % 1 ? '30' : '00';
      return {value, label: `${hour % 12 || 12}:${min} ${hour >= 12 ? 'PM' : 'AM'}`};
    });
  }
}
