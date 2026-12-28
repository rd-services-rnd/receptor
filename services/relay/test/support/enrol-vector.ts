export const ENROL_TEST_VECTOR = {
  challenge: "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
  grant: `user_owner1.${"c".repeat(64)}`,
  account: "owner@example.com",
  statement: `receptor-relay-v1\nenrol\nE9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM\nuser_owner1.${"c".repeat(64)}\nowner@example.com`,
  signature: "UW8dj-N-jkmdQSCL0GiPeWJiVYlh7_bU9HFcgcR56f1foWwzRukPeISKDmB25DKRkWYNWdoDG4bVKu2fTH5-LQ",
} as const;
