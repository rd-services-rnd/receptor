package receptor.core.http

private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "[::1]", "::1", "0:0:0:0:0:0:0:1")

fun isLoopbackHost(host: String?): Boolean = host in LOOPBACK_HOSTS
