package app.receptor.broker.ui.screens.agent

import androidx.annotation.StringRes
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.fingerprint.Fingerprint
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.*

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import receptor.core.audit.AuditAction
import app.receptor.broker.BrokerLog
import app.receptor.broker.approval.displayNumber
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.BrokerApp



@Composable
internal fun PeopleScreen(app: BrokerApp, nav: Nav, tick: Long) {
    Page(stringResource(R.string.abilities_people), nav) {
        Gap(Dimens.labelGap)
        People(app, tick, rememberFingerprint())
    }
}

@Composable
private fun People(app: BrokerApp, tick: Long, fp: Fingerprint) {
    val c = ReceptorTheme.colors
    val context = LocalContext.current
    val people = remember(tick) { app.allowList.all() }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var problem by rememberSaveable { mutableStateOf<PeopleProblem?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data ?: return@rememberLauncherForActivityResult
        val picked = BrokerLog.catchAndRecordFailure("Contact details lookup failed") {
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null,
            )?.use { cur -> if (cur.moveToFirst()) (cur.getString(0) ?: "Someone") to cur.getString(1) else null }
        }.getOrNull()
        val name = picked?.first
        val number = picked?.second
        if (name == null || number == null) {
            problem = PeopleProblem.NO_NUMBER
            return@rememberLauncherForActivityResult
        }
        val e164 = app.allowList.normalise(number)
        if (e164 == null) {
            problem = PeopleProblem.BAD_NUMBER
            return@rememberLauncherForActivityResult
        }
        fp.ask(context.getString(R.string.abilities_people_add_ask, name), context.getString(R.string.abilities_people_add_ask_subtitle, e164)) {
            app.allowList.add(name, number)
            app.ownerDid(AuditAction.ALLOWLIST_ADD, "$name $e164")
        }
    }

    if (people.isEmpty()) EmptyState(stringResource(R.string.abilities_people_empty))
    Group {
        people.forEach { p ->
            item {
                ListRow(p.name, subtitle = displayNumber(app, p.number), onClick = { open = p.number })
            }
        }
        item {
            ListRow(stringResource(R.string.abilities_people_add), icon = Glyphs.plus, onClick = {
                problem = null
                try {
                    pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                } catch (_: android.content.ActivityNotFoundException) {
                    BrokerLog.recordFailure("Contact picker unavailable")
                    problem = PeopleProblem.NO_CONTACTS_APP
                }
            })
        }
    }

    problem?.let { Para(stringResource(it.line), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, top = Dimens.labelGap, color = c.danger) }

    LearnMore {
        Para(stringResource(R.string.abilities_people_intro), quiet = true)
        Para(stringResource(R.string.abilities_people_scope), quiet = true, top = Dimens.unit)
    }

    people.firstOrNull { it.number == open }?.let { p ->
        ConfirmDialog(
            p.name,
            stringResource(R.string.abilities_people_remove_line, displayNumber(app, p.number)),
            SheetAction(stringResource(R.string.abilities_people_remove), SheetAction.Kind.DESTRUCTIVE) {
                app.allowList.remove(p.number)
                app.ownerDid(AuditAction.ALLOWLIST_REMOVE, "${p.name} ${p.number}")
            },
            onDismiss = { open = null },
        )
    }
}

internal enum class PeopleProblem(@StringRes val line: Int) {
    NO_NUMBER(R.string.abilities_people_pick_failed),
    BAD_NUMBER(R.string.abilities_people_bad_number),
    NO_CONTACTS_APP(R.string.abilities_people_no_contacts_app),
}
