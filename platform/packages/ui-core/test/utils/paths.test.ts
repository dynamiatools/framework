import { describe, expect, it } from 'vitest';
import { getPath, setPath } from '../../src/utils/paths.js';

describe('nested field paths', () => {
  it('writes a dotted field as a nested object and reads it back', () => {
    const original = { city: 'Cali' };
    const values: Record<string, unknown> = { contact: original };

    setPath(values, 'contact.email', 'a@b.co');

    expect(values).toEqual({ contact: { city: 'Cali', email: 'a@b.co' } });
    expect(original).toEqual({ city: 'Cali' });
    expect(getPath(values, 'contact.email')).toBe('a@b.co');
    expect(getPath({}, 'contact.email')).toBeUndefined();
  });
});
