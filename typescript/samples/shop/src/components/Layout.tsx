import { Outlet } from "react-router";
import { t } from "../lib/translate";

// 全部の画面の枠。どの機能の画面からも呼ばない。
export function Layout() {
  return (
    <main>
      <nav>{t("orders.title")}</nav>
      <Outlet />
    </main>
  );
}
