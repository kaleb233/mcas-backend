import { useCallback, useState } from 'react';

/**
 * Keeps the edited item rendered while a modal plays its closing animation,
 * so the dialog does not flash empty when it closes.
 */
export function useModalItem<T>() {
  const [item, setItem] = useState<T | null>(null);
  const [opened, setOpened] = useState(false);
  const open = useCallback((next: T) => {
    setItem(next);
    setOpened(true);
  }, []);
  const close = useCallback(() => setOpened(false), []);
  const onExitTransitionEnd = useCallback(() => setItem(null), []);
  return { item, opened, open, close, onExitTransitionEnd };
}
