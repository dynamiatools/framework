import { describe, expect, it } from 'vitest';
import { joinValues, splitValues, toFieldOptions, withSelected } from '../../src/utils/multiValue.js';

describe('multiValue', () => {
  it('reads comma separated text and arrays', () => {
    expect(splitValues('a, b,,c ')).toEqual(['a', 'b', 'c']);
    expect(splitValues(['a', 2])).toEqual(['a', '2']);
    expect(splitValues(null)).toEqual([]);
  });

  it('writes comma separated text, or null when empty', () => {
    expect(joinValues(['a', 'b'])).toBe('a,b');
    expect(joinValues([])).toBeNull();
  });

  it('builds options from plain values and pairs', () => {
    expect(toFieldOptions(['a', { value: 1, label: 'One' }])).toEqual([{ value: 'a', label: 'a' }, { value: '1', label: 'One' }]);
    expect(toFieldOptions(undefined)).toEqual([]);
  });

  it('keeps a selected value the options lack', () => {
    expect(withSelected([{ value: 'a', label: 'A' }], ['a', 'z'])).toEqual([{ value: 'a', label: 'A' }, { value: 'z', label: 'z' }]);
  });
});
