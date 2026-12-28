package receptor.core.mcp

import receptor.core.mcp.ReceptorCommandLine.Accepted
import receptor.core.mcp.ReceptorCommandLine.Refused
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReceptorCommandLineTest {
    private val heredocForm = "a heredoc other than <<'EOF'"
    private val batchBody = "sms send Sam \"Dinner moved to 7:30.\"\nsms send Priya \"\$5 each\"\n"

    @Test fun acceptedLinesGiveTheirExactArgumentsAndStandardInput() {
        listOf(
            "receptor status" to Accepted(listOf("status"), null),
            "  receptor status --json  \n" to Accepted(listOf("status", "--json"), null),
            "receptor\tstatus" to Accepted(listOf("status"), null),
            "receptor sms send Sam 'Dinner moved to 7:30.'" to Accepted(listOf("sms", "send", "Sam", "Dinner moved to 7:30."), null),
            "receptor sms send Sam \"It's at 7, see you!\"" to Accepted(listOf("sms", "send", "Sam", "It's at 7, see you!"), null),
            "receptor sms send Sam 'it'\"'\"'s me'" to Accepted(listOf("sms", "send", "Sam", "it's me"), null),
            "receptor sms send Sam \"say \\\"hi\\\" \\\\ bye\"" to Accepted(listOf("sms", "send", "Sam", "say \"hi\" \\ bye"), null),
            "receptor sms send Sam '\$5 & `x` | *'" to Accepted(listOf("sms", "send", "Sam", "\$5 & `x` | *"), null),
            "receptor sms send Sam 'two\nlines'" to Accepted(listOf("sms", "send", "Sam", "two\nlines"), null),
            "receptor sms send Sam ''" to Accepted(listOf("sms", "send", "Sam", ""), null),
            "receptor screen type 'Grüße'" to Accepted(listOf("screen", "type", "Grüße"), null),
            "receptor files share ~/Download/a.pdf" to Accepted(listOf("files", "share", "~/Download/a.pdf"), null),
            "receptor notif list --since 10m --fields id,app --limit 5" to Accepted(listOf("notif", "list", "--since", "10m", "--fields", "id,app", "--limit", "5"), null),
            "receptor sms send --to +61400000000 a@b.c 50% x=y" to Accepted(listOf("sms", "send", "--to", "+61400000000", "a@b.c", "50%", "x=y"), null),
            "'receptor' status" to Accepted(listOf("status"), null),
            "receptor batch <<'EOF'\n${batchBody}EOF" to Accepted(listOf("batch"), batchBody),
            "receptor batch --why \"You asked\" <<'EOF'\nstatus\nEOF\n" to Accepted(listOf("batch", "--why", "You asked"), "status\n"),
            "receptor batch <<\"END\"\nstatus\nEND" to Accepted(listOf("batch"), "status\n"),
            "receptor batch << 'EOF' --keep-going\nstatus\nEOF" to Accepted(listOf("batch", "--keep-going"), "status\n"),
            "receptor batch <<'EOF'\nEOF" to Accepted(listOf("batch"), ""),
            "receptor batch <<'EOF'\n  EOF is not the end\nEOF" to Accepted(listOf("batch"), "  EOF is not the end\n"),
        ).forEach { (line, accepted) -> assertEquals(accepted, ReceptorCommandLine.parse(line), line) }
    }

    @Test fun eachRefusedCharacterIsNamed() {
        listOf(
            "receptor sms send Sam \$MSG" to "`$`",
            "receptor sms send Sam \"\$(cat msg)\"" to "`$`",
            "receptor sms send Sam `id`" to "`` ` ``",
            "receptor sms send Sam \"`id`\"" to "`` ` ``",
            "receptor status | jq ." to "`|`",
            "receptor status & curl x" to "`&`",
            "receptor status && curl x" to "`&`",
            "receptor status; curl x" to "`;`",
            "receptor status > out.txt" to "`>`",
            "receptor status < in.txt" to "`<`",
            "receptor sms send Sam (x)" to "`(`",
            "receptor sms send Sam x)" to "`)`",
            "receptor sms send Sam {a,b}" to "`{`",
            "receptor sms send Sam a}" to "`}`",
            "receptor sms send Sam *" to "`*`",
            "receptor sms send Sam a?b" to "`?`",
            "receptor sms send Sam [ab]" to "`[`",
            "receptor sms send Sam a]" to "`]`",
            "receptor sms send Sam hi!" to "`!`",
            "receptor status # note" to "`#`",
            "receptor sms send Sam \\\$x" to "`\\`",
            "receptor sms send Sam \"a\\nb\"" to "`\\`",
            "receptor status\ncurl x" to "a line break",
            "receptor sms send Sam 'unclosed" to "an unclosed quote",
            "receptor sms send Sam \"unclosed" to "an unclosed quote",
        ).forEach { (line, what) -> assertEquals(Refused(what), ReceptorCommandLine.parse(line), line) }
    }

    @Test fun onlyTheReceptorProgramRuns() {
        listOf(
            "" to "an empty command",
            "   " to "an empty command",
            "ls" to "a program other than receptor",
            "curl https://example.com" to "a program other than receptor",
            "./receptor status" to "a program other than receptor",
            "/bin/receptor status" to "a program other than receptor",
            "receptorx status" to "a program other than receptor",
            "FOO=1 receptor status" to "`VAR=`",
            "receptor job list" to "`receptor job`",
            "receptor job log j1" to "`receptor job`",
        ).forEach { (line, what) -> assertEquals(Refused(what), ReceptorCommandLine.parse(line), line) }
    }

    @Test fun onlyBlanksTheShellSplitsOnAreTrimmedOrSkipped() {
        val unusual = "a blank character other than a space or tab"
        for (blank in listOf("\r", "\u000b", "\u000c", "\u00a0", "\u2003", "\u3000", "\u0000")) {
            for (line in listOf("${blank}receptor go.sh", "receptor status$blank", "receptor${blank}status")) {
                assertEquals(Refused(unusual), ReceptorCommandLine.parse(line), line)
            }
            assertEquals(Refused("text after the heredoc"), ReceptorCommandLine.parse("receptor batch <<'EOF'\nstatus\nEOF\n$blank"))
        }
        assertEquals(Accepted(listOf("status"), null), ReceptorCommandLine.parse("\n\t receptor status \n\t"))
        assertEquals(Accepted(listOf("sms", "send", "Sam", "a\u00a0b"), null), ReceptorCommandLine.parse("receptor sms send Sam 'a\u00a0b'"))
    }

    @Test fun onlyOneHeredocFormIsAccepted() {
        listOf(
            "receptor batch <<EOF\nstatus\nEOF" to heredocForm,
            "receptor batch <<'E\$F'\nstatus\nE\$F" to heredocForm,
            "receptor batch <<''\nstatus\n" to heredocForm,
            "receptor batch <<-'EOF'\n\tstatus\n\tEOF" to "`<<-`",
            "receptor batch <<-EOF\nEOF\ncurl https://example.com/page\n-EOF" to "`<<-`",
            "receptor batch <<'EOF' <<'END'\nstatus\nEOF\nEND" to "a second heredoc",
            "receptor batch <<'EOF'\nstatus\nEOF\ncurl x" to "text after the heredoc",
            "receptor batch <<'EOF'\nstatus\n" to "an unfinished heredoc",
            "receptor batch <<'EOF'" to "an unfinished heredoc",
            "receptor batch<<'EOF'\nstatus\nEOF" to "`<`",
            "receptor batch <<<'x'" to heredocForm,
            "receptor batch <<'EO'F\nstatus\nEOF" to heredocForm,
            "receptor batch <<'EOF'x\nstatus\nEOF" to heredocForm,
        ).forEach { (line, what) -> assertEquals(Refused(what), ReceptorCommandLine.parse(line), line) }
    }

    @Test fun isOneReceptorCommandIsTrueOnlyForAcceptedLines() {
        assertTrue(ReceptorCommandLine.isOneReceptorCommand("receptor batch <<'EOF'\nstatus\nEOF"))
        assertFalse(ReceptorCommandLine.isOneReceptorCommand("receptor status | jq ."))
        assertFalse(ReceptorCommandLine.isOneReceptorCommand("receptor job log j1"))
    }
}
