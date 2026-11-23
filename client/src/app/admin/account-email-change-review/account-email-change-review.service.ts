import {Injectable} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {Observable} from 'rxjs';

/** Minimal candidate fields shown while an administrator resolves an ambiguous name match. */
export interface AccountEmailChangeCandidate {
  profileId: string;
  firstName: string;
  lastName: string;
  email: string;
  phone: string;
  city: string;
  state: string;
}

/** Request and associated account details displayed on the admin review page. */
export interface AccountEmailChangeReview {
  requestId: string;
  firstName: string;
  lastName: string;
  phone: string;
  newEmail: string;
  currentEmail: string | null;
  profileId: string | null;
  accountPhone: string | null;
  accountDateOfBirth: string | null;
  matchType: 'EXACT' | 'MULTIPLE' | 'NONE';
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'SUPERSEDED' | 'EXPIRED';
  createdAt: string;
  notificationSent: boolean;
  candidates: AccountEmailChangeCandidate[];
}

/** Result returned after an administrator approves an email change. */
export interface AccountEmailChangeDecision {
  status: string;
  profileId: string;
  oldEmail: string;
  newEmail: string;
}

/** Calls the authenticated administrator API for email-change request review and decisions. */
@Injectable({providedIn: 'root'})
export class AccountEmailChangeReviewService {
  private readonly baseUrl = '/api/admin/account-email-change-requests';

  /**
   * Creates the service with Angular's HTTP client.
   * @param http HTTP client used to call admin review endpoints
   */
  constructor(private http: HttpClient) {}

  /**
   * Loads a request and its associated account or same-name candidates.
   * @param requestId opaque request ID from the review URL
   * @returns observable with the request review details
   */
  getReview(requestId: string): Observable<AccountEmailChangeReview> {
    return this.http.get<AccountEmailChangeReview>(`${this.baseUrl}/${encodeURIComponent(requestId)}`);
  }

  /**
   * Associates a selected same-name candidate with the request.
   * @param requestId opaque ID of the request being reviewed
   * @param profileId selected candidate's profile ID
   * @returns refreshed review details after association
   */
  associate(requestId: string, profileId: string): Observable<AccountEmailChangeReview> {
    return this.http.post<AccountEmailChangeReview>(
      `${this.baseUrl}/${encodeURIComponent(requestId)}/associate`, {profileId});
  }

  /**
   * Approves the request after the administrator confirms phone verification.
   * @param requestId opaque ID of the request being approved
   * @param phoneVerified whether the administrator verified the requester by phone
   * @returns decision containing the account profile ID for profile-page navigation
   */
  approve(requestId: string, phoneVerified: boolean): Observable<AccountEmailChangeDecision> {
    return this.http.post<AccountEmailChangeDecision>(
      `${this.baseUrl}/${encodeURIComponent(requestId)}/approve`, {phoneVerified});
  }

  /**
   * Rejects the request while retaining its audit record.
   * @param requestId opaque ID of the request being rejected
   * @returns observable that completes when the rejection is recorded
   */
  reject(requestId: string): Observable<void> {
    return this.http.post<void>(`${this.baseUrl}/${encodeURIComponent(requestId)}/reject`, {});
  }
}
