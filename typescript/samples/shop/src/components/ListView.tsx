import type { ReactNode } from "react";

interface Props<T> {
  title: string;
  items: T[];
  render: (item: T) => ReactNode;
  onReload: () => void;
}

/** 一覧の画面で共通に使う部品。 */
export function ListView<T>({ title, items, render, onReload }: Props<T>) {
  return (
    <section>
      <h1>{title}</h1>
      <button onClick={() => onReload()}>更新</button>
      <ul>{items.map((item) => render(item))}</ul>
    </section>
  );
}
