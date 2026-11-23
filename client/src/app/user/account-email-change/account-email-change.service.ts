import {Injectable} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {Observable} from 'rxjs';

/** Values sent to the backend when a user asks to replace the account email. */
export interface AccountEmailChangeSubmission {
  /** User's first name for account matching. */
  firstName: string;
  /** User's last name for account matching. */
  lastName: string;
  /** Phone number an administrator can use to verify the requester. */
  phone: string;
  /** Replacement email the user wants on the account. */
  newEmail: string;
}

/** Generic result returned after accepting or temporarily limiting a submission. */
export interface AccountEmailChangeSubmissionResponse {
  /** Public status code, such as SUCCESS or RETRY_LATER. */
  status: string;
  /** Administrator phone number for users who need help. */
  adminPhone: string;
  /** Conservative time when another submission may be attempted, when rate limited. */
  retryAt: string | null;
}

/** Sends public account email change requests to the backend API. */
@Injectable({providedIn: 'root'})
export class AccountEmailChangeService {
  private readonly baseUrl = '/api/users/account-change-request';

  /**
   * Creates the service with Angular's HTTP client.
   * @param http Angular HTTP client used to call the backend
   */
  constructor(private http: HttpClient) {}

  /**
   * Sends a user's email change request and returns the confirmation details.
   * @param submission validated name, phone, and replacement email from the form
   * @returns observable response containing status, support phone, and optional retry time
   */
  submit(submission: AccountEmailChangeSubmission): Observable<AccountEmailChangeSubmissionResponse> {
    return this.http.post<AccountEmailChangeSubmissionResponse>(this.baseUrl, submission);
  }
}
