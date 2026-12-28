package app.receptor.broker.ui.screens

import app.receptor.uikit.page.hasRoomForPinnedButtons
import app.receptor.uikit.page.pageColumn
import app.receptor.uikit.page.ProgressBar
import app.receptor.uikit.page.TopBar
import app.receptor.uikit.page.scrolled
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.receptor.broker.BrokerApp
import app.receptor.broker.ui.*
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.ui.screens.abilities.GrantWalkSetup
import app.receptor.broker.ui.screens.setup.SetupPhone

@Composable
fun SetupScreen(app: BrokerApp, nav: Nav, tick: Long) {
    var step by rememberSaveable(stateSaver = SetupFlow.saver) { mutableStateOf(SetupFlow.PHONE) }
    val pages = rememberSaveableStateHolder()

    fun finish() {
        if (!app.prefs.setupDone) {
            app.prefs.setupDone = true
            app.onOwnerOpened()
            app.shell.start()
            app.changed()
        }
        nav.push(Route.Connect())
    }

    fun advance() {
        val hasPendingAccess = SetupFlow.hasPendingAccess(Abilities.listChosenStatuses(Abilities.getGrantFacts(app), Abilities.listChosen(app)))
        val next = step.next(hasPendingAccess)
        pages.removeState(SetupFlow.ACCESS.name)
        if (next == SetupFlow.CONNECT) {
            step = next.previous()
            finish()
        } else {
            step = next
        }
    }

    val isFirst = step == SetupFlow.PHONE
    val up: (() -> Unit)? = when {
        !isFirst -> ({ step = step.previous() })
        app.prefs.setupDone -> ({ nav.pop() })
        else -> null
    }
    val isPreview = LocalIsPreviewBeneath.current
    BackHandler(enabled = !isPreview && !isFirst) { up?.invoke() }
    pages.SaveableStateProvider(step.name) {
        when (step) {
            SetupFlow.PHONE -> SetupPhone(app, tick, up) { advance() }
            SetupFlow.SHARE -> SetupShare(app, tick, up, onNext = { advance() })
            SetupFlow.ACCESS -> GrantWalkSetup(app, tick, up) { advance() }
            SetupFlow.CONNECT -> Unit
        }
    }
}

internal enum class SetupPart { THIS_PHONE, FIRST_AGENT }

@Composable
internal fun SetupPage(
    title: String,
    progress: SetupPart? = null,
    onUp: (() -> Unit)? = null,
    buttons: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val areButtonsPinned = hasRoomForPinnedButtons()
    Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg)) {
        TopBar(title, onUp = onUp, scrolled = scroll.scrolled)
        if (progress != null) {
            Row(
                Modifier.pageColumn().padding(start = Dimens.margin, end = Dimens.margin, bottom = Dimens.labelGap),
                horizontalArrangement = Arrangement.spacedBy(Dimens.labelGap),
            ) {
                SetupPart.entries.forEach { part ->
                    ProgressBar({ if (part <= progress) 1f else 0f }, Modifier.weight(1f))
                }
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).pageColumn(),
        ) {
            Column(Modifier.padding(start = Dimens.margin, end = Dimens.margin, bottom = Dimens.inset), content = content)
            if (!areButtonsPinned) SetupButtons(buttons)
        }
        if (areButtonsPinned) SetupButtons(buttons)
    }
}

@Composable
private fun SetupButtons(buttons: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.pageColumn().navigationBarsPadding().padding(horizontal = Dimens.margin, vertical = Dimens.stackGap),
    verticalArrangement = Arrangement.spacedBy(Dimens.stackGap),
    horizontalAlignment = Alignment.CenterHorizontally,
    content = buttons,
)
