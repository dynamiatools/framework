import { defineComponent, h, type PropType } from 'vue';
import type { ActionMetadata } from '@dynamia-tools/sdk';
import { resolveIconClass, type View, type ActionTriggerPayload } from '@dynamia-tools/ui-core';
import type { VueCrudView } from '../views/VueCrudView.js';

/**
 * Advanced search of the CRUD: renderer `filters` of `FiltersAction`, a toggle button. The panel itself is drawn by the
 * CRUD at the left of the table (`FiltersPanel`). As in ZK, closing it with this button clears the filters.
 */
export const VueFiltersActionRenderer = defineComponent({
  name: 'VueFiltersActionRenderer',
  props: {
    action: { type: Object as PropType<ActionMetadata>, required: true },
    view: { type: Object as PropType<View | undefined>, default: undefined },
    disabled: { type: Boolean, default: false },
    executing: { type: Boolean, default: false },
  },
  emits: {
    trigger: (_payload?: ActionTriggerPayload) => true,
  },
  setup(props, { emit }) {
    const crud = () => props.view as Partial<VueCrudView> | undefined;

    const toggle = () => {
      const open = crud()?.filtersOpen;
      if (!open) return;
      open.value = !open.value;
      const dataSet = crud()?.tableView ?? crud()?.treeView;
      const filtered = Object.keys(dataSet?.getFilters() ?? {}).length > 0;
      if (!open.value && filtered) emit('trigger', { request: { data: {} } });
    };

    return () => h('div', { class: 'dynamia-action-filters' }, [
      h('button', {
        type: 'button',
        class: 'dynamia-action-btn',
        title: props.action.name,
        'aria-expanded': String(crud()?.filtersOpen?.value ?? false),
        disabled: props.disabled || props.executing,
        onClick: toggle,
      }, [
        props.action.icon
          ? h('i', { class: ['dynamia-action-icon', resolveIconClass(props.action.icon)], 'aria-hidden': 'true' })
          : null,
        h('span', { class: 'dynamia-action-label' }, props.action.name),
      ]),
    ]);
  },
});
