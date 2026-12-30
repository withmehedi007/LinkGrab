package app.linkgrab

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView

/** Add or remove the login for each site. */
class AccountsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_accounts)
    }

    override fun onResume() {
        super.onResume()
        val list = findViewById<ViewGroup>(R.id.sites)
        list.removeAllViews()
        for (site in Accounts.sites) {
            val row = layoutInflater.inflate(R.layout.row, list, false)
            val added = Accounts.file(this, site.name) != null
            row.findViewById<TextView>(R.id.title).text = site.name
            row.findViewById<TextView>(R.id.detail).setText(if (added) R.string.account_added else R.string.account_none)
            val button = row.findViewById<Button>(R.id.retry)
            button.setText(if (added) R.string.account_remove else R.string.account_add)
            button.contentDescription = "${button.text} ${site.name}"
            button.setOnClickListener { if (added) askRemove(site) else login(site) }
            list.addView(row)
        }
    }

    private fun login(site: Accounts.Site) =
        startActivity(Intent(this, LoginActivity::class.java).putExtra(LoginActivity.SITE, site.name))

    private fun askRemove(site: Accounts.Site) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.account_remove_ask, site.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.account_remove) { _, _ ->
                Accounts.remove(this, site)
                onResume()
            }
            .show()
    }
}
