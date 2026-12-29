import { useState } from "react";
import { ListView } from "../components/ListView";
import { fetchJson } from "../lib/api";
import { formatAmount } from "../lib/format";
import { t } from "../lib/translate";
import type { Order } from "../types/models";

/** 受注の一覧 */
export function OrdersPage() {
  const [orders, setOrders] = useState<Order[]>([]);
  const reload = async () => setOrders(await fetchOrders());

  if (orders.length === 0) return <p>{t("orders.empty")}</p>;
  return <ListView title={t("orders.title")} items={orders} render={renderOrder} onReload={reload} />;
}

function renderOrder(order: Order) {
  return <li>{formatAmount(order.amount)}</li>;
}

function fetchOrders(): Promise<Order[]> {
  return fetchJson("/api/orders");
}
// 末尾のコメントは、どこにも帰属しない。
