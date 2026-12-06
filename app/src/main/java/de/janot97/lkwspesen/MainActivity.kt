package de.janot97.lkwspesen

import android.content.ContentValues
import android.database.Cursor
import android.content.ClipData
import androidx.core.content.FileProvider
import java.io.File
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.provider.MediaStore
import android.print.PrintAttributes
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
        fun emailReport(subject: String, body: String, reportHtml: String, css: String, fileName: String) {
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
                    pdfWebView.settings.javaScriptEnabled = true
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
                            // JavaScript muss aktiv sein, da die Dokumenthöhe anschließend per JS ermittelt wird.
                            pdfWebView.postDelayed({
                                pdfWebView.evaluateJavascript(
                                    "(function(){return Math.max(document.body.scrollHeight,document.documentElement.scrollHeight,document.body.offsetHeight,document.documentElement.offsetHeight);})()"
                                ) { heightResult ->
                                    try {
                                        val cssHeight = heightResult?.trim()?.trim('"')?.toFloatOrNull() ?: 0f
                                        val density = resources.displayMetrics.density
                                        val widthPx = (1122f * density).toInt()
                                        val contentHeightPx = (cssHeight * density).toInt()
                                        if (contentHeightPx <= 0) throw IllegalStateException("PDF-Inhalt ist leer (Dokumenthöhe 0)")
                                        pdfWebView.measure(
                                            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                                            View.MeasureSpec.makeMeasureSpec(contentHeightPx, View.MeasureSpec.EXACTLY)
                                        )
                                        pdfWebView.layout(0, 0, widthPx, contentHeightPx)
                                        val pageWidthPt = 842
                                        val pageHeightPt = 595
                                        val scale = pageWidthPt.toFloat() / widthPx.toFloat()
                                        val pageHeightPx = (pageHeightPt / scale).toInt()
                                        val pageCount = maxOf(1, kotlin.math.ceil(contentHeightPx.toDouble() / pageHeightPx).toInt())
                                        val document = PdfDocument()
                                        for (pageIndex in 0 until pageCount) {
                                            val pageInfo = PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, pageIndex + 1).create()
                                            val page = document.startPage(pageInfo)
                                            page.canvas.drawColor(Color.WHITE)
                                            page.canvas.save()
                                            page.canvas.scale(scale, scale)
                                            page.canvas.translate(0f, -(pageIndex * pageHeightPx).toFloat())
                                            pdfWebView.draw(page.canvas)
                                            page.canvas.restore()
                                            document.finishPage(page)
                                        }
                                        val safeFileName = fileName.replace(Regex("[^A-Za-z0-9_-]"), "-").trim('-').ifBlank { "Spesen-Abrechnung" }
                                        val pdfFile = File(cacheDir, "$safeFileName.pdf")
                                        pdfFile.outputStream().use { document.writeTo(it) }
                                        document.close()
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
                                        rootContainer.removeView(pdfWebView)
                                        pdfWebView.destroy()
                                        Toast.makeText(this@MainActivity, "PDF konnte nicht erstellt werden: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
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
        @Synchronized
        fun saveBackup(json: String) {
            try {
                val prefs = getSharedPreferences("automatic_backup", MODE_PRIVATE)
                val fileName = "lkw-spesen-daten.json"

                fun writeTo(uri: Uri) {
                    contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    } ?: throw IllegalStateException("Datei konnte nicht geöffnet werden")
                }

                // Zuerst immer die bereits gespeicherte Datei-URI verwenden.
                var savedUri = prefs.getString("backup_uri", null)?.let { Uri.parse(it) }
                var written = false
                if (savedUri != null) {
                    try {
                        writeTo(savedUri)
                        written = true
                    } catch (e: Exception) {
                        android.util.Log.w("LkwSpesen", "Gespeicherte Backup-Datei nicht erreichbar; suche sie erneut", e)
                        prefs.edit().remove("backup_uri").apply()
                        savedUri = null
                    }
                }

                if (!written) {
                    // Downloads-Collection direkt abfragen, nicht die allgemeine Files-Collection.
                    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val projection = arrayOf(MediaStore.MediaColumns._ID)
                    val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
                    val args = arrayOf(fileName, "Download/")
                    val matches = mutableListOf<Uri>()

                    contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
                        val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                        while (cursor.moveToNext()) {
                            matches.add(android.content.ContentUris.withAppendedId(collection, cursor.getLong(idColumn)))
                        }
                    }

                    val targetUri = matches.firstOrNull() ?: run {
                        val values = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/")
                        }
                        contentResolver.insert(collection, values)
                            ?: throw IllegalStateException("Datei konnte nicht angelegt werden")
                    }

                    // Die URI sofort merken: alle folgenden Sicherungen schreiben genau in diese Datei.
                    prefs.edit().putString("backup_uri", targetUri.toString()).apply()
                    writeTo(targetUri)

                    // Eventuelle gleichnamige Alt-Duplikate entfernen.
                    matches.drop(1).forEach { duplicate ->
                        try { contentResolver.delete(duplicate, null, null) } catch (_: Exception) { }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("LkwSpesen", "Automatische JSON-Sicherung fehlgeschlagen", e)
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "JSON-Sicherung fehlgeschlagen: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onDestroy() {
        webView.removeJavascriptInterface("AndroidBridge")
        webView.destroy()
        super.onDestroy()
    }
}
