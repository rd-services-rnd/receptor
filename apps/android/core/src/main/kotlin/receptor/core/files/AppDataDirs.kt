package receptor.core.files

fun interface AppDataDirs {
    fun find(packageName: String): String?
}
