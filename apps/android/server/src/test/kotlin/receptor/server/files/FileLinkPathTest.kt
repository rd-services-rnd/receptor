package receptor.server.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FileLinkPathTest {
    private fun find(method: String, path: String) = FileLinkPath.find(method, path)?.let { Triple(it.route, it.token, it.name) }

    @Test fun `a download is a token and an optional name`() {
        assertEquals(Triple(FileLinkRoute.DOWNLOAD, "aB3_-x", "photo.jpg"), find("GET", "/f/aB3_-x/photo.jpg"))
        assertEquals(Triple(FileLinkRoute.DOWNLOAD, "aB3_-x", null), find("GET", "/f/aB3_-x"))
        assertEquals(Triple(FileLinkRoute.DOWNLOAD, "aB3_-x", null), find("GET", "/f/aB3_-x/"))
    }

    @Test fun `an upload page has a token and no name`() {
        assertEquals(Triple(FileLinkRoute.UPLOAD_PAGE, "tok", null), find("GET", "/u/tok"))
        assertNull(find("GET", "/u/tok/name.txt"))
    }

    @Test fun `a post or a put to an upload takes a token and an optional name`() {
        assertEquals(Triple(FileLinkRoute.UPLOAD_POST, "tok", null), find("POST", "/u/tok"))
        assertEquals(Triple(FileLinkRoute.UPLOAD_PUT, "tok", "a.bin"), find("PUT", "/u/tok/a.bin"))
    }

    @Test fun `a name is decoded as one path segment`() {
        assertEquals("a b.txt", FileLinkPath.find("PUT", "/u/tok/a%20b.txt")!!.name)
        assertEquals("a/b", FileLinkPath.find("PUT", "/u/tok/a%2Fb")!!.name)
        assertEquals("雪.txt", FileLinkPath.find("PUT", "/u/tok/%E9%9B%AA.txt")!!.name)
    }

    @Test fun `a name that cannot be decoded is ignored and the link still matches`() {
        assertEquals(Triple(FileLinkRoute.DOWNLOAD, "tok", null), find("GET", "/f/tok/50%off.pdf"))
        assertEquals(Triple(FileLinkRoute.UPLOAD_PUT, "tok", null), find("PUT", "/u/tok/%zz"))
        assertEquals(Triple(FileLinkRoute.UPLOAD_POST, "tok", null), find("POST", "/u/tok/a%zzb"))
    }

    @Test fun `a token that cannot be decoded is still not a link`() {
        assertNull(find("GET", "/f/%zz/name.txt"))
    }

    @Test fun `a path with a bad token, a bad escape or more segments is not a file link`() {
        for ((method, path) in listOf(
            "GET" to "/f/", "GET" to "/f", "GET" to "/f/a.b", "GET" to "/f/a%20b", "GET" to "/f/tok/name/more", "PUT" to "/u/tok/name/more",
            "GET" to "/x/tok", "GET" to "f/tok", "GET" to "/mcp",
        )) {
            assertNull(find(method, path), "$method $path")
        }
    }

    @Test fun `a method the route does not take is not a match`() {
        for ((method, path) in listOf("POST" to "/f/tok/a.txt", "PUT" to "/f/tok", "DELETE" to "/u/tok", "GET" to "/u/tok/a.txt")) {
            assertNull(find(method, path), "$method $path")
        }
    }
}
