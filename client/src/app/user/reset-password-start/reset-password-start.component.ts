import {Component, OnDestroy, OnInit} from '@angular/core';
import {AuthenticationService} from '../authentication.service';
import {Subscription} from 'rxjs';
import {Router} from '@angular/router';
import {LinearProgressBarService} from '../../shared/linear-progress-bar/linear-progress-bar.service';

@Component({
    selector: 'app-reset-password-start',
    template: `
      <app-centered-panel>
        <h2 class="mat-headline-5" style="text-align: center">Reset Password</h2>
        <div fxLayout="column" fxLayoutAlign="start center" style="text-align: left;">
          <mat-card>
            <mat-card-content>
              <div fxLayout="column" class="mat-body-1" >
                <div [hidden]="done">
                  <div style="padding-bottom: 10px;">Enter email address for sending reset password instructions</div>
                  <form name="form" #f="ngForm">
                    <mat-form-field fxFlex="100%">
                      <input type="email" matInput name="email" [(ngModel)]="email" email required>
                      <mat-error *ngIf="f.form.controls['email']?.errors?.required">Field is required</mat-error>
                      <mat-error *ngIf="f.form.controls['email']?.errors?.email">Email is invalid</mat-error>
                    </mat-form-field>
                  </form>
                </div>
                <div [hidden]="!done" [innerHtml]="message"></div>
              </div>
            </mat-card-content>
            <mat-card-actions>
              <ng-container *ngIf="notRegistered; else regularActions">
                <div fxLayout="row" fxLayoutAlign="space-between start" style="width: 100%">
                  <button mat-raised-button color="" [disabled]="!f.form.valid" (click)="goToCreateAccount()">Create Account</button>
                  <button mat-raised-button color="primary" [disabled]="!f.form.valid" (click)="tryAgain()">Try Again</button>
                </div>
              </ng-container>
              <ng-template #regularActions>
                <div fxLayout="row" fxLayoutAlign="end start" style="width: 100%">
                  <div [hidden]="done">
                    <button mat-raised-button color="primary" [disabled]="!f.form.valid || submitting" (click)="forgotPassword()">Submit</button>
                  </div>
                  <button *ngIf="requestFailed" mat-raised-button color="primary" [disabled]="!f.form.valid" (click)="tryAgain(true)">Try Again</button>
                </div>
              </ng-template>
            </mat-card-actions>
          </mat-card>
        </div>
      </app-centered-panel>
  `,
    styles: [],
    standalone: false
})
export class ResetPasswordStartComponent implements OnInit, OnDestroy {

  // form fields
  public email: string;
  public message: string;
  public done: boolean;
  public notRegistered: boolean;
  public requestFailed: boolean;
  public submitting: boolean;

  private subscription: Subscription;

  constructor(private authenticationService: AuthenticationService,
              private router: Router,
              private linearProgressBarService: LinearProgressBarService) {
  }

  ngOnInit(): void {
    this.message = '';
    this.email = '';
    this.done = false;
    this.notRegistered = false;
    this.requestFailed = false;
    this.submitting = false;
  }

  forgotPassword() {
    if (this.submitting) {
      return;
    }

    this.submitting = true;
    this.notRegistered = false;
    this.requestFailed = false;
    this.done = false;
    this.linearProgressBarService.startProgress();
    this.subscription = this.authenticationService.forgotPassword(this.email)
      .subscribe(
        data => {
          const safeEmail = this.escapeHtml(this.email);
          const success: boolean = (data?.status === 'SUCCESS');
          if (success) {
            this.message = `<p>Reset password instructions were sent to</p><p>${safeEmail}.</p><p>Please follow instructions in the email.</p>`;
          } else {
            this.notRegistered = data?.errorCode === 'USER_NOT_FOUND';
            if (this.notRegistered) {
              this.message = `<p>We didn't find a user registered using email address:</p><p>${safeEmail}.</p><p>Are you sure you registered on this website before? If not, please create an account.</p><p>If you misspelled the email please try again.</p>`;
            } else {
              this.requestFailed = true;
              this.message = '<p>We could not start the password reset right now. Please try again.</p>';
            }
          }
          this.done = true;
          this.submitting = false;
          this.linearProgressBarService.endProgress();
        },
        () => {
          this.requestFailed = true;
          this.done = true;
          this.message = '<p>We could not start the password reset right now. Please try again.</p>';
          this.submitting = false;
          this.linearProgressBarService.endProgress();
        }
      );
  }

  goToCreateAccount(): void {
    this.router.navigateByUrl('/ui/login/register');
  }

  tryAgain(preserveEmail: boolean = false) {
    this.message = '';
    if (!preserveEmail) {
      this.email = '';
    }
    this.done = false;
    this.notRegistered = false;
    this.requestFailed = false;
    this.submitting = false;
  }

  private escapeHtml(value: string): string {
    const replacements: Record<string, string> = {
      '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
    };
    return value.replace(/[&<>"']/g, character => replacements[character]);
  }

  ngOnDestroy(): void {
    if (this.subscription) {
      this.subscription.unsubscribe();
      this.subscription = null;
    }
    if (this.submitting) {
      this.submitting = false;
      this.linearProgressBarService.endProgress();
    }
  }
}
