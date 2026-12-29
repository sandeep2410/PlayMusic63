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

        val accent = PlayMusicApp.instance.db.getAccentColorInt()
        val accentList = android.content.res.ColorStateList.valueOf(accent)
        binding.root.setBackgroundColor(PlayMusicApp.instance.db.getWindowBgColorInt())
        binding.eqToolbar.setBackgroundColor(if (PlayMusicApp.instance.db.amoledBlack) Color.BLACK else Color.parseColor("#131318"))
        binding.spPreset.backgroundTintList = accentList
        binding.sbBass.progressTintList = accentList
        binding.sbBass.thumbTintList = accentList
        binding.sbVirt.progressTintList = accentList
        binding.sbVirt.thumbTintList = accentList
        binding.tvBassPct.setTextColor(accent)
        binding.tvVirtPct.setTextColor(accent)

        val d = resources.displayMetrics.density
        // Quick one-tap preset pills for every genre
        fun renderPresetChips() {
            binding.eqPresetChips.removeAllViews()
            AudioEffectsManager.PRESETS.keys.forEach { presetName ->
                val active = settings.preset.equals(presetName, ignoreCase = true)
                val chip = TextView(this).apply {
                    text = presetName
                    textSize = 12f
                    setTextColor(if (active) ResponsiveUi.onAccentColor(accent) else Color.parseColor("#CFCFD8"))
                    setPadding((14 * d).toInt(), (7 * d).toInt(), (14 * d).toInt(), (7 * d).toInt())
                    background = if (active) {
                        ResponsiveUi.roundedBg(accent, 18f * d)
                    } else {
                        ResponsiveUi.roundedBg(Color.parseColor("#24242E"), 18f * d, Color.parseColor("#20FFFFFF"), 1)
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = (8 * d).toInt() }
                    setOnClickListener {
                        val vals = AudioEffectsManager.PRESETS[presetName] ?: return@setOnClickListener
                        settings = settings.copy(preset = presetName, bandsDb = vals.copyOf())
                        binding.spPreset.setSelection(presetNames.indexOf(presetName).coerceAtLeast(0))
                        syncBandsUi()
                        persistAndApply()
                        renderPresetChips()
                    }
                }
                binding.eqPresetChips.addView(chip)
            }
        }
        renderPresetChips()

        // Build device-adaptive 5-band Equalizer columns (fits any phone/tablet!)
        binding.bandsContainer.orientation = LinearLayout.HORIZONTAL
        val sliderBoxH = resources.getDimensionPixelSize(com.playmusic63.offline.R.dimen.eq_slider_height)
        val sliderLen = (sliderBoxH - (14 * d).toInt()).coerceAtLeast((100 * d).toInt())
        AudioEffectsManager.FREQ_LABELS.forEachIndexed { idx, freq ->
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setPadding((2 * d).toInt(), (4 * d).toInt(), (2 * d).toInt(), (4 * d).toInt())
            }
            val tvDb = TextView(this).apply {
                setTextColor(accent)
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
                    sliderBoxH
                )
            }
            val sb = SeekBar(this).apply {
                max = 24
                progress = settings.bandsDb[idx] + 12
                rotation = -90f
                progressTintList = accentList
                thumbTintList = accentList
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    sliderLen,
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
                            renderPresetChips()
                        }
                    }
                })
            }
            val tvFreq = TextView(this).apply {
                text = freq
                setTextColor(Color.parseColor("#B4B4BE"))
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
