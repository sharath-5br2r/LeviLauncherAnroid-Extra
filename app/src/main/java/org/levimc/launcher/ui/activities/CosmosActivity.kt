package org.levimc.launcher.ui.activities

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import org.levimc.launcher.R
import android.text.Html

class CosmosActivity : BaseActivity() {

    private lateinit var settingsItemsContainer: LinearLayout

    companion object {
        const val COSMOS_VERSION = "1.1.2"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_cosmos)

        findViewById<TextView>(R.id.tv_cosmos_version).text =
            getString(R.string.cosmos_version, COSMOS_VERSION)

        settingsItemsContainer = findViewById(R.id.cosmos_settings_container)

        val git = org.levimc.launcher.core.mods.inbuilt.cosmos.CosmosResponsesGit(this)

        addButtonItem("Cosmos Database Update") {
            Toast.makeText(this, "Checking for Cosmos Database update...", Toast.LENGTH_SHORT).show()
            git.forceUpdate {
                runOnUiThread {
                    updateChangelogUI(git)
                    val tagName = git.tagName
                    val msg = if (!tagName.isNullOrEmpty()) {
                        "Cosmos Database is up to date ($tagName)!"
                    } else {
                        "Cosmos Database is up to date!"
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }

        updateChangelogUI(git)
    }

    private fun updateChangelogUI(git: org.levimc.launcher.core.mods.inbuilt.cosmos.CosmosResponsesGit) {
        val changelogTv = findViewById<TextView>(R.id.tv_cosmos_changelog) ?: return
        val changelogText = git.changelog
        if (changelogText.isNullOrEmpty()) {
            changelogTv.text = "No changelog available."
        } else {
            val formattedText = changelogText
                .replace("\r\n", "<br/>")
                .replace("\n", "<br/>")
                .replace(Regex("\\*\\*(.*?)\\*\\*"), "<b>$1</b>")

            changelogTv.text = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                Html.fromHtml(formattedText, Html.FROM_HTML_MODE_COMPACT)
            } else {
                @Suppress("DEPRECATION")
                Html.fromHtml(formattedText)
            }
        }
    }


    private fun addButtonItem(label: String, onClick: () -> Unit) {
        val button = MaterialButton(this).apply {
            text = label
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (16 * resources.displayMetrics.density).toInt()
            }
            setOnClickListener { onClick() }
        }
        settingsItemsContainer.addView(button)
    }
}