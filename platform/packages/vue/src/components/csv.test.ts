import { describe, expect, it } from 'vitest';
import { toCsv } from './csv.js';

describe('toCsv', () => {
  it('separates with ; and quotes what needs it', () => {
    expect(toCsv(['A', 'B'], [['uno', 'con;punto "y coma"'], [-5, null]]))
      .toBe('\u{FEFF}A;B\r\nuno;"con;punto ""y coma"""\r\n-5;');
  });

  it('keeps a text that looks like a formula as text', () => {
    expect(toCsv(['A'], [['=1+1'], ['+1'], ['@a']]).slice(1)).toBe("A\r\n'=1+1\r\n'+1\r\n'@a");
  });
});
