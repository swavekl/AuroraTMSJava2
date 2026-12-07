import {Component, EventEmitter, Input, OnChanges, OnInit, Output, SimpleChange, SimpleChanges} from '@angular/core';
import {MatDialog} from '@angular/material/dialog';
import {CdkDragDrop, moveItemInArray} from '@angular/cdk/drag-drop';
import {TournamentEntryInfo, WaitingListEventEntryInfo} from '../../model/tournament-entry-info.model';
import {TournamentEvent} from '../tournament-event.model';
import {ConfirmationPopupComponent} from '../../../shared/confirmation-popup/confirmation-popup.component';
import {TournamentEntryInfoService} from '../../service/tournament-entry-info.service';
import {EventEntryInfoService} from '../../tournament-entry/service/event-entry-info.service';
import {TournamentEventEntryInfo} from '../../tournament-entry/model/tournament-event-entry-info-model';
import {EventEntryStatus} from '../../tournament-entry/model/event-entry-status.enum';
import {EventEntryCommand} from '../../tournament-entry/model/event-entry-command.enum';
import {WaitingListOfferDialogComponent} from './waiting-list-offer-dialog.component';

@Component({
    selector: 'app-tournament-waiting-list',
    templateUrl: './tournament-waiting-list.component.html',
    styleUrls: ['./tournament-waiting-list.component.scss'],
    standalone: false
})
export class TournamentWaitingListComponent implements OnInit, OnChanges {
  @Input() tournamentEntryInfos: TournamentEntryInfo[] = [];
  @Input() tournamentEvents: TournamentEvent[] = [];
  @Input() standaloneScreen = true;
  @Input() tournamentId: number;

  @Output() refreshRequested = new EventEmitter<void>();

  eventWithPlayersList: EventWithPlayers[] = [];
  sortBy = 'name';
  returnUrl: string;
  totalWaitedSpots = 0;
  totalWaitingPlayers = 0;
  actionMessage = '';
  actionInProgress = false;

  private eventIdToEventMap: {[eventId: number]: TournamentEvent} = {};

  constructor(private dialog: MatDialog,
              private tournamentEntryInfoService: TournamentEntryInfoService,
              private eventEntryInfoService: EventEntryInfoService) {
  }

  ngOnInit(): void {
    this.returnUrl = window.location.pathname;
  }

  ngOnChanges(changes: SimpleChanges): void {
    const eventsChange: SimpleChange = changes.tournamentEvents;
    if (eventsChange) {
      this.tournamentEvents = eventsChange.currentValue || [];
      this.eventIdToEventMap = {};
      for (const event of this.tournamentEvents) {
        this.eventIdToEventMap[event.id] = event;
      }
    }
    const entriesChange: SimpleChange = changes.tournamentEntryInfos;
    if (entriesChange) {
      this.tournamentEntryInfos = entriesChange.currentValue || [];
    }
    if (this.tournamentEvents && this.tournamentEntryInfos) {
      this.prepareByEventList();
    }
  }

  getPlayerEventList(eventIds: number[]): string {
    return (eventIds || []).map(id => this.eventIdToEventMap[id]?.name).filter(name => !!name).join(', ');
  }

  onSortByName(): void {
    this.sortBy = 'name';
  }

  onSortByEvent(): void {
    this.sortBy = 'event';
  }

  getFullName(entry: TournamentEntryInfo): string {
    return `${entry.lastName || ''}, ${entry.firstName || ''}`.replace(/^, /, '').trim();
  }

  trackByEventId(_index: number, event: EventWithPlayers): number {
    return event.eventId;
  }

  trackByEventEntryId(_index: number, entry: WaitingListBadge): number {
    return entry.eventEntryId;
  }

  getTelephoneLink(phone: string): string {
    return phone ? `tel:${phone.replace(/[^+\d]/g, '')}` : '';
  }

  isUnlimited(event: EventWithPlayers): boolean {
    return event.maxEntries === 0;
  }

  getOpenSpots(event: EventWithPlayers): number {
    return Math.max(0, event.maxEntries - event.numEntries);
  }

  offerSpots(event: EventWithPlayers): void {
    if (this.actionInProgress || event.waitingEntries.length === 0 ||
        (!this.isUnlimited(event) && this.getOpenSpots(event) === 0)) {
      return;
    }

    const dialogRef = this.dialog.open(WaitingListOfferDialogComponent, {
      width: '560px',
      maxWidth: '95vw',
      data: {
        eventName: event.eventName,
        candidates: event.waitingEntries.map(entry => ({
          eventEntryId: entry.eventEntryId,
          fullName: entry.fullName,
          confirmedEventCount: entry.confirmedEventCount
        })),
        unlimited: this.isUnlimited(event),
        openSpots: this.getOpenSpots(event)
      }
    });

    dialogRef.afterClosed().subscribe((eventEntryIds: number[] | undefined) => {
      if (!eventEntryIds || eventEntryIds.length === 0) {
        return;
      }
      this.actionInProgress = true;
      this.actionMessage = `Offering spots in ${event.eventName}…`;
      this.tournamentEntryInfoService.offerWaitingListEntries(event.eventId, eventEntryIds).subscribe(
        result => {
          this.actionInProgress = false;
          const count = result.offered.length;
          const waitingEntriesById = new Map(
            event.waitingEntries.map(entry => [entry.eventEntryId, entry] as [number, WaitingListBadge])
          );
          const offeredIds = new Set(result.offered.map(entry => entry.eventEntryId));
          const newlyPendingEntries: WaitingListBadge[] = [];
          for (const offeredEntry of result.offered) {
            const waitingEntry = waitingEntriesById.get(offeredEntry.eventEntryId);
            if (waitingEntry) {
              newlyPendingEntries.push({
                ...waitingEntry,
                status: EventEntryStatus.PENDING_CONFIRMATION,
                paymentDeadline: offeredEntry.paymentDeadline ? new Date(offeredEntry.paymentDeadline) : null
              });
            }
          }
          const updatedEvent = new EventWithPlayers(
            event.eventId, event.eventName, event.ordinalNumber, event.maxEntries, result.numEntries
          );
          updatedEvent.waitingEntries = event.waitingEntries.filter(entry => !offeredIds.has(entry.eventEntryId));
          updatedEvent.pendingEntries = [...event.pendingEntries, ...newlyPendingEntries]
            .sort((a, b) => this.comparePendingDeadlines(a, b));
          this.eventWithPlayersList = this.eventWithPlayersList.map(currentEvent =>
            currentEvent.eventId === event.eventId ? updatedEvent : currentEvent
          );
          this.actionMessage = `Offered ${count} ${count === 1 ? 'spot' : 'spots'} in ${event.eventName}.`;
          this.refreshRequested.emit();
        }, error => this.handleActionError(error)
      );
    });
  }

  getOfferTooltip(entry: WaitingListBadge, formattedPhone: unknown): string {
    const phone = typeof formattedPhone === 'string' && formattedPhone ? formattedPhone : 'No phone on file';
    const expires = entry.paymentDeadline ? this.formatDateTime(entry.paymentDeadline) : 'unavailable';
    const remaining = entry.paymentDeadline ? this.remainingTime(entry.paymentDeadline) : 'remaining time unavailable';
    return `Phone: ${phone}\nExpires at: ${expires} (${remaining})`;
  }

  getQueueTooltip(entry: WaitingListBadge, formattedPhone: unknown): string {
    const phone = typeof formattedPhone === 'string' && formattedPhone ? formattedPhone : 'No phone on file';
    const entered = entry.dateEntered ? this.formatDateTime(entry.dateEntered) : 'Entry time unavailable';
    return `Phone: ${phone}\nEntered: ${entered}`;
  }

  removeWaitingPlayer(entry: WaitingListBadge, event: EventWithPlayers): void {
    const dialogRef = this.dialog.open(ConfirmationPopupComponent, {
      width: '470px',
      data: {
        title: 'Remove from waiting list',
        message: `Remove ${entry.fullName} from the waiting list for ${event.eventName} only? Their other event entries will remain unchanged.`,
        okText: 'Continue',
        cancelText: 'Cancel',
        contentAreaHeight: '100px'
      }
    });
    dialogRef.afterClosed().subscribe(result => {
      if (result === 'ok') {
        const request = new TournamentEventEntryInfo();
        request.eventFk = event.eventId;
        request.eventEntryFk = entry.eventEntryId;
        request.status = EventEntryStatus.ENTERED_WAITING_LIST;
        request.eventEntryCommand = EventEntryCommand.DROP_WAITING_LIST;
        request.directorAction = true;
        this.actionInProgress = true;
        this.eventEntryInfoService.changeEntryStatus(entry.tournamentEntryId, request).subscribe(
          () => {
            this.actionInProgress = false;
            this.actionMessage = `${entry.fullName} was removed from ${event.eventName}'s waiting list.`;
            this.refreshRequested.emit();
          }, error => this.handleActionError(error)
        );
      }
    });
  }

  declinePendingOffer(entry: WaitingListBadge, event: EventWithPlayers): void {
    const next = event.waitingEntries[0];
    const message = next
      ? `Remove ${entry.fullName} from ${event.eventName} and offer the spot to ${next.fullName}?`
      : `Remove ${entry.fullName} from ${event.eventName}? No players are waiting, so the spot will remain open.`;
    const dialogRef = this.dialog.open(ConfirmationPopupComponent, {
      width: '470px',
      data: {
        title: 'Confirm replacement',
        message,
        okText: 'Continue',
        cancelText: 'Cancel',
        contentAreaHeight: '110px'
      }
    });
    dialogRef.afterClosed().subscribe(result => {
      if (result === 'ok') {
        const request = new TournamentEventEntryInfo();
        request.eventFk = event.eventId;
        request.eventEntryFk = entry.eventEntryId;
        request.status = EventEntryStatus.PENDING_CONFIRMATION;
        request.eventEntryCommand = EventEntryCommand.DROP;
        request.directorAction = true;
        this.actionInProgress = true;
        this.eventEntryInfoService.changeEntryStatus(entry.tournamentEntryId, request).subscribe(
          () => {
            this.actionInProgress = false;
            this.actionMessage = next
              ? `The spot was offered to ${next.fullName}.`
              : `The offer was removed. The spot remains open.`;
            this.refreshRequested.emit();
          }, error => this.handleActionError(error)
        );
      }
    });
  }

  onQueueDropped(drop: CdkDragDrop<WaitingListBadge[]>, event: EventWithPlayers): void {
    if (drop.previousContainer !== drop.container || drop.previousIndex === drop.currentIndex || this.actionInProgress) {
      return;
    }
    const priorOrder = [...event.waitingEntries];
    moveItemInArray(event.waitingEntries, drop.previousIndex, drop.currentIndex);
    const moved = event.waitingEntries[drop.currentIndex];
    const previous = drop.currentIndex > 0 ? event.waitingEntries[drop.currentIndex - 1] : null;
    const next = drop.currentIndex < event.waitingEntries.length - 1 ? event.waitingEntries[drop.currentIndex + 1] : null;
    this.actionInProgress = true;
    this.actionMessage = 'Saving queue order…';
    this.tournamentEntryInfoService.reorderWaitingList(event.eventId, {
      eventEntryId: moved.eventEntryId,
      previousEntryId: previous?.eventEntryId ?? null,
      nextEntryId: next?.eventEntryId ?? null
    }).subscribe(
      () => {
        this.actionInProgress = false;
        this.actionMessage = 'Queue order saved.';
      }, error => {
        event.waitingEntries = priorOrder;
        this.handleActionError(error);
      }
    );
  }

  private prepareByEventList(): void {
    const byEvent = new Map<number, EventWithPlayers>();
    const waitingPlayers = new Set<string>();
    let waitedSpots = 0;
    const playerNameSorted = [...this.tournamentEntryInfos].sort((a, b) => this.getFullName(a).localeCompare(this.getFullName(b)));

    for (const player of playerNameSorted) {
      for (const item of player.eventEntries || []) {
        if (item.status !== EventEntryStatus.ENTERED_WAITING_LIST && item.status !== EventEntryStatus.PENDING_CONFIRMATION) {
          continue;
        }
        const tournamentEvent = this.eventIdToEventMap[item.eventId];
        if (!tournamentEvent) {
          continue;
        }
        let event = byEvent.get(item.eventId);
        if (!event) {
          event = new EventWithPlayers(item.eventId, tournamentEvent.name, tournamentEvent.ordinalNumber,
            tournamentEvent.maxEntries, tournamentEvent.numEntries);
          byEvent.set(item.eventId, event);
        }
        const badge: WaitingListBadge = {
          eventEntryId: item.eventEntryId,
          tournamentEntryId: player.entryId,
          profileId: player.profileId,
          fullName: this.getFullName(player),
          mobilePhone: player.mobilePhone,
          confirmedEventCount: player.confirmedEventCount || 0,
          status: item.status,
          dateEntered: item.dateEntered ? new Date(item.dateEntered) : null,
          paymentDeadline: item.paymentDeadline ? new Date(item.paymentDeadline) : null
        };
        if (item.status === EventEntryStatus.ENTERED_WAITING_LIST) {
          event.waitingEntries.push(badge);
          waitedSpots++;
          waitingPlayers.add(player.profileId || String(player.entryId));
        } else {
          event.pendingEntries.push(badge);
        }
      }
    }

    this.eventWithPlayersList = Array.from(byEvent.values())
      .sort((a, b) => a.ordinalNumber - b.ordinalNumber)
      .map(event => {
        event.waitingEntries.sort((a, b) => {
          const byDate = (a.dateEntered?.getTime() ?? 0) - (b.dateEntered?.getTime() ?? 0);
          return byDate !== 0 ? byDate : a.eventEntryId - b.eventEntryId;
        });
        event.pendingEntries.sort((a, b) => this.comparePendingDeadlines(a, b));
        return event;
      });
    this.totalWaitedSpots = waitedSpots;
    this.totalWaitingPlayers = waitingPlayers.size;
  }

  private formatDateTime(value: Date): string {
    return value.toLocaleString([], {month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit'});
  }

  private comparePendingDeadlines(a: WaitingListBadge, b: WaitingListBadge): number {
    const deadlineA = a.paymentDeadline?.getTime();
    const deadlineB = b.paymentDeadline?.getTime();
    if (deadlineA == null && deadlineB != null) {
      return 1;
    }
    if (deadlineA != null && deadlineB == null) {
      return -1;
    }
    if (deadlineA != null && deadlineB != null && deadlineA !== deadlineB) {
      return deadlineA - deadlineB;
    }
    return a.eventEntryId - b.eventEntryId;
  }

  private remainingTime(deadline: Date): string {
    const milliseconds = deadline.getTime() - Date.now();
    if (milliseconds <= 0) {
      return 'expired';
    }
    const minutes = Math.floor(milliseconds / 60000);
    const hours = Math.floor(minutes / 60);
    const remainingMinutes = minutes % 60;
    return `${hours}h ${remainingMinutes}m left`;
  }

  private handleActionError(error: any): void {
    this.actionInProgress = false;
    this.actionMessage = error?.error?.message || error?.message || 'The action could not be completed. The waiting list was refreshed.';
    this.refreshRequested.emit();
  }
}

export class EventWithPlayers {
  waitingEntries: WaitingListBadge[] = [];
  pendingEntries: WaitingListBadge[] = [];

  constructor(public eventId: number, public eventName: string, public ordinalNumber: number,
              public maxEntries: number, public numEntries: number) {
  }
}

export interface WaitingListBadge {
  eventEntryId: number;
  tournamentEntryId: number;
  profileId: string;
  fullName: string;
  mobilePhone: string;
  confirmedEventCount: number;
  status: string;
  dateEntered: Date;
  paymentDeadline: Date;
}
