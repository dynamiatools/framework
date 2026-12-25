// VueTreeView: Vue-reactive extension of TreeView

import { ref } from 'vue';
import type { Ref } from 'vue';
import { TreeView } from '@dynamia-tools/ui-core';
import type { TreeNode, TreeLoader } from '@dynamia-tools/ui-core';
import type { ViewDescriptor, EntityMetadata } from '@dynamia-tools/sdk';

/** Reads the roots of a tree, or the children of the node `parentId`. */
export type BranchLoader = (parentId?: string) => Promise<TreeNode[]>;

/**
 * Vue-reactive extension of {@link TreeView}.
 * Exposes reactive refs for nodes, expanded IDs, selected node and loading state
 * so Vue templates can bind to them directly.
 *
 * Example:
 * <pre>{@code
 * const view = new VueTreeView(descriptor, metadata);
 * view.setLoader(async () => ({ nodes: await api.getCategories() }));
 * await view.initialize();
 * await view.load();
 * }</pre>
 */
export class VueTreeView extends TreeView {
  /** Reactive flat node list */
  readonly nodes: Ref<TreeNode[]> = ref([]);
  /** Reactive set of expanded node IDs */
  readonly expandedIds: Ref<Set<string>> = ref(new Set());
  /** Reactive selected node */
  readonly selectedNode: Ref<TreeNode | null> = ref(null);
  /** Reactive loading flag */
  readonly isLoading: Ref<boolean> = ref(false);
  /** Reactive error message */
  readonly errorMessage: Ref<string | null> = ref(null);
  /** Reactive initialized flag */
  readonly isInitialized: Ref<boolean> = ref(false);

  /** Ids of the nodes whose children are already loaded, when a branch loader is set */
  readonly loadedIds: Ref<Set<string>> = ref(new Set());

  private branchLoader?: BranchLoader;
  private generation = 0;
  private readonly pending = new Set<string>();

  constructor(descriptor: ViewDescriptor, entityMetadata: EntityMetadata | null = null) {
    super(descriptor, entityMetadata);
  }

  /** Whether the children of a node are read when it is expanded */
  get lazy(): boolean {
    return this.branchLoader !== undefined;
  }

  /**
   * Loads the tree by branches: {@link load} reads the roots and every expanded branch again, so the expanded nodes stay
   * open, and expanding a node reads its children.
   */
  setBranchLoader(loader: BranchLoader): void {
    this.branchLoader = loader;
    this.setLoader(async () => {
      const loaded = new Set<string>();
      const nodes = await this.withExpanded(await loader(), loaded);
      this.loadedIds.value = loaded;
      return { nodes };
    });
  }

  /** Reads again the children of `node` and of the expanded nodes below it. */
  async reloadBranch(node: TreeNode): Promise<void> {
    if (!this.branchLoader || this.pending.has(node.id)) return;
    const generation = this.generation;
    this.pending.add(node.id);
    this.errorMessage.value = null;
    try {
      const loaded = new Set([node.id]);
      const added = await this.withExpanded(await this.children(node.id), loaded);
      // a full load started meanwhile reads this branch too
      if (generation !== this.generation) return;
      const old = this.descendants(node.id);
      this.state.nodes = [...this.state.nodes.filter(n => !old.has(n.id)), ...added];
      this.nodes.value = [...this.state.nodes];
      this.loadedIds.value = new Set([...this.loadedIds.value].filter(id => !old.has(id)).concat([...loaded]));
      this.dropMissingSelection();
    } catch (e) {
      this.errorMessage.value = String(e);
    } finally {
      this.pending.delete(node.id);
    }
  }

  /** Marks a node as expanded without reading it: the next {@link load} does. */
  keepExpanded(node: TreeNode): void {
    super.expand(node);
    this.expandedIds.value = new Set(this.state.expandedNodeIds);
  }

  private async children(parentId: string): Promise<TreeNode[]> {
    return (await this.branchLoader!(parentId)).map(node => ({ ...node, parentId }));
  }

  private async withExpanded(nodes: TreeNode[], loaded: Set<string>): Promise<TreeNode[]> {
    const all = [...nodes];
    for (let i = 0; i < all.length; i++) {
      const node = all[i]!;
      if (this.state.expandedNodeIds.has(node.id) && !loaded.has(node.id)) {
        loaded.add(node.id);
        all.push(...await this.children(node.id));
      }
    }
    return all;
  }

  private descendants(id: string): Set<string> {
    const found = new Set<string>();
    const parents = [id];
    for (const parent of parents) {
      for (const node of this.state.nodes) {
        if (node.parentId === parent && !found.has(node.id)) {
          found.add(node.id);
          parents.push(node.id);
        }
      }
    }
    return found;
  }

  private dropMissingSelection(): void {
    const selected = this.selectedNode.value;
    if (selected && !this.nodes.value.some(node => node.id === selected.id)) this.setSelected(null);
  }

  override async initialize(): Promise<void> {
    await super.initialize();
    this.isInitialized.value = true;
  }

  override setLoader(loader: TreeLoader): void {
    super.setLoader(loader);
  }

  override async load(params: Record<string, unknown> = {}): Promise<void> {
    this.generation++;
    this.isLoading.value = true;
    this.errorMessage.value = null;
    try {
      await super.load(params);
      this.nodes.value = [...super.getNodes()];
      if (this.lazy) this.dropMissingSelection();
    } catch (e) {
      this.errorMessage.value = String(e);
      throw e;
    } finally {
      this.isLoading.value = false;
    }
  }

  override setSelected(item: unknown): void {
    super.setSelected(item);
    this.selectedNode.value = super.getSelected() as TreeNode | null;
  }

  override selectNode(node: TreeNode): void {
    super.selectNode(node);
    this.selectedNode.value = node;
  }

  override expand(node: TreeNode): void {
    this.keepExpanded(node);
    if (this.lazy && !this.loadedIds.value.has(node.id)) void this.reloadBranch(node);
  }

  override collapse(node: TreeNode): void {
    super.collapse(node);
    this.expandedIds.value = new Set(this.state.expandedNodeIds);
  }

  override toggle(node: TreeNode): void {
    super.toggle(node);
    this.expandedIds.value = new Set(this.state.expandedNodeIds);
  }
}
