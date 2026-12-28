package receptor.server.http

import receptor.core.http.HostAllowList

fun testHosts() = HostAllowList.build(80, null, null)
