/** 受注 */
export interface Order {
  id: string;
  amount: number;
}

/** 顧客 */
export interface Customer {
  id: string;
  name: string;
}

/** どこからも使っていない型 */
export type Legacy = string;
