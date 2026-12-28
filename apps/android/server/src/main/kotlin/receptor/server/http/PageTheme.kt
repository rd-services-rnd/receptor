package receptor.server.http

internal object PageTheme {
    const val LIGHT_TOKENS = """--bg:#F0F0F0;--surface:#FFFFFF;--divider:#E2E2E2;--text:#1B1B1B;--text2:#5E5E5E;--ink:#1B1B1B;--on-ink:#FFFFFF;--ok:#1B7F4B;color-scheme:light"""
    const val DARK_TOKENS = """--bg:#1B1B1B;--surface:#242424;--divider:#363636;--text:#F0F0F0;--text2:#ABABAB;--ink:#F0F0F0;--on-ink:#1B1B1B;--ok:#7BD9A4;color-scheme:dark"""
    const val FACE = """"Google Sans",system-ui,-apple-system,"Segoe UI",Roboto,"Noto Sans",Arial,sans-serif"""
    const val RECEPTOR_MARK = """<svg viewBox="24 24 60 60" aria-hidden="true"><path class="mark-ring" d="M73.13 48.15A20 20 0 1 1 59.85 34.87"/><circle class="mark-dot" cx="68.14" cy="39.86" r="7"/></svg>"""
    const val MARK_STYLE = """.mark-ring{fill:none;stroke:currentColor;stroke-width:6}.mark-dot{fill:var(--ok)}"""
}
