package receptor.core.cli

import receptor.core.abilities.AbilityId
import receptor.core.Exit

class ContentQueryInput private constructor(
    val uri: Result<String>,
    val projection: Projection,
    val source: ContentSource,
    val isUntrusted: Boolean,
    val selection: String?,
    val selectionArgs: List<String>,
    val sortOrder: String?,
) {
    val ability: Ability get() = source.ability

    sealed interface Projection {
        data object All : Projection
        class Columns(val names: List<String>) : Projection
    }

    sealed interface Ability {
        data object None : Ability
        data class Required(val id: AbilityId) : Ability
    }

    companion object {
        fun parse(args: Args, recordInputFailure: (String) -> Unit): ContentQueryInput {
            val uriText = args.positionals.firstOrNull().orEmpty()
            return ContentQueryInput(
                parseArgument(recordInputFailure) {
                    val text = args.positional(0, "content URI (see 'receptor content uris')")
                    if (!text.startsWith("content:")) throw CommandFailure(Exit.USAGE, "URIs start with content://")
                    text
                },
                args.opt("projection")?.let { Projection.Columns(it.split(',').map(String::trim)) } ?: Projection.All,
                ContentSource.of(uriText),
                ContentSource.isUntrusted(uriText),
                args.opt("where"), args.all("arg"), args.opt("sort"),
            )
        }
    }
}
