/**
 * CSV text for a spreadsheet: `;` separated (what Excel expects where the comma is the decimal mark) with a byte order
 * mark so it reads the accents. A text that a spreadsheet would run as a formula is kept as text.
 */
export function toCsv(headers: string[], rows: unknown[][]): string {
  const cell = (value: unknown): string => {
    let text = value == null ? '' : String(value);
    if (typeof value === 'string' && /^[=+\-@\t\r]/.test(text)) text = `'${text}`;
    return /[";\n\r]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
  };
  return '\u{FEFF}' + [headers, ...rows].map(row => row.map(cell).join(';')).join('\r\n');
}

/** Saves a text as a file of the user. */
export function downloadText(name: string, text: string, type = 'text/csv;charset=utf-8'): void {
  const url = URL.createObjectURL(new Blob([text], { type }));
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
  URL.revokeObjectURL(url);
}
