package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class SystemCallbackConventionTest {
    private val mainThreadDelegateMethod = Regex("""\bfunc\s+(?:application|scene|windowScene|userNotificationCenter)\s*\(""")
    private val asyncAfterParameters = Regex("""\s*async\b""")
    private val continuation = Regex("""\bwith(?:Checked|Unsafe)(?:Throwing)?Continuation(?:\([^)]*\))?\s*\{\s*(?:\(\s*)?(\w+)[^\n]*\bin\b""")
    private val controlFlow = Regex("""^(?:\}\s*)?(?:if|guard|else|for|while|switch|do|catch|defer)\b|\belse\s*$""")

    private val shippedFolder = Regex("""^apps/ios/(?:ReceptorApple|ReceptorWidgets|Sources)/""")

    private fun listShippedFiles() =
        tree.filesWithExtension(ModuleFolder.IOS.moduleName, "swift").filter { shippedFolder.containsMatchIn(it.path) }

    private fun findClosing(text: String, openIndex: Int, open: Char, close: Char): Int {
        var depth = 0
        for (index in openIndex until text.length) {
            if (text[index] == open) depth++
            if (text[index] == close && --depth == 0) return index
        }
        return text.lastIndex
    }

    private fun listAsyncDelegateMethods(source: String): List<String> =
        mainThreadDelegateMethod.findAll(source).filter { method ->
            asyncAfterParameters.matchesAt(source, findClosing(source, method.range.last, '(', ')') + 1)
        }.map { it.value }.toList()

    private fun isClosure(source: String, braceIndex: Int): Boolean =
        !controlFlow.containsMatchIn(source.substring(0, braceIndex).substringAfterLast('\n').trim())

    private fun isInsideCallback(source: String, blockStart: Int, index: Int): Boolean =
        (blockStart + 1 until index).any { brace ->
            source[brace] == '{' && findClosing(source, brace, '{', '}') > index && isClosure(source, brace)
        }

    private fun countUnguardedAnswers(source: String): Int = continuation.findAll(source).sumOf { wait ->
        val start = source.indexOf('{', wait.range.first)
        val block = start..findClosing(source, start, '{', '}')
        Regex("""\b${wait.groupValues[1]}\.resume\b""").findAll(source).count { resume ->
            resume.range.first in block && isInsideCallback(source, start, resume.range.first)
        }
    }

    @Test fun `iPhone app delegates answer iOS through its completion handler`() {
        val files = listShippedFiles()
        requireFound("delegate methods", files.sumOf { mainThreadDelegateMethod.findAll(it.text).count() }, 6)
        assertEquals(emptyList(), files.flatMap { file -> listAsyncDelegateMethods(file.text).map { "${file.path}: $it" } })
    }

    @Test fun `iPhone code waits for a system callback through FirstAnswer`() {
        val files = listShippedFiles()
        requireFound("continuations", files.sumOf { continuation.findAll(it.text).count() }, 8)
        assertEquals(emptyList(), files.filter { countUnguardedAnswers(it.text) > 0 }.map { it.path })
    }

    @Test fun `an async delegate method is found and a completion handler is not mistaken for one`() {
        val async = listOf(
            "nonisolated func userNotificationCenter(\n    _ center: UNUserNotificationCenter,\n    didReceive response: UNNotificationResponse\n) async {",
            "func application(_ a: UIApplication, didReceiveRemoteNotification u: [AnyHashable: Any]) async -> UIBackgroundFetchResult {",
            "func scene(_ scene: UIScene, open: Set<URL>) async {",
            "func windowScene(_ scene: UIWindowScene, performActionFor item: UIApplicationShortcutItem) async -> Bool {",
        )
        val handled = listOf(
            "func application(_ a: UIApplication, didReceiveRemoteNotification u: [AnyHashable: Any], fetchCompletionHandler done: @escaping (UIBackgroundFetchResult) -> Void) {",
            "func application(_ a: UIApplication, work: @escaping () async -> Void) {",
            "func urlSession(_ session: URLSession, task: URLSessionTask) async -> URLRequest? {",
            "func applicationState() async -> Int {",
        )
        assertEquals(async, (async + handled).filter { listAsyncDelegateMethods(it).isNotEmpty() })
    }

    @Test fun `an answer passed straight from a callback is found and a stored or immediate one is not`() {
        val unguarded = listOf(
            "await withCheckedContinuation { continuation in\n    task.sendPing { error in\n        continuation.resume(returning: error)\n    }\n}",
            "await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in\n    ask { continuation.resume() }\n}",
            "try await withCheckedThrowingContinuation { waiting in\n    load { data in\n        guard let data else {\n            waiting.resume(returning: nil)\n            return\n        }\n    }\n}",
        )
        val guarded = listOf(
            "await withCheckedContinuation { continuation in\n    waiters[id] = continuation\n    Task { await self.end(id) }\n}",
            "await withCheckedContinuation { continuation in\n    if isDone {\n        continuation.resume()\n        return\n    }\n    waiter = continuation\n}",
            "await withCheckedContinuation { continuation in\n    guard isOpen,\n          isReady else {\n        continuation.resume()\n        return\n    }\n    waiter = continuation\n}",
        )
        assertEquals(unguarded, (unguarded + guarded).filter { countUnguardedAnswers(it) > 0 })
    }
}
