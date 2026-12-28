package com.playmusic63.offline.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.playmusic63.offline.PlayMusicApp
import com.playmusic63.offline.audio.AudioEffectsManager
import com.playmusic63.offline.audio.PlaybackService
import com.playmusic63.offline.data.EqSettings
import com.playmusic63.offline.databinding.ActivityEqualizerBinding

class EqualizerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityEqualizerBinding
    private var service: PlaybackService? = null
    private var bound = false
    private lateinit var settings: EqSettings
    private val bandSeekBars = mutableListOf<SeekBar>()
    private val bandLabels = mutableListOf<TextView>()
    private var ignoreSpinner = true

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = (binder as PlaybackService.LocalBinder).getService()
            service = svc
            bound = true
            val outKey = svc.activeOutputKey()
            binding.eqToolbar.subtitle = "Profile: ${outKey.replaceFirstChar { it.uppercase() }}"
            settings = PlayMusicApp.instance.db.getEqForOutput(outKey)
            binding.switchEq.isChecked = settings.enabled
            syncBandsUi()
            binding.sbBass.progress = settings.bassBoost
            binding.sbVirt.progress = settings.virtualizer
            svc.applyEq(settings)
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null; bound = false }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEqualizerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applySystemBarPadding(
            root = binding.root,
            topView = binding.eqToolbar,
            bottomView = binding.bandsContainer,
            applyHorizontalOnRoot = true
        )
        WindowInsetsHelper.useLightSystemBarIcons(this, lightIcons = false)
        binding.eqToolbar.setNavigationOnClickListener { finish() }

        settings = PlayMusicApp.instance.db.eqSettings
        binding.switchEq.isChecked = settings.enabled
        binding.eqCurveView.eqEnabled = settings.enabled
        binding.eqCurveView.bandsDb = settings.bandsDb.copyOf()

        val presetNames = AudioEffectsManager.PRESETS.keys.toList() + "Custom"
        binding.spPreset.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, presetNames)
        binding.spPreset.setSelection(presetNames.indexOf(settings.preset).coerceAtLeast(0))
        binding.spPreset.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (ignoreSpinner) { ignoreSpinner = false; return }
                val name = presetNames[pos]
                val vals = AudioEffectsManager.PRESETS[name] ?: return
                settings = settings.copy(preset = name, bandsDb = vals.copyOf())
                syncBandsUi()
                persistAndApply()
            }
        }

        // Build Spotify-style device-adaptive 5-band Equalizer columns (fits any phone/tablet!)
        binding.bandsContainer.orientation = LinearLayout.HORIZONTAL
        val d = resources.displayMetrics.density
        AudioEffectsManager.FREQ_LABELS.forEachIndexed { idx, freq ->
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setPadding((2 * d).toInt(), (4 * d).toInt(), (2 * d).toInt(), (4 * d).toInt())
            }
            val tvDb = TextView(this).apply {
                setTextColor(Color.parseColor("#FF7043"))
                textSize = 11.5f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val sliderWrap = android.widget.FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (138 * d).toInt()
                )
            }
            val sb = SeekBar(this).apply {
                max = 24
                progress = settings.bandsDb[idx] + 12
                rotation = -90f
                progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FF5722"))
                thumbTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FF5722"))
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    (126 * d).toInt(),
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        val db = p - 12
                        tvDb.text = if (db > 0) "+${db}dB" else "${db}dB"
                        if (fromUser) {
                            val newBands = settings.bandsDb.copyOf().also { it[idx] = db }
                            settings = settings.copy(preset = "Custom", bandsDb = newBands)
                            binding.spPreset.setSelection(presetNames.indexOf("Custom"))
                            persistAndApply()
                        }
                    }
                })
            }
            val tvFreq = TextView(this).apply {
                text = freq
                setTextColor(Color.parseColor("#A9A9B2"))
                textSize = 11.5f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            sliderWrap.addView(sb)
            bandSeekBars.add(sb); bandLabels.add(tvDb)
            col.addView(tvDb); col.addView(sliderWrap); col.addView(tvFreq)
            binding.bandsContainer.addView(col)
        }
        syncBandsUi()

        binding.switchEq.setOnCheckedChangeListener { _, checked ->
            settings = settings.copy(enabled = checked)
            persistAndApply()
        }

        binding.sbBass.progress = settings.bassBoost
        binding.tvBassPct.text = "${settings.bassBoost}%"
        binding.sbBass.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                binding.tvBassPct.text = "$p%"
                if (fromUser) { settings = settings.copy(bassBoost = p); persistAndApply() }
            }
        })

        binding.sbVirt.progress = settings.virtualizer
        binding.tvVirtPct.text = "${settings.virtualizer}%"
        binding.sbVirt.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                binding.tvVirtPct.text = "$p%"
                if (fromUser) { settings = settings.copy(virtualizer = p); persistAndApply() }
            }
        })
    }

    private fun syncBandsUi() {
        settings.bandsDb.forEachIndexed { i, db ->
            bandSeekBars[i].progress = db + 12
            bandLabels[i].text = if (db > 0) "+${db}dB" else "${db}dB"
        }
    }

    private fun persistAndApply() {
        binding.eqCurveView.eqEnabled = settings.enabled
        binding.eqCurveView.bandsDb = settings.bandsDb.copyOf()
        PlayMusicApp.instance.db.eqSettings = settings
        service?.applyEq(settings)
    }

    override fun onStart() {
        super.onStart()
        bindService(Intent(this, PlaybackService::class.java).apply { action = PlaybackService.ACTION_LOCAL_BIND }, conn, Context.BIND_AUTO_CREATE)
    }

    override fun onStop() {
        super.onStop()
        if (bound) { unbindService(conn); bound = false }
    }
}
