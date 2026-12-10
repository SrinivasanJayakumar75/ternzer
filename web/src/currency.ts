const INR_PRICES = { hobby: 385, pro: 1795 } as const;
export const USD_PRICES = { hobby: 4.99, pro: 21.99 } as const;

export type PaidPlan = keyof typeof INR_PRICES;

/** Public pricing is shown in INR by default. */
export function priceLabel(plan: PaidPlan): string {
  return `₹${INR_PRICES[plan].toLocaleString('en-IN')}`;
}

export function billedNote(): string {
  return 'Billed monthly in INR through Polar. Cancel anytime.';
}

export function usdPriceLabel(plan: PaidPlan): string {
  return `$${USD_PRICES[plan].toFixed(2)}`;
}

export const OUTSIDE_INDIA_NOTE =
  `Outside India: Hobby is ${usdPriceLabel('hobby')}/month and Pro is ` +
  `${usdPriceLabel('pro')}/month. Polar selects the currency at checkout.`;
