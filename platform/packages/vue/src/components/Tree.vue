<!-- Tree.vue: Headless tree component driven by VueTreeView (flat-node model).
  Builds the visual hierarchy from TreeNode.parentId links.
  When the `tree` view descriptor has visible fields it is a treegrid: one column per field, read from `node.data`, and the
  first one carries the indentation and the toggle. Without them each node shows its label.
  The indent of a level is the CSS variable `--dynamia-tree-indent`.
  Slot "node"    — custom node label rendering     props: { node, depth }
  Slot "actions" — per-node action buttons          props: { node }
  Slot "loading" — loading state override
  Slot "empty"   — empty state override
-->
<template>
  <div class="dynamia-tree">
    <div v-if="view.isLoading.value" class="dynamia-tree-loading">
      <slot name="loading"><span>{{ labels.loading }}</span></slot>
    </div>

    <template v-else>
      <table v-if="hasItems() && columns.length > 0" ref="list" class="dynamia-tree-list dynamia-tree-grid" role="treegrid">
        <thead>
          <tr role="row">
            <th
              v-for="col in columns"
              :key="col.name"
              class="dynamia-table-header"
              role="columnheader"
              v-bind="columnAttrs(col, 'header')"
            >
              {{ col.resolvedLabel }}
            </th>
            <th v-if="$slots['actions']" class="dynamia-table-actions-header" role="columnheader">
              <span class="dynamia-sr-only">{{ labels.actions }}</span>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="(item, index) in flattenedTree"
            :key="item.node.id"
            class="dynamia-tree-item"
            :class="itemClass(item)"
            :style="{ '--tree-depth': item.depth }"
            role="row"
            :tabindex="item.node.id === tabId ? 0 : -1"
            :data-node-id="item.node.id"
            :aria-level="item.depth + 1"
            :aria-expanded="item.hasChildren ? isExpanded(item.node) : undefined"
            :aria-selected="isSelected(item.node)"
            @keydown.self="handleKey($event, index)"
            @focus="focusedId = item.node.id"
            @click="handleNodeClick(item.node, item.hasChildren)"
            @dblclick="open(item.node)"
            @contextmenu="context(item.node, $event)"
          >
            <td
              v-for="(col, column) in columns"
              :key="col.name"
              class="dynamia-table-cell"
              role="gridcell"
              v-bind="columnAttrs(col, 'cell')"
            >
              <div v-if="column === 0" class="dynamia-tree-item-row" :style="rowStyle">
                <span
                  v-for="n in item.depth"
                  :key="n"
                  class="dynamia-tree-indent"
                  :style="indentStyle"
                  aria-hidden="true"
                />
                <button
                  v-if="item.hasChildren"
                  type="button"
                  tabindex="-1"
                  class="dynamia-tree-toggle"
                  :style="toggleStyle"
                  :aria-label="isExpanded(item.node) ? labels.collapse : labels.expand"
                  @click.stop="toggle(item.node)"
                >
                  {{ isExpanded(item.node) ? '▾' : '▸' }}
                </button>
                <span v-else class="dynamia-tree-toggle-spacer" :style="toggleStyle" aria-hidden="true" />
                <span v-if="item.node.icon" class="dynamia-tree-icon" aria-hidden="true">{{ item.node.icon }}</span>
                <slot name="node" :node="item.node" :depth="item.depth">
                  <span class="dynamia-tree-label">
                    <ListCell v-if="!isRoot(item.node) && hasValue(item.node, col)" :row="item.node.data" :field="col" />
                    <template v-else>{{ item.node.label }}</template>
                  </span>
                </slot>
              </div>
              <ListCell v-else-if="!isRoot(item.node)" :row="item.node.data" :field="col" />
            </td>
            <td v-if="$slots['actions']" class="dynamia-table-actions-cell" role="gridcell" style="white-space: nowrap">
              <span class="dynamia-tree-actions">
                <slot v-if="!isRoot(item.node)" name="actions" :node="item.node" />
              </span>
            </td>
          </tr>
          <!-- The root row stays; say that there is nothing under it, as a search with no matches -->
          <tr v-if="rootIsEmpty()" class="dynamia-tree-empty-row">
            <td :colspan="columns.length + ($slots['actions'] ? 1 : 0) + 1" class="dynamia-table-empty">
              <slot name="empty"><span>{{ labels.empty }}</span></slot>
            </td>
          </tr>
        </tbody>
      </table>

      <ul v-else-if="hasItems()" ref="list" class="dynamia-tree-list" role="tree">
        <li
          v-for="(item, index) in flattenedTree"
          :key="item.node.id"
          class="dynamia-tree-item"
          :class="itemClass(item)"
          :style="{ '--tree-depth': item.depth }"
          role="treeitem"
          :tabindex="item.node.id === tabId ? 0 : -1"
          :data-node-id="item.node.id"
          :aria-level="item.depth + 1"
          @keydown.self="handleKey($event, index)"
          @focus="focusedId = item.node.id"
          @contextmenu="context(item.node, $event)"
          :aria-expanded="item.hasChildren ? isExpanded(item.node) : undefined"
          :aria-selected="isSelected(item.node)"
        >
          <div
            class="dynamia-tree-item-row"
            :style="rowStyle"
            @click="handleNodeClick(item.node, item.hasChildren)"
            @dblclick="open(item.node)"
          >
            <!-- Indentation spacer -->
            <span
              v-for="n in item.depth"
              :key="n"
              class="dynamia-tree-indent"
              :style="indentStyle"
              aria-hidden="true"
            />

            <!-- Expand / collapse toggle -->
            <button
              v-if="item.hasChildren"
              type="button"
              tabindex="-1"
              class="dynamia-tree-toggle"
              :style="toggleStyle"
              :aria-label="isExpanded(item.node) ? labels.collapse : labels.expand"
              @click.stop="toggle(item.node)"
            >
              {{ isExpanded(item.node) ? '▾' : '▸' }}
            </button>
            <span v-else class="dynamia-tree-toggle-spacer" :style="toggleStyle" aria-hidden="true" />

            <!-- Node icon -->
            <span v-if="item.node.icon" class="dynamia-tree-icon" aria-hidden="true">
              {{ item.node.icon }}
            </span>

            <!-- Node label (customisable via slot) -->
            <slot name="node" :node="item.node" :depth="item.depth">
              <span class="dynamia-tree-label">{{ item.node.label }}</span>
            </slot>

            <!-- Per-node actions -->
            <span v-if="$slots['actions']" class="dynamia-tree-actions">
              <slot v-if="!isRoot(item.node)" name="actions" :node="item.node" />
            </span>
          </div>
        </li>
        <li v-if="rootIsEmpty()" class="dynamia-tree-empty" role="none">
          <slot name="empty"><span>{{ labels.empty }}</span></slot>
        </li>
      </ul>

      <div v-else class="dynamia-tree-empty">
        <slot name="empty"><span>{{ labels.empty }}</span></slot>
      </div>
    </template>

    <div v-if="view.errorMessage.value" class="dynamia-tree-error">
      {{ view.errorMessage.value }}
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, ref } from 'vue';
import type { CSSProperties } from 'vue';
import { getPath } from '@dynamia-tools/ui-core';
import type { ResolvedField, TreeNode } from '@dynamia-tools/ui-core';
import type { VueTreeView } from '../views/VueTreeView.js';
import { ListCell } from './ListCell.js';
import { treeColumns } from './treeColumns.js';
import { columnAttrs } from './columnAttrs.js';
import { useCrudOptions } from '../composables/useCrudOptions.js';

interface FlatItem {
  node: TreeNode;
  depth: number;
  hasChildren: boolean;
}

const props = defineProps<{
  /** The VueTreeView instance to render */
  view: VueTreeView;
  /** Whether in read-only mode (hides action slots) */
  readOnly?: boolean;
  /**
   * Label of a root row holding every node, as the ZK tree. It starts expanded, has no actions, and selecting it leaves
   * no record selected.
   */
  rootLabel?: string | undefined;
}>();

const emit = defineEmits<{
  select: [node: TreeNode];
  /** Enter on a node */
  open: [node: TreeNode];
  /** Context menu asked on a node other than the root row; the browser menu stays unless the listener prevents it */
  context: [node: TreeNode, event: MouseEvent];
}>();

const { labels } = useCrudOptions();

// ── Columns ───────────────────────────────────────────────────────────────────

const columns = computed((): ResolvedField[] => treeColumns(props.view));

/** A node with no value for the first column (no data from the server) shows its label */
function hasValue(node: TreeNode, field: ResolvedField): boolean {
  const value = node.data ? getPath(node.data, field.name) : undefined;
  return value != null && value !== '';
}

// Inline, so the levels and the actions read right without any host style
const rowStyle: CSSProperties = { display: 'flex', alignItems: 'center' };
const indentStyle: CSSProperties = { flex: 'none', width: 'var(--dynamia-tree-indent, 1.5rem)' };
const toggleStyle: CSSProperties = { flex: 'none', width: 'var(--dynamia-tree-toggle-width, 1.5rem)' };

function itemClass(item: FlatItem): Record<string, boolean> {
  return {
    'dynamia-tree-item--root': isRoot(item.node),
    'dynamia-tree-item--selected': isSelected(item.node),
    'dynamia-tree-item--has-children': item.hasChildren,
    'dynamia-tree-item--expanded': item.hasChildren && isExpanded(item.node),
  };
}

// ── Root row ──────────────────────────────────────────────────────────────────

const ROOT_ID = '__dynamia-root__';
const rootExpanded = ref(true);
const rootSelected = ref(false);
const isRoot = (node: TreeNode) => node.id === ROOT_ID;
// a function, not a computed: isEmpty() reads plain state
const hasItems = () => props.rootLabel !== undefined || !props.view.isEmpty();
const isExpanded = (node: TreeNode) => isRoot(node) ? rootExpanded.value : props.view.expandedIds.value.has(node.id);
const isSelected = (node: TreeNode) => isRoot(node)
  ? rootSelected.value && !props.view.selectedNode.value
  : props.view.selectedNode.value?.id === node.id;

function expand(node: TreeNode): void {
  if (isRoot(node)) rootExpanded.value = true;
  else props.view.expand(node);
}

function collapse(node: TreeNode): void {
  if (isRoot(node)) rootExpanded.value = false;
  else props.view.collapse(node);
}

function toggle(node: TreeNode): void {
  if (isRoot(node)) rootExpanded.value = !rootExpanded.value;
  else props.view.toggle(node);
}

// ── Build the flat display list from the flat node array ──────────────────────

/** Map of parentId → children, built from parentId links AND embedded children arrays */
const childrenMap = computed((): Map<string, TreeNode[]> => {
  const map = new Map<string, TreeNode[]>();
  const nodeIds = new Set(props.view.nodes.value.map(n => n.id));

  for (const node of props.view.nodes.value) {
    // parentId-based links
    if (node.parentId && nodeIds.has(node.parentId)) {
      if (!map.has(node.parentId)) map.set(node.parentId, []);
      map.get(node.parentId)!.push(node);
    }
    // embedded children (deduplication: only add if not already in the flat list)
    if (node.children) {
      if (!map.has(node.id)) map.set(node.id, []);
      for (const child of node.children) {
        if (!nodeIds.has(child.id)) {
          map.get(node.id)!.push(child);
        }
      }
    }
  }
  return map;
});

/** Root nodes: nodes without a parentId or whose parentId is not in the list */
const rootNodes = computed((): TreeNode[] => {
  const nodeIds = new Set(props.view.nodes.value.map(n => n.id));
  return props.view.nodes.value.filter(n => !n.parentId || !nodeIds.has(n.parentId));
});

/** Ordered flat list with depth info — respects expand/collapse state */
const flattenedTree = computed((): FlatItem[] => {
  const result: FlatItem[] = [];
  if (props.rootLabel === undefined) {
    appendNodes(rootNodes.value, 0, result);
    return result;
  }
  const root: TreeNode = { id: ROOT_ID, label: props.rootLabel };
  result.push({ node: root, depth: 0, hasChildren: rootNodes.value.length > 0 });
  if (rootExpanded.value) appendNodes(rootNodes.value, 1, result);
  return result;
});

function appendNodes(nodes: TreeNode[], depth: number, result: FlatItem[]): void {
  for (const node of nodes) {
    const children = childrenMap.value.get(node.id) ?? [];
    // a branch not read yet may have children
    const hasChildren = children.length > 0 || (props.view.lazy && !props.view.loadedIds.value.has(node.id));
    result.push({ node, depth, hasChildren });
    if (hasChildren && props.view.expandedIds.value.has(node.id)) {
      appendNodes(children, depth + 1, result);
    }
  }
}

const rootIsEmpty = () => props.rootLabel !== undefined && rootExpanded.value && rootNodes.value.length === 0;

// ── Keyboard (ARIA tree pattern) ──────────────────────────────────────────────

const list = ref<HTMLElement | null>(null);
const ITEMS = '.dynamia-tree-item';
const focusedId = ref<string | null>(null);

/** The one node in the tab order: the focused one, else the selected one, else the first */
const tabId = computed(() => {
  const visible = flattenedTree.value.map(item => item.node.id);
  return [focusedId.value, props.view.selectedNode.value?.id].find(id => id != null && visible.includes(id)) ?? visible[0];
});

function focusAt(index: number): void {
  const item = flattenedTree.value[index];
  if (!item) return;
  focusedId.value = item.node.id;
  select(item.node);
  void nextTick(() => Array.from(list.value?.querySelectorAll<HTMLElement>(ITEMS) ?? [])[index]?.focus());
}

function handleKey(event: KeyboardEvent, index: number): void {
  const { node, depth, hasChildren } = flattenedTree.value[index]!;
  const expanded = isExpanded(node);
  switch (event.key) {
    case 'ArrowDown': focusAt(index + 1); break;
    case 'ArrowUp': focusAt(index - 1); break;
    case 'Home': focusAt(0); break;
    case 'End': focusAt(flattenedTree.value.length - 1); break;
    case 'ArrowRight':
      if (hasChildren && !expanded) expand(node);
      else if ((flattenedTree.value[index + 1]?.depth ?? 0) > depth) focusAt(index + 1);
      break;
    case 'ArrowLeft':
      if (hasChildren && expanded) collapse(node);
      else focusAt(flattenedTree.value.slice(0, index).map(item => item.depth).lastIndexOf(depth - 1));
      break;
    case ' ': select(node); break;
    case 'Enter': select(node); open(node); break;
    default: return;
  }
  event.preventDefault();
}

// ── Event handlers ────────────────────────────────────────────────────────────

function select(node: TreeNode): void {
  rootSelected.value = isRoot(node);
  if (rootSelected.value) {
    props.view.setSelected(null);
    return;
  }
  props.view.selectNode(node);
  emit('select', node);
}

function open(node: TreeNode): void {
  if (!isRoot(node)) emit('open', node);
}

function context(node: TreeNode, event: MouseEvent): void {
  if (!isRoot(node)) emit('context', node, event);
}

// for the context menu, which selects a node without expanding it
defineExpose({ select });

function handleNodeClick(node: TreeNode, hasChildren: boolean): void {
  select(node);
  // Expand on first click when the node has children and is not yet expanded
  if (hasChildren && !isExpanded(node)) {
    expand(node);
  }
}
</script>

