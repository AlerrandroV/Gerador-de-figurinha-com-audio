package br.figurinhacomaudio.admin.node

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.figurinhacomaudio.admin.data.Prefs

/** Religa o bot quando o celular reinicia ou o app é atualizado (se o usuário pediu). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        val boot = intent.action == Intent.ACTION_BOOT_COMPLETED
        val updated = intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        if ((boot && prefs.autoStart) || (updated && prefs.serverEnabled)) {
            NodeService.start(context)
        }
    }
}
