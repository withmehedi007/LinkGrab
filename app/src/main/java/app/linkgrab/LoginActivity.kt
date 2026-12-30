package app.linkgrab

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.TextView
import android.widget.Toast

/** The site's own login page. After login, "Save" keeps the cookies and closes the page. */
class LoginActivity : Activity() {
    private lateinit var site: Accounts.Site
    private lateinit var web: WebView
    private val cookies: CookieManager get() = CookieManager.getInstance()

    private val watch = object : Runnable {
        override fun run() {
            findViewById<Button>(R.id.save).isEnabled = site.loggedIn(cookies.getCookie(site.home))
            web.postDelayed(this, 1000)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        site = Accounts.site(intent.getStringExtra(SITE)) ?: return finish()
        setContentView(R.layout.activity_login)
        WebView.setWebContentsDebuggingEnabled(false)
        web = findViewById(R.id.web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.webViewClient = object : WebViewClient() {
            // Sites try to open their own app with links like "snssdk1233://". Stay on the web page.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.scheme != "https"

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = showAddress(url)
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = showAddress(url)
        }
        findViewById<Button>(R.id.save).setOnClickListener { save() }
        forgetBrowsing { web.loadUrl(site.loginUrl) }
    }

    /** Always shows which site the password is being typed into. */
    private fun showAddress(url: String) {
        findViewById<TextView>(R.id.address).text = Uri.parse(url).host
    }

    private fun save() {
        val current = cookies.getCookie(site.home)
        if (!site.loggedIn(current)) return
        Accounts.save(this, site, current)
        Toast.makeText(this, getString(R.string.account_saved, site.name), Toast.LENGTH_LONG).show()
        finish()
    }

    /** The saved account file is the only copy, so the page's own cookies are cleared before and after. */
    private fun forgetBrowsing(then: () -> Unit) {
        WebStorage.getInstance().deleteAllData()
        cookies.removeAllCookies {
            cookies.flush()
            then()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) web.post(watch)
    }

    override fun onPause() {
        if (::web.isInitialized) web.removeCallbacks(watch)
        super.onPause()
    }

    @Deprecated("Used on Android versions before the new back gesture")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            web.destroy()
            if (isFinishing) forgetBrowsing {}
        }
        super.onDestroy()
    }

    companion object {
        const val SITE = "site"
    }
}
