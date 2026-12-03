package com.rimasbac.roadprint.ui

import androidx.compose.foundation.layout.defaultMinSize
import com.rimasbac.roadprint.design.style
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.rimasbac.roadprint.BuildConfig
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.core.ImportFailure
import com.rimasbac.roadprint.core.ImportPreview
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.PrimaryButton
import com.rimasbac.roadprint.design.RPCard
import com.rimasbac.roadprint.design.SecondaryButton
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * You → Your data (iOS ImportExportService). The core writes and reads the files; this side only moves
 * bytes to the share sheet and from the file picker. One import preview at a time, shown on You.
 */
object YourData {
    /** The file types the picker offers (iOS: json, gpx, xml). Many phones label .gpx as octet-stream. */
    val pickerTypes = arrayOf("application/json", "application/gpx+xml", "application/xml", "text/xml", "application/octet-stream")

    /** The import waiting for Import or Cancel. */
    val preview = MutableStateFlow<ImportPreview?>(null)

    /** A failed step, as a "Couldn't finish" message. */
    val error = MutableStateFlow<Int?>(null)

    private fun exportDir(context: Context) = File(context.cacheDir, "exports")

    /** Old export files go when You opens again (Android can't tell when the share sheet closes). */
    fun clearExports(context: Context) { exportDir(context).deleteRecursively() }

    suspend fun export(context: Context) {
        val files = try {
            CoreRepo.exportFiles(exportDir(context), BuildConfig.VERSION_NAME)
        } catch (e: IOException) {
            error.value = if (e.message.orEmpty().contains("ENOSPC") || e.message.orEmpty().contains("No space")) R.string.export_no_space
            else R.string.export_failed
            return
        } catch (e: RuntimeException) {
            error.value = if (e.message.orEmpty().contains("no trips")) R.string.export_none else R.string.export_failed
            return
        }
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.exports", it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/octet-stream"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    /** Reads the picked file and asks the core what importing it would do. */
    suspend fun read(context: Context, uri: Uri) {
        val picked = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } to displayName(context, uri) }.getOrNull()
        }
        val bytes = picked?.first
        if (bytes == null) { error.value = R.string.read_failed; return }
        preview(bytes, picked.second)
    }

    suspend fun preview(bytes: ByteArray, name: String) {
        try {
            preview.value = CoreRepo.importPreview(bytes, name)
        } catch (e: ImportFailure) {
            error.value = when (e.key) {
                "newerVersion" -> R.string.import_newer_version
                "notARoadPrintFile" -> R.string.import_not_roadprint
                "corrupt" -> R.string.import_corrupt
                else -> R.string.import_empty
            }
        } catch (e: RuntimeException) {
            error.value = R.string.read_failed
        }
    }

    /** Saves the previewed trips. The alert waits until the sheet has closed (iOS). */
    suspend fun apply() {
        val failed = runCatching { CoreRepo.applyImport() }.isFailure
        preview.value = null
        if (failed) error.value = R.string.import_save_failed
    }

    suspend fun cancel() {
        preview.value = null
        runCatching { CoreRepo.cancelImport() }
    }

    private fun displayName(context: Context, uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "file"

    /** Privacy policy and Support pages (iOS opens them in an in-app browser). */
    fun open(context: Context, url: String) {
        runCatching { androidx.browser.customtabs.CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(url)) }
            .onFailure { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    }

    const val PRIVACY_URL = "https://rimasbac.github.io/roadprint/privacy.html"
    const val SUPPORT_URL = "https://rimasbac.github.io/roadprint/support.html"
}

/** The import preview sheet (iOS ImportPreviewSheet). It can't be dismissed while working. */
@Composable
fun ImportPreviewSheet(preview: ImportPreview, busy: Boolean, onImport: () -> Unit, onCancel: () -> Unit) {
    val p = LocalPalette.current
    // A dialog window, so the sheet covers the tab bar as an iOS sheet does.
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) onCancel() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
    Box(
        Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { if (!busy) onCancel() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().background(p.background, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .clickable(interactionSource = null, indication = null) {}.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp),
        ) {
            TokenText(stringResource(R.string.import_trips), Tokens.Type.screenTitle)
            RPCard {
                Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
                    TokenText(stringResource(R.string.import_found, preview.found), Tokens.Type.body)
                    if (preview.alreadyHere > 0) TokenText(stringResource(R.string.import_already_here, preview.alreadyHere), Tokens.Type.body, p.textSecondary)
                    if (preview.importCount > 0) TokenText(stringResource(R.string.import_will_add, preview.importCount), Tokens.Type.body, p.textSecondary)
                    if (preview.noTimes > 0) TokenText(stringResource(R.string.import_no_times, preview.noTimes), Tokens.Type.body, p.textSecondary)
                    if (preview.tooShort > 0) TokenText(stringResource(R.string.import_too_short, preview.tooShort), Tokens.Type.body, p.textSecondary)
                    if (preview.recording > 0) TokenText(stringResource(R.string.import_unfinished, preview.recording), Tokens.Type.body, p.textSecondary)
                }
            }
            PrimaryButton(stringResource(R.string.import_button), enabled = preview.importCount > 0 && !busy) { onImport() }
            androidx.compose.material3.TextButton(onClick = onCancel, enabled = !busy,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = Tokens.Size.minTouch.dp)) {
                androidx.compose.material3.Text(stringResource(R.string.cancel), color = p.accentText, style = Tokens.Type.button.style())
            }
        }
    }
    }
}
