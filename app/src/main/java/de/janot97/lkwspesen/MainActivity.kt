package de.janot97.lkwspesen

import android.content.ContentValues
import android.content.ClipData
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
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
import android.print.PrintManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import java.io.OutputStreamWriter

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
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
        val root = FrameLayout(this).apply {
            setBackgroundColor(appRed)
            addView(webView, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        setContentView(root)
        WindowInsetsControllerCompat(window, root).isAppearanceLightStatusBars = false
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars()
            )
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)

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
        fun emailReport(subject: String, body: String) {
            runOnUiThread {
                try {
                    val pdfFile = File(cacheDir, "Lkw-Spesen-\${System.currentTimeMillis()}.pdf")
                    val adapter = webView.createPrintDocumentAdapter("Lkw-Spesen-Abrechnung")
                    val attributes = PrintAttributes.Builder()
                        .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                        .setResolution(PrintAttributes.Resolution("pdf", "PDF", 300, 300))
                        .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                        .build()
                    adapter.onLayout(null, attributes, CancellationSignal(),
                        object : PrintDocumentAdapter.LayoutResultCallback() {
                            override fun onLayoutFinished(info: PrintDocumentInfo, changed: Boolean) {
                                try {
                                    val descriptor = ParcelFileDescriptor.open(pdfFile,
                                        ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_READ_WRITE)
                                    adapter.onWrite(arrayOf(PageRange.ALL_PAGES), descriptor, CancellationSignal(),
                                        object : PrintDocumentAdapter.WriteResultCallback() {
                                            override fun onWriteFinished(pages: Array<PageRange>) {
                                                try {
                                                    descriptor.close()
                                                    val uri = FileProvider.getUriForFile(this@MainActivity,
                                                        "\${packageName}.fileprovider", pdfFile)
                                                    val send = Intent(Intent.ACTION_SEND).apply {
                                                        type = "application/pdf"
                                                        putExtra(Intent.EXTRA_SUBJECT, subject)
                                                        putExtra(Intent.EXTRA_TEXT, body)
                                                        putExtra(Intent.EXTRA_STREAM, uri)
                                                        clipData = ClipData.newUri(contentResolver, "PDF-Abrechnung", uri)
                                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                    }
                                                    startActivity(Intent.createChooser(send, "PDF-Abrechnung per E-Mail versenden"))
                                                } catch (e: Exception) {
                                                    Toast.makeText(this@MainActivity, "PDF konnte nicht angehängt werden: \${e.message}", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                            override fun onWriteFailed(error: CharSequence?) {
                                                try { descriptor.close() } catch (_: Exception) {}
                                                Toast.makeText(this@MainActivity, "PDF-Erstellung fehlgeschlagen: \${error ?: "Unbekannter Fehler"}", Toast.LENGTH_LONG).show()
                                            }
                                        })
                                } catch (e: Exception) {
                                    Toast.makeText(this@MainActivity, "PDF konnte nicht erstellt werden: \${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                            override fun onLayoutFailed(error: CharSequence?) {
                                Toast.makeText(this@MainActivity, "PDF-Layout fehlgeschlagen: \${error ?: "Unbekannter Fehler"}", Toast.LENGTH_LONG).show()
                            }
                        }, Bundle())
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "E-Mail konnte nicht vorbereitet werden: \${e.message}", Toast.LENGTH_LONG).show()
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
