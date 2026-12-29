const BASE = "";

/** JSON を読み込む。 */
export async function fetchJson<T>(path: string): Promise<T> {
  const response = await fetch(BASE + path);
  if (!response.ok) throw new HttpError(response.status);
  return (await response.json()) as T;
}

export class HttpError extends Error {
  readonly status: number;

  constructor(status: number) {
    super(`HTTP ${status}`);
    this.status = status;
  }
}
