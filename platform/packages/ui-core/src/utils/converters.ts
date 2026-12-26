// Built-in value converters for display formatting

import type { Converter, ConverterRegistry } from '../types/converters.js';

/*
 * The built-in converters show a value as the ZK converters of the same name do. Where they format by locale they read
 * these params, which the host application provides (see `provideCrudOptions({ format })` in `@dynamia-tools/vue`):
 * `locale` (BCP 47; default: the `<html lang>` of the page, else the runtime), `currency` (ISO 4217; without it amounts
 * have two decimals and no symbol) and `timeZone` (IANA; only for values that carry an offset: a local date or time of
 * the server is shown as written).
 */
type Params = Record<string, unknown> | undefined;

function text(params: Params, name: string): string | undefined {
  const value = params?.[name];
  return typeof value === 'string' && value !== '' ? value : undefined;
}

/** The language the page declares (`<html lang>`), otherwise the runtime's. */
function localeOf(params: Params): string | undefined {
  return text(params, 'locale')
    ?? ((globalThis as { document?: { documentElement?: { lang?: string } } }).document?.documentElement?.lang || undefined);
}

function numeric(format: (num: number, params: Params) => string): Converter {
  return (value, params) => {
    if (value === null || value === undefined || value === '') return '';
    const num = Number(value);
    return isNaN(num) ? String(value) : format(num, params);
  };
}

function money(num: number, params: Params, decimals: number): string {
  const currency = text(params, 'currency');
  return new Intl.NumberFormat(localeOf(params), {
    ...(currency ? { style: 'currency' as const, currency, currencyDisplay: 'narrowSymbol' as const } : {}),
    minimumFractionDigits: decimals,
    maximumFractionDigits: decimals,
  }).format(num);
}

/** `converters.Currency`: the amount with the symbol of the currency and two decimals (e.g. `$ 59.400,00` in `es-CO`). */
export const currencyConverter: Converter = numeric((num, params) => money(num, params, 2));

/** `converters.CurrencySimple`: the amount with the symbol of the currency and no decimals. */
export const currencySimpleConverter: Converter = numeric((num, params) => money(num, params, 0));

/** `converters.Decimal`: a grouped number with up to three decimals, or exactly `params.decimals` when given. */
export const decimalConverter: Converter = numeric((num, params) => {
  const decimals = typeof params?.['decimals'] === 'number' ? params['decimals'] : undefined;
  return new Intl.NumberFormat(localeOf(params),
    decimals === undefined ? {} : { minimumFractionDigits: decimals, maximumFractionDigits: decimals }).format(num);
});

/** `converters.Integer`: a grouped number with no decimals. */
export const integerConverter: Converter = numeric((num, params) =>
  new Intl.NumberFormat(localeOf(params), { maximumFractionDigits: 0 }).format(num));

/** `converters.Double`: up to two decimals, not grouped (the `##.##` of ZK). */
export const doubleConverter: Converter = numeric((num, params) =>
  new Intl.NumberFormat(localeOf(params), { maximumFractionDigits: 2, useGrouping: false }).format(num));

/** `converters.Percent`: `0.19` is `19%`. */
export const percentConverter: Converter = numeric((num, params) =>
  new Intl.NumberFormat(localeOf(params), { style: 'percent' }).format(num));

/** `yyyy-MM-dd`, as the backend sends a `LocalDate`, and `HH:mm[:ss[.n]]`, as it sends a `LocalTime`. */
const DATE_ONLY = /^(\d{4})-(\d{2})-(\d{2})$/;
const TIME_ONLY = /^(\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?$/;
const WITH_OFFSET = /(Z|[+-]\d{2}:?\d{2})$/;

/**
 * Formats a temporal value. A local date or time is not an instant: it is built in local time so it keeps its day and
 * hour in every zone (`new Date('2026-10-07')` would be UTC midnight, the previous day behind UTC).
 */
function temporal(options: Intl.DateTimeFormatOptions, dateOnly: Intl.DateTimeFormatOptions = options): Converter {
  return (value, params) => {
    if (value === null || value === undefined || value === '') return '';
    let date: Date;
    let format = options;
    let instant = typeof value !== 'string';
    if (typeof value === 'string') {
      const day = DATE_ONLY.exec(value.trim());
      const time = TIME_ONLY.exec(value.trim());
      if (day) {
        date = new Date(Number(day[1]), Number(day[2]) - 1, Number(day[3]));
        format = dateOnly;
      } else if (time) {
        date = new Date(2000, 0, 1, Number(time[1]), Number(time[2]), Number(time[3] ?? 0));
      } else {
        date = new Date(value);
        instant = WITH_OFFSET.test(value.trim());
      }
    } else {
      date = new Date(value as number);
    }
    if (isNaN(date.getTime())) return String(value);
    const timeZone = instant ? text(params, 'timeZone') : undefined;
    return new Intl.DateTimeFormat(localeOf(params), { ...format, ...(timeZone ? { timeZone } : {}) }).format(date);
  };
}

/** `converters.Date` / `converters.LocalDate`: the medium date of the locale. */
export const dateConverter: Converter = temporal({ dateStyle: 'medium' });

/** `converters.LongDate`. */
export const longDateConverter: Converter = temporal({ dateStyle: 'long' });

/** `converters.DateTime` / `converters.LocalDateTime`: medium date and time; a date alone shows no time. */
export const dateTimeConverter: Converter = temporal({ dateStyle: 'medium', timeStyle: 'medium' }, { dateStyle: 'medium' });

/** `converters.Time` / `converters.LocalTime`: the medium time of the locale. */
export const timeConverter: Converter = temporal({ timeStyle: 'medium' });

/** `converters.LocalTime12`: `hh:mm:ss a`. */
export const time12Converter: Converter = temporal({ hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: true });

/**
 * Extracts a human-readable label from an entity-reference value — a `{id, name, ...}`-shaped
 * object, mirroring the SDK's `EntityReference` on the wire. Used anywhere a field/column value
 * might be a whole referenced entity rather than a scalar (table cells, read-only labels), so it
 * displays as a name instead of a stringified object.
 *
 * @param value - The raw field value (may be an entity-reference object, a scalar, or nullish)
 * @param labelField - Property to prefer before falling back to `name` / `label` / `id` (default `"name"`)
 *
 * @example
 * entityDisplayLabel({ id: 2, name: 'Novels / Fantasy' }) // → 'Novels / Fantasy'
 * entityDisplayLabel('Clean Code')                        // → 'Clean Code'
 */
export function entityDisplayLabel(value: unknown, labelField?: string): string {
  if (value === null || value === undefined || value === '') return '';
  if (typeof value !== 'object') return String(value);
  const obj = value as Record<string, unknown>;
  const label = obj[labelField ?? 'name'] ?? obj['name'] ?? obj['label'] ?? recordName(obj) ?? obj['id'];
  return label !== undefined && label !== null ? String(label) : '';
}

/**
 * The name a whole record goes by, when its values carry one: a naming property, else first and last names. A server
 * sends a reference as the full record when its entity has no list descriptor.
 *
 * @param values - The values of the record
 * @returns The name, or `undefined`
 */
export function recordName(values: Record<string, unknown>): string | undefined {
  const name = ['name', 'label', 'nombre', 'nombreCompleto', 'titulo', 'title']
    .map(key => values[key])
    .find(value => typeof value === 'string' && value.trim() !== '') as string | undefined;
  return name ?? ([values['nombres'], values['apellidos']].filter(v => typeof v === 'string' && v).join(' ') || undefined);
}

/** Registry of all built-in converters */
export const builtinConverters: Record<string, Converter> = {
  currency: currencyConverter,
  currencySimple: currencySimpleConverter,
  decimal: decimalConverter,
  integer: integerConverter,
  double: doubleConverter,
  percent: percentConverter,
  date: dateConverter,
  localDate: dateConverter,
  longDate: longDateConverter,
  dateTime: dateTimeConverter,
  localDateTime: dateTimeConverter,
  time: timeConverter,
  localTime: timeConverter,
  localTime12: time12Converter,
};

/**
 * Resolves a field descriptor's `params.converter` (e.g. Java-side `"converters.Currency"`) to
 * a registered {@link Converter}, matching case-insensitively on the last dot-separated segment
 * so both bare names (`"currency"`) and fully-qualified ones (`"converters.Currency"`) work.
 *
 * @param name - Raw converter name from `field.params.converter`, if any
 * @param registry - Converter lookup table (defaults to {@link builtinConverters})
 * @returns The matching converter, or `null` if `name` is unset or unrecognised
 *
 * @example
 * resolveConverter('converters.Currency') // → currencyConverter
 * resolveConverter('date')                // → dateConverter
 * resolveConverter(undefined)             // → null
 */
export function resolveConverter(name: string | undefined, registry: ConverterRegistry = builtinConverters): Converter | null {
  if (!name) return null;
  const key = name.includes('.') ? name.slice(name.lastIndexOf('.') + 1) : name;
  const lowerKey = key.toLowerCase();
  const matchKey = Object.keys(registry).find(k => k.toLowerCase() === lowerKey);
  return matchKey ? (registry[matchKey] ?? null) : null;
}
