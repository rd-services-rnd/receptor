package app.receptor.broker.ui.screens

import app.receptor.uikit.control.Chip
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.AbilityStatusText
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.*
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus

@StringRes
internal fun toSharedStatusText(status: AbilityStatus): Int =
    if (status == AbilityStatus.ON) R.string.abilities_allowed else AbilityStatusText.toAndroidLabel(status)

@Composable
internal fun SetupShare(
    app: BrokerApp,
    tick: Long,
    onUp: (() -> Unit)?,
    onNext: () -> Unit,
) {
    val resumed = rememberResumeCount()
    val facts = remember(tick, resumed) { Abilities.getGrantFacts(app) }
    val available = remember(facts) { Abilities.listAvailable(facts) }
    val shared = remember(tick, resumed) { Abilities.listChosen(app) }
    var keys by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var confirmed by rememberSaveable { mutableStateOf(false) }
    var pickingHidden by rememberSaveable { mutableStateOf(false) }
    var showsMore by rememberSaveable { mutableStateOf(false) }
    val selected = keys.mapNotNull(AbilityId::find).toSet()

    fun select(abilities: Set<AbilityId>) {
        keys = ArrayList(abilities.map { it.key })
    }

    LaunchedEffect(confirmed) {
        if (confirmed) {
            confirmed = false
            select(selected - Abilities.listChosen(app))
            onNext()
        }
    }
    AskShellToReportWhileChecking(app, Abilities.isCheckingAccess(facts, shared), resumed)

    val toEnable = SetupFlow.toEnable(selected, shared, available)
    val recommended = (selected + shared).containsAll(SetupFlow.recommended)
    val button = SetupFlow.toShareButton(toEnable, shared)
    val asker = rememberPermissionAsker(app)
    val turnOn = countedStringResource(R.string.setup_turn_on_abilities_one, R.string.setup_turn_on_abilities_other, toEnable.size, toEnable.size)
    val shown = remember(facts, showsMore, shared) { SetupAbility.listShown(facts.features, showsMore, shared) }

    val selectable = SetupFlow.listSelectable(Abilities.listFor(facts), shared, available)
    val hasAll = selected.containsAll(selectable)

    if (pickingHidden) {
        HideAppsSheet(app, app.denyList.listHandHidden()) { pickingHidden = false }
    }

    SetupPage(
        stringResource(R.string.setup_share_title), SetupPart.THIS_PHONE, onUp,
        buttons = {
            when (button) {
                SetupFlow.ShareButton.TURN_ON -> FilledButton(turnOn, { asker.askPhoneSwitch(toEnable, turnOn) { confirmed = true } }, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint)
                SetupFlow.ShareButton.CONTINUE -> FilledButton(stringResource(R.string.setup_continue), onNext, Modifier.fillMaxWidth())
                SetupFlow.ShareButton.CONTINUE_WITHOUT_SHARING -> FilledButton(stringResource(R.string.setup_continue_without_sharing), onNext, Modifier.fillMaxWidth())
            }
        },
    ) {
        val offersRecommended = SetupFlow.isRecommendedOffered(shared)
        Gap(Dimens.labelGap)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, itemVerticalAlignment = Alignment.CenterVertically) {
            if (offersRecommended) {
                Chip(stringResource(R.string.setup_recommended), recommended, { select(SetupFlow.selectRecommended(selected, recommended)) })
            }
            Spacer(Modifier.weight(1f))
            if (selectable.isNotEmpty()) {
                QuietButton(stringResource(if (hasAll) R.string.clear_all else R.string.select_all), {
                    showsMore = true
                    select(if (hasAll) emptySet() else selected + selectable)
                }, edge = QuietEdge.END)
            }
        }
        Gap(Dimens.itemGap)
        Group {
            shown.forEach { offered ->
                item {
                    val id = offered.id
                    val ability = offered
                    key(id) {
                        val isShared = id in shared
                        val status = Abilities.toStatus(facts, isShared, ability)
                        if (isShared) {
                            ListRow(
                                stringResource(ability.title),
                                subtitle = stringResource(toSharedStatusText(status)),
                                icon = ability.icon,
                                enabled = status != AbilityStatus.NOT_ON_THIS_PHONE,
                                trailing = Trailing.Tick.takeIf { status == AbilityStatus.ON },
                            )
                        } else {
                            ListRow(
                                stringResource(ability.title),
                                subtitle = stringResource(SetupAbility.get(id).subtitle ?: ability.line),
                                icon = ability.icon,
                                enabled = id in available,
                                trailing = Trailing.Switch(id in selected) { on ->
                                    select(if (on) selected + id else selected - id)
                                },
                            )
                        }
                    }
                }
            }
            if (SetupAbility.hasHidden(showsMore, shared)) item {
                ListRow(
                    stringResource(R.string.setup_more_abilities),
                    subtitle = stringResource(R.string.setup_more_abilities_line),
                    onClick = { showsMore = true },
                )
            }
        }
        Gap(Dimens.section)
        Group {
            item {
                ListRow(stringResource(R.string.setup_hide_apps), subtitle = stringResource(R.string.abilities_hidden_note),
                    onClick = { pickingHidden = true })
            }
        }
    }
}
