package app.receptor.broker.ui.screens.module

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.modules.InstalledModule
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.Disclosure
import app.receptor.uikit.page.FieldList
import app.receptor.uikit.page.toWrappingName
import app.receptor.uikit.theme.Dimens
import receptor.core.modules.AndroidPermissionName
import receptor.core.modules.CertificateDigest

@Composable
internal fun ModuleAppDetails(module: InstalledModule, modifier: Modifier = Modifier, onOpenAppInfo: () -> Unit) {
    val pkg = module.candidate.pkg
    val approvedKeys = module.approvedSignerDigests
    val hasChangedKey = approvedKeys.isNotEmpty() && approvedKeys != pkg.signerDigests
    Disclosure(stringResource(R.string.modules_app_details), modifier, startsExpanded = hasChangedKey) {
        FieldList(buildList {
            add(stringResource(R.string.modules_package) to toWrappingName(pkg.packageName))
            if (hasChangedKey) add(stringResource(R.string.modules_certificate_was) to shortenAll(approvedKeys))
            if (pkg.signerDigests.isNotEmpty()) {
                add(stringResource(if (hasChangedKey) R.string.modules_certificate_now else R.string.modules_certificate) to shortenAll(pkg.signerDigests))
            }
            val offered = module.candidate.parsed?.interfaces.orEmpty().map { it.key }.sorted()
            if (offered.isNotEmpty()) add(stringResource(R.string.modules_interfaces) to offered.joinToString("\n"))
            if (pkg.requestedPermissions.isNotEmpty()) {
                add(stringResource(R.string.modules_permissions) to toPermissionLines(pkg.requestedPermissions))
            }
        })
        TonalButton(stringResource(R.string.abilities_app_info), onOpenAppInfo, Modifier.fillMaxWidth().padding(top = Dimens.itemGap))
    }
}

private fun shortenAll(digests: Set<String>): String = digests.sorted().joinToString("\n", transform = CertificateDigest::shorten)

private fun toPermissionLines(permissions: Collection<String>): String = AndroidPermissionName.listAndroidFirst(permissions)
    .joinToString("\n") { toWrappingName(it.removePrefix(AndroidPermissionName.ANDROID_PREFIX)) }
