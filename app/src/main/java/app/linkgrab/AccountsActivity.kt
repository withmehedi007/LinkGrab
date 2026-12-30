package app.linkgrab

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows which account is connected to each site. Tapping one opens the site with that account. */
class AccountsActivity : Activity() {
    private val scope = MainScope()
    private val asking = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_accounts)
    }

    override fun onResume() {
        super.onResume()
        show()
        // Ask by itself only once, to learn the name of a newly added account.
        for (site in Accounts.sites) {
            if (Accounts.file(this, site.name) != null && Accounts.status(this, site).checked == 0L) check(site)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun check(site: Accounts.Site) {
        if (!asking.add(site.name)) return
        show()
        scope.launch {
            withContext(Dispatchers.IO) { Accounts.check(applicationContext, site) }
            asking -= site.name
            show()
        }
    }

    private fun show() {
        val list = findViewById<ViewGroup>(R.id.sites)
        list.removeAllViews()
        for (site in Accounts.sites) list.addView(row(site, list))
    }

    private fun row(site: Accounts.Site, list: ViewGroup): View {
        val row = layoutInflater.inflate(R.layout.row_account, list, false)
        val added = Accounts.file(this, site.name) != null
        val status = Accounts.status(this, site)
        val gone = added && status.state == Accounts.LOGGED_OUT
        row.findViewById<TextView>(R.id.title).text = site.name
        row.findViewById<TextView>(R.id.state).text = when {
            !added -> getString(R.string.account_none)
            site.name in asking -> getString(R.string.account_checking)
            status.state == Accounts.CONNECTED -> getString(R.string.account_connected, status.name)
            status.state == Accounts.LOGGED_OUT -> getString(R.string.account_logged_out)
            status.state == Accounts.ATTENTION -> getString(R.string.account_attention)
            status.state == Accounts.UNKNOWN -> getString(R.string.account_unknown)
            else -> getString(R.string.account_added)
        }
        val checked = row.findViewById<TextView>(R.id.checked)
        checked.visibility = if (added && status.checked > 0) View.VISIBLE else View.GONE
        checked.text = getString(
            R.string.account_checked,
            DateUtils.formatDateTime(
                this, status.checked, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL,
            ),
        )
        val reload = row.findViewById<View>(R.id.reload)
        reload.visibility = if (added) View.VISIBLE else View.GONE
        reload.isEnabled = site.name !in asking
        reload.contentDescription = getString(R.string.account_reload, site.name)
        reload.setOnClickListener { check(site) }
        val change = row.findViewById<Button>(R.id.change)
        change.setText(if (gone) R.string.account_login else if (added) R.string.account_remove else R.string.account_add)
        change.contentDescription = "${change.text} ${site.name}"
        change.setOnClickListener { if (added && !gone) askRemove(site) else open(site, login = true) }
        if (added && !gone) row.setOnClickListener { open(site, login = false) }
        return row
    }

    private fun open(site: Accounts.Site, login: Boolean) = startActivity(
        Intent(this, LoginActivity::class.java).putExtra(LoginActivity.SITE, site.name).putExtra(LoginActivity.LOGIN, login),
    )

    private fun askRemove(site: Accounts.Site) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.account_remove_ask, site.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.account_remove) { _, _ ->
                Accounts.remove(this, site)
                show()
            }
            .show()
    }
}
