package receptor.conventions

import kotlin.test.assertTrue

val tree: SourceTree by lazy { SourceTree.fromSystemProperty() }

fun requireFound(what: String, count: Int, atLeast: Int) =
    assertTrue(count >= atLeast, "Found $count $what, expected at least $atLeast: has a folder moved?")
