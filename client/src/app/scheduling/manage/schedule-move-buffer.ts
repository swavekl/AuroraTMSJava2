import {MatchCard} from '../../matches/model/match-card.model';

/** Stores the latest Gridster position for each card until its drag is complete. */
export class ScheduleMoveBuffer {
  private readonly latestByCardId = new Map<number, MatchCard>();

  clear(): void {
    this.latestByCardId.clear();
  }

  record(matchCard: MatchCard): void {
    this.latestByCardId.set(matchCard.id, matchCard);
  }

  takeLatest(): MatchCard[] {
    const latestMatchCards = Array.from(this.latestByCardId.values());
    this.clear();
    return latestMatchCards;
  }

  flushAfterGridsterSettles(emit: (matchCards: MatchCard[]) => void): void {
    // Gridster calls draggable.stop before its final makeDrag pass emits pushed-item changes.
    setTimeout(() => {
      const latestMatchCards = this.takeLatest();
      if (latestMatchCards.length > 0) {
        emit(latestMatchCards);
      }
    }, 0);
  }
}
