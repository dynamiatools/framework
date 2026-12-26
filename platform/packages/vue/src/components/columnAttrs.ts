import type { ResolvedField } from '@dynamia-tools/ui-core';

export type ColumnPart = 'header' | 'cell' | 'footer';

function objectParam(field: ResolvedField, name: string): Record<string, unknown> {
  const value = field.params?.[name];
  return value && typeof value === 'object' ? value as Record<string, unknown> : {};
}

/** A css value of a descriptor, which may come with the `;` of a style sheet */
function css(value: unknown): string {
  return value == null ? '' : String(value).trim().replace(/;+$/, '');
}

/**
 * The attributes of a column that `params.header` (`align`, `width`, `style`, `sclass`), `params.cell` and `params.footer`
 * (`align`, `style`, `sclass`) declare, as the ZK table applies them. The alignment of the header is that of the whole
 * column unless the cell or the footer declares its own. Cells of booleans and images are centered unless declared.
 */
/** A checkbox or a picture reads centered in its column */
function isCentered(field: ResolvedField): boolean {
  const component = (field.component ?? '').toLowerCase();
  return component.includes('image') || (!component && /^(boolean|java\.lang\.Boolean)$/.test(String(field.fieldClass ?? '')));
}

export function columnAttrs(field: ResolvedField, part: ColumnPart): { class?: string; style?: string } {
  const header = objectParam(field, 'header');
  const own = part === 'header' ? header : objectParam(field, part);
  const align = css(own['align'] ?? (part === 'footer' ? objectParam(field, 'cell')['align'] : undefined) ?? header['align'] ?? (part === 'cell' && isCentered(field) ? 'center' : undefined));
  const declared = part === 'header' ? css(header['width']) : '';
  const width = /^\d+$/.test(declared) ? `${declared}px` : declared;
  const style = [align && `text-align: ${align}`, width && `width: ${width}; min-width: ${width}`, css(own['style'])]
    .filter(Boolean).join('; ');
  const sclass = css(own['sclass']);
  return { ...(sclass ? { class: sclass } : {}), ...(style ? { style } : {}) };
}
