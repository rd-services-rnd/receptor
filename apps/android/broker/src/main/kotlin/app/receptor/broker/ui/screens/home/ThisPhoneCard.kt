package app.receptor.broker.ui.screens.home

import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.R
import app.receptor.broker.ui.*

private const val MAX_NAMED_ABILITIES = 3

internal fun listThisPhoneTitles(abilities: List<Abilities.Ability>): List<Int> = abilities.take(MAX_NAMED_ABILITIES).map { it.shortTitle }

@Composable
internal fun ThisPhoneCard(abilities: List<Abilities.Ability>, nav: Nav) {
    val names = listThisPhoneTitles(abilities).map { stringResource(it) }
    val title = names.joinToString().ifEmpty { stringResource(R.string.home_abilities_none) }
    val more = abilities.size - names.size
    val line = if (more > 0) stringResource(R.string.home_abilities_more, more) else null

    SectionLabel(stringResource(R.string.common_this_phone))
    Group {
        item {
            ListRow(title, subtitle = line, onClick = { nav.push(Route.Abilities) })
        }
    }
}
