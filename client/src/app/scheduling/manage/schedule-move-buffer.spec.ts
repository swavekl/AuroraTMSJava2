import {MatchCard} from '../../matches/model/match-card.model';
import {ScheduleMoveBuffer} from './schedule-move-buffer';

describe('ScheduleMoveBuffer', () => {
  afterEach(() => jest.useRealTimers());

  it('waits for Gridster final push updates and emits each card final position once', () => {
    jest.useFakeTimers();
    const buffer = new ScheduleMoveBuffer();
    const firstCard = (assignedTables: string, startTime: number) => ({
      id: 12467,
      assignedTables,
      startTime
    } as unknown as MatchCard);
    const pushedCard = (assignedTables: string, startTime: number) => ({
      id: 12541,
      assignedTables,
      startTime
    } as unknown as MatchCard);

    const emit = jest.fn();
    buffer.record(firstCard('2', 8.0)); // temporary position while crossing another card
    buffer.record(pushedCard('10', 17.0)); // temporary pushed position
    buffer.flushAfterGridsterSettles(emit);

    expect(emit).not.toHaveBeenCalled();

    // Gridster's final makeDrag pass emits these after invoking its stop callback.
    buffer.record(firstCard('11', 15.5));
    buffer.record(pushedCard('12', 16.0));
    jest.runAllTimers();

    expect(emit).toHaveBeenCalledTimes(1);
    expect(emit).toHaveBeenCalledWith([
      expect.objectContaining({id: 12467, assignedTables: '11', startTime: 15.5}),
      expect.objectContaining({id: 12541, assignedTables: '12', startTime: 16.0})
    ]);
    expect(buffer.takeLatest()).toEqual([]);
  });
});
