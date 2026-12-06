package com.umbra.app.ui.components

import android.content.Context
import android.content.Intent
import com.umbra.app.R

internal fun shareEventUrl(context: Context, url: String) =
    shareText(context, url, context.getString(R.string.share_event_url_chooser))

/** Hands [text] to the platform share sheet titled [chooserTitle]; Umbra itself sends nothing. */
internal fun shareText(context: Context, text: String, chooserTitle: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        putExtra(Intent.EXTRA_TEXT, text)
        type = "text/plain"
    }
    context.startActivity(Intent.createChooser(sendIntent, chooserTitle))
}
