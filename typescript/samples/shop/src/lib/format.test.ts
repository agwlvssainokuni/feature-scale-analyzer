import { formatAmount } from "./format";

if (formatAmount(1000) !== "1,000") throw new Error("format");
