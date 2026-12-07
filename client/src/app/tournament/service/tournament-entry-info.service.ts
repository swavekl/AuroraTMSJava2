import {Injectable} from '@angular/core';
import {BehaviorSubject, Observable} from 'rxjs';
import {distinctUntilChanged, tap} from 'rxjs/operators';
import {HttpClient} from '@angular/common/http';
import {TournamentEntryInfo} from '../model/tournament-entry-info.model';
import {AuthenticationService} from '../../user/authentication.service';

@Injectable({
  providedIn: 'root'
})
export class TournamentEntryInfoService {

  private loadingSubject$: BehaviorSubject<boolean> = new BehaviorSubject<boolean>(false);
  loading$: Observable<boolean> = this.loadingSubject$.asObservable().pipe(distinctUntilChanged());

  constructor(private httpClient: HttpClient,
              private authenticationsService: AuthenticationService) {
  }

  private setLoading(loading: boolean) {
    this.loadingSubject$.next(loading);
  }

  getAll(tournamentId: number, includeDoublesPartners: boolean = false): Observable<TournamentEntryInfo []> {
    this.setLoading(true);
    const currentUser = this.authenticationsService.getCurrentUser();
    const baseUrl = (currentUser != null)
      ? `/api/tournamentplayers/${tournamentId}`
      : `/publicapi/tournamentplayers/${tournamentId}`;
    const url = includeDoublesPartners ? `${baseUrl}?includeDoublesPartners=true` : baseUrl;
    return this.httpClient.get<TournamentEntryInfo []>(url)
      .pipe(
        tap(
          () => {
            this.setLoading(false);
          },
          () => {
            this.setLoading(false);
          }
        )
      );
  }

  /**
   * Gets all tournament entry infos for one event
   * @param eventId
   */
  getAllForEvent(eventId: number): Observable<TournamentEntryInfo[]> {
    this.setLoading(true);
    const url = `/api/eventplayers/${eventId}`;
    return this.httpClient.get<TournamentEntryInfo []>(url)
      .pipe(
        tap(
          () => {
            this.setLoading(false);
          },
          () => {
            this.setLoading(false);
          }
        )
      );
  }

  /**
   * Gets all tournament entry infos for one event
   * @param eventId
   */
  getReplacementPlayersForEvent(eventId: number): Observable<TournamentEntryInfo[]> {
    this.setLoading(true);
    const url = `/api/replacemententries/${eventId}`;
    return this.httpClient.get<TournamentEntryInfo []>(url)
      .pipe(
        tap({
            next: (value: any) => {
              this.setLoading(false);
            },
            error: (error) => {
              this.setLoading(false);
            },
            complete: () => {
            }
          }
        )
      );
  }

  getWaitingListEntries(tournamentId: number): Observable<TournamentEntryInfo[]> {
    this.setLoading(true);
    const url = `/api/waitinglistentries/${tournamentId}`;
    return this.httpClient.get<TournamentEntryInfo []>(url)
      .pipe(
        tap(
          () => {
            this.setLoading(false);
          },
          () => {
            this.setLoading(false);
          }
        )
      );
  }

  reorderWaitingList(eventId: number, payload: {eventEntryId: number; previousEntryId: number | null; nextEntryId: number | null}): Observable<void> {
    this.setLoading(true);
    return this.httpClient.post<void>(`/api/tournamentevent/${eventId}/waitinglist/reorder`, payload)
      .pipe(tap({next: () => this.setLoading(false), error: () => this.setLoading(false)}));
  }

  offerWaitingListEntries(eventId: number, eventEntryIds: number[]): Observable<WaitingListOfferResult> {
    this.setLoading(true);
    return this.httpClient.post<WaitingListOfferResult>(`/api/tournamentevent/${eventId}/waitinglist/offer`, {eventEntryIds})
      .pipe(tap({next: () => this.setLoading(false), error: () => this.setLoading(false)}));
  }
}

export interface WaitingListOfferResult {
  eventId: number;
  offered: Array<{
    eventEntryId: number;
    profileId: string;
    playerName: string;
    paymentDeadline: Date;
  }>;
  numEntries: number;
  openSpots: number | null;
  unlimited: boolean;
}
