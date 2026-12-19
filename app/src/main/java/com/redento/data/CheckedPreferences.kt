package com.redento.data

import android.content.SharedPreferences

// KTX edit(commit = true) discards commit's Boolean. Never report success on a failed write.
internal inline fun SharedPreferences.commitChecked(
    message: String = "Não foi possível salvar as preferências.",
    write: SharedPreferences.Editor.() -> Unit
) {
    val editor = edit()
    editor.write()
    check(editor.commit()) { message }
}
