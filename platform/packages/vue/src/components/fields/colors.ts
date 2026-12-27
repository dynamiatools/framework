/** The list of `tools.dynamia.zk.ui.Colorbox` (dynamia-zk-addons): these strings are what gets stored */
export const COLORS = ('white black red blue green yellow '
  + '#B71C1C #F44336 #E57373 #FFCDD2 #880E4F #E91E63 #F06292 #F8BBD0 #4A148C #9C27B0 #BA68C8 #E1BEE7 '
  + '#311B92 #673AB7 #9575CD #D1C4E9 #1A237E #3F51B5 #7986CB #C5CAE9 #0D47A1 #2196F3 #64B5F6 #BBDEFB '
  + '#1B5E20 #4CAF50 #81C784 #C8E6C9 #33691E #8BC34A #AED581 #DCEDC8 #F57F17 #FFEB3B #FFF176 #FFF9C4 '
  + '#E65100 #FF9800 #FFB74D #FFE0B2 #BF360C #FF5722 #FF8A65 #FFCCBC #263238 #607D8B #90A4AE #CFD8DC '
  + '#212121 #9E9E9E #E0E0E0 #F5F5F5').split(' ');

const DARK_NAMES = new Set(['black', 'red', 'blue', 'green']);

/** The option painted with its colour, with a text that reads on it */
export function optionStyle(color: string): { backgroundColor: string; color: string } {
  const hex = /^#([0-9a-f]{6})$/i.exec(color)?.[1];
  const [r, g, b] = [0, 2, 4].map(i => parseInt(hex?.slice(i, i + 2) ?? 'ff', 16)) as [number, number, number];
  const dark = hex ? r * 0.299 + g * 0.587 + b * 0.114 < 140 : DARK_NAMES.has(color.toLowerCase());
  return { backgroundColor: color, color: dark ? '#ffffff' : '#000000' };
}
