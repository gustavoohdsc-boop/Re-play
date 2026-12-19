package com.redento.ui

import android.app.Activity
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.redento.domain.Track
import com.redento.domain.exportStem

internal val LocalAudioExport = staticCompositionLocalOf<(Track, String) -> Unit> {
    error("AudioExportHost ausente")
}

// The system picker can outlive the lazy row, including during activity recreation.
@Composable
internal fun AudioExportHost(model: MusicModel, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val selection = pending
        pending = null
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && selection != null && uri != null) {
            model.exportAudio(selection, uri)
        }
    }
    val export = remember(context, picker, model) {
        { track: Track, ext: String ->
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            val name = exportStem(track.title, "Faixa") + ".$ext"
            val intent = ActivityResultContracts.CreateDocument(mime).createIntent(context, name)
            pending = model.exportSelection(track)
            picker.launch(intent)
        }
    }
    CompositionLocalProvider(LocalAudioExport provides export, content = content)
}
