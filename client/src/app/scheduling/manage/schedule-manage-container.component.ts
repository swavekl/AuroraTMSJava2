import {Component, OnDestroy, OnInit} from '@angular/core';
import {ActivatedRoute} from '@angular/router';
import {combineLatest, from, Observable, of, Subscription} from 'rxjs';
import {concatMap, first, map, toArray} from 'rxjs/operators';
import {createSelector} from '@ngrx/store';
import {Tournament} from '../../tournament/tournament-config/tournament.model';
import {TournamentConfigService} from '../../tournament/tournament-config/tournament-config.service';
import {TournamentEvent} from '../../tournament/tournament-config/tournament-event.model';
import {TournamentEventConfigService} from '../../tournament/tournament-config/tournament-event-config.service';
import {LinearProgressBarService} from '../../shared/linear-progress-bar/linear-progress-bar.service';
import {MatchCard} from '../../matches/model/match-card.model';
import {MatchCardService} from '../../matches/service/match-card.service';
import {DrawType} from '../../draws/draws-common/model/draw-type.enum';
import {MatchSchedulingService} from '../service/match-scheduling.service';
import {ErrorMessagePopupService} from '../../shared/error-message-dialog/error-message-popup.service';
import {ManualScheduleAssignment, ManualScheduleAssignmentChange} from '../model/manual-schedule-assignment.model';
import {ManualScheduleAssignmentService} from '../service/manual-schedule-assignment.service';
import {SerializedSaveQueue} from './serialized-save-queue';

@Component({
    selector: 'app-schedule-manage-container',
    template: `
    <app-schedule-manage
      [tournament]="tournament$ | async"
      [tournamentEvents]="tournamentEvents$ | async"
      [matchCards]="matchCards$ | async"
      (dayChangedEvent)="onDayChangedEvent($event)"
      (generateScheduleForEvent)="onGenerateForDay($event)"
      (clearScheduleForEvent)="onClearForDay($event)"
      (fixUnscheduledEvents)="onFixUnscheduledEvents($event)"
      (updateMatchCardsEvent)="onUpdateMatchCards($event)"
      (manualAssignmentsChanged)="onManualAssignmentsChanged($event)"
    >
    </app-schedule-manage>
  `,
    styles: [],
    standalone: false
})
export class ScheduleManageContainerComponent implements OnInit, OnDestroy {

  // tournament information
  tournament$: Observable<Tournament>;

  // list of tournament events
  tournamentEvents$: Observable<TournamentEvent[]>;

  // match cards for selected event
  matchCards$: Observable<MatchCard[]>;

  private subscriptions: Subscription = new Subscription();

  private loading$: Observable<boolean>;

  private tournamentId: number;
  private selectedDay = 1;
  private tournamentEvents: TournamentEvent[] = [];
  private matchCardUpdateQueue: SerializedSaveQueue<MatchCard[]>;

  constructor(private activatedRoute: ActivatedRoute,
              private tournamentConfigService: TournamentConfigService,
              private tournamentEventConfigService: TournamentEventConfigService,
              private matchCardService: MatchCardService,
              private matchSchedulingService: MatchSchedulingService,
              private manualScheduleAssignmentService: ManualScheduleAssignmentService,
              private linearProgressBarService: LinearProgressBarService,
              private errorMessagePopupService: ErrorMessagePopupService) {
    this.matchCardUpdateQueue = new SerializedSaveQueue<MatchCard[]>(
      matchCards => this.matchSchedulingService.updateMatchCards(matchCards),
      (error, matchCards) => console.error('Error during updating match cards', matchCards, error),
      () => console.log('finished updating')
    );
    const strTournamentId = this.activatedRoute.snapshot.params['tournamentId'] || 0;
    this.tournamentId = Number(strTournamentId);
    this.setupProgressIndicator();
    this.loadTournament(this.tournamentId);
    this.loadTournamentEvents(this.tournamentId);
    this.setupMatchCards(this.tournamentId);
  }

  private setupProgressIndicator() {
    // if any of the service are loading show the loading progress
    this.loading$ = combineLatest(
      this.tournamentConfigService.store.select(this.tournamentConfigService.selectors.selectLoading),
      this.tournamentEventConfigService.store.select(this.tournamentEventConfigService.selectors.selectLoading),
      this.matchCardService.store.select(this.matchCardService.selectors.selectLoading),
      this.matchSchedulingService.loading$,
      (tournamentConfigLoading: boolean, eventConfigsLoading: boolean, matchCardsLoading: boolean, scheduleGenerating: boolean) => {
        return tournamentConfigLoading || eventConfigsLoading || matchCardsLoading || scheduleGenerating;
      }
    );

    const loadingSubscription = this.loading$.subscribe((loading: boolean) => {
      this.linearProgressBarService.setLoading(loading);
    });
    this.subscriptions.add(loadingSubscription);
  }

  ngOnInit(): void {
  }

  ngOnDestroy(): void {
    this.subscriptions.unsubscribe();
    this.matchCardUpdateQueue.destroy();
  }

  private loadTournament(tournamentId: number) {
    const selectedTournamentSelector = createSelector(
      this.tournamentConfigService.selectors.selectEntityMap,
      (entityMap) => {
        return entityMap[tournamentId];
      });
    // tournament information will not change just get it once
    this.tournament$ = this.tournamentConfigService.store.select(selectedTournamentSelector);
    const subscription = this.tournament$.subscribe((tournament: Tournament) => {
      if (!tournament) {
        this.tournamentConfigService.getByKey(tournamentId);
      }
    });
    this.subscriptions.add(subscription);
  }

  private setupMatchCards(tournamentId: number) {
    this.matchCards$ = this.matchCardService.store.select(this.matchCardService.selectors.selectEntities);
    this.loadMatchCardsForDay(1);
  }

  private loadMatchCardsForDay(day: number) {
    this.matchCardService.loadAllForTheTournamentDay(this.tournamentId, day);
  }

  onDayChangedEvent(day: number) {
    this.selectedDay = day;
    this.loadMatchCardsForDay(day);
  }

  /**
   * Generates schedule for the specified day
   * @param day day to generate for
   */
  onGenerateForDay(day: number) {
    const subscription = this.matchSchedulingService.generateScheduleForTournamentAndDay(this.tournamentId, day)
      .pipe(first())
      .subscribe(
        (matchCards: MatchCard[]) => {
          this.matchCardService.putIntoCache(matchCards);
        }, (error: any) => {
          console.log('error ', error);
          const message = error.error?.message ?? error.message;
          this.errorMessagePopupService.showError(message);
        });
    this.subscriptions.add(subscription);
  }

  onClearForDay(day: number) {
    const subscription = this.matchSchedulingService.clearScheduleForTournamentAndDay(this.tournamentId, day)
      .pipe(first())
      .subscribe(
        (matchCards: MatchCard[]) => {
          this.matchCardService.putIntoCache(matchCards);
        }, (error: any) => {
          console.log('error ', error);
          const message = error.error?.message ?? error.message;
          this.errorMessagePopupService.showError(message);
        });
    this.subscriptions.add(subscription);
  }

  onFixUnscheduledEvents(event: any) {
    const matchCardIds: number[] = event.matchCardIds;
    const day: number = event.day;
    const subscription = this.matchSchedulingService.generateScheduleForMatchCards(this.tournamentId, day, matchCardIds)
      .pipe(first())
      .subscribe(
        (matchCards: MatchCard[]) => {
          this.matchCardService.putIntoCache(matchCards);
        }, (error: any) => {
          console.log('error ', error);
          const message = error.error?.message ?? error.message;
          this.errorMessagePopupService.showError(message);
        });
    this.subscriptions.add(subscription);
  }

  onManualAssignmentsChanged(changes: ManualScheduleAssignmentChange[]): void {
    if (!changes?.length) { return; }
    const visibleDay = this.selectedDay;
    const eventIds = Array.from(new Set(changes.map(change => change.eventId)));
    this.manualScheduleAssignmentService.list(this.tournamentId).pipe(
      first(),
      concatMap(assignments => from(eventIds).pipe(
        concatMap(eventId => this.matchCardService.loadForEvent(eventId, this.tournamentId, false).pipe(
          first(), map(cards => ({eventId, cards, assignments: assignments.filter(row => row.eventId === eventId)}))
        )),
        toArray()
      )),
      concatMap(eventResults => {
        const resultsByEvent = new Map<number, typeof eventResults[number]>(
          eventResults.map(result => [result.eventId, result] as const));
        const cardsToUpdateById = new Map<number, MatchCard>();
        const affectedDays = new Set<number>();
        for (const change of changes) {
          const eventResult = resultsByEvent.get(change.eventId);
          if (!eventResult) { continue; }
          const event = this.tournamentEvents.find(item => item.id === change.eventId);
          const assignment = eventResult.assignments.find(row => row.assignmentScope === change.assignmentScope
            && row.roundOrdinalNumber === change.roundOrdinalNumber && row.divisionIdx === change.divisionIdx
            && (change.assignmentScope !== 'RR_GROUP' || row.groupNum === change.groupNum)
            && (change.assignmentScope !== 'SE_EVENT_FROM' || row.roundOf === change.roundOf));
          const affectedCards = eventResult.cards.filter(card => this.matchesAssignmentChange(card, change));
          for (const card of affectedCards) {
            affectedDays.add(card.day);
            let day = card.day;
            let startTime = card.startTime;
            if (change.assignmentScope === 'RR_GROUP') {
              const round = event?.roundsConfiguration?.rounds?.find(item => item.ordinalNum === card.roundOrdinalNumber);
              const eventDay = event?.day ?? card.day;
              const eventStartTime = event?.startTime ?? card.startTime;
              const configuredDay = Math.max(eventDay, round?.day ?? eventDay);
              const configuredStartTime = Math.max(eventStartTime, round?.startTime ?? eventStartTime);
              day = assignment?.day ?? configuredDay;
              startTime = assignment?.startTime ?? configuredStartTime;
              affectedDays.add(day);
            }
            // Clear only the changed group's table placement; the scheduler will apply its saved table lock.
            cardsToUpdateById.set(card.id, {...card, day, startTime, assignedTables: null});
          }
        }

        const cardsToUpdate = Array.from(cardsToUpdateById.values());
        const allEventCardIds = eventResults.reduce((all, result) => all.concat(result.cards.map(card => card.id)), [] as number[]);
        const days = Array.from(affectedDays).filter(day => day != null).sort((a, b) => a - b);
        if (!cardsToUpdate.length || !days.length || !allEventCardIds.length) {
          return of([] as Array<{day: number; cards: MatchCard[]}>);
        }
        return this.matchSchedulingService.updateMatchCards(cardsToUpdate).pipe(
          concatMap(() => {
            return from(days).pipe(
              concatMap(day => this.matchSchedulingService.generateScheduleForMatchCards(this.tournamentId, day, allEventCardIds)
                .pipe(first(), map(cards => ({day, cards})))),
              toArray()
            );
          })
        );
      })
    ).subscribe(dayResults => {
      const visibleDayResult = dayResults.find(result => result.day === visibleDay);
      if (visibleDayResult) { this.matchCardService.putIntoCache(visibleDayResult.cards); }
      else { this.loadMatchCardsForDay(visibleDay); }
    }, error => {
      const message = error.error?.message ?? error.message;
      this.errorMessagePopupService.showError(message);
    });
  }

  private matchesAssignmentChange(card: MatchCard, change: ManualScheduleAssignmentChange): boolean {
    if (card.roundOrdinalNumber !== change.roundOrdinalNumber || card.divisionIdx !== change.divisionIdx) {
      return false;
    }
    if (change.assignmentScope === 'RR_GROUP') {
      return card.drawType === DrawType.ROUND_ROBIN && card.groupNum === change.groupNum;
    }
    return card.drawType === DrawType.SINGLE_ELIMINATION && change.roundOf != null && card.round <= change.roundOf;
  }

  private loadTournamentEvents(tournamentId: number) {
    this.tournamentEvents$ = this.tournamentEventConfigService.store.select(
      this.tournamentEventConfigService.selectors.selectEntities);
    // load them - they will surface via this selector
    this.tournamentEventConfigService.loadTournamentEvents(this.tournamentId);
    const eventsSubscription = this.tournamentEvents$.subscribe(events => this.tournamentEvents = events ?? []);
    this.subscriptions.add(eventsSubscription);
  }

  onUpdateMatchCards(updatedMatchCards: MatchCard[]) {
    this.matchCardUpdateQueue.enqueue([...updatedMatchCards]);
  }
}
