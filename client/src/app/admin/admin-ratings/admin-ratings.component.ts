import {Component, EventEmitter, Input, Output} from '@angular/core';
import {RatingsProcessorStatus} from '../model/ratings-processor-status';
import {MembershipsProcessorStatus} from '../model/memberhips-processor-status';

@Component({
    selector: 'app-admin-ratings',
    templateUrl: './admin-ratings.component.html',
    styleUrls: ['./admin-ratings.component.scss'],
    standalone: false
})
export class AdminRatingsComponent {

  @Input()
  processing: boolean;

  @Input()
  ratingsProcessorStatus: RatingsProcessorStatus;

  @Input()
  membershipsProcessorStatus: MembershipsProcessorStatus;

  @Output()
  uploaded = new EventEmitter();

  @Output()
  membershipsUploaded = new EventEmitter();

  @Output()
  updateRatings = new EventEmitter<void>();

  onRatingsUploadFinished(downloadUrl: string) {
    const ratingsFileRepoPath: string = downloadUrl.substring(downloadUrl.indexOf("path=") + "path=".length);
    this.uploaded.emit(ratingsFileRepoPath);
  }

  getRatingsStoragePath() {
    return "ratingfiles";
  }

  onMembershipsFileUploadFinished(downloadUrl: string) {
    const membershipsFileRepoPath: string = downloadUrl.substring(downloadUrl.indexOf("path=") + "path=".length);
    this.membershipsUploaded.emit(membershipsFileRepoPath);
  }

  onUpdateRatings() {
    this.updateRatings.emit();
  }

  getMembershipsStoragePath() {
    return "membershipfiles";
  }

  public formatElapsedTime (start: number, end: number) {
    if (start != null && end != null) {
      // start time and end time
      const differenceInSecs = Math.floor((end - start) / 1000);
      const minutes: number = Math.floor(differenceInSecs / 60);
      const seconds: number = differenceInSecs % 60;
      return (minutes > 0) ? `${minutes} min ${seconds} sec` : `${seconds} sec`;
    } else {
      return '';
    }
  }
}
