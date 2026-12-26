import { FieldResolver, type ResolvedField } from '@dynamia-tools/ui-core';
import type { VueTreeView } from '../views/VueTreeView.js';

/** The columns of a tree: the visible fields of its `tree` view; none without that view. */
export function treeColumns(view: VueTreeView): ResolvedField[] {
  return view.descriptor.view === 'tree'
    ? FieldResolver.resolveFields(view.descriptor, view.entityMetadata).filter(field => field.resolvedVisible)
    : [];
}
