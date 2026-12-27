package com.trailnav.offline.car

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.trailnav.offline.data.model.AppSettings
import com.trailnav.offline.data.model.TelemetryState
import com.trailnav.offline.ui.FormatUtils

/**
 * Large, driver-readable native Android HUD bar rendered directly on the Android Auto
 * MapLibre Presentation surface (SPEED • ELEV • HDG • GNSS + REC badge), dynamically
 * positioned inside Android Auto's unobscured visibleArea.
 */
class CarTelemetryOverlayView(context: Context) : LinearLayout(context) {

    private val speedPill: LinearLayout
    private val speedValueView: TextView
    private val speedUnitView: TextView
    private val elevLabelView: TextView
    private val elevValueView: TextView
    private val elevUnitView: TextView
    private val hdgLabelView: TextView
    private val hdgValueView: TextView
    private val gnssLabelView: TextView
    private val gnssValueView: TextView
    private val recBadgeView: TextView
    private val dividers = mutableListOf<View>()

    private var compactMode = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), dp(10), dp(18), dp(10))

        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(Color.parseColor("#EB0D1117"))
            setStroke(dp(2f), Color.parseColor("#485360"))
        }

        // 1. Highlighted Speedometer Pill (matches phone DrivingModeHud)
        speedPill = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(4), dp(14), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#FF161B22"))
                setStroke(dp(1.8f), COLOR_AMBER)
            }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        speedValueView = TextView(context).apply {
            text = "0.0"
            setTextColor(COLOR_AMBER)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f)
            setTypeface(Typeface.DEFAULT_BOLD)
            includeFontPadding = false
            maxLines = 1
        }
        speedUnitView = TextView(context).apply {
            text = "KM/H"
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(Typeface.DEFAULT_BOLD)
            includeFontPadding = false
            maxLines = 1
        }
        speedPill.addView(speedValueView)
        speedPill.addView(speedUnitView)
        addView(speedPill)

        addDivider()

        // 2. ELEV
        val elevRefs = addMetricColumn(
            label = "ELEV",
            labelColor = COLOR_TEXT_SECONDARY,
            valueColor = COLOR_LIME,
            valueSizeSp = 26f,
            unitSizeSp = 15f,
            withUnit = true
        )
        elevLabelView = elevRefs.labelView
        elevValueView = elevRefs.valueView
        elevUnitView = elevRefs.unitView!!

        addDivider()

        // 3. HDG
        val hdgRefs = addMetricColumn(
            label = "HDG",
            labelColor = COLOR_TEXT_SECONDARY,
            valueColor = COLOR_CYAN,
            valueSizeSp = 24f,
            unitSizeSp = 14f,
            withUnit = false
        )
        hdgLabelView = hdgRefs.labelView
        hdgValueView = hdgRefs.valueView

        addDivider()

        // 4. GNSS
        val gnssRefs = addMetricColumn(
            label = "GNSS",
            labelColor = COLOR_LIME,
            valueColor = COLOR_TEXT_PRIMARY,
            valueSizeSp = 24f,
            unitSizeSp = 14f,
            withUnit = false
        )
        gnssLabelView = gnssRefs.labelView
        gnssValueView = gnssRefs.valueView

        // 5. Optional REC badge (only visible while recording GPX track)
        recBadgeView = TextView(context).apply {
            text = "● REC"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(Typeface.DEFAULT_BOLD)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(COLOR_RED)
            }
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(14)
            }
        }
        addView(recBadgeView)
    }

    fun update(telemetry: TelemetryState, settings: AppSettings) {
        val (speedVal, speedUnit) = FormatUtils.formatSpeed(telemetry.speedMps, settings.unitSystem)
        val (elevVal, elevUnit) = FormatUtils.formatElevation(telemetry.altitudeMeters, settings.unitSystem)
        val hdgText = FormatUtils.formatHeadingCardinal(telemetry.bearingDegrees)
        val accText = FormatUtils.formatAccuracy(telemetry.accuracyMeters, settings.unitSystem)

        speedValueView.text = speedVal
        speedUnitView.text = speedUnit.uppercase()

        elevValueView.text = elevVal
        elevUnitView.text = elevUnit

        hdgValueView.text = hdgText

        gnssLabelView.text = if (telemetry.hasFix) "GNSS" else "NO FIX"
        gnssLabelView.setTextColor(if (telemetry.hasFix) COLOR_LIME else COLOR_RED)
        gnssValueView.text = accText

        if (telemetry.isRecording) {
            val dist = FormatUtils.formatDistance(telemetry.recordedDistanceMeters, settings.unitSystem)
            recBadgeView.text = "● REC $dist"
            recBadgeView.visibility = View.VISIBLE
        } else {
            recBadgeView.visibility = View.GONE
        }
    }

    /**
     * Positions the telemetry bar safely along the bottom of Android Auto's unobscured visibleArea
     * and adapts sizing slightly only if split-screen width is very narrow.
     */
    fun applyVisibleArea(visibleArea: Rect?, rootWidth: Int, rootHeight: Int) {
        val availWidth = when {
            visibleArea != null && !visibleArea.isEmpty -> visibleArea.width()
            rootWidth > 0 -> rootWidth
            else -> dp(700)
        }
        val shouldBeCompact = availWidth < dp(560)
        if (shouldBeCompact != compactMode) {
            compactMode = shouldBeCompact
            applySizing(shouldBeCompact)
        }

        val lp = (layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        val margin = dp(10)
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL

        if (visibleArea != null && rootWidth > 0 && rootHeight > 0 && !visibleArea.isEmpty) {
            lp.leftMargin = visibleArea.left.coerceAtLeast(0) + margin
            lp.rightMargin = (rootWidth - visibleArea.right).coerceAtLeast(0) + margin
            lp.bottomMargin = (rootHeight - visibleArea.bottom).coerceAtLeast(0) + margin
            lp.topMargin = visibleArea.top.coerceAtLeast(0) + margin
        } else {
            lp.leftMargin = dp(48)
            lp.rightMargin = dp(48)
            lp.bottomMargin = dp(14)
            lp.topMargin = dp(14)
        }
        layoutParams = lp
    }

    private fun applySizing(compact: Boolean) {
        val scale = if (compact) 0.80f else 1.0f
        setPadding(dp((18 * scale).toInt()), dp((10 * scale).toInt()), dp((18 * scale).toInt()), dp((10 * scale).toInt()))
        speedPill.setPadding(dp((14 * scale).toInt()), dp((4 * scale).toInt()), dp((14 * scale).toInt()), dp((4 * scale).toInt()))

        speedValueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f * scale)
        speedUnitView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * scale)

        elevLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f * scale)
        elevValueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f * scale)
        elevUnitView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * scale)

        hdgLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f * scale)
        hdgValueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f * scale)

        gnssLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f * scale)
        gnssValueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f * scale)

        recBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * scale)

        val divMargin = dp((16 * scale).toInt())
        val divHeight = dp((40 * scale).toInt())
        dividers.forEach { d ->
            d.layoutParams = LayoutParams(dp(1.5f), divHeight).apply {
                marginStart = divMargin
                marginEnd = divMargin
            }
        }
    }

    private data class MetricRefs(
        val labelView: TextView,
        val valueView: TextView,
        val unitView: TextView?
    )

    private fun addMetricColumn(
        label: String,
        labelColor: Int,
        valueColor: Int,
        valueSizeSp: Float,
        unitSizeSp: Float,
        withUnit: Boolean
    ): MetricRefs {
        val col = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }

        val labelTv = TextView(context).apply {
            text = label
            setTextColor(labelColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(Typeface.DEFAULT_BOLD)
            includeFontPadding = false
            maxLines = 1
        }
        col.addView(labelTv)

        val valueRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(2), 0, 0)
        }

        val valueTv = TextView(context).apply {
            text = "--"
            setTextColor(valueColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, valueSizeSp)
            setTypeface(Typeface.DEFAULT_BOLD)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        valueRow.addView(valueTv)

        var unitTv: TextView? = null
        if (withUnit) {
            unitTv = TextView(context).apply {
                text = ""
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, unitSizeSp)
                setTypeface(Typeface.DEFAULT_BOLD)
                includeFontPadding = false
                maxLines = 1
                setPadding(dp(3), 0, 0, dp(2))
            }
            valueRow.addView(unitTv)
        }

        col.addView(valueRow)
        addView(col)
        return MetricRefs(labelTv, valueTv, unitTv)
    }

    private fun addDivider() {
        val divider = View(context).apply {
            setBackgroundColor(Color.parseColor("#3E4854"))
            layoutParams = LayoutParams(dp(1.5f), dp(40)).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
            }
        }
        dividers.add(divider)
        addView(divider)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()

    companion object {
        private val COLOR_AMBER = Color.parseColor("#FFB300")
        private val COLOR_LIME = Color.parseColor("#76FF03")
        private val COLOR_CYAN = Color.parseColor("#00E5FF")
        private val COLOR_RED = Color.parseColor("#FF3D00")
        private val COLOR_TEXT_PRIMARY = Color.parseColor("#F0F6FC")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#9BA6B2")
    }
}
