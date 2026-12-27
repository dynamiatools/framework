/** A descriptor field like `contact.email` names a nested value: the server sends and reads it as `{ contact: { email } }`. */
export function getPath(source: unknown, path: string): unknown {
  const record = source as Record<string, unknown> | null | undefined;
  if (!record) return undefined;
  if (path in record) return record[path];
  return path.split('.').reduce<unknown>((value, key) => (value as Record<string, unknown> | null | undefined)?.[key], record);
}

/** Sets a nested value copying the objects along the path, and returns the root key with its new value. */
export function setPath(source: Record<string, unknown>, path: string, value: unknown): [string, unknown] {
  const [root, ...rest] = path.split('.') as [string, ...string[]];
  if (rest.length === 0) {
    source[root] = value;
  } else {
    const child = { ...((source[root] as Record<string, unknown> | null) ?? {}) };
    setPath(child, rest.join('.'), value);
    source[root] = child;
  }
  return [root, source[root]];
}
