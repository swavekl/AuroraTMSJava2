import {Component, OnInit} from '@angular/core';
import {ActivatedRoute, Router} from '@angular/router';
import {MatDialog} from '@angular/material/dialog';
import {ConfirmationPopupComponent, ConfirmationPopupData} from '../../shared/confirmation-popup/confirmation-popup.component';
import {AccountEmailChangeCandidate, AccountEmailChangeReview, AccountEmailChangeReviewService} from './account-email-change-review.service';
import {LinearProgressBarService} from '../../shared/linear-progress-bar/linear-progress-bar.service';

/** Lets an authenticated administrator inspect, associate, approve, or reject an email-change request. */
@Component({
  selector: 'app-account-email-change-review',
  templateUrl: './account-email-change-review.component.html',
  styleUrls: ['./account-email-change-review.component.scss'],
  standalone: false
})
export class AccountEmailChangeReviewComponent implements OnInit {
  requestId = '';
  review: AccountEmailChangeReview | null = null;
  processing = false;
  errorMessage = '';

  /**
   * Creates the review page and its API, navigation, and confirmation dependencies.
   * @param route provides the opaque request ID from the URL
   * @param router navigates to the updated account profile after approval
   * @param requestService loads and updates the request through the admin API
   * @param dialog displays an explicit confirmation before rejection
   * @param linearProgressBarService controls the global orange progress indicator
   */
  constructor(private route: ActivatedRoute,
              private router: Router,
              private requestService: AccountEmailChangeReviewService,
              private dialog: MatDialog,
              private linearProgressBarService: LinearProgressBarService) {}

  /** Reads the request ID from the route and loads the review details. */
  ngOnInit(): void {
    this.requestId = this.route.snapshot.paramMap.get('requestId') || '';
    this.loadReview();
  }

  /** Loads the request and any same-name candidates from the authenticated backend. */
  loadReview(): void {
    if (!this.requestId) {
      this.errorMessage = 'The request link is missing its request ID.';
      return;
    }
    this.errorMessage = '';
    this.linearProgressBarService.startProgress();
    this.requestService.getReview(this.requestId).subscribe({
      next: review => {
        this.review = review;
        this.linearProgressBarService.endProgress();
      },
      error: error => {
        this.errorMessage = error?.error?.message || 'We could not load this request.';
        this.linearProgressBarService.endProgress();
      }
    });
  }

  /**
   * Saves the administrator's selected same-name account before enabling a decision.
   * @param candidate same-name account selected from the minimal candidate list
   */
  associateCandidate(candidate: AccountEmailChangeCandidate): void {
    if (this.processing || !this.isPending()) return;
    this.processing = true;
    this.errorMessage = '';
    this.linearProgressBarService.startProgress();
    this.requestService.associate(this.requestId, candidate.profileId).subscribe({
      next: review => {
        this.review = review;
        this.processing = false;
        this.linearProgressBarService.endProgress();
      },
      error: error => {
        this.errorMessage = error?.error?.message || 'We could not associate this account with the request.';
        this.processing = false;
        this.linearProgressBarService.endProgress();
      }
    });
  }

  /** Approves the request and opens the updated account's admin profile. */
  approve(): void {
    if (this.processing || !this.isPending() || !this.review?.profileId) return;
    this.processing = true;
    this.errorMessage = '';
    this.linearProgressBarService.startProgress();
    this.requestService.approve(this.requestId, true).subscribe({
      next: decision => {
        this.linearProgressBarService.endProgress();
        this.router.navigateByUrl(`/ui/userprofile/edit/${encodeURIComponent(decision.profileId)}`);
      },
      error: error => {
        this.errorMessage = error?.error?.message || 'We could not approve this request.';
        this.processing = false;
        this.linearProgressBarService.endProgress();
      }
    });
  }

  /** Opens an explicit confirmation before asking the backend to reject the request. */
  reject(): void {
    if (this.processing || !this.isPending() || !this.review?.profileId) return;
    const data: ConfirmationPopupData = {
      title: 'Reject email change request',
      message: 'Reject this request? The account email will not be changed.',
      showOK: true,
      showCancel: true,
      contentAreaHeight: '80px',
      cancelText: 'Cancel',
      okText: 'Reject request'
    };
    this.dialog.open(ConfirmationPopupComponent, {data}).afterClosed().subscribe(result => {
      if (result === 'ok') this.submitRejection();
    });
  }

  /** Sends the confirmed rejection to the backend. */
  private submitRejection(): void {
    this.processing = true;
    this.errorMessage = '';
    this.linearProgressBarService.startProgress();
    this.requestService.reject(this.requestId).subscribe({
      next: () => {
        this.processing = false;
        this.linearProgressBarService.endProgress();
        this.loadReview();
      },
      error: error => {
        this.errorMessage = error?.error?.message || 'We could not reject this request.';
        this.processing = false;
        this.linearProgressBarService.endProgress();
      }
    });
  }

  /** @return true when the current request is still awaiting an administrator decision */
  isPending(): boolean {
    return this.review?.status === 'PENDING';
  }
}
