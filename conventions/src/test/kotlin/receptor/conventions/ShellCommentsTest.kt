package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class ShellCommentsTest {
    private fun bodies(source: String) = ShellComments.parse(source).map { it.body }

    @Test fun `finds hash comments with their lines`() {
        val found = ShellComments.parse("#!/usr/bin/env bash\n# one\nx=1 # two")
        assertEquals(listOf(1, 2, 3), found.map { it.firstLine })
        assertEquals(listOf("!/usr/bin/env bash", "one", "two"), found.map { it.body })
    }

    @Test fun `reads hashes inside words, expansions and quotes as code`() {
        assertEquals(emptyList(), bodies("n=\${#list[@]}\necho \$# a#b\necho '# no' \"# no \\\" # no\"\nurl=http://x/#frag"))
    }

    @Test fun `reads a hash after a separator as a comment`() {
        assertEquals(listOf("yes"), bodies("true;# yes"))
    }

    @Test fun `reads arithmetic shifts as code, not heredocs`() {
        assertEquals(listOf("after"), bodies("n=$((1 << 4)); (( m = x << y ))\n# after"))
    }

    @Test fun `skips escaped-word heredocs and indented closing words`() {
        assertEquals(listOf("after"), bodies("cat <<\\EOF\n# body\nEOF\n# after"))
        assertEquals(listOf("after"), bodies("  run: |\n    cat <<EOF\n    # body\n    EOF\n# after"))
    }

    @Test fun `reads quotes inside ANSI-C strings and command substitutions as code`() {
        assertEquals(emptyList(), bodies("a=$'it\\'s # no'\nb=\"$(echo \"a #b\")\""))
    }

    @Test fun `skips heredoc bodies but not here-strings`() {
        val source = "cat <<'EOF'\n# not a comment\nEOF\nread -ra t <<<\"\$all\" # yes\ncat <<-END\n\t# no\n\tEND\n# after"
        assertEquals(listOf("yes", "after"), bodies(source))
    }
}
