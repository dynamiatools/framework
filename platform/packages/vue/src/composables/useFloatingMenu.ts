import { onBeforeUnmount, ref } from 'vue';

/**
 * Open state of a floating menu: while open it closes on an outside pointerdown, Escape, a scroll outside it and resize.
 *
 * @param isInside whether a pointerdown or scroll on the target must keep the menu open
 * @param onEscape called after Escape closed the menu, to give the focus back
 */
export function useFloatingMenu(isInside: (target: Node) => boolean, onEscape: () => void) {
  const isOpen = ref(false);

  function onOutside(event: Event): void {
    if (!isInside(event.target as Node)) close();
  }

  function onKey(event: KeyboardEvent): void {
    if (event.key !== 'Escape') return;
    close();
    onEscape();
  }

  function show(): void {
    isOpen.value = true;
    document.addEventListener('pointerdown', onOutside, true);
    document.addEventListener('keydown', onKey, true);
    window.addEventListener('scroll', onOutside, true);
    window.addEventListener('resize', close);
  }

  function close(): void {
    if (!isOpen.value) return;
    isOpen.value = false;
    document.removeEventListener('pointerdown', onOutside, true);
    document.removeEventListener('keydown', onKey, true);
    window.removeEventListener('scroll', onOutside, true);
    window.removeEventListener('resize', close);
  }

  onBeforeUnmount(close);

  return { isOpen, show, close };
}
