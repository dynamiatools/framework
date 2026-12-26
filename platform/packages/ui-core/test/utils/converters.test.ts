import { afterEach, describe, expect, it } from 'vitest';
import { currencyConverter, currencySimpleConverter, dateConverter, dateTimeConverter, decimalConverter, entityDisplayLabel, resolveConverter, timeConverter } from '../../src/utils/converters.js';

const ORIGINAL_TZ = process.env['TZ'];

function inZone(tz: string, fn: () => void): void {
  process.env['TZ'] = tz;
  fn();
}

afterEach(() => {
  if (ORIGINAL_TZ === undefined) delete process.env['TZ'];
  else process.env['TZ'] = ORIGINAL_TZ;
});

describe('dateConverter', () => {
  it.each(['America/Bogota', 'America/Los_Angeles', 'UTC', 'Pacific/Auckland'])(
    'keeps the calendar day of a date-only string in %s',
    (tz) => {
      inZone(tz, () => {
        expect(dateConverter('2026-10-07')).toBe(new Date(2026, 9, 7).toLocaleDateString(undefined, { dateStyle: 'medium' }));
        expect(dateConverter('2026-01-01')).toBe(new Date(2026, 0, 1).toLocaleDateString(undefined, { dateStyle: 'medium' }));
      });
    },
  );

  it('still formats full ISO instants through Date', () => {
    const iso = '2026-10-07T15:30:00Z';
    expect(dateConverter(iso)).toBe(new Date(iso).toLocaleDateString(undefined, { dateStyle: 'medium' }));
  });

  it('returns empty for nullish and the raw value for garbage', () => {
    expect(dateConverter(null)).toBe('');
    expect(dateConverter(undefined)).toBe('');
    expect(dateConverter('not a date')).toBe('not a date');
  });
});

describe('dateTimeConverter', () => {
  it('keeps the calendar day of a date-only string behind UTC', () => {
    inZone('America/Bogota', () => {
      expect(dateTimeConverter('2026-10-07')).toBe(new Date(2026, 9, 7).toLocaleDateString(undefined, { dateStyle: 'medium' }));
    });
  });

  it('formats full ISO instants through Date', () => {
    const iso = '2026-10-07T15:30:00Z';
    expect(dateTimeConverter(iso)).toBe(new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'medium' }));
  });
});

describe('resolveConverter', () => {
  it('resolves backend-style names', () => {
    expect(resolveConverter('converters.Date')).toBe(dateConverter);
  });
});

describe('converters as those of ZK', () => {
  const co = { locale: 'es-CO', currency: 'COP' };
  const spaces = (text: unknown) => String(text).replace(/\s/g, ' ');

  it('shows money with the symbol and two decimals', () => {
    expect(spaces(currencyConverter(59400, co))).toBe('$ 59.400,00');
    expect(spaces(currencySimpleConverter(59400.4, co))).toBe('$ 59.400');
    expect(spaces(currencyConverter(1600000, { locale: 'en-US' }))).toBe('1,600,000.00');
  });

  it('shows the medium date and time of the locale', () => {
    expect(dateConverter('2026-11-05', co)).toBe('5/11/2026');
    expect(spaces(timeConverter('11:32:10', co))).toBe('11:32:10 a. m.');
    expect(spaces(dateTimeConverter('2026-11-05T23:32:10', co))).toBe('5/11/2026, 11:32:10 p. m.');
  });

  it('converts to the time zone only a value that carries an offset', () => {
    const bogota = { ...co, timeZone: 'America/Bogota' };
    expect(dateConverter('2026-11-05T02:00:00Z', bogota)).toBe('4/11/2026');
    expect(dateConverter('2026-11-05', bogota)).toBe('5/11/2026');
  });

  it('groups decimals, and takes the number of them from the params', () => {
    expect(decimalConverter(1234.5678, co)).toBe('1.234,568');
    expect(decimalConverter(1234.5, { ...co, decimals: 2 })).toBe('1.234,50');
  });

  it('knows the names of the descriptors', () => {
    expect(resolveConverter('tools.dynamia.zk.converters.LocalTime')).toBe(timeConverter);
    expect(resolveConverter('converters.LocalDateTime')).toBe(dateTimeConverter);
    expect(resolveConverter('converters.LocalDate')).toBe(dateConverter);
  });
});

describe('entityDisplayLabel', () => {
  it('names a whole record by its naming properties and falls back to the id', () => {
    expect(entityDisplayLabel({ id: 2, name: 'Novels' })).toBe('Novels');
    expect(entityDisplayLabel({ id: 7, nombres: 'Ana', apellidos: 'Ruiz' })).toBe('Ana Ruiz');
    expect(entityDisplayLabel({ id: 7, codigo: 'X' })).toBe('7');
  });
});
