package cz.kalendar.ui

import android.content.Context
import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/**
 * Přístup k přeloženým textům i mimo Compose (ViewModel, pomocné funkce).
 * Inicializuje se v MainActivity podle aktuální konfigurace (jazyk telefonu / jazyk aplikace).
 */
object L10n {
    @Volatile
    private var resources: Resources? = null

    fun init(context: Context) {
        val app = context.applicationContext
        resources = app.createConfigurationContext(context.resources.configuration).resources
    }

    private fun res(): Resources = resources ?: Resources.getSystem()

    fun str(@StringRes id: Int, vararg args: Any): String =
        if (args.isEmpty()) res().getString(id) else res().getString(id, *args)

    fun plural(@PluralsRes id: Int, count: Int): String = res().getQuantityString(id, count, count)
}
