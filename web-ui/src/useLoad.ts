import { useEffect, useState } from 'react';

export type Loaded<T> = { state: 'loading' } | { state: 'failed' } | { state: 'done'; value: T };

/** Loads again whenever the key changes, and drops the answer to an older key. */
export function useLoad<T>(key: string | number, load: (signal: AbortSignal) => Promise<T>, delay = 0): Loaded<T> {
  const [result, setResult] = useState<{ key: string | number; loaded: Loaded<T> }>();

  useEffect(() => {
    const controller = new AbortController();
    const finish = (loaded: Loaded<T>) => {
      if (!controller.signal.aborted) {
        setResult({ key, loaded });
      }
    };
    const timer = setTimeout(() => {
      load(controller.signal).then(
        (value) => finish({ state: 'done', value }),
        () => finish({ state: 'failed' }),
      );
    }, delay);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
    // The key stands for everything the load depends on.
  }, [key]);

  return result?.key === key ? result.loaded : { state: 'loading' };
}
