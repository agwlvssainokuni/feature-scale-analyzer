type Texts = { [key: string]: string | Texts };

let registered: Texts = {};

export function registerTexts(texts: Texts): void {
  registered = texts;
}

/** 鍵の文言を引く。 */
export function t(key: string): string {
  let value: string | Texts | undefined = registered;
  for (const name of key.split(".")) value = typeof value === "object" ? value[name] : undefined;
  return typeof value === "string" ? value : key;
}
