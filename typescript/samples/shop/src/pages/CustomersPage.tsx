import { useState } from "react";
import { ListView } from "../components/ListView";
import { fetchJson } from "../lib/api";
import { t } from "../lib/translate";
import type { Customer } from "../types/models";

/** 顧客の一覧 */
export function CustomersPage() {
  const [customers, setCustomers] = useState<Customer[]>([]);
  const reload = async () => setCustomers(await fetchCustomers());
  return <ListView title={t("customers.title")} items={customers} render={renderCustomer} onReload={reload} />;
}

function renderCustomer(customer: Customer) {
  return <li>{customer.name}</li>;
}

function fetchCustomers(): Promise<Customer[]> {
  return fetchJson("/api/customers");
}
