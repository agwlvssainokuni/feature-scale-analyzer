import type { Order } from "../types/models";

type Column = (order: any) => string;

/** 受注を CSV にする。 */
export function toCsv(orders: Order[], columns: Column[], escape: any): string {
  return orders.map((order) => columns.map((column) => escape(column(order))).join(",")).join("\n");
}
