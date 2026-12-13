import {Component, EventEmitter, Input, OnChanges, OnInit, Output, SimpleChange, SimpleChanges} from '@angular/core';
import {Tournament} from '../../tournament/tournament-config/tournament.model';
import {TournamentEvent} from '../../tournament/tournament-config/tournament-event.model';
import {DateUtils} from '../../shared/date-utils';
import {EventDayPipePipe} from '../../shared/pipes/event-day-pipe.pipe';
import {MatchCard} from '../../matches/model/match-card.model';
import {DisplayGrid, Draggable, GridsterConfig, GridsterItem, GridsterItemComponentInterface, GridType} from 'angular-gridster2';
import {MatDialog} from '@angular/material/dialog';
import {DrawType} from '../../draws/draws-common/model/draw-type.enum';
import {RoundNamePipe} from '../../shared/pipes/round-name.pipe';
import {MatButtonToggleChange} from '@angular/material/button-toggle';
import {HtmlContentPopupComponent} from '../../shared/html-content-popup/html-content-popup.component';
import {ManualAssignmentsDialogComponent} from './manual-assignments-dialog.component';
import {ManualScheduleAssignment, ManualScheduleAssignmentChange} from '../model/manual-schedule-assignment.model';
import {ManualScheduleAssignmentService} from '../service/manual-schedule-assignment.service';
import {ScheduleMoveBuffer} from './schedule-move-buffer';
import {first} from 'rxjs/operators';

interface Safe extends GridsterConfig {
  draggable: Draggable;
}

@Component({
    selector: 'app-schedule-manage',
    templateUrl: './schedule-manage.component.html',
    styleUrls: ['./schedule-manage.component.scss'],
    standalone: false
})
export class ScheduleManageComponent implements OnInit, OnChanges {

  @Input()
  public tournament: Tournament;

  @Input()
  public tournamentEvents: TournamentEvent [] = [];

  @Input()
  public matchCards: MatchCard [] = [];

  @Output()
  public dayChangedEvent: EventEmitter<number> = new EventEmitter<number>();

  @Output()
  public generateScheduleForEvent: EventEmitter<number> = new EventEmitter<number>();

  @Output()
  public clearScheduleForEvent: EventEmitter<number> = new EventEmitter<number>();

  @Output()
  public fixUnscheduledEvents: EventEmitter<any> = new EventEmitter<any>();

  @Output()
  public updateMatchCardsEvent: EventEmitter<MatchCard[]> = new EventEmitter<MatchCard[]>();

  @Output()
  public manualAssignmentsChanged: EventEmitter<ManualScheduleAssignmentChange[]> =
    new EventEmitter<ManualScheduleAssignmentChange[]>();

  // days
  days: any [] = [];

  // selected tournament day for which to show the events
  selectedDay: number;

  // array to be used for *ngFor interation
  startingTimes: any [] = [];

  // array to be used for *ngFor iteration
  tablesArray: any [] = [];

  eventColors: string [] = [
    '#98FB98', '#EAF509', '#FFE4B5', '#00BFFF',
    '#DDA0DD', '#40E0D0', '#FF6347', '#87CEFA',
    '#7E95CD', '#daa520', '#9370DB', '#D3D3D3',
    '#bada55', '#ffc0cb', '#fff68f', '#66CDAA'
  ];

  // index of item over which we are currently hovering, since it is not correctly computed
  private targetItemTableNum: number;
  private targetItemIndex: number;
  private sourceItemIndex: number;
  // debug
  private fromTableNumber: number;
  private fromTime: number;
  // debug information
  movementDetail: string;

  // options for gridster2 component
  gridsterOptions: Safe;

  // items for populating the grid
  gridsterItems: Array<GridsterItem> = [];

  // Keep only each card's latest position until Gridster reports that the drag has stopped.
  private changedMatchCards = new ScheduleMoveBuffer();
  private manualAssignments: ManualScheduleAssignment[] = [];
  private manualAssignmentsTournamentId: number;
  private manualAssignmentsLoaded = false;

  // unassigned match card ids to fix after making room on the schedule
  unassignedMatchCardIds: number [] = [];
  private suppressNextUnassignedPopup = false;

  constructor(private dialog: MatDialog,
              private manualScheduleAssignmentService: ManualScheduleAssignmentService) {
    this.startingTimes = new DateUtils().getEventStartingTimes();
    this.selectedDay = 1;
    this.targetItemIndex = -1;
    this.targetItemTableNum = -1;
    this.sourceItemIndex = -1;
    this.fromTableNumber = 0;
    this.fromTime = 0;
  }

  ngOnInit(): void {
    this.gridsterOptions = this.buildGridsterOptions();
  }

  private buildGridsterOptions(): Safe {
    return {
      gridType: GridType.Fixed,
      fixedColWidth: 60,
      fixedRowHeight: 60,
      maxCols: 31,
      maxRows: this.tournament?.configuration?.numberOfTables || 1,
      displayGrid: DisplayGrid.Always,
      pushItems: true,  // we can either push or switch - push is more useful
      swap: false,
      margin: 0,
      itemChangeCallback: this.itemChange,
      draggable: {
        delayStart: 0,
        enabled: true,
        ignoreContentClass: 'gridster-item-content',
        ignoreContent: false,
        dragHandleClass: 'drag-handler',
        stop: this.eventStop,
        start: this.eventStart,
        dropOverItems: false,
        // dropOverItemsCallback: this.overlapEvent,
      },
      resizable: {
        enabled: false
      }
    };
  }

  ngOnChanges(changes: SimpleChanges): void {
    const tournamentChanges: SimpleChange = changes.tournament;
    if (tournamentChanges != null) {
      const tournament = tournamentChanges.currentValue;
      if (tournament != null) {
        const numTables = tournament.configuration.numberOfTables || 1;
        this.tablesArray = Array(numTables);
        this.gridsterOptions = {...this.gridsterOptions, maxRows: numTables};
        this.buildTournamentDaysOptions(tournament);
        if (this.manualAssignmentsTournamentId !== tournament.id) {
          this.manualAssignmentsTournamentId = tournament.id;
          this.loadManualAssignments(tournament.id);
        }
      }
    }
    const tournamentEventChanges: SimpleChange = changes.tournamentEvents;
    if (tournamentEventChanges != null) {
      const tournamentEvents = tournamentEventChanges.currentValue;
      if (tournamentEvents != null) {
        this.tournamentEvents = tournamentEvents;
      }
    }
    const matchCardChanges: SimpleChange = changes.matchCards;
    if (matchCardChanges != null) {
      const matchCards = matchCardChanges.currentValue;
      if (matchCards != null) {
        this.matchCards = matchCards;
      }
    }

    if (this.matchCards.length > 0 && this.tournamentEvents.length > 0) {
      this.gridsterItems = this.makeGridsterItems(this.matchCards);
    }
  }

  /**
   *
   * @param tournament
   * @private
   */
  private buildTournamentDaysOptions(tournament: Tournament) {
    const startDate = tournament.startDate;
    const endDate = tournament.endDate || startDate;
    const dateUtils = new DateUtils();
    const tournamentDuration = dateUtils.daysBetweenDates(startDate, endDate) + 1;
    const pipe: EventDayPipePipe = new EventDayPipePipe();
    const days: any [] = [];
    const mStartDate = new DateUtils().convertFromString(startDate);
    for (let day = 1; day <= tournamentDuration; day++) {
      const dayText = pipe.transform(day, mStartDate);
      days.push({day: day, dayText: dayText});
    }
    this.days = days;
    this.selectedDay = 1;
  }

  onDayChange($event: MatButtonToggleChange) {
    this.selectedDay = $event.value;
    this.dayChangedEvent.emit(this.selectedDay);
  }

  onGenerateSchedule() {
    this.changedMatchCards.clear();
    this.suppressNextUnassignedPopup = false;
    this.generateScheduleForEvent.emit(this.selectedDay);
  }

  protected isFixDisabled(): boolean {
    return this.unassignedMatchCardIds === null || this.unassignedMatchCardIds?.length === 0;
  }

  protected onFixTodaySchedule() {
    const data = {
      matchCardIds: this.unassignedMatchCardIds,
      day: this.selectedDay
    };
    this.fixUnscheduledEvents.emit(data);
  }

  onClearSchedule() {
    this.changedMatchCards.clear();
    this.suppressNextUnassignedPopup = true;
    this.clearScheduleForEvent.emit(this.selectedDay);
  }

  onManageManualAssignments(): void {
    if (!this.tournament) { return; }
    const dialogRef = this.dialog.open(ManualAssignmentsDialogComponent, {
      width: '940px', maxWidth: '96vw', data: {tournament: this.tournament, events: this.tournamentEvents}
    });
    dialogRef.afterClosed().subscribe((changes: ManualScheduleAssignmentChange[]) => {
      this.manualAssignmentsChanged.emit(changes ?? []);
      if (changes?.length) { this.loadManualAssignments(this.tournament.id); }
    });
  }

  private loadManualAssignments(tournamentId: number): void {
    this.manualScheduleAssignmentService.list(tournamentId).pipe(first()).subscribe(assignments => {
      this.manualAssignments = assignments ?? [];
      this.manualAssignmentsLoaded = true;
      if (this.matchCards.length > 0 && this.tournamentEvents.length > 0) {
        this.gridsterItems = this.makeGridsterItems(this.matchCards);
      }
    }, () => {
      this.manualAssignmentsLoaded = true;
      if (this.matchCards.length > 0 && this.tournamentEvents.length > 0) {
        this.gridsterItems = this.makeGridsterItems(this.matchCards);
      }
    });
  }

  private findManualAssignment(matchCard: MatchCard): ManualScheduleAssignment | undefined {
    return this.manualAssignments.find(assignment => {
      if (assignment.eventId !== matchCard.eventFk ||
          assignment.roundOrdinalNumber !== matchCard.roundOrdinalNumber ||
          assignment.divisionIdx !== matchCard.divisionIdx) {
        return false;
      }
      if (assignment.assignmentScope === 'RR_GROUP') {
        return matchCard.drawType === DrawType.ROUND_ROBIN && assignment.groupNum === matchCard.groupNum;
      }
      return matchCard.drawType === DrawType.SINGLE_ELIMINATION && assignment.roundOf != null &&
        matchCard.round <= assignment.roundOf;
    });
  }

  private makeGridsterItems (matchCards: MatchCard[]): GridsterItem[] {
    let gridsterItems: Array<GridsterItem> = [];
    const showUnassignedPopup = !this.suppressNextUnassignedPopup;
    this.suppressNextUnassignedPopup = false;
    const numTables = this.tournament?.configuration?.numberOfTables ?? 0;
    const unassignedMatchCards: string [] = [];
    const unassignedMatchCardIds: number [] = [];
    if (numTables > 0) {
      // Old draws can leave match cards behind after an event's round format
      // changes. Keep those cards (and their results) in storage, but only show
      // cards belonging to rounds and divisions in the current event config.
      matchCards = matchCards.filter(matchCard => this.isConfiguredMatchCard(matchCard));

      // fill first column with table numbers
      for (let tableNum = 0; tableNum < numTables; tableNum++) {
        gridsterItems.push({cols: 1, rows: 1, y: tableNum, x: 0,
          dragEnabled: false, resizeEnabled: false, isHeader: true, isTableNum: true,
          label: `${tableNum + 1}`});
      }

      // show time slots for each match card
      let colorIndex = 0;
      const eventToColorMap = {};
      matchCards.forEach((matchCard: MatchCard) => {
        const eventColor = eventToColorMap[matchCard.eventFk];
        if (eventColor == null) {
          eventToColorMap[matchCard.eventFk] = this.eventColors[colorIndex];
          colorIndex++;
          colorIndex = (colorIndex < this.eventColors.length) ? colorIndex : 0;
        }
      });

      const RRGridsterItems: GridsterItem [] = [];
      const SEGridsterItems: GridsterItem [] = [];

      // convert match cards into gridster items
      matchCards.forEach((matchCard: MatchCard) => {
        const assignedTables = matchCard.assignedTables;
        // console.log(matchCard.id + ' assignedTables ' + assignedTables + ' time ' + matchCard.startTime);
        const eventName = this.getEventName(matchCard.eventFk);
        if (assignedTables != null && assignedTables !== '') {
          const strTableNums: string [] = assignedTables.split(',');
          const firstTableNum = (strTableNums.length > 0) ? Number(strTableNums[0]) - 1 : 0;
          const duration = matchCard.duration;
          const rowSpan = strTableNums.length;
          let colSpan = duration / 30;
          colSpan = (Number.isInteger(colSpan)) ? colSpan : Math.ceil(colSpan);  // avoid fractions and bumping into next item
          const startTime = matchCard.startTime;
          const endTime = startTime + (0.5 * colSpan);
          const eventColor = eventToColorMap[matchCard.eventFk];
          const x = ((startTime - this.startingTimes[0].startTime) / 0.5) + 1;
          const manualAssignment = this.findManualAssignment(matchCard);
          // console.log(`event: ${eventName}, tables: ${assignedTables}, group: ${matchCard.groupNum} => cols: ${colSpan}, rows: ${rowSpan}, y: ${firstTableNum}, x: ${x}`);
          const gridsterItem: GridsterItem = {
            cols: colSpan, rows: rowSpan, y: firstTableNum, x: x,
            dragEnabled: this.manualAssignmentsLoaded && manualAssignment?.assignmentScope !== 'RR_GROUP',
            resizeEnabled: false, isHeader: false,
            label: eventName, backgroundColor: eventColor,
            groupNum: matchCard.groupNum, round: matchCard.round, matchCard: matchCard,
            manuallyAssigned: manualAssignment != null,
            manualAssignmentScope: manualAssignment?.assignmentScope,
            manualAssignmentTables: manualAssignment?.tableNumbers ?? null,
            scheduleManageComponent: this
          };
          // add the RR and SE items separately in case there is a scheduling conflict
          // the RR items will be placed first and SE items second.
          // any conflicts identified by gridster will be probably in SE items
          // gridster moves those automatically and just give a warning inthe console
          if (matchCard.drawType === DrawType.ROUND_ROBIN) {
            RRGridsterItems.push (gridsterItem);
          } else {
            SEGridsterItems.push(gridsterItem);
          }
        } else {
          const roundName = new RoundNamePipe().transform(matchCard.round, matchCard.groupNum);
          unassignedMatchCards.push(`Event: ${eventName}, round: ${roundName}, group: ${matchCard.groupNum}`);
          unassignedMatchCardIds.push(matchCard.id);
        }
      });

      RRGridsterItems.sort((item1, item2) => {
        return item1.x === item2.x
          ? (item1.y === item2.y ? 0 : (item1.y < item2.y ? -1 : 1))
          : (item1.x < item2.x ? -1 : 1);
      });

      SEGridsterItems.sort((item1, item2) => {
        return item1.x === item2.x
          ? (item1.y === item2.y ? 0 : (item1.y < item2.y ? -1 : 1))
          : (item1.x < item2.x ? -1 : 1);
      });
      gridsterItems = gridsterItems.concat(RRGridsterItems, SEGridsterItems);
    }

    this.unassignedMatchCardIds = unassignedMatchCardIds;
    if (unassignedMatchCards.length > 0 && showUnassignedPopup) {
      unassignedMatchCards.sort((mc1: string, mc2: string) => {
        return mc1.localeCompare(mc2);
      });
      const unassignedMatchCardsHTML = this.formatHtmlTable(unassignedMatchCards);
      const config = {
        width: '450px', height: '450px', data: {
          message: `Some match cards don't have table assignment because you either regenerated the draws
          or because of insufficient table time. The following is the list of these match cards. ${unassignedMatchCardsHTML}`,
          contentAreaHeight: '330px', cancelText: 'Cancel', okText: 'Fix', showCancel: true
        }
      };
      const dialogRef = this.dialog.open(HtmlContentPopupComponent, config);
      dialogRef.afterClosed().subscribe(result => {
        if (result === 'ok') {
          const data = {
            matchCardIds: unassignedMatchCardIds,
            day: this.selectedDay
          };
          this.fixUnscheduledEvents.emit(data);
        }
      });

    }
    return gridsterItems;
  }

  private isConfiguredMatchCard(matchCard: MatchCard): boolean {
    const event = this.tournamentEvents.find(tournamentEvent => tournamentEvent.id === matchCard.eventFk);
    const configuredRounds = event?.roundsConfiguration?.rounds;
    // Preserve the current display behavior until event configuration is loaded.
    if (event == null || configuredRounds == null) {
      return true;
    }

    return configuredRounds.some(round =>
      round.ordinalNum === matchCard.roundOrdinalNumber &&
      round.singleElimination === (matchCard.drawType === DrawType.SINGLE_ELIMINATION) &&
      round.divisions?.some(division => division.divisionIdx === matchCard.divisionIdx));
  }

  formatHtmlTable (unassignedMatchCards: any): string {
    let unassignedMatchCardsHTML = `
      <table style="border-collapse: collapse; border-spacing: 0; width: 100%;">
        <thead>
          <tr>
            <th style="border: 1px solid black; padding: 6px; text-align: left;">Event</th>
            <th style="border: 1px solid black; padding: 6px; text-align: left;">Round</th>
            <th style="border: 1px solid black; padding: 6px; text-align: left; width: 15%;">Group</th>
          </tr>
        </thead>
        <tbody>
    `;
    unassignedMatchCards.forEach((mc: string, index: number) => {
      // turn this:
      // Event: U17 Boys Singles, round: Finals, group: 1
      // into this:
      // <td>U17 Boys Singles</td><td>Finals</td><td>1</td>
      const matchCardIdentifiers: string[] = mc.split(",");
      if (matchCardIdentifiers.length === 3) {
        let eventName = matchCardIdentifiers[0].trim();
        eventName = eventName.substring(eventName.indexOf(":") + 1);
        let round = matchCardIdentifiers[1].trim();
        round = round.substring(round.indexOf(":") + 1);
        let group = matchCardIdentifiers[2].trim();
        group = group.substring(group.indexOf(":") + 1);
        unassignedMatchCardsHTML += `<tr><td>${eventName}</td><td>${round}</td><td>${group}</td></tr>`;
      } else {
        unassignedMatchCardsHTML += '<tr><td colspan="3">' + mc + '</td></tr>';
      }
    });
    unassignedMatchCardsHTML += '</tbody></table>';

    return unassignedMatchCardsHTML;
  }

  /**
   * Start of drag event
   * @param item
   * @param itemComponent
   * @param event
   */
  eventStart(item: GridsterItem, itemComponent: GridsterItemComponentInterface, event: MouseEvent): void {
    // console.log('eventStart', item, itemComponent, event);
    const me = item['scheduleManageComponent'];
    me.changedMatchCards.clear();
  }

  eventStop(item: GridsterItem, itemComponent: GridsterItemComponentInterface, event: MouseEvent): void {
    const me = item['scheduleManageComponent'];
    me.changedMatchCards.flushAfterGridsterSettles(changedMatchCards =>
      me.updateMatchCardsEvent.emit(changedMatchCards));
  }

  /**
   * Called for each item that has changed.  There will be multiple calls if items were pushed around
   * @param item
   * @param itemComponent
   */
  itemChange (item: GridsterItem, itemComponent: GridsterItemComponentInterface): void {
    const me = item['scheduleManageComponent'];
    me.itemChangeInternal(item, itemComponent);
  }

  private itemChangeInternal(item: GridsterItem, itemComponent: GridsterItemComponentInterface) {
    // console.log (item.label + ' itemChangeInternal', item);
    // we are called here successively but we don't know which call is the last one in this drag and drop sequence
    // collect updated match cards in changedMatchCards array
    const matchCard: MatchCard = item['matchCard'];
    if (item['manualAssignmentScope'] === 'RR_GROUP') {
      item.y = Number(matchCard.assignedTables?.split(',')[0]) - 1;
      item.x = ((matchCard.startTime - this.startingTimes[0].startTime) / 0.5) + 1;
      return;
    }
    const allowedTables: number[] = item['manualAssignmentTables'];
    if (allowedTables?.length) {
      item.y = this.nearestAllowedStartRow(item.y, item.rows, allowedTables, matchCard);
    }
    const newStartTableNum = item.y + 1;
    const newTableNumbers: string = this.generateUpdatedTableNumbers(matchCard, newStartTableNum);
    const newStartTime = ((item.x - 1) * 0.5) + 8.0;
    const updatedMatchCard = {...matchCard, assignedTables: newTableNumbers, startTime: newStartTime};
    this.changedMatchCards.record(updatedMatchCard);
  }

  private nearestAllowedStartRow(candidateRow: number, rowSpan: number, allowedTables: number[], matchCard: MatchCard): number {
    const maximumStartRow = Math.max(0, (this.tournament?.configuration?.numberOfTables ?? rowSpan) - rowSpan);
    const allowedStarts: number[] = [];
    for (let startRow = 0; startRow <= maximumStartRow; startRow++) {
      const occupiedTables = Array.from({length: rowSpan}, (_, index) => startRow + index + 1);
      if (occupiedTables.every(tableNumber => allowedTables.includes(tableNumber))) {
        allowedStarts.push(startRow);
      }
    }
    if (allowedStarts.length) {
      return allowedStarts.reduce((nearest, row) =>
        Math.abs(row - candidateRow) < Math.abs(nearest - candidateRow) ? row : nearest, allowedStarts[0]);
    }

    // Gridster displays multi-table RR cards as contiguous rows. If a rule contains
    // non-contiguous tables, keep the card on its original first table while allowing time moves.
    const originalFirstTable = Number(matchCard.assignedTables?.split(',')[0]);
    return Number.isFinite(originalFirstTable) && originalFirstTable > 0 ? originalFirstTable - 1 : candidateRow;
  }

  private generateUpdatedTableNumbers(matchCard: MatchCard, newTableNumber: number): string {
    const assignedTables: string [] = matchCard.assignedTables.split(',');
    const assignedTableNumbers: number [] = [];
    for (let i = 0; i < assignedTables.length; i++) {
      assignedTableNumbers.push(newTableNumber);
      newTableNumber++;
    }
    return assignedTableNumbers.join(',');
  }

  getItemClass(item: GridsterItem) {
    return (item.round === 0) ? 'round-round-robin' : ((item.round > 16) ? 'round-preliminary' : 'round-of-' + item.round);
  }

  private getEventName(eventFk: number) {
    for (let i = 0; i < this.tournamentEvents.length; i++) {
      const tournamentEvent = this.tournamentEvents[i];
      if (tournamentEvent.id === eventFk) {
        return tournamentEvent.name;
      }
    }
    return '';
  }

  getRoundGroupLabel(groupNum: number, round: number) {
    const seMatchIdentifier: string = (round > 2)
      ? `${MatchCard.getRoundAbbreviatedName(round)} M ${groupNum}`
      : ((groupNum === 1) ? 'Final' : '3rd & 4th');
    return (round === 0)
      ? `RR Group ${groupNum}`
      : `${seMatchIdentifier}`;
  }

}
