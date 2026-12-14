package com.vakrokti.kdpwidget

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val intervalValues = longArrayOf(0L, 1L, 2L, 3L, 6L)
    private val intervalLabels = arrayOf(
        "Manual only",
        "Every 1 hour",
        "Every 2 hours",
        "Every 3 hours",
        "Every 6 hours"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        setupIntervalSpinner()
        setupButtons()

        // Ensure default periodic schedule is registered
        KdpSyncWorker.schedulePeriodic(this, KdpStore.getIntervalHours(this))
    }

    override fun onResume() {
        super.onResume()
        renderSnapshot(KdpStore.load(this))
    }

    private fun setupIntervalSpinner() {
        val spinner = findViewById<Spinner>(R.id.spinner_interval)
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, intervalLabels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter

        val currentHours = KdpStore.getIntervalHours(this)
        val initialIdx = intervalValues.indexOf(currentHours).takeIf { it >= 0 } ?: 2
        spinner.setSelection(initialIdx, false)

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                val chosen = intervalValues[position]
                KdpStore.setIntervalHours(this@MainActivity, chosen)
                KdpSyncWorker.schedulePeriodic(this@MainActivity, chosen)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun setupButtons() {
        findViewById<Button>(R.id.btn_sign_in).setOnClickListener {
            startActivity(Intent(this, KdpLoginActivity::class.java))
        }

        findViewById<Button>(R.id.btn_sync_now).setOnClickListener {
            syncInForeground()
        }
    }

    private fun syncInForeground() {
        KdpStore.setSyncing(this, syncing = true, status = "Syncing with KDP...")
        renderSnapshot(KdpStore.load(this))
        KdpWidgetProvider.updateAllWidgets(this)

        lifecycleScope.launch {
            when (val res = KdpWebViewFetcher.fetch(this@MainActivity)) {
                is FetchResult.Success -> {
                    KdpStore.save(this@MainActivity, res.snapshot)
                }
                is FetchResult.AuthRequired -> {
                    val cur = KdpStore.load(this@MainActivity)
                    KdpStore.save(
                        this@MainActivity,
                        cur.copy(
                            isSyncing = false,
                            authRequired = true,
                            statusMessage = "Session expired. Tap Sign in to KDP"
                        )
                    )
                }
                is FetchResult.Failure -> {
                    val cur = KdpStore.load(this@MainActivity)
                    KdpStore.save(
                        this@MainActivity,
                        cur.copy(
                            isSyncing = false,
                            statusMessage = res.reason
                        )
                    )
                }
            }
            val latest = KdpStore.load(this@MainActivity)
            renderSnapshot(latest)
            KdpWidgetProvider.updateAllWidgets(this@MainActivity)
        }
    }

    private fun renderSnapshot(s: KdpSnapshot) {
        findViewById<TextView>(R.id.tv_main_col_royalties).text = "ROYALTIES (${s.currency})"

        findViewById<TextView>(R.id.tv_main_today_royalties).text = s.today.royalties
        findViewById<TextView>(R.id.tv_main_today_orders).text = s.today.orders
        findViewById<TextView>(R.id.tv_main_today_kenp).text = s.today.kenp

        findViewById<TextView>(R.id.tv_main_yesterday_royalties).text = s.yesterday.royalties
        findViewById<TextView>(R.id.tv_main_yesterday_orders).text = s.yesterday.orders
        findViewById<TextView>(R.id.tv_main_yesterday_kenp).text = s.yesterday.kenp

        findViewById<TextView>(R.id.tv_main_month_royalties).text = s.thisMonth.royalties
        findViewById<TextView>(R.id.tv_main_month_orders).text = s.thisMonth.orders
        findViewById<TextView>(R.id.tv_main_month_kenp).text = s.thisMonth.kenp

        val status = when {
            s.isSyncing -> "Syncing with KDP..."
            s.authRequired -> s.statusMessage
            else -> s.formattedUpdatedTime()
        }
        findViewById<TextView>(R.id.tv_main_status).text = status
    }
}
