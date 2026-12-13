package com.example.ytskipper

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.button.MaterialButton

// Owner-only: shows what each listed app has taught the learner.
class AppsActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (BuildConfig.FLAVOR == "beta") {
            finish()
            return
        }
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        applyUiMode()
        render()
    }

    private fun applyUiMode() {
        val cfg = resources.configuration
        val mask = android.content.res.Configuration.UI_MODE_NIGHT_MASK
        val want = if (Prefs.oldTheme(this)) {
            android.content.res.Configuration.UI_MODE_NIGHT_NO
        } else {
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        if ((cfg.uiMode and mask) != want) {
            cfg.uiMode = (cfg.uiMode and mask.inv()) or want
            @Suppress("DEPRECATION")
            resources.updateConfiguration(cfg, resources.displayMetrics)
        }
    }

    private fun render() {
        val d = AdLearner.load(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg))
            setPadding(dp(24), dp(16), dp(24), dp(32))
        }

        val back = TextView(this).apply {
            text = "‹"
            textSize = 30f
            setTextColor(getColor(R.color.text_primary))
            gravity = Gravity.CENTER
            setPadding(0, 0, dp(12), 0)
            setOnClickListener { finish() }
        }
        root.addView(back)

        root.addView(TextView(this).apply {
            text = "Learned apps"
            textSize = 24f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            setPadding(0, dp(12), 0, 0)
        })
        root.addView(TextView(this).apply {
            text = "Counters only · no page text is stored"
            textSize = 12f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(4), 0, dp(16))
        })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(getColor(R.color.surface))
                setStroke(dp(1), getColor(R.color.divider))
            }
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }

        for ((i, pkg) in Config.LEARN_APPS.withIndex()) {
            val app = d.apps?.get(pkg)
            val n = app?.n ?: 0
            val rule = AdLearner.ruleFor(app)
            val mode = AdLearner.modeFor(d, pkg)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(12))
                val tv = TypedValue()
                if (theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                    setBackgroundResource(tv.resourceId)
                }
                setOnClickListener {
                    AdLearner.setMode(this@AppsActivity, pkg, AdLearner.nextMode(mode))
                    render()
                }
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply {
                text = Config.appName(pkg)
                textSize = 14f
                setTextColor(getColor(R.color.text_primary))
                setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            })
            col.addView(TextView(this).apply {
                text = "$n reviews · ${rule?.toString() ?: "no rule yet"}"
                textSize = 12f
                setTextColor(getColor(R.color.text_muted))
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = when (mode) {
                    "active" -> "Active"
                    "off" -> "Off"
                    else -> "Learn"
                }
                textSize = 12f
                setTextColor(
                    if (mode == "active") getColor(R.color.text_primary) else getColor(R.color.text_muted)
                )
                setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            })
            card.addView(row)
            if (i < Config.LEARN_APPS.size - 1) {
                card.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                    setBackgroundColor(getColor(R.color.divider))
                })
            }
        }
        root.addView(card)
        root.addView(TextView(this).apply {
            text = "Tap an app to switch mode · training stops at ${Config.TRAIN_LIMIT} reviews"
            textSize = 12f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(12), 0, dp(16))
        })

        root.addView(button("Stop training now", getColor(R.color.accent)) {
            AdLearner.stopTraining(this)
            render()
        })
        root.addView(button("Restart training", getColor(R.color.text_primary)) {
            AdLearner.restartTraining(this)
            render()
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(8) })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.bg))
            addView(root)
        })
    }

    private fun button(textValue: String, color: Int, onClick: () -> Unit): MaterialButton =
        MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = textValue
            textSize = 14f
            setTextColor(color)
            cornerRadius = dp(12)
            strokeWidth = dp(1)
            strokeColor = android.content.res.ColorStateList.valueOf(getColor(R.color.divider))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
            setOnClickListener { onClick() }
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
