import {Component, EventEmitter, Input, OnChanges, OnDestroy, OnInit, Output, SimpleChange, SimpleChanges} from '@angular/core';
import {TournamentEvent} from '../tournament-event.model';
import {EventDayPipePipe} from '../../../shared/pipes/event-day-pipe.pipe';
import {createSelector} from '@ngrx/store';
import {Observable, Subscription} from 'rxjs';
import {DateUtils} from '../../../shared/date-utils';
import {TournamentConfigService} from '../tournament-config.service';
import {Tournament} from '../tournament.model';
import {AgeRestrictionType} from '../model/age-restriction-type.enum';
import {MatSelectChange} from '@angular/material/select';
import {DrawMethod} from '../model/draw-method.enum';
import {PrizeInfo} from '../model/prize-info.model';
import {CommonRegexPatterns} from '../../../shared/common-regex-patterns';
import {TournamentEventConfiguration} from '../model/tournament-event-configuration.model';
import {PrizeInfoDialogComponent, PrizeInfoDialogData} from './prize-info-dialog/prize-info-dialog.component';
import {MatDialog, MatDialogConfig} from '@angular/material/dialog';
import {EligibilityRestriction} from '../model/eligibility-restriction.enum';
import {TournamentEventRound} from '../model/tournament-event-round.model';
import {TournamentRoundsConfiguration} from '../model/tournament-rounds-configuration.model';
import {EventEntryType} from '../model/event-entry-type.enum';
import {TeamRatingCalculationMethod} from '../model/team-rating-calculation-method';

@Component({
    selector: 'app-tournament-event-config',
    templateUrl: './tournament-event-config.component.html',
    styleUrls: ['./tournament-event-config.component.scss']
    // changeDetection: ChangeDetectionStrategy.OnPush
    ,
    standalone: false
})
export class TournamentEventConfigComponent implements OnInit, OnChanges, OnDestroy {
  @Input()
  tournamentEvent: TournamentEvent;

  @Output()
  saved: EventEmitter<TournamentEvent> = new EventEmitter<TournamentEvent>();

  @Output()
  canceled: EventEmitter<String> = new EventEmitter<String>();

  // days
  days: any [] = [];

  // tournament start date
  startDate: Date;

  startTimes: any [];

  readonly PRICE_REGEX = CommonRegexPatterns.PRICE_REGEX;

  readonly NUMERIC_WITH_ZERO_REGEX = CommonRegexPatterns.NUMERIC_WITH_ZERO_REGEX;
  readonly NUMERIC_REGEX = CommonRegexPatterns.NUMERIC_REGEX;
  readonly TWO_DIGIT_NUMERIC_REGEX = CommonRegexPatterns.TWO_DIGIT_NUMERIC_REGEX;

  columnsToDisplay: string[] = [];

  tournamentCurrency: 'USD';

  // gender restrictions
  genderRestrictions: any [] = [
    {value: 'NONE', label: 'None'},
    {value: 'MALE', label: 'Male'},
    {value: 'FEMALE', label: 'Female'}
  ];

  ageRestrictionTypes: any [] = [
    { label: 'None', value: AgeRestrictionType.NONE },
    { label: 'Age Under or Equal on Day of Event', value: AgeRestrictionType.AGE_UNDER_OR_EQUAL_ON_DAY_EVENT },
    { label: 'Age Over at End of Year', value: AgeRestrictionType.AGE_OVER_AT_THE_END_OF_YEAR },
    { label: 'Born On or After Date', value: AgeRestrictionType.BORN_ON_OR_AFTER_DATE },
    { label: 'Born On or Before Date', value: AgeRestrictionType.BORN_ON_OR_BEFORE_DATE }
  ];

  eligibilityRestrictionOptions: any[] = [
    {value: EligibilityRestriction.OPEN, name: 'Open'},
    {value: EligibilityRestriction.CLOSED_STATE, name: 'State Closed'},
    {value: EligibilityRestriction.CLOSED_REGIONAL, name: 'Regional Closed'},
    {value: EligibilityRestriction.CLOSED_NATIONAL, name: 'National Closed'}
  ];

  maxAgeRestrictionDate: Date;
  minAgeRestrictionDate: Date;
  ageRestrictionDateEnabled: boolean;

  drawMethods: any [] = [
    {value: DrawMethod.SNAKE.valueOf(), label: 'Snake'},
    {value: DrawMethod.DIVISION.valueOf(), label: 'Division'},
    {value: DrawMethod.BY_RECORD.valueOf(), label: 'By Record'}
  ];

  // choices of number of games in a match
  numberOfGamesChoices: any [] = [
    {value: 3, label: 'Best of 3'},
    {value: 5, label: 'Best of 5'},
    {value: 7, label: 'Best of 7'}
  ];

  // team rating calculation algorithm - top 3 players
  readonly teamRatingCalculationMethods: any [] = [
    {value: TeamRatingCalculationMethod.AVERAGE_ALL_PLAYERS, label: 'Average of All Players'},
    {value: TeamRatingCalculationMethod.SUM_TOP_THREE, label: 'Sum of top 3 players'},
    {value: TeamRatingCalculationMethod.SUM_TOP_TWO, label: 'Sum of top 2 players'},
  ]

  private subscriptions: Subscription = new Subscription();
  private eventDayChanged = false;
  private eventStartTimeChanged = false;

  constructor(private tournamentConfigService: TournamentConfigService,
              private dialog: MatDialog) {
  }

  ngOnInit(): void {
    this.startTimes = new DateUtils().getEventStartingTimes();
  }

  ngOnChanges(changes: SimpleChanges): void {
    const tournamentEventChange: SimpleChange = changes.tournamentEvent;
    if (tournamentEventChange != null) {
      let tournamentEvent = tournamentEventChange.currentValue;
      if (tournamentEvent != null) {
        tournamentEvent = JSON.parse(JSON.stringify(tournamentEvent));
        // sort prize information
        const prizeInfoList = tournamentEvent?.configuration?.prizeInfoList ?? [];
        prizeInfoList.sort((left: PrizeInfo, right: PrizeInfo) => {
          if (tournamentEvent.drawMethod === DrawMethod.DIVISION) {
            return (left.division === right.division)
              ? (left.awardedForPlace > right.awardedForPlace ? 1 : -1)
              : (left.division > right.division ? 1 : -1) ;
          } else {
            return (left.awardedForPlace === right.awardedForPlace) ? 0
              : (left.awardedForPlace > right.awardedForPlace ? 1 : -1);
          }
        });
        const configuration = tournamentEvent.configuration ?? new TournamentEventConfiguration();
        configuration.prizeInfoList = prizeInfoList;
        tournamentEvent.configuration = configuration;
        this.eventDayChanged = false;
        this.eventStartTimeChanged = false;
        tournamentEvent = this.copyFirstRoundScheduleToEvent(tournamentEvent);
        this.tournamentEvent = tournamentEvent;

        this.ageRestrictionDateEnabled = this.isAgeRestrictionRequired(this.tournamentEvent);
        this.columnsToDisplay = (this.tournamentEvent.drawMethod === 'DIVISION')
          ? ['division', 'awardedForPlace', 'prizeMoneyAmount', 'awardType', 'actions']
          : [            'awardedForPlace', 'prizeMoneyAmount', 'awardType', 'actions'];
      }
      const tournamentId = this.tournamentEvent?.tournamentFk;
      if (tournamentId != null) {
        this.initializeDaysChoices(tournamentId);
      }
    }
  }

  private initializeDaysChoices(tournamentId: number) {
    const selectedEntrySelector = createSelector(
      this.tournamentConfigService.selectors.selectEntityMap,
      (entityMap) => {
        return entityMap[tournamentId];
      });
    const selectedEntry$: Observable<Tournament> = this.tournamentConfigService.store.select(selectedEntrySelector);
    const subscription = selectedEntry$.subscribe((tournament: Tournament) => {
      // console.log('got tournament', tournament);
      if (tournament != null) {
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
        this.startDate = startDate;

        this.maxAgeRestrictionDate = dateUtils.getMaxAgeRestrictionDate(startDate);
        this.minAgeRestrictionDate = dateUtils.getMinAgeRestrictionDate(startDate);
        // console.log('maxAgeRestrictionDate', this.maxAgeRestrictionDate);
        // console.log('minAgeRestrictionDate', this.minAgeRestrictionDate);
      }
    });
    this.subscriptions.add(subscription);
  }

  ngOnDestroy(): void {
    this.subscriptions.unsubscribe();
  }

  onCancel() {
    this.canceled.emit('cancel');
  }

  onSave(formValues: TournamentEvent) {
    const rounds = this.tournamentEvent?.roundsConfiguration?.rounds ?? [];
    if (rounds.length > 0) {
      const updatedRounds = rounds.map(round => ({
        ...round,
        day: this.eventDayChanged ? this.tournamentEvent.day : round.day,
        startTime: this.eventStartTimeChanged ? this.tournamentEvent.startTime : round.startTime
      }));
      const updatedEvent = this.copyFirstRoundScheduleToEvent({
        ...this.tournamentEvent,
        roundsConfiguration: {
          ...this.tournamentEvent.roundsConfiguration,
          rounds: updatedRounds
        }
      });
      this.saved.emit(updatedEvent);
    } else {
      this.saved.emit(this.tournamentEvent);
    }
    this.eventDayChanged = false;
    this.eventStartTimeChanged = false;
  }

  onEventDayChanged(): void {
    this.eventDayChanged = true;
  }

  onEventStartTimeChanged(): void {
    this.eventStartTimeChanged = true;
  }

  private copyFirstRoundScheduleToEvent(tournamentEvent: TournamentEvent): TournamentEvent {
    const rounds = tournamentEvent?.roundsConfiguration?.rounds;
    if (!rounds || rounds.length === 0) {
      return tournamentEvent;
    }
    const firstRound = [...rounds].sort((left, right) => left.ordinalNum - right.ordinalNum)[0];
    return {
      ...tournamentEvent,
      day: firstRound.day,
      startTime: firstRound.startTime
    };
  }

  isAgeRestrictionRequired(tournamentEvent: TournamentEvent): boolean {
    const type = tournamentEvent?.ageRestrictionType;
    return type === AgeRestrictionType.BORN_ON_OR_AFTER_DATE ||
      type === AgeRestrictionType.BORN_ON_OR_BEFORE_DATE;
  }

  onAgeRestrictionChange($event: MatSelectChange): void {
    const value = $event?.value;
    this.ageRestrictionDateEnabled = (value === AgeRestrictionType.BORN_ON_OR_AFTER_DATE ||
      value === AgeRestrictionType.BORN_ON_OR_BEFORE_DATE);

    let minPlayerAge = this.tournamentEvent.minPlayerAge;
    let maxPlayerAge = this.tournamentEvent.maxPlayerAge;
    let ageRestrictionDate: Date = this.tournamentEvent.ageRestrictionDate;
    // clear out the date if not needed
    if (this.ageRestrictionDateEnabled) {
      minPlayerAge = 0;
      maxPlayerAge = 0;
    } else if (value !== AgeRestrictionType.NONE) {
      ageRestrictionDate = null;
    } else {
      minPlayerAge = 0;
      maxPlayerAge = 0;
      ageRestrictionDate = null;
    }
    const cloneTE: TournamentEvent = {
      ...this.tournamentEvent,
      minPlayerAge: minPlayerAge,
      maxPlayerAge: maxPlayerAge,
      ageRestrictionDate: ageRestrictionDate,
    };
    this.tournamentEvent = cloneTE;
  }

  onAddPrizesRow() {
    this.onEdit(-1);
  }

  onRemovePrizesRow(indexToRemove: number) {
    // remove it
    const updatedPrizeInfos = [...this.tournamentEvent.configuration.prizeInfoList];
    updatedPrizeInfos.splice(indexToRemove, 1);
    // clone and assign
    const updatedConfiguration: TournamentEventConfiguration = {
      ...this.tournamentEvent.configuration,
      prizeInfoList: updatedPrizeInfos
    };
    const cloneTE: TournamentEvent = {
      ...this.tournamentEvent, configuration: updatedConfiguration
    };
    this.tournamentEvent = cloneTE;
  }

  onEdit(indexToEdit: number) {
    const prizeInfos = this.tournamentEvent.configuration.prizeInfoList;
    const prizeInfo: PrizeInfo = (indexToEdit >= 0) ? prizeInfos[indexToEdit] : new PrizeInfo();
    const roundsList = this.tournamentEvent.roundsConfiguration;
    const lastRound = roundsList != null ? roundsList.rounds[roundsList.rounds.length - 1] : null;
    const drawMethod = (lastRound != null && lastRound.divisions != null && lastRound.divisions.length > 0)
      ? lastRound.divisions[0].drawMethod : DrawMethod.SINGLE_ELIMINATION;
    const prizeInfoDialogData: PrizeInfoDialogData = {
      drawMethod: drawMethod,
      prizeInfo: prizeInfo
    };
    const config: MatDialogConfig = {
      height: '440px', width: '470px', data: prizeInfoDialogData
    };
    const me = this;
    const dialogRef = this.dialog.open(PrizeInfoDialogComponent, config);
    dialogRef.afterClosed().subscribe(result => {
      if (result.action === 'ok') {
        // replace or insert
        const updatedPrizeInfos = [...me.tournamentEvent.configuration.prizeInfoList];
        if (indexToEdit >= 0) {
          updatedPrizeInfos.splice(indexToEdit, 1, result.prizeInfo);
        } else {
          updatedPrizeInfos.push(result.prizeInfo);
        }
        // clone and assign
        const updatedConfiguration: TournamentEventConfiguration = {
          ...me.tournamentEvent.configuration,
          prizeInfoList: updatedPrizeInfos
        };
        const cloneTE: TournamentEvent = {
          ...me.tournamentEvent, configuration: updatedConfiguration
        };
        me.tournamentEvent = cloneTE;
      }
    });
  }

  formatPlace(prizeInfo: PrizeInfo) {
    const placeOrdinal = this.formatOrdinal(prizeInfo.awardedForPlace);
    if (prizeInfo.awardedForPlaceRangeEnd != null && prizeInfo.awardedForPlaceRangeEnd > 0) {
      const placeLastOrdinal = this.formatOrdinal(prizeInfo.awardedForPlaceRangeEnd);
      return `${placeOrdinal} - ${placeLastOrdinal}`;
    } else {
      return placeOrdinal;
    }
  }

  private formatOrdinal(place: number): string {
    switch (place) {
      case 1:
        return '1st';
      case 2:
        return '2nd';
      case 3:
        return '3rd';
      default:
        return `${place}th`;
    }
  }

  protected onRoundsChanged(updatedRounds: TournamentEventRound[]) {
    const updatedRoundsConfiguration = new TournamentRoundsConfiguration();
    updatedRoundsConfiguration.rounds = updatedRounds;
    const eventWithUpdatedRounds = this.copyFirstRoundScheduleToEvent({
      ...this.tournamentEvent,
      roundsConfiguration: updatedRoundsConfiguration
    });
    this.tournamentEvent = {
      ...eventWithUpdatedRounds,
      day: this.eventDayChanged ? this.tournamentEvent.day : eventWithUpdatedRounds.day,
      startTime: this.eventStartTimeChanged ? this.tournamentEvent.startTime : eventWithUpdatedRounds.startTime
    };
  }

  protected readonly EventEntryType = EventEntryType;

  protected onFeesChanged($event: any) {

  }

  protected onEntryTypeChange($event: any) {
    if ($event.value) {
      if ($event.value === EventEntryType.TEAM) {
        if (this.tournamentEvent.teamRatingCalculationMethod == null) {
          this.tournamentEvent.teamRatingCalculationMethod = TeamRatingCalculationMethod.SUM_TOP_TWO;
        }
        if (this.tournamentEvent.minTeamPlayers == null) {
          this.tournamentEvent.minTeamPlayers = 2;
        }
        if (this.tournamentEvent.maxTeamPlayers == null) {
          this.tournamentEvent.maxTeamPlayers = 3;
        }
      }
    }
  }
}
