export interface FakePaddle {
  environment: string | null;
  initialized: { token: string; eventCallback: (event: { name: string }) => void } | null;
  opened: unknown[];
  Environment: { set(environment: string): void };
  Initialize(options: { token: string; eventCallback: (event: { name: string }) => void }): void;
  Checkout: { open(options: unknown): void };
}

export function buildFakePaddle(): FakePaddle {
  const paddle: FakePaddle = {
    environment: null,
    initialized: null,
    opened: [],
    Environment: { set: (environment) => { paddle.environment = environment; } },
    Initialize: (options) => { paddle.initialized = options; },
    Checkout: { open: (options) => { paddle.opened.push(options); } },
  };
  return paddle;
}
