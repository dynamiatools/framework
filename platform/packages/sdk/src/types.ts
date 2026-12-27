// ─── Core client configuration ───────────────────────────────────────────────

export interface DynamiaClientConfig {
  /** Base URL of your Dynamia Platform instance, e.g. https://app.example.com */
  baseUrl: string;
  /**
   * Base path of the navigation REST resources (CRUD and config pages), `/api` by default. A same-origin frontend that signs
   * in with the web session points it at the path the server publishes them under for that session.
   */
  restBasePath?: string;
  /** Bearer / JWT access token */
  token?: string;
  /** HTTP Basic username */
  username?: string;
  /** HTTP Basic password */
  password?: string;
  /** Forward cookies on cross-origin requests */
  withCredentials?: boolean;
  /**
   * Fetch CORS mode.
   * - `'cors'` (default) – normal cross-origin requests with CORS headers.
   * - `'no-cors'` – skips CORS preflight; response will be opaque (no body access).
   * - `'same-origin'` – only allow same-origin requests.
   */
  corsMode?: RequestMode;
  /** Custom fetch implementation (useful for Node.js or tests) */
  fetch?: typeof fetch;
}

