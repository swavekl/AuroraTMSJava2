import {Subject} from 'rxjs';
import {SerializedSaveQueue} from './serialized-save-queue';

describe('SerializedSaveQueue', () => {
  it('waits for each save to finish before sending the next position batch', () => {
    const firstRequest = new Subject<void>();
    const secondRequest = new Subject<void>();
    const save = jest.fn()
      .mockReturnValueOnce(firstRequest.asObservable())
      .mockReturnValueOnce(secondRequest.asObservable());
    const onError = jest.fn();
    const onSaved = jest.fn();
    const queue = new SerializedSaveQueue<{matchCardId: number; startTime: number}>(save, onError, onSaved);
    const firstMove = {matchCardId: 12467, startTime: 16.0};
    const finalMove = {matchCardId: 12467, startTime: 15.5};

    queue.enqueue(firstMove);
    queue.enqueue(finalMove);

    expect(save).toHaveBeenCalledTimes(1);
    expect(save).toHaveBeenNthCalledWith(1, firstMove);

    firstRequest.next();
    firstRequest.complete();

    expect(save).toHaveBeenCalledTimes(2);
    expect(save).toHaveBeenNthCalledWith(2, finalMove);

    secondRequest.next();
    secondRequest.complete();

    expect(onSaved).toHaveBeenNthCalledWith(1, firstMove);
    expect(onSaved).toHaveBeenNthCalledWith(2, finalMove);
    expect(onError).not.toHaveBeenCalled();
    queue.destroy();
  });
});
