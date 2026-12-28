package app.receptor.broker

import android.content.ContentResolver
import app.receptor.broker.phone.buildContentQuery
import receptor.core.cli.ContentQueryInput
import receptor.core.cli.Args
import receptor.core.cli.Opt

internal object ContentQueryChecks {
    private fun accepts(text: String) = ContentQueryInput.parse(Args.parse(listOf(text), emptyList())) {}.uri.isSuccess

    private fun query(args: Args, limit: Int) = buildContentQuery(ContentQueryInput.parse(args) {}, limit)

    fun verify() {
        val accepted = listOf("content:", "content://", "content:relative", "content://contacts", "content://a/%bad", "content:#fragment:extra", "content:\u0000value", "content://user:password@host/path")
        val rejected = listOf("", "contacts", "Content://contacts", " content://contacts", "content", "content/://contacts", "#content:example", "https://contacts")
        accepted.forEach { check(accepts(it)) }
        rejected.forEach { check(!accepts(it)) }
        val options = listOf("where", "arg", "sort").map { Opt(it, "VALUE", "") }
        val empty = query(Args.parse(emptyList(), options), 100)
        check(empty.keySet() == setOf(ContentResolver.QUERY_ARG_LIMIT))
        check(empty.getInt(ContentResolver.QUERY_ARG_LIMIT) == 100)
        val full = query(Args.parse(listOf("--where= x > ? ", "--arg=", "--arg=one", "--sort="), options), 7)
        check(full.keySet() == setOf(ContentResolver.QUERY_ARG_LIMIT, ContentResolver.QUERY_ARG_SQL_SELECTION, ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, ContentResolver.QUERY_ARG_SQL_SORT_ORDER))
        check(full.getString(ContentResolver.QUERY_ARG_SQL_SELECTION) == " x > ? ")
        check(full.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS)?.toList() == listOf("", "one"))
        check(full.getString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER) == "")
        check(full.getInt(ContentResolver.QUERY_ARG_LIMIT) == 7)
    }
}
