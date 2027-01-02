package app.receptor.broker

import java.security.MessageDigest

object BrokerSchemaHashes {
    val BY_VERSION = mapOf(
        23 to "846f7bca2ee39cf135bcb39b6547516374fa823e8fc4d3d4a129cd0ec2d78391",
        24 to "733f0415e862b3139050f448dbe213911efabd2c0e43beec1c4bcc059c861589",
        25 to "733f0415e862b3139050f448dbe213911efabd2c0e43beec1c4bcc059c861589",
        26 to "733f0415e862b3139050f448dbe213911efabd2c0e43beec1c4bcc059c861589",
        27 to "733f0415e862b3139050f448dbe213911efabd2c0e43beec1c4bcc059c861589",
    )

    fun hashOf(statements: List<String>): String =
        MessageDigest.getInstance("SHA-256").digest(statements.joinToString("\n").toByteArray()).joinToString("") { "%02x".format(it) }
}
