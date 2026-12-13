const INR_MONTHLY_PRICES = { hobby: 385, pro: 1795 } as const;
const INR_YEARLY_PRICES = { hobby: 4620, pro: 21540 } as const;
export const USD_PRICES = { hobby: 3.99, pro: 18.99 } as const;
export const USD_YEARLY_PRICES = { hobby: 47.88, pro: 227.88 } as const;

export type BillingInterval = 'month' | 'year';
export type PaidPlan = keyof typeof INR_MONTHLY_PRICES;

/** Public pricing is shown in INR by default. */
export function priceLabel(plan: PaidPlan, interval: BillingInterval = 'month'): string {
  const amount = interval === 'year' ? INR_YEARLY_PRICES[plan] : INR_MONTHLY_PRICES[plan];
  return `₹${amount.toLocaleString('en-IN')}`;
}

export function billedNote(interval: BillingInterval = 'month'): string {
  return interval === 'year'
    ? 'Billed yearly in INR through Polar. Cancel anytime.'
    : 'Billed monthly in INR through Polar. Cancel anytime.';
}

export function usdPriceLabel(plan: PaidPlan, interval: BillingInterval = 'month'): string {
  const amount = interval === 'year' ? USD_YEARLY_PRICES[plan] : USD_PRICES[plan];
  return `$${amount.toFixed(2)}`;
}

export function intervalSuffix(interval: BillingInterval = 'month'): string {
  return interval === 'year' ? '/ year' : '/ month';
}

export const OUTSIDE_INDIA_NOTE =
  `Outside India: Hobby is ${usdPriceLabel('hobby')}/month or ` +
  `${usdPriceLabel('hobby', 'year')}/year, and Pro is ${usdPriceLabel('pro')}/month or ` +
  `${usdPriceLabel('pro', 'year')}/year. Polar selects the currency at checkout.`;
