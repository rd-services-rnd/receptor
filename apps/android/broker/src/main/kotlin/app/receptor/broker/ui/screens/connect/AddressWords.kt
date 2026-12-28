package app.receptor.broker.ui.screens.connect

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.getStringWithArgs

internal class AddressWords(val ownServerHost: String?, private val getText: (Int, List<Any>) -> String) {
    val name: String get() = pick(R.string.common_receptor_address, R.string.relay_title)
    val removeTitle: String get() = pick(R.string.connect_hosted_give_up_title, R.string.relay_remove_title)
    val removeLine: String get() = pick(R.string.connect_hosted_give_up_line, R.string.relay_remove_line)
    val removeFailed: String get() = pick(R.string.connect_hosted_give_up_failed, R.string.relay_remove_failed)
    val linkCodeFailed: String get() = pick(R.string.connect_gateway_code_failed, R.string.relay_unreachable)

    fun toFailureLine(error: String?): String =
        if (ownServerHost == null && error != null) error else pick(R.string.connect_relay_unreachable, R.string.relay_unreachable)

    private fun pick(onReceptor: Int, onOwnServer: Int): String =
        if (ownServerHost == null) getText(onReceptor, emptyList()) else getText(onOwnServer, listOf(ownServerHost))
}

@Composable
internal fun getAddressWords(app: BrokerApp): AddressWords =
    AddressWords(app.relayChoice.findOwnServerHost(), LocalContext.current::getStringWithArgs)
