import {
  FieldComponents, FieldResolver, type ResolvedField,
} from '@dynamia-tools/ui-core';
import { resolveFieldEnumConstants, type CrudFilter, type ViewDescriptor } from '@dynamia-tools/sdk';
import { hasFieldComponent } from '../fields/fieldComponents.js';

export type SearchKind = 'text' | 'range' | 'atLeast' | 'atMost' | 'boolean' | 'choices' | 'choice' | 'reference' | 'references' | 'value';

/** One field of the advanced search. */
export interface SearchField {
  /** The field the server filters by */
  name: string;
  label: string;
  required: boolean;
  kind: SearchKind;
  /** What draws its input, a column of the table adjusted for searching */
  input: ResolvedField;
  /** Operator of a single value */
  op: 'eq' | 'like';
  /** A number range or value, typed in a plain number box */
  numeric?: boolean;
  /** Constants of an enum */
  choices: string[];
}

const NUMBERS = /^(int|long|short|byte|double|float|java\.lang\.(Integer|Long|Short|Double|Float)|java\.math\.(BigDecimal|BigInteger))$/;
const DATES = /^java\.(util\.Date|time\.(LocalDate|LocalDateTime))$/;
const TIMES = /^java\.time\.LocalTime$/;
const BOOLEANS = /^(boolean|java\.lang\.Boolean)$/;
/** Components that only show a value: the search picks the one of the type instead, as ZK does */
const DISPLAY_ONLY = new Set(['label', 'entityreflabel', 'enumlabel', 'coollabel', 'link', 'badge', 'status']);

/**
 * The fields of the advanced search, by the rule of the ZK `EntityFiltersPanel`: those of the `entityfilters` descriptor,
 * else every column of the table that can be filtered. Only a field the table declares visible is offered: it is what the
 * server accepts.
 */
export function searchFields(columns: ResolvedField[], filters: ViewDescriptor | null): SearchField[] {
  const declared = new Map(columns.filter(column => column.resolvedVisible).map(column => [column.name, column]));
  const wanted = filters
    ? FieldResolver.resolveFields(filters, null).flatMap((field) => {
        const name = typeof field.params?.['path'] === 'string' ? field.params['path'] as string : field.name;
        const column = declared.get(name);
        if (!column) return [];
        const label = field.label || (field as { localizedLabel?: string }).localizedLabel ? field.resolvedLabel : column.resolvedLabel;
        return [{
          ...column,
          resolvedLabel: label,
          component: field.component,
          params: { ...column.params, ...field.params },
        } as ResolvedField];
      })
    : [...declared.values()];
  return wanted.flatMap(field => searchField(field) ?? []);
}

function searchField(column: ResolvedField): SearchField | null {
  const params: Record<string, unknown> = column.params ?? {};
  const type = String(column.fieldClass ?? '');
  const meta = column as ResolvedField & { entity?: boolean; enum?: boolean; reference?: boolean; collection?: boolean; temporal?: boolean };
  // a custom filter of ZK is Java code: there is nothing to draw for it here
  if (meta.collection || meta.temporal || !type || String(params['filterable']) === 'false' || params['filterCustomizer']) return null;

  const condition = String(params['condition'] ?? '').trim().toUpperCase();
  if (condition === 'NOT_EQUALS') return null;

  const field: SearchField = {
    name: column.name,
    label: column.resolvedLabel + (BOOLEANS.test(type) ? '?' : ''),
    required: column.resolvedRequired,
    kind: 'text',
    op: 'like',
    choices: [],
    input: input(column, FieldComponents.Textbox, {}),
  };

  if (meta.entity || meta.reference) {
    if (!params['entityAlias']) return null;
    const many = condition === 'INLIST';
    return {
      ...field,
      kind: many ? 'references' : 'reference',
      op: 'eq',
      input: input(column, many ? FieldComponents.EntityRefMultiPicker : FieldComponents.EntityRefPicker, params),
    };
  }
  if (BOOLEANS.test(type)) return { ...field, kind: 'boolean', op: 'eq' };
  if (meta.enum) {
    const only = params['enumValues'];
    const choices = resolveFieldEnumConstants(column).filter(value => !Array.isArray(only) || only.includes(value));
    return { ...field, kind: condition === 'EQUALS' ? 'choice' : 'choices', op: 'eq', choices };
  }

  const range: SearchKind = condition === 'EQUALS' ? 'value'
    : condition.startsWith('GREAT') || condition === 'GREATER_EQUALS_THAN' ? 'atLeast'
      : condition.startsWith('LESS') ? 'atMost' : 'range';
  // numbers are drawn by the panel itself: the number fields of a form show 0 for no value
  if (NUMBERS.test(type)) return { ...field, kind: range, op: 'eq', numeric: true };
  // the range of a field with time covers its whole last day, so both ends are plain dates
  if (DATES.test(type)) {
    return { ...field, kind: range, op: 'eq', input: input(column, FieldComponents.Datebox, {}, 'java.time.LocalDate') };
  }
  if (TIMES.test(type)) return { ...field, kind: range, op: 'eq', input: input(column, FieldComponents.Timebox, {}) };

  const name = (column.component ?? '').trim().toLowerCase();
  if (name && !DISPLAY_ONLY.has(name) && hasFieldComponent(name)) {
    return { ...field, kind: 'value', op: type === 'java.lang.String' && condition !== 'EQUALS' ? 'like' : 'eq', input: input(column, name, params) };
  }
  if (type !== 'java.lang.String') return null;
  return { ...field, op: condition === 'EQUALS' ? 'eq' : 'like' };
}

function input(column: ResolvedField, component: string, params: Record<string, unknown>, fieldClass = column.fieldClass): ResolvedField {
  const result: ResolvedField = {
    ...column,
    component,
    resolvedComponent: component,
    // an empty criterion is valid: the browser must not ask for it
    resolvedRequired: false,
    params,
  };
  if (fieldClass) result.fieldClass = fieldClass;
  return result;
}

/** What the user typed for one field; a range has two ends. */
export interface SearchValue {
  value?: unknown;
  from?: unknown;
  to?: unknown;
}

const blank = (value: unknown) => value === undefined || value === null || String(value).trim() === ''
  || (Array.isArray(value) && value.length === 0);
const id = (value: unknown) => value && typeof value === 'object' ? (value as { id?: unknown }).id : value;

/** The filter of one field, or `null` when nothing was entered. */
export function toFilter(field: SearchField, entered: SearchValue): Omit<CrudFilter, 'field'> | null {
  if (field.kind === 'range' || field.kind === 'atLeast' || field.kind === 'atMost') {
    const from = blank(entered.from) ? null : entered.from as string | number;
    const to = blank(entered.to) ? null : entered.to as string | number;
    if (field.kind === 'atLeast') return from === null ? null : { op: 'gte', value: from };
    if (field.kind === 'atMost') return to === null ? null : { op: 'lte', value: to };
    return from === null && to === null ? null : { op: 'between', value: [from, to] };
  }
  const value = entered.value;
  if (blank(value)) return null;
  if (field.kind === 'choices' || field.kind === 'references') {
    return { op: 'in', value: (value as unknown[]).map(id) as Array<string | number> };
  }
  return { op: field.op, value: id(value) as string | number | boolean };
}

/** What an input shows for a filter already applied: one of this panel, or a plain value the page started with. */
export function toSearchValue(field: SearchField, applied: unknown): SearchValue {
  const filter = applied && typeof applied === 'object' && 'op' in applied ? applied as Omit<CrudFilter, 'field'> : null;
  const value: unknown = filter ? filter.value : applied;
  if (field.kind === 'range' || field.kind === 'atLeast' || field.kind === 'atMost') {
    if (value === undefined) return {};
    if (Array.isArray(value)) return { from: value[0], to: value[1] };
    return filter?.op === 'lte' ? { to: value } : filter?.op === 'gte' ? { from: value } : { from: value, to: value };
  }
  if (field.kind === 'choices') return { value: value === undefined ? [] : Array.isArray(value) ? value : [value] };
  if (field.kind === 'reference') return { value: value === undefined ? null : { id: value, name: String(value) } };
  return { value: value === undefined ? undefined : String(value) };
}
