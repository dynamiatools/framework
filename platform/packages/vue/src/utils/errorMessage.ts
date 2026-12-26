/** What to show the user for a thrown value: the message of an Error, without the class name `String(e)` puts first. */
export function errorMessage(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}
