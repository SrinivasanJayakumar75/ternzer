export type DisplayCurrency = 'inr' | 'usd';

const INR_PRICES = { hobby: 385, pro: 1795 } as const;
const USD_PRICES = { hobby: 4.99, pro: 21.99 } as const;

/**
 * Best-effort client-side currency. Polar makes the authoritative choice from
 * the customer IP at checkout; this keeps the marketing and billing UI aligned.
 */
export function displayCurrency(): DisplayCurrency {
  if (typeof window === 'undefined') return 'inr';
  const timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone || '';
  const language = (navigator.language || '').toLowerCase();
  if (timeZone === 'Asia/Kolkata' || language === 'en-in' || language === 'hi-in') return 'inr';
  return 'usd';
}

export function priceLabel(
  plan: keyof typeof INR_PRICES,
  currency: DisplayCurrency = displayCurrency(),
): string {
  if (currency === 'inr') {
    return `₹${INR_PRICES[plan].toLocaleString('en-IN')}`;
  }
  return `$${USD_PRICES[plan].toFixed(2)}`;
}

export function billedNote(currency: DisplayCurrency = displayCurrency()): string {
  return `Billed monthly in ${currency === 'inr' ? 'INR' : 'USD'} through Polar. Cancel anytime.`;
}
