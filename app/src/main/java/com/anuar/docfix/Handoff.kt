package com.anuar.docfix

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Penghantaran data antara skrin / dari apps lain (Share). */
object Handoff {
    var text by mutableStateOf<String?>(null)
    var docUri by mutableStateOf<Uri?>(null)
    var imageUri by mutableStateOf<Uri?>(null)
}
