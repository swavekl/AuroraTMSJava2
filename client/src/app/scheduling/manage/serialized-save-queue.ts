import {EMPTY, Observable, Subject} from 'rxjs';
import {catchError, concatMap, tap} from 'rxjs/operators';

/** Runs save requests in enqueue order and continues after an individual request fails. */
export class SerializedSaveQueue<T> {
  private readonly queuedSaves = new Subject<T>();

  constructor(save: (value: T) => Observable<unknown>,
              onError: (error: unknown, value: T) => void,
              onSaved?: (value: T) => void) {
    this.queuedSaves.pipe(
      concatMap(value => save(value).pipe(
        tap(() => onSaved?.(value)),
        catchError(error => {
          onError(error, value);
          return EMPTY;
        })
      ))
    ).subscribe();
  }

  enqueue(value: T): void {
    this.queuedSaves.next(value);
  }

  destroy(): void {
    // Complete input and let concatMap drain any saves already queued.
    this.queuedSaves.complete();
  }
}
