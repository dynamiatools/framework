<!-- Tree.vue: Headless tree component driven by VueTreeView (flat-node model).
  Builds the visual hierarchy from TreeNode.parentId links.
  Slot "node"    — custom node label rendering     props: { node, depth }
  Slot "actions" — per-node action buttons          props: { node }
  Slot "loading" — loading state override
  Slot "empty"   — empty state override
-->
<template>
  <div class="dynamia-tree">
    <div v-if="view.isLoading.value" class="dynamia-tree-loading">
      <slot name="loading"><span>Loading…</span></slot>
    </div>

    <template v-else>
      <ul v-if="!view.isEmpty()" ref="list" class="dynamia-tree-list" role="tree">
        <li
          v-for="(item, index) in flattenedTree"
          :key="item.node.id"
          class="dynamia-tree-item"
          :class="{
            'dynamia-tree-item--selected': view.selectedNode.value?.id === item.node.id,
            'dynamia-tree-item--has-children': item.hasChildren,
            'dynamia-tree-item--expanded': item.hasChildren && view.expandedIds.value.has(item.node.id),
          }"
          :style="{ '--tree-depth': item.depth }"
          role="treeitem"
          :tabindex="item.node.id === tabId ? 0 : -1"
          :data-node-id="item.node.id"
          :aria-level="item.depth + 1"
          @keydown.self="handleKey($event, index)"
          @focus="focusedId = item.node.id"
          :aria-expanded="item.hasChildren ? view.expandedIds.value.has(item.node.id) : undefined"
          :aria-selected="view.selectedNode.value?.id === item.node.id"
        >
          <div class="dynamia-tree-item-row" @click="handleNodeClick(item.node, item.hasChildren)">
            <!-- Indentation spacer -->
            <span
              v-for="n in item.depth"
              :key="n"
              class="dynamia-tree-indent"
              aria-hidden="true"
            />

            <!-- Expand / collapse toggle -->
            <button
              v-if="item.hasChildren"
              type="button"
              tabindex="-1"
              class="dynamia-tree-toggle"
              :aria-label="view.expandedIds.value.has(item.node.id) ? 'Collapse' : 'Expand'"
              @click.stop="view.toggle(item.node)"
            >
              {{ view.expandedIds.value.has(item.node.id) ? '▾' : '▸' }}
            </button>
            <span v-else class="dynamia-tree-toggle-spacer" aria-hidden="true" />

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
              <slot name="actions" :node="item.node" />
            </span>
          </div>
        </li>
      </ul>

      <div v-else class="dynamia-tree-empty">
        <slot name="empty"><span>No data</span></slot>
      </div>
    </template>

    <div v-if="view.errorMessage.value" class="dynamia-tree-error">
      {{ view.errorMessage.value }}
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, ref } from 'vue';
import type { TreeNode } from '@dynamia-tools/ui-core';
import type { VueTreeView } from '../views/VueTreeView.js';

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
}>();

const emit = defineEmits<{
  select: [node: TreeNode];
  /** Enter on a node */
  open: [node: TreeNode];
}>();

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
  appendNodes(rootNodes.value, 0, result);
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

// ── Keyboard (ARIA tree pattern) ──────────────────────────────────────────────

const list = ref<HTMLElement | null>(null);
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
  void nextTick(() => Array.from(list.value?.querySelectorAll<HTMLElement>('[role="treeitem"]') ?? [])[index]?.focus());
}

function handleKey(event: KeyboardEvent, index: number): void {
  const { node, depth, hasChildren } = flattenedTree.value[index]!;
  const expanded = props.view.expandedIds.value.has(node.id);
  switch (event.key) {
    case 'ArrowDown': focusAt(index + 1); break;
    case 'ArrowUp': focusAt(index - 1); break;
    case 'Home': focusAt(0); break;
    case 'End': focusAt(flattenedTree.value.length - 1); break;
    case 'ArrowRight':
      if (hasChildren && !expanded) props.view.expand(node);
      else if ((flattenedTree.value[index + 1]?.depth ?? 0) > depth) focusAt(index + 1);
      break;
    case 'ArrowLeft':
      if (hasChildren && expanded) props.view.collapse(node);
      else focusAt(flattenedTree.value.slice(0, index).map(item => item.depth).lastIndexOf(depth - 1));
      break;
    case ' ': select(node); break;
    case 'Enter': select(node); emit('open', node); break;
    default: return;
  }
  event.preventDefault();
}

// ── Event handlers ────────────────────────────────────────────────────────────

function select(node: TreeNode): void {
  props.view.selectNode(node);
  emit('select', node);
}

function handleNodeClick(node: TreeNode, hasChildren: boolean): void {
  select(node);
  // Expand on first click when the node has children and is not yet expanded
  if (hasChildren && !props.view.expandedIds.value.has(node.id)) {
    props.view.expand(node);
  }
}
</script>

