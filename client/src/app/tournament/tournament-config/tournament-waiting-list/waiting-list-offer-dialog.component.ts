import {Component, Inject} from '@angular/core';
import {MAT_DIALOG_DATA, MatDialogRef} from '@angular/material/dialog';

export interface WaitingListOfferCandidate {
  eventEntryId: number;
  fullName: string;
  confirmedEventCount: number;
}

export interface WaitingListOfferDialogData {
  eventName: string;
  candidates: WaitingListOfferCandidate[];
  unlimited: boolean;
  openSpots: number;
}

@Component({
  selector: 'app-waiting-list-offer-dialog',
  templateUrl: './waiting-list-offer-dialog.component.html',
  styleUrls: ['./waiting-list-offer-dialog.component.scss'],
  standalone: false
})
export class WaitingListOfferDialogComponent {
  private selectedIds = new Set<number>();

  constructor(public dialogRef: MatDialogRef<WaitingListOfferDialogComponent, number[]>,
              @Inject(MAT_DIALOG_DATA) public data: WaitingListOfferDialogData) {
  }

  get selectedCount(): number {
    return this.selectedIds.size;
  }

  isSelected(candidate: WaitingListOfferCandidate): boolean {
    return this.selectedIds.has(candidate.eventEntryId);
  }

  isDisabled(candidate: WaitingListOfferCandidate): boolean {
    return !this.isSelected(candidate) && !this.data.unlimited && this.selectedCount >= this.data.openSpots;
  }

  selectionChanged(candidate: WaitingListOfferCandidate, checked: boolean): void {
    if (checked) {
      this.selectedIds.add(candidate.eventEntryId);
    } else {
      this.selectedIds.delete(candidate.eventEntryId);
    }
  }

  submit(): void {
    const selectedIdsInQueueOrder = this.data.candidates
      .filter(candidate => this.selectedIds.has(candidate.eventEntryId))
      .map(candidate => candidate.eventEntryId);
    this.dialogRef.close(selectedIdsInQueueOrder);
  }
}
