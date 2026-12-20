package com.pixel.buttonremapper.ui

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.pixel.buttonremapper.R
import com.pixel.buttonremapper.data.MappingRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val icon: Drawable?
)

/**
 * Searchable dialog listing all launchable apps on the Pixel (pinning Google Pay / Google Wallet
 * near the top when installed).
 */
object AppPickerDialog {

    fun show(
        context: Context,
        onAppSelected: (packageName: String, appLabel: String) -> Unit
    ) {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface))
            setPadding(context.dp(16), context.dp(16), context.dp(16), context.dp(12))
        }

        val searchBox = EditText(context).apply {
            hint = "Search apps (e.g. Google Pay, Camera, Spotify)..."
            setHintTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 15f
            setSingleLine(true)
            setBackgroundResource(R.drawable.bg_button_secondary)
            setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))
        }
        root.addView(
            searchBox,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(12) }
        )

        val progressBar = ProgressBar(context).apply {
            isIndeterminate = true
        }
        val loadingWrap = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            setPadding(0, context.dp(24), 0, context.dp(24))
            addView(progressBar)
        }
        root.addView(loadingWrap)

        val listView = ListView(context).apply {
            divider = null
            visibility = View.GONE
        }
        root.addView(
            listView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(380))
        )

        val dialog = AlertDialog.Builder(context)
            .setTitle("Select App to Launch")
            .setView(root)
            .setNegativeButton("Cancel", null)
            .create()

        var allApps: List<InstalledAppItem> = emptyList()
        var filteredApps: List<InstalledAppItem> = emptyList()

        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = filteredApps.size
            override fun getItem(position: Int): InstalledAppItem = filteredApps[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val item = filteredApps[position]
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(context.dp(10), context.dp(10), context.dp(10), context.dp(10))
                }
                val iconView = ImageView(context).apply {
                    setImageDrawable(item.icon)
                }
                row.addView(
                    iconView,
                    LinearLayout.LayoutParams(context.dp(38), context.dp(38)).apply {
                        marginEnd = context.dp(12)
                    }
                )

                val textCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                }
                val title = TextView(context).apply {
                    text = item.label
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 15f
                    setTypeface(typeface, Typeface.BOLD)
                }
                val subtitle = TextView(context).apply {
                    text = item.packageName
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    textSize = 12f
                }
                textCol.addView(title)
                textCol.addView(subtitle)
                row.addView(
                    textCol,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                return row
            }
        }
        listView.adapter = adapter

        listView.setOnItemClickListener { _, _, position, _ ->
            val selected = filteredApps.getOrNull(position) ?: return@setOnItemClickListener
            dialog.dismiss()
            onAppSelected(selected.packageName, selected.label)
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim()?.lowercase().orEmpty()
                filteredApps = if (query.isEmpty()) {
                    allApps
                } else {
                    allApps.filter {
                        it.label.lowercase().contains(query) ||
                            it.packageName.lowercase().contains(query)
                    }
                }
                adapter.notifyDataSetChanged()
            }

            override fun afterTextChanged(s: Editable?) = Unit
        })

        val job = Job()
        val scope = CoroutineScope(Dispatchers.Main + job)
        dialog.setOnDismissListener { job.cancel() }

        dialog.show()

        scope.launch {
            val loaded = withContext(Dispatchers.IO) { loadLaunchableApps(context) }
            allApps = loaded
            filteredApps = loaded
            loadingWrap.visibility = View.GONE
            listView.visibility = View.VISIBLE
            adapter.notifyDataSetChanged()
        }
    }

    private fun loadLaunchableApps(context: Context): List<InstalledAppItem> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, 0)
        val gpayPackages = MappingRepository.GOOGLE_PAY_CANDIDATES.map { it.first }.toSet()

        val seen = HashSet<String>()
        val items = mutableListOf<InstalledAppItem>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (!seen.add(pkg)) continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
            val icon = runCatching { ri.loadIcon(pm) }.getOrNull()
            items.add(InstalledAppItem(pkg, label, icon))
        }

        // Pin Google Pay / Google Wallet first, then sort alphabetically.
        return items.sortedWith(
            compareByDescending<InstalledAppItem> { it.packageName in gpayPackages }
                .thenBy { it.label.lowercase() }
        )
    }
}
