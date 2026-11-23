import { Component, OnInit } from '@angular/core';
import {ActivatedRoute, Router} from '@angular/router';
import {AuthenticationService} from '../authentication.service';
import {CrossFieldErrorMatcher} from '../cross-field-error-matcher/cross-field-error-matcher';
import {PasswordCriteria} from '../password-criteria';
import {LinearProgressBarService} from '../../shared/linear-progress-bar/linear-progress-bar.service';

@Component({
    selector: 'app-reset-password',
    templateUrl: './reset-password.component.html',
    styleUrls: ['./reset-password.component.css'],
    standalone: false
})
export class ResetPasswordComponent implements OnInit {
  password: string;
  password2: string;
  crossFieldErrorMatcher = new CrossFieldErrorMatcher();
  resetPasswordToken: string;

  passwordCriteria: PasswordCriteria = new PasswordCriteria();

  showPassword: boolean = false;
  showPassword2: boolean = false;

  errorMessage: string = null;
  submitting: boolean = false;

  constructor(private activatedRoute: ActivatedRoute,
              private router: Router,
              private authenticationService: AuthenticationService,
              private linearProgressBarService: LinearProgressBarService) {
  }

  ngOnInit(): void {
    this.resetPasswordToken = this.activatedRoute.snapshot.params['resetPasswordToken'];
  }

  resetPassword() {
    if (this.submitting) {
      return;
    }

    this.submitting = true;
    this.errorMessage = null;
    this.linearProgressBarService.startProgress();
    this.authenticationService.resetPassword(this.resetPasswordToken, this.password)
      .subscribe(
      data => {
        // console.log ('reset password data', data);
        const succeeded: boolean = (data && data?.status === 'SUCCESS');
        if (data?.status === 'ERROR') {
          this.errorMessage = data?.errorMessage || 'We could not reset your password. Please try again.';
        } else {
          this.router.navigate(['/ui/resetpasswordresult/', succeeded]);
        }
        this.submitting = false;
        this.linearProgressBarService.endProgress();
      },
      error => {
        try {
          const msg = JSON.parse(error.error.text);
          this.errorMessage = msg.errorSummary || 'We could not reset your password. Please try again.';
        } catch (e) {
          this.errorMessage = error?.error || 'We could not reset your password. Please try again.';
        }
        this.submitting = false;
        this.linearProgressBarService.endProgress();
      }
    );
  }

  startOver() {
    const url = `/ui/resetpasswordstart`;
    this.router.navigate([url]);
  }

  clearServerErrorMessage() {
    this.errorMessage = null;
  }

  toggleShowPassword() {
    this.showPassword = !this.showPassword;
  }

  toggleShowPassword2() {
    this.showPassword2 = !this.showPassword2;
  }

}
