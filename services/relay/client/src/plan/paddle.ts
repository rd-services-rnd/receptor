import type { Checkout } from "../../../src/api/owner-api.ts";

const CHECKOUT_COMPLETED = "checkout.completed";
const SANDBOX = "sandbox";

interface Paddle {
  Environment: { set: (environment: string) => void };
  Initialize: (options: { token: string; eventCallback: (event: { name?: string } | undefined) => void }) => void;
  Checkout: { open: (options: { items: { priceId: string; quantity: number }[]; customData: Record<string, string>; settings: { displayMode: string; locale: string } }) => void };
}

declare global {
  interface Window {
    Paddle?: Paddle;
  }
}

function loadScript(url: string): Promise<boolean> {
  return new Promise((resolve) => {
    const script = document.createElement("script");
    script.src = url;
    script.onload = () => resolve(true);
    script.onerror = () => {
      console.warn("Checkout script unavailable");
      resolve(false);
    };
    document.head.append(script);
  });
}

export async function startPaddle({ scriptUrl, environment, clientToken }: Checkout, onPaid: () => void): Promise<boolean> {
  const isLoaded = window.Paddle !== undefined || await loadScript(scriptUrl);
  const paddle = window.Paddle;
  if (!isLoaded || paddle === undefined) return false;
  if (environment === SANDBOX) paddle.Environment.set(environment);
  paddle.Initialize({ token: clientToken, eventCallback: (event) => { if (event?.name === CHECKOUT_COMPLETED) onPaid(); } });
  return true;
}

export function openCheckout({ customData }: Checkout, priceId: string): void {
  window.Paddle?.Checkout.open({ items: [{ priceId, quantity: 1 }], customData, settings: { displayMode: "overlay", locale: "en" } });
}
