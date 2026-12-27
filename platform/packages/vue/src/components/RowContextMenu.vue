<!-- RowContextMenu.vue: the right-click menu of a record, opened at a point of the viewport -->
<template>
  <!-- Mounted on first open and kept (v-show) so the actions inside can finish a confirm/flow after the menu closes -->
  <Teleport to="body">
    <div
      v-if="mounted"
      v-show="isOpen"
      ref="menu"
      class="dynamia-row-menu dynamia-context-menu"
      role="menu"
      :style="{ position: 'fixed', ...position }"
      @click="onClick"
      @keydown="onArrow"
    >
      <slot />
    </div>
  </Teleport>
</template>

<script setup lang="ts">
import { nextTick, ref } from 'vue';
import { useFloatingMenu } from '../composables/useFloatingMenu.js';

const MARGIN = 8;
const menu = ref<HTMLElement | null>(null);
const mounted = ref(false);
const position = ref<Record<string, string>>({});
let previousFocus: HTMLElement | null = null;

const { isOpen, show, close } = useFloatingMenu(
  target => !!menu.value?.contains(target),
  () => previousFocus?.focus(),
);

const buttons = () => Array.from(menu.value?.querySelectorAll<HTMLButtonElement>('button:not(:disabled)') ?? []);

async function open(x: number, y: number): Promise<void> {
  if (!isOpen.value) previousFocus = document.activeElement as HTMLElement | null;
  mounted.value = true;
  // measured at the corner, where the viewport does not squeeze it
  position.value = { left: '0px', top: '0px' };
  show();
  await nextTick();
  const width = menu.value?.offsetWidth ?? 0;
  const height = menu.value?.offsetHeight ?? 0;
  // Opens to the other side of the point when there is no room, and never leaves the viewport
  const place = (at: number, size: number, room: number) =>
    Math.max(MARGIN, at + size + MARGIN > room ? Math.min(at - size, room - size - MARGIN) : at);
  position.value = { left: `${place(x, width, window.innerWidth)}px`, top: `${place(y, height, window.innerHeight)}px` };
  buttons()[0]?.focus({ preventScroll: true });
}

function onClick(event: MouseEvent): void {
  if ((event.target as Element).closest('button')) close();
}

function onArrow(event: KeyboardEvent): void {
  const items = buttons();
  const current = items.indexOf(document.activeElement as HTMLButtonElement);
  const next: Record<string, number> = {
    ArrowDown: (current + 1) % items.length,
    ArrowUp: (current <= 0 ? items.length : current) - 1,
    Home: 0,
    End: items.length - 1,
  };
  const index = next[event.key];
  if (index === undefined) return;
  event.preventDefault();
  items[index]?.focus();
}

defineExpose({ open, close });
</script>
