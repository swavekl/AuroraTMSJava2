import {Component, OnDestroy} from '@angular/core';
import {ActivatedRoute} from '@angular/router';
import {first, tap} from 'rxjs/operators';
import {combineLatest, Observable, Subscription} from 'rxjs';
import {createSelector} from '@ngrx/store';

import {LinearProgressBarService} from '../../shared/linear-progress-bar/linear-progress-bar.service';
import {MembershipInfoService} from '../service/membership-info.service';
import {MembershipInfo} from '../model/membership-info.model';
import {Tournament} from '../../tournament/tournament-config/tournament.model';
import {TournamentConfigService} from '../../tournament/tournament-config/tournament-config.service';

@Component({
    selector: 'app-verify-memberships-container',
    template: `
    <app-verify-memberships
      [membershipInfos]="membershipInfos$ | async"
      [tournamentStartDate]="tournamentStartDate"
      [tournamentName]="tournamentName"
      [tournamentId]="tournamentId"
      [returnUrl]="returnUrl"
      [thisUrl]="thisUrl"
      (contactPlayers)="contactPlayers($event)"
    >
    </app-verify-memberships>
  `,
    styles: ``,
    standalone: false
})
export class VerifyMembershipsContainerComponent implements OnDestroy {

  membershipInfos$: Observable<MembershipInfo[]>
  tournamentStartDate: Date;
  tournamentName: string;
  tournamentId: number;
  returnUrl: string;
  thisUrl: string;

  private subscriptions: Subscription = new Subscription();
  private loading$: Observable<boolean>;

  constructor(private activatedRoute: ActivatedRoute,
              private membershipInfoService: MembershipInfoService,
              private tournamentConfigService: TournamentConfigService,
              private linearProgressBarService: LinearProgressBarService) {

    const strTournamentId = this.activatedRoute.snapshot.params['tournamentId'] || 0;
    this.tournamentName = this.activatedRoute.snapshot.params['tournamentName'] || 'My Tournament';
    this.tournamentId = Number(strTournamentId);
    this.thisUrl = '/ui/processing/' + this.activatedRoute.snapshot.url.join('/');
    const defaultReturnUrl = `/ui/processing/detail/submit/${this.tournamentId}/${this.tournamentName}`;
    this.returnUrl = (history?.state?.returnUrl) ? history?.state?.returnUrl : defaultReturnUrl;

    this.setupProgressIndicator();
    this.loadTournamentStartDate(this.tournamentId);
    this.loadMembershipInformation(this.tournamentId);
  }

  private setupProgressIndicator() {
    this.loading$ = combineLatest(
      this.membershipInfoService.loading$,
      this.tournamentConfigService.store.select(this.tournamentConfigService.selectors.selectLoading),
      (membershipInfosLoading: boolean, tournamentLoading: boolean) => {
        return membershipInfosLoading || tournamentLoading;
      }
    );

    const loadingSubscription = this.loading$.subscribe((loading: boolean) => {
      this.linearProgressBarService.setLoading(loading);
    });
    this.subscriptions.add(loadingSubscription);
  }

  ngOnDestroy(): void {
    this.subscriptions.unsubscribe();
  }

  private loadMembershipInformation(tournamentId: number) {
    this.membershipInfos$ = this.membershipInfoService.load(tournamentId)
      .pipe(tap({
        next: (membershipInfos:  MembershipInfo []) => {
        }
      }));
  }

  private loadTournamentStartDate(tournamentId: number) {
    const selectedTournamentSelector = createSelector(
      this.tournamentConfigService.selectors.selectEntityMap,
      (entityMap) => {
        return entityMap[tournamentId];
      });
    const localTournament$ = this.tournamentConfigService.store.select(selectedTournamentSelector);
    const subscription = localTournament$
      .subscribe((tournament: Tournament) => {
        if (!tournament) {
          this.tournamentConfigService.getByKey(tournamentId);
        } else {
          this.tournamentStartDate = tournament.startDate;
        }
      });
    this.subscriptions.add(subscription);
  }

  /**
   * Sends emails to
   * @param membershipInfos
   */
  contactPlayers(membershipInfos: MembershipInfo[]) {
    this.membershipInfoService.contactPlayers(this.tournamentId, membershipInfos)
      .pipe(first())
      .subscribe();
  }
}
