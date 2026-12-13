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
import {MatchSchedulingService} from '../service/match-scheduling.service';
import {ErrorMessagePopupService} from '../../shared/error-message-dialog/error-message-popup.service';
import {ManualScheduleAssignment} from '../model/manual-schedule-assignment.model';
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

  onManualAssignmentsChanged(eventIds: number[]): void {
    if (!eventIds?.length) {
      this.loadMatchCardsForDay(this.selectedDay);
      return;
    }
    this.manualScheduleAssignmentService.list(this.tournamentId).pipe(
      first(),
      concatMap(assignments => from(eventIds).pipe(
        concatMap(eventId => this.matchCardService.loadForEvent(eventId, this.tournamentId, false).pipe(
          first(), map(cards => ({eventId, cards, assignments: assignments.filter(row => row.eventId === eventId)}))
        )),
        toArray()
      )),
      concatMap(eventResults => {
        const eventCards = eventResults.reduce((all, result) => all.concat(result.cards), [] as MatchCard[]);
        const assignmentsByEvent = new Map<number, ManualScheduleAssignment[]>();
        eventResults.forEach(result => assignmentsByEvent.set(result.eventId, result.assignments));
        const affectedDays = new Set<number>();
        const cardsToUpdate = eventCards.map(card => {
          affectedDays.add(card.day);
          const event = this.tournamentEvents.find(item => item.id === card.eventFk);
          const round = event?.roundsConfiguration?.rounds?.find(item => item.ordinalNum === card.roundOrdinalNumber);
          const lock = assignmentsByEvent.get(card.eventFk)?.find(item => item.assignmentScope === 'RR_GROUP'
            && item.roundOrdinalNumber === card.roundOrdinalNumber && item.divisionIdx === card.divisionIdx
            && item.groupNum === card.groupNum);
          // Round settings can move an event later, but the event-level day and time remain lower bounds.
          // Keep this aligned with TournamentEventConfigAdapter so editing one lock cannot pull other cards earlier.
          const eventDay = event?.day ?? card.day;
          const eventStartTime = event?.startTime ?? card.startTime;
          const configuredDay = Math.max(eventDay, round?.day ?? eventDay);
          const configuredStartTime = Math.max(eventStartTime, round?.startTime ?? eventStartTime);
          const day = lock?.day ?? configuredDay;
          const startTime = lock?.startTime ?? configuredStartTime;
          affectedDays.add(day);
          return {...card, day, startTime, assignedTables: null};
        });
        const allIds = eventCards.map(card => card.id);
        affectedDays.add(this.selectedDay);
        return this.matchSchedulingService.updateMatchCards(cardsToUpdate).pipe(
          concatMap(() => {
            const days = Array.from(affectedDays).filter(day => day != null).sort((a, b) => a - b);
            if (!days.length || !allIds.length) { return of([] as MatchCard[]); }
            return from(days).pipe(
              concatMap(day => this.matchSchedulingService.generateScheduleForMatchCards(this.tournamentId, day, allIds).pipe(first())),
              toArray(),
              map(results => {
                const unique = new Map<number, MatchCard>();
                results.reduce((all, cards) => all.concat(cards), [] as MatchCard[]).forEach(card => unique.set(card.id, card));
                return Array.from(unique.values());
              })
            );
          })
        );
      })
    ).subscribe(updatedCards => {
      if (updatedCards.length) { this.matchCardService.putIntoCache(updatedCards); }
      else { this.loadMatchCardsForDay(this.selectedDay); }
    }, error => {
      const message = error.error?.message ?? error.message;
      this.errorMessagePopupService.showError(message);
    });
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
