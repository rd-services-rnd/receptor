package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class AppleCryptoConventionTest {
    private val linuxOnlyImport = "#if canImport(CryptoKit)\nimport CryptoKit\n#else\nimport Crypto\n#endif\n"
    private val swiftCryptoImport = Regex("""\bimport\s+(?:\w+\s+)?_?Crypto(?:Extras)?\b""")
    private val swiftCryptoLink = Regex("""\.product\([^)]*package:\s*"swift-crypto".*""")
    private val linuxOnlyLink = Regex("""\.product\(name: "\w+", package: "swift-crypto", condition: \.when\(platforms: \[\.linux]\)\),?""")

    private fun hasUnconditionalImport(source: String) = swiftCryptoImport.containsMatchIn(source.replace(linuxOnlyImport, ""))

    private fun listLinksOutsideLinux(manifest: String) =
        swiftCryptoLink.findAll(manifest).map { it.value }.filterNot(linuxOnlyLink::matches).toList()

    @Test fun `the iPhone package links swift-crypto on Linux only`() {
        val manifest = tree.getModuleFolder(ModuleFolder.IOS.moduleName).resolve("Package.swift").readText()
        requireFound("swift-crypto links", swiftCryptoLink.findAll(manifest).count(), 2)
        assertEquals(emptyList(), listLinksOutsideLinux(manifest))
    }

    @Test fun `iPhone code imports swift-crypto only where CryptoKit is missing`() {
        val files = tree.filesWithExtension(ModuleFolder.IOS.moduleName, "swift")
        requireFound("files with the Linux import", files.count { linuxOnlyImport in it.text }, 6)
        assertEquals(emptyList(), files.filter { hasUnconditionalImport(it.text) }.map { it.path })
    }

    @Test fun `a link without the Linux condition or with another platform is found`() {
        val everywhere = """.product(name: "Crypto", package: "swift-crypto"),"""
        val onApple = """.product(name: "Crypto", package: "swift-crypto", condition: .when(platforms: [.linux, .iOS])),"""
        val onLinux = """.product(name: "Crypto", package: "swift-crypto", condition: .when(platforms: [.linux])),"""
        assertEquals(listOf(everywhere, onApple), listLinksOutsideLinux(listOf(everywhere, onApple, onLinux).joinToString("\n")))
    }

    @Test fun `an unconditional import is found and CryptoKit is not mistaken for one`() {
        val unconditional = listOf("import Crypto\n", "@_exported import Crypto\n", "import struct Crypto.SHA256\n", "import _CryptoExtras\n", linuxOnlyImport + "import Crypto\n")
        assertEquals(unconditional, (unconditional + linuxOnlyImport + "import CryptoKit\n").filter(::hasUnconditionalImport))
    }
}
