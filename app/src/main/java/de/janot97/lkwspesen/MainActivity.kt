package de.janot97.lkwspesen

import android.content.ContentValues
import android.content.ClipData
import androidx.core.content.FileProvider
import java.io.File
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.graphics.Color
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.provider.MediaStore
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PageRange
import android.graphics.pdf.PdfDocument
import android.view.View
import android.print.PrintManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.Toast
import android.app.AlertDialog
import android.webkit.JsResult
import android.webkit.JsPromptResult
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import java.io.OutputStreamWriter

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var rootContainer: FrameLayout
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = filePathCallback
        filePathCallback = null
        if (callback != null) {
            val uri = if (result.resultCode == RESULT_OK) result.data?.data else null
            callback.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appRed = Color.rgb(169, 20, 36)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        webView = WebView(this)
        webView.setBackgroundColor(appRed)
        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(appRed)
            addView(webView, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        setContentView(rootContainer)
        WindowInsetsControllerCompat(window, rootContainer).isAppearanceLightStatusBars = false
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars()
            )
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(rootContainer)

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = true
        webView.settings.databaseEnabled = true
        webView.addJavascriptInterface(BackupBridge(), "AndroidBridge")
        webView.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                assetLoader.shouldInterceptRequest(request.url)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.scheme == "mailto") {
                    try { startActivity(Intent(Intent.ACTION_SENDTO, url)) }
                    catch (_: Exception) { Toast.makeText(this@MainActivity, "Keine E-Mail-App gefunden.", Toast.LENGTH_LONG).show() }
                    return true
                }
                return url.host != "appassets.androidplatform.net"
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Lkw Spesen & Arbeitszeit")
                    .setMessage(message)
                    .setPositiveButton("OK") { _, _ -> result.confirm() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }

            override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Lkw Spesen & Arbeitszeit")
                    .setMessage(message)
                    .setPositiveButton("Ja") { _, _ -> result.confirm() }
                    .setNegativeButton("Abbrechen") { _, _ -> result.cancel() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }

            override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String, result: JsPromptResult): Boolean {
                val input = EditText(this@MainActivity).apply { setText(defaultValue) }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Lkw Spesen & Arbeitszeit")
                    .setMessage(message)
                    .setView(input)
                    .setPositiveButton("Übernehmen") { _, _ -> result.confirm(input.text.toString()) }
                    .setNegativeButton("Abbrechen") { _, _ -> result.cancel() }
                    .setOnCancelListener { result.cancel() }
                    .show()
                return true
            }
            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
                }
                filePicker.launch(intent)
                return true
            }
        }
        if (savedInstanceState == null) {
            webView.loadUrl("https://appassets.androidplatform.net/assets/index.html")
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            webView.postDelayed({
                webView.evaluateJavascript("document.body.classList.remove('printing'); if(window.refreshDefaultEntryDate) window.refreshDefaultEntryDate();", null)
            }, 500)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    inner class BackupBridge {
        @JavascriptInterface
        fun printPage() {
            runOnUiThread {
                val printManager = getSystemService(PRINT_SERVICE) as PrintManager
                val adapter = webView.createPrintDocumentAdapter("Lkw-Spesen-Abrechnung")
                printManager.print("Lkw-Spesen-Abrechnung", adapter, PrintAttributes.Builder().build())
            }
        }

        @JavascriptInterface
        fun emailReport(subject: String, body: String, reportHtml: String, css: String) {
            runOnUiThread {
                Toast.makeText(this@MainActivity, "PDF wird erstellt …", Toast.LENGTH_SHORT).show()
                try {
                    val pdfWebView = WebView(this@MainActivity)
                    pdfWebView.setBackgroundColor(Color.WHITE)
                    // A WebView must be attached to a window for reliable JS callbacks and rendering.
                    rootContainer.addView(pdfWebView, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    ))
                    pdfWebView.alpha = 0.01f
                    pdfWebView.settings.javaScriptEnabled = false
                    pdfWebView.settings.domStorageEnabled = false
                    val extraCss = """
                        html, body { margin: 0 !important; padding: 0 !important; background: #fff !important; color: #111 !important; }
                        body { font: 11px Arial, Helvetica, sans-serif !important; }
                        header, #appContent { display: none !important; }
                        #printReport { display: block !important; width: 100% !important; padding: 0 !important; font-family: Arial, Helvetica, sans-serif !important; }
                        .report-head { border-bottom: 3px solid #071b3a; padding-bottom: 10px; margin-bottom: 12px; }
                        .report-section { margin: 0; break-inside: avoid; page-break-inside: avoid; page-break-after: always; min-height: 0; overflow: hidden; }
                        .report-section h2 { border-bottom: 1px solid #9aabb6; padding-bottom: 3px; margin: 3px 0 5px; }
                        .report-head h1 { font-size: 20px; margin: 0 0 4px; color: #071b3a; }
                        .report-head p { font-size: 11px; color: #555; margin: 0; }
                        .report-summary { display: grid; grid-template-columns: repeat(var(--summary-cols,3),1fr); gap: 5px; margin: 5px 0 6px; }
                        .report-box { border: 1px solid #cbd5dc; padding: 4px; border-radius: 5px; }
                        .report-box span { display: block; color: #555; font-size: 8px; text-transform: uppercase; letter-spacing: .3px; }
                        .report-box strong { display: block; font-size: 12px; margin-top: 1px; }
                        #printReport h2 { font-size: 11px; margin: 4px 0; color: #071b3a; }
                        #printReport table { width: 100%; border-collapse: collapse; font-size: var(--report-font,9px); table-layout: fixed; }
                        #printReport th { background: #071b3a; color: white; text-align: left; padding: var(--report-cell-pad,3px); }
                        #printReport td { border: 1px solid #d5dde2; padding: var(--report-cell-pad,3px); vertical-align: top; overflow: hidden; }
                        #printReport tr { break-inside: avoid; height: var(--report-row-height,5mm); }
                        #printReport tfoot td { font-weight: bold; background: #f1f5f7; }
                    """.trimIndent()
                    val fullHtml = """
                        <!doctype html><html><head><meta charset="utf-8">
                        <meta name="viewport" content="width=1122, initial-scale=1">
                        <style>$css</style><style>$extraCss</style>
                        </head><body><div id="printReport">$reportHtml</div></body></html>
                    """.trimIndent()
                    pdfWebView.webViewClient = object : android.webkit.WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String?) {
                            // Chromium meldet die Seite erst nach dem Laden; der native Druckadapter
                            // übernimmt Layout, Seitenaufteilung und PDF-Erzeugung.
                            pdfWebView.postDelayed({
                                try {
                                    val pdfFile = File(cacheDir, "Lkw-Spesen-${System.currentTimeMillis()}.pdf")
                                    val descriptor = ParcelFileDescriptor.open(
                                        pdfFile,
                                        ParcelFileDescriptor.MODE_CREATE or
                                            ParcelFileDescriptor.MODE_TRUNCATE or
                                            ParcelFileDescriptor.MODE_READ_WRITE
                                    )
                                    val adapter = pdfWebView.createPrintDocumentAdapter("Lkw-Spesen-Abrechnung")
                                    val attributes = PrintAttributes.Builder()
                                        .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                                        .setResolution(PrintAttributes.Resolution("pdf", "PDF", 300, 300))
                                        .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                                        .build()

                                    adapter.onLayout(
                                        null,
                                        attributes,
                                        CancellationSignal(),
                                        object : PrintDocumentAdapter.LayoutResultCallback() {
                                            override fun onLayoutFinished(info: PrintDocumentInfo, changed: Boolean) {
                                                adapter.onWrite(
                                                    arrayOf(PageRange.ALL_PAGES),
                                                    descriptor,
                                                    CancellationSignal(),
                                                    object : PrintDocumentAdapter.WriteResultCallback() {
                                                        override fun onWriteFinished(pages: Array<PageRange>) {
                                                            try {
                                                                descriptor.close()
                                                                rootContainer.removeView(pdfWebView)
                                                                pdfWebView.destroy()
                                                                val uri = FileProvider.getUriForFile(
                                                                    this@MainActivity,
                                                                    "${packageName}.fileprovider",
                                                                    pdfFile
                                                                )
                                                                val send = Intent(Intent.ACTION_SEND).apply {
                                                                    type = "application/pdf"
                                                                    putExtra(Intent.EXTRA_SUBJECT, subject)
                                                                    putExtra(Intent.EXTRA_TEXT, body)
                                                                    putExtra(Intent.EXTRA_STREAM, uri)
                                                                    clipData = ClipData.newUri(contentResolver, "Spesenabrechnung", uri)
                                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                                }
                                                                Toast.makeText(this@MainActivity, "PDF erstellt. Bitte E-Mail-App auswählen.", Toast.LENGTH_SHORT).show()
                                                                startActivity(Intent.createChooser(send, "PDF-Abrechnung versenden"))
                                                            } catch (e: Exception) {
                                                                Toast.makeText(this@MainActivity, "PDF konnte nicht übergeben werden: ${e.message}", Toast.LENGTH_LONG).show()
                                                            }
                                                        }

                                                        override fun onWriteFailed(error: CharSequence?) {
                                                            try { descriptor.close() } catch (_: Exception) {}
                                                            rootContainer.removeView(pdfWebView)
                                                            pdfWebView.destroy()
                                                            Toast.makeText(this@MainActivity, "PDF konnte nicht geschrieben werden: ${error ?: "Unbekannter Fehler"}", Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                )
                                            }

                                            override fun onLayoutFailed(error: CharSequence?) {
                                                try { descriptor.close() } catch (_: Exception) {}
                                                rootContainer.removeView(pdfWebView)
                                                pdfWebView.destroy()
                                                Toast.makeText(this@MainActivity, "PDF-Layout fehlgeschlagen: ${error ?: "Unbekannter Fehler"}", Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        null
                                    )
                                } catch (e: Exception) {
                                    rootContainer.removeView(pdfWebView)
                                    pdfWebView.destroy()
                                    Toast.makeText(this@MainActivity, "PDF konnte nicht erstellt werden: ${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }, 500)
                        }
                    }
                    pdfWebView.loadDataWithBaseURL(
                        "https://appassets.androidplatform.net/assets/",
                        fullHtml,
                        "text/html",
                        "UTF-8",
                        null
                    )
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "E-Mail konnte nicht vorbereitet werden: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        @JavascriptInterface
        fun saveBackup(json: String) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "lkw-spesen-daten.json")
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Downloads.RELATIVE_PATH, "Download")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Datei konnte nicht angelegt werden")
                contentResolver.openOutputStream(uri)?.use { stream ->
                    OutputStreamWriter(stream, Charsets.UTF_8).use { it.write(json) }
                } ?: throw IllegalStateException("Datei konnte nicht geschrieben werden")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    contentResolver.update(uri, done, null, null)
                }
                runOnUiThread { Toast.makeText(this@MainActivity, "Sicherung im Ordner Downloads gespeichert.", Toast.LENGTH_LONG).show() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this@MainActivity, "Sicherung fehlgeschlagen: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    override fun onDestroy() {
        webView.removeJavascriptInterface("AndroidBridge")
        webView.destroy()
        super.onDestroy()
    }
}
