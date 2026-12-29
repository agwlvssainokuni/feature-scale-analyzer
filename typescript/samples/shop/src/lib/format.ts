const LOCALE = "ja-JP";

export function formatAmount(amount: number): string {
  return amount.toLocaleString(LOCALE);
}

// もう使っていない。
export function formatDate(date: Date): string {
  return date.toLocaleDateString(LOCALE);
}
