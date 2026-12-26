// LayoutEngine: computes grid layout from descriptor and resolved fields

import type { ViewDescriptor } from '@dynamia-tools/sdk';
import type { ResolvedField } from '../types/field.js';
import type { ResolvedLayout, ResolvedGroup, ResolvedRow } from '../types/layout.js';

/**
 * Computes the grid layout for a form view from its descriptor and resolved fields.
 * Groups fields by their group assignment and arranges them into rows and columns.
 *
 * Example:
 * <pre>{@code
 * const layout = LayoutEngine.computeLayout(descriptor, resolvedFields);
 * // layout.columns = 3
 * // layout.groups[0].rows[0].fields = [nameField, emailField, phoneField]
 * }</pre>
 */
export class LayoutEngine {
  /**
   * Compute the full layout for a set of resolved fields.
   * @param descriptor - View descriptor containing layout params
   * @param fields - Fully resolved fields from FieldResolver
   * @returns Computed ResolvedLayout with groups, rows and column info
   */
  static computeLayout(descriptor: ViewDescriptor, fields: ResolvedField[]): ResolvedLayout {
    // columns lives in ViewLayout.params (descriptor.layout.params.columns),
    // NOT in the top-level descriptor.params
    const layoutParams = descriptor.layout?.params ?? {};
    const columns = LayoutEngine._resolveColumns(layoutParams);

    // Pre-collect which fields belong to each group (preserving flat-list order within each group)
    const groupedFields = new Map<string, ResolvedField[]>();
    for (const field of fields) {
      const key = field.group ?? '';
      if (!groupedFields.has(key)) groupedFields.set(key, []);
      groupedFields.get(key)!.push(field);
    }

    // Same order as ZK's form renderers: every ungrouped field first, then the groups in the order the descriptor
    // declares them (`fieldGroups`, by `index` when a customizer changed it). Groups the descriptor does not list
    // (legacy `params.groups`) follow in the order of their first field.
    const declared = [...(descriptor.fieldGroups ?? [])] as { name: string; index?: number; fields?: string[] }[];
    declared.sort((a, b) => (a.index ?? 0) - (b.index ?? 0));
    const groupNames = [...new Set([...declared.map(g => g.name), ...groupedFields.keys()])]
      .filter(name => name && groupedFields.has(name));

    const groups: ResolvedGroup[] = [];
    const ungrouped = groupedFields.get('');
    if (ungrouped) groups.push({ name: '__default_0', rows: LayoutEngine._buildRows(ungrouped, columns) });

    for (const groupName of groupNames) {
      // In the order the group lists them
      const order = declared.find(g => g.name === groupName)?.fields;
      const position = (name: string) => order?.indexOf(name) ?? 0;
      const groupFields = [...groupedFields.get(groupName)!].sort((a, b) => position(a.name) - position(b.name));
      const groupParams = LayoutEngine._findGroupParams(descriptor, groupName);
      const resolvedGroup: ResolvedGroup = {
        name: groupName,
        rows: LayoutEngine._buildRows(groupFields, columns),
      };
      const label = groupParams?.label ?? groupName;
      if (label) resolvedGroup.label = label;
      if (groupParams?.icon) resolvedGroup.icon = groupParams.icon;
      if (groupParams?.collapse) resolvedGroup.collapse = true;
      groups.push(resolvedGroup);
    }

    // Update row/col indices on the resolved fields
    for (let gi = 0; gi < groups.length; gi++) {
      const group = groups[gi]!;
      for (let ri = 0; ri < group.rows.length; ri++) {
        const row = group.rows[ri]!;
        let colIdx = 0;
        for (const field of row.fields) {
          (field as ResolvedField).rowIndex = gi * 1000 + ri;
          (field as ResolvedField).colIndex = colIdx;
          colIdx += field.gridSpan;
        }
      }
    }

    return { columns, groups, allFields: fields };
  }

  private static _resolveColumns(params: Record<string, unknown>): number {
    const cols = params['columns'];
    if (typeof cols === 'number') return cols;
    if (typeof cols === 'string') { const n = parseInt(cols, 10); return isNaN(n) ? 1 : n; }
    return 1;
  }

  private static _buildRows(fields: ResolvedField[], columns: number): ResolvedRow[] {
    const rows: ResolvedRow[] = [];
    let currentRow: ResolvedField[] = [];
    let currentWidth = 0;

    for (const field of fields) {
      // A child list is a table: without an explicit span it takes the whole row
      const fullRow = field.resolvedComponent.toLowerCase() === 'crudview' && field.params?.['span'] === undefined;
      const span = fullRow ? columns : Math.min(field.gridSpan, columns);
      if (currentWidth + span > columns && currentRow.length > 0) {
        rows.push({ fields: currentRow });
        currentRow = [];
        currentWidth = 0;
      }
      currentRow.push({ ...field, gridSpan: span });
      currentWidth += span;
    }
    if (currentRow.length > 0) rows.push({ fields: currentRow });

    return rows;
  }

  private static _findGroupParams(descriptor: ViewDescriptor, groupName: string): { label?: string; icon?: string; collapse?: boolean } | null {
    if (!groupName) return null;

    // 1. Use the typed fieldGroups array (from Java ViewDescriptor.getFieldGroups())
    if (descriptor.fieldGroups?.length) {
      const fg = descriptor.fieldGroups.find((g: { name: string }) => g.name === groupName);
      if (fg) {
        const result: { label?: string; icon?: string; collapse?: boolean } = {};
        if (fg.collapse) result.collapse = true;
        const label = (fg as { localizedLabel?: string }).localizedLabel ?? fg.label;
        if (label !== undefined) result.label = label;
        if (fg.icon !== undefined) result.icon = fg.icon;
        return result;
      }
    }

    // 2. Fallback: legacy params['groups'] map
    const groupsParam = descriptor.params?.['groups'];
    if (groupsParam && typeof groupsParam === 'object') {
      const groups = groupsParam as Record<string, unknown>;
      const gp = groups[groupName];
      if (gp && typeof gp === 'object') return gp as { label?: string; icon?: string; collapse?: boolean };
    }
    return null;
  }
}
