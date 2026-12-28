const FLAT = { border: "none", borderRadius: 0, boxShadow: "none", background: "none", overflow: "visible" };

export const CLERK_APPEARANCE = {
  variables: {
    colorPrimary: "var(--ink)",
    colorPrimaryForeground: "var(--on-ink)",
    colorBackground: "var(--surface)",
    colorForeground: "var(--text)",
    colorMutedForeground: "var(--text2)",
    colorNeutral: "var(--text)",
    colorInput: "var(--bg)",
    colorInputForeground: "var(--text)",
    colorDanger: "var(--danger)",
    colorSuccess: "var(--ok)",
    colorWarning: "var(--ask)",
    fontFamily: "inherit",
  },
  elements: {
    rootBox: { width: "100%" },
    cardBox: { ...FLAT, width: "100%", maxWidth: "100%", "&.cl-signIn-start .cl-header": { display: "none" } },
    card: { ...FLAT, margin: 0, padding: "10px 0 0" },
    footer: { ...FLAT },
  },
};
