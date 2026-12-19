package dev.webshell.webengine

import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView

/**
 * Lightweight WebChromeClient wired to the shell's native 2dp progress bar
 * and Android SAF/Photo Picker file chooser (no broad storage permissions).
 */
class ShellChromeClient(
    private val fileUploadEnabled: Boolean,
    private val onProgressChanged: (Int) -> Unit,
    private val onShowFileChooser: (ValueCallback<Array<Uri>>) -> Unit
) : WebChromeClient() {

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        onProgressChanged(newProgress.coerceIn(0, 100))
    }

    override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?
    ): Boolean {
        if (!fileUploadEnabled || filePathCallback == null) {
            return false
        }
        onShowFileChooser(filePathCallback)
        return true
    }
}
