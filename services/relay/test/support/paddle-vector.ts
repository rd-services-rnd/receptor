import { createHmac } from "node:crypto";

export const MADE_UP_ENDPOINT_SECRET = "made-up-endpoint-secret";
export const MADE_UP_ACCOUNT_KEY = "made-up-account-key";
export const OWNER_ACCOUNT = "user_owner1";
export const OWNER_TAG = "594e5fd4330fa59eba7fdce3d22d13b4ff216cdbfcb96f070901d8fc42c2a671";
export const SIGNED_AT_SECONDS = 1_794_877_323;
export const SIGNED_AT_MS = SIGNED_AT_SECONDS * 1000;

export const CREATED_BODY = `{"event_id":"evt_01jd0000000000000000000001","event_type":"subscription.created","occurred_at":"2026-11-17T01:02:03.456789Z","notification_id":"ntf_01jd0000000000000000000001","data":{"id":"sub_01jd0000000000000000000001","status":"active","items":[{"price":{"id":"pri_01jd000000000000000000prom"},"quantity":1}],"custom_data":{"receptor_account":"user_owner1","receptor_account_tag":"594e5fd4330fa59eba7fdce3d22d13b4ff216cdbfcb96f070901d8fc42c2a671"}}}`;
export const CREATED_SIGNATURE = "ts=1794877323;h1=3a6e6db7f103e94ae0eb141156aef2deda50c65b6fbbfcafcf7413d930542b9d";

export const PAID_LIMITS = { PLUS_REQUESTS_PER_DAY: "3000", PLUS_BYTES_PER_MONTH: "5000000000", PRO_REQUESTS_PER_DAY: "20000", PRO_BYTES_PER_MONTH: "25000000000" };

export const PRICE_IDS = {
  PADDLE_PLUS_MONTHLY_PRICE_ID: "pri_01jd00000000000000000plusm",
  PADDLE_PLUS_YEARLY_PRICE_ID: "pri_01jd00000000000000000plusy",
  PADDLE_PRO_MONTHLY_PRICE_ID: "pri_01jd000000000000000000prom",
  PADDLE_PRO_YEARLY_PRICE_ID: "pri_01jd000000000000000000proy",
};

export const SANDBOX_CHECKOUT = {
  CHECKOUT_ENABLED: "true", PADDLE_ENVIRONMENT: "sandbox", PADDLE_CLIENT_TOKEN: "test_0123456789abcdef0123456789a",
  ...PRICE_IDS, BILLING_ACCOUNT_KEY: MADE_UP_ACCOUNT_KEY, ...PAID_LIMITS,
};

export interface EventFields {
  eventId?: string;
  type?: string;
  occurredAt?: string;
  status?: string;
  subscriptionId?: unknown;
  customData?: unknown;
  items?: unknown;
}

export function buildEventBody(fields: EventFields = {}): string {
  return JSON.stringify({
    event_id: fields.eventId ?? "evt_01jd0000000000000000000002",
    event_type: fields.type ?? "subscription.updated",
    occurred_at: fields.occurredAt ?? "2026-11-17T01:02:03.456Z",
    notification_id: "ntf_01jd0000000000000000000002",
    data: {
      id: "subscriptionId" in fields ? fields.subscriptionId : "sub_01jd0000000000000000000001",
      status: fields.status ?? "active",
      items: "items" in fields ? fields.items : [{ price: { id: PRICE_IDS.PADDLE_PRO_MONTHLY_PRICE_ID }, quantity: 1 }],
      custom_data: "customData" in fields ? fields.customData : { receptor_account: OWNER_ACCOUNT, receptor_account_tag: OWNER_TAG },
    },
  });
}

export function signBody(body: string | Uint8Array, atSeconds = SIGNED_AT_SECONDS, secret = MADE_UP_ENDPOINT_SECRET): string {
  return `ts=${atSeconds};h1=${createHmac("sha256", secret).update(`${atSeconds}:`).update(body).digest("hex")}`;
}
