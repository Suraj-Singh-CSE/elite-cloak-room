const wholeRupees = new Intl.NumberFormat("en-IN", {
  style: "currency",
  currency: "INR",
  maximumFractionDigits: 0,
});
const rupeesAndPaise = new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR" });

/** 149900 becomes "₹1,499". Paise are shown only when there are any: 149950 becomes "₹1,499.50". */
export function formatRupees(paise: number): string {
  if (!Number.isSafeInteger(paise)) {
    throw new RangeError(`Expected a whole number of paise, but got ${paise}`);
  }
  return (paise % 100 === 0 ? wholeRupees : rupeesAndPaise).format(paise / 100);
}
