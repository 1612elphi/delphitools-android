package com.delphi.delphitools.settings

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import com.delphi.delphitools.tools.audiovideo.WhisperModelStore
import com.delphi.delphitools.widgets.ColourOfDayWidget
import com.delphi.delphitools.widgets.PaletteWidget
import com.delphi.delphitools.widgets.PinnedCodeWidget
import com.delphi.delphitools.widgets.QuickLaunchWidget
import com.delphi.delphitools.widgets.ScratchpadWidget
import com.delphi.delphitools.widgets.ToolGridWidget
import com.delphi.delphitools.widgets.refreshWidgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** dt-ios StoredData: what the app keeps on this device, how much, and removing all of it. */
object StoredData {
    data class Area(val name: String, val bytes: Long)

    private fun models(context: Context) = File(context.filesDir, "whisper")

    private fun preferences(context: Context) = File(context.dataDir, "shared_prefs")

    suspend fun usage(context: Context): List<Area> = withContext(Dispatchers.IO) {
        val models = size(models(context))
        listOf(
            Area("Settings", size(preferences(context))),
            Area("Documents", size(context.filesDir) - models),
            Area("Models", models),
            Area("Other", size(context.cacheDir)),
        )
    }

    suspend fun removeModels(context: Context) {
        WhisperModelStore.refresh(context)
        for (model in WhisperModelStore.installed) WhisperModelStore.remove(context, model)
    }

    /** Deletes every setting, input, document and model, then starts the app again, so no open page writes its draft back. */
    suspend fun clearEverything(context: Context) {
        val app = context.applicationContext
        WhisperModelStore.cancelAll()
        app.getSystemService(NotificationManager::class.java)?.cancelAll()
        withContext(Dispatchers.IO) {
            listOf(app.filesDir, app.cacheDir).forEach { folder -> folder.listFiles()?.forEach { it.deleteRecursively() } }
            preferences(app).list().orEmpty().filter { it.endsWith(".xml") }.forEach { file ->
                app.getSharedPreferences(file.removeSuffix(".xml"), Context.MODE_PRIVATE).edit(commit = true) { clear() }
            }
        }
        refreshWidgets(
            app, QuickLaunchWidget::class.java, ToolGridWidget::class.java, ColourOfDayWidget::class.java, PaletteWidget::class.java,
            PinnedCodeWidget::class.java, ScratchpadWidget::class.java,
        )
        val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)?.component ?: return
        app.startActivity(Intent.makeRestartActivityTask(launch))
        Runtime.getRuntime().exit(0)
    }

    internal fun size(file: File): Long = file.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
}
