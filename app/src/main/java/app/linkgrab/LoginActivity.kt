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

/**
 * The site's own page inside the app, for logging in or for looking at a connected account. After a login,
 * "Save" keeps the cookies. When looking at an account, the newest cookies are kept on closing, because
 * sites replace them now and then.
 */
class LoginActivity : Activity() {
    private lateinit var site: Accounts.Site
    private var login = true
    private lateinit var web: WebView
    private val cookies: CookieManager get() = CookieManager.getInstance()

    private val watch = object : Runnable {
        override fun run() {
            findViewById<Button>(R.id.save).isEnabled = !login || site.loggedIn(cookies.getCookie(site.home))
            web.postDelayed(this, 1000)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        site = Accounts.site(intent.getStringExtra(SITE)) ?: return finish()
        login = intent.getBooleanExtra(LOGIN, true)
        setContentView(R.layout.activity_login)
        if (!login) {
            findViewById<TextView>(R.id.hint).setText(R.string.open_hint)
            findViewById<Button>(R.id.save).setText(R.string.done)
        }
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
        findViewById<Button>(R.id.save).setOnClickListener { if (login) save() else finish() }
        forgetBrowsing { if (login) web.loadUrl(site.loginUrl) else openAccount() }
    }

    private fun openAccount() {
        val saved = Accounts.split(Accounts.header(this, site))
        for ((name, value) in saved) {
            // Cookies named "__Host-" are not allowed to carry a domain.
            val domain = if (name.startsWith("__Host-")) "" else "; Domain=.${site.domain}"
            cookies.setCookie(site.home, "$name=$value; Path=/; Secure; Max-Age=31536000$domain")
        }
        cookies.flush()
        opened = true
        web.loadUrl(site.home)
    }

    private var opened = false

    /** Keeps what the site changed while the account was open. */
    private fun keepOpenedAccount() {
        if (login || !opened || Accounts.file(this, site.name) == null) return
        val current = cookies.getCookie(site.home)
        if (site.loggedIn(current)) Accounts.save(this, site, current) else Accounts.markLoggedOut(this, site)
    }

    /** Always shows which site the password is being typed into. */
    private fun showAddress(url: String) {
        findViewById<TextView>(R.id.address).text = Uri.parse(url).host
    }

    private fun save() {
        val current = cookies.getCookie(site.home)
        if (!site.loggedIn(current)) return
        Accounts.saveNew(this, site, current)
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

    /** Before the Accounts page comes back, so that it already shows the new state. */
    override fun finish() {
        if (::site.isInitialized) keepOpenedAccount()
        super.finish()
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
        const val LOGIN = "login"
    }
}
