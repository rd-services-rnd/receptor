package app.receptor.broker.ui.screens.files

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Page
import app.receptor.broker.ui.rememberFingerprint
import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.QuoteBlock
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import receptor.core.auth.Connection
import receptor.core.shared.FileRequest
import receptor.core.shared.ShownName

@Composable
internal fun FileRequestPage(app: BrokerApp, nav: Nav, requestId: String, tick: Long) {
    val resumed = rememberResumeCount()
    val request = remember(tick, resumed, requestId) { app.sharedFiles.owner.listOpenRequests().find { it.id == requestId } }
    val agent = remember(tick, resumed, request?.connectionId) { app.auth.connections().find { it.id == request?.connectionId } }
    if (request == null || agent == null) {
        Page(stringResource(R.string.abilities_files_title), nav) { EmptyState(stringResource(R.string.common_request_ended)) }
        return
    }
    OpenFileRequest(app, nav, request, agent)
}

@Composable
private fun OpenFileRequest(app: BrokerApp, nav: Nav, request: FileRequest, agent: Connection) {
    val context = LocalContext.current
    val fp = rememberFingerprint()
    val picker = rememberItemPicker(app) { picked ->
        fp.ask(context.getString(R.string.files_share_item_ask, ShownName.build(picked.name, emptyList()), agent.name), onGivenUp = { app.sharedFiles.owner.forget(setOf(picked.uri)) }) {
            app.sharedFiles.owner.shareForRequest(picked, request, agent)
            nav.pop()
        }
    }
    Page(
        stringResource(R.string.common_receptor), nav,
        buttons = {
            ButtonStack {
                FilledButton(stringResource(R.string.files_choose_folder), picker.pickFolder, Modifier.fillMaxWidth())
                TonalButton(stringResource(R.string.files_pick_one_file), picker.pickFile, Modifier.fillMaxWidth())
                OutlinedButton(stringResource(R.string.files_dont_share), {
                    app.sharedFiles.owner.decline(request, agent)
                    nav.pop()
                }, Modifier.fillMaxWidth())
            }
        },
    ) {
        SheetTitle(stringResource(R.string.files_request_title, agent.name))
        Gap(Dimens.inset)
        QuoteBlock(request.words.quoted)
        Para(stringResource(R.string.files_request_reach, agent.name), quiet = true, top = Dimens.itemGap)
        PickFailure(picker.outcome)
    }
}
