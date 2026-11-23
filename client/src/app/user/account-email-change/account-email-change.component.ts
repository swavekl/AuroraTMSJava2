import {Component} from '@angular/core';
import {NgForm} from '@angular/forms';
import {AccountEmailChangeService} from './account-email-change.service';
import {LinearProgressBarService} from '../../shared/linear-progress-bar/linear-progress-bar.service';

/** Collects a user's replacement email and contact details, then shows submission confirmation. */
@Component({
  selector: 'app-account-email-change',
  templateUrl: './account-email-change.component.html',
  styleUrls: ['./account-email-change.component.scss'],
  standalone: false
})
export class AccountEmailChangeComponent {
  firstName = '';
  lastName = '';
  phone = '';
  newEmail = '';
  submitting = false;
  submitted = false;
  rateLimited = false;
  adminPhone = '';
  retryAtMessage = '';
  errorMessage = '';

  /**
   * Creates the page component with the HTTP and global progress services.
   * @param accountEmailChangeService client for the account email change endpoint
   * @param linearProgressBarService controls the global orange progress indicator
   */
  constructor(private accountEmailChangeService: AccountEmailChangeService,
              private linearProgressBarService: LinearProgressBarService) {}

  /**
   * Validates and submits the form, then displays the confirmation or an error message.
   * @param form Angular form state used to prevent invalid or duplicate in-progress submissions
   */
  submit(form: NgForm): void {
    if (form.invalid || this.submitting) return;
    this.submitting = true;
    this.errorMessage = '';
    this.linearProgressBarService.startProgress();
    this.accountEmailChangeService.submit({
      firstName: this.firstName.trim(),
      lastName: this.lastName.trim(),
      phone: this.phone.trim(),
      newEmail: this.newEmail.trim()
    }).subscribe({
      next: result => {
        this.adminPhone = result.adminPhone;
        this.submitted = true;
        this.submitting = false;
        this.linearProgressBarService.endProgress();
      },
      error: error => {
        this.submitting = false;
        const response = error?.error;
        if (error?.status === 429 && response?.status === 'RETRY_LATER' && response?.retryAt) {
          this.adminPhone = response.adminPhone || this.adminPhone;
          this.retryAtMessage = new Intl.DateTimeFormat('en-US', {
            timeZone: 'America/Chicago',
            month: 'short',
            day: 'numeric',
            year: 'numeric',
            hour: 'numeric',
            minute: '2-digit'
          }).format(new Date(response.retryAt));
          this.rateLimited = true;
          this.submitted = true;
        } else {
          this.errorMessage = response?.message || 'We could not submit your request right now. Please try again.';
        }
        this.linearProgressBarService.endProgress();
      }
    });
  }
}
