package receptor.conventions

enum class BannedComment(val pattern: Regex, override val why: String) : BannedRule {
    DATE(
        Regex("""\b\d{1,2} (Jan(uary)?|Feb(ruary)?|Mar(ch)?|Apr(il)?|May|June?|July?|Aug(ust)?|Sep(t(ember)?)?|Oct(ober)?|Nov(ember)?|Dec(ember)?)\b( \d{4})?|\b20\d\d-\d\d-\d\d\b|\b(Jan(uary)?|Feb(ruary)?|Mar(ch)?|Apr(il)?|May|June?|July?|Aug(ust)?|Sep(t(ember)?)?|Oct(ober)?|Nov(ember)?|Dec(ember)?) 20\d\d\b"""),
        "Dates a comment. The next reader can't tell what was true then.",
    ),
    TICKET(
        Regex("""(?<![\w&])#\d{1,5}\b(?![0-9A-Fa-f])|\bPR\b|\bpull request\b|/pull/\d+|/issues/\d+"""),
        "Points at a PR or issue outside the code.",
    ),
    SPEC_SECTION(
        Regex("""\((D|F)\d+\)|\bdocs/[\w/.-]+|\bspec\.md\b"""),
        "Points at a section of a document. Put the rule in a name or a test.",
    ),
    HISTORY(
        Regex("""\b(previously|was changed|we changed|as asked|as requested|per (the )?(owner|request))\b""", RegexOption.IGNORE_CASE),
        "Narrates history or a request instead of stating what the code does.",
    ),
    REVIEW(
        Regex("""\b(review round|reviewer|code review)\b""", RegexOption.IGNORE_CASE),
        "Refers to a review. The code should stand without it.",
    ),
    TASK_MARKER(
        Regex("""\b(TODO|FIXME|HACK)\b"""),
        "A real task is an issue, not a comment.",
    ),
    DEVICE(
        Regex("""\bPixel \d+\b|\b[\w-]+\.ts\.net\b""", RegexOption.IGNORE_CASE),
        "Names a personal machine or network. Keep personal details out of the code.",
    ),
    CODE(
        Regex(
            "^\\s*(" + listOf(
                """(val|var)\s+\w+(\s*:\s*[\w<>?, ]+)?\s*=.*""",
                """(fun\s+)?[\w.]+\(.*\)\s*[{;]?""",
                """import\s+[\w.*]+""",
                """return\s+[\w.]+(\(.*\))?""",
                """[\w.]+(\s*,\s*[\w.]+)*\s*:=\s*\S.*""",
                """func\s+(\([^)]*\)\s*)?\w+\s*\(.*""",
                """(if|for|switch)\s+.*\{""",
                """(const|let|var)\s+[\w{}\[\], ]+(\s*:\s*[^=]+)?\s*=\s*\S.*""",
                """(export\s+)?(async\s+)?function\s+\w+\s*\(.*""",
                """import\s+.+\s+from\s+["'].*["'];?""",
                """(export\s+|local\s+)?[A-Za-z_]\w*=\S*""",
                """(if|while)\s+\[\[?.*\]\]?;\s*(then|do)""",
                """(fi|done|esac)""",
            ).joinToString("|") + ")\\s*$",
        ),
        "Commented-out code. Delete it; git keeps it.",
    ),
    ;

    override fun matches(comment: Comment): Boolean {
        if (this == CODE) return isCommentedOutCode(comment)
        return pattern.containsMatchIn(comment.body)
    }

    private fun isCommentedOutCode(comment: Comment): Boolean {
        if (comment.kind == Comment.Kind.XML) return false
        val lines = comment.body.lines().filter(String::isNotBlank)
        return lines.isNotEmpty() && lines.all { pattern.containsMatchIn(it) }
    }
}
