package com.reyt.minecrafttracking

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout

/** Independent 90-degree controls intended for the top-left corner of the camera preview. */
class RotationControls(
    context: Context,
    initialCameraRotation: Int = 0,
    initialTrackingRotation: Int = 0,
    private val onCameraRotation: (Int) -> Unit,
    private val onTrackingRotation: (Int) -> Unit
) : LinearLayout(context) {
    var cameraRotation: Int = normalize(initialCameraRotation)
        private set
    var trackingRotation: Int = normalize(initialTrackingRotation)
        private set

    private val cameraButton = makeButton(context)
    private val trackingButton = makeButton(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.TOP or Gravity.START
        cameraButton.setOnClickListener {
            cameraRotation = normalize(cameraRotation + 90)
            renderLabels()
            onCameraRotation(cameraRotation)
        }
        trackingButton.setOnClickListener {
            trackingRotation = normalize(trackingRotation + 90)
            renderLabels()
            onTrackingRotation(trackingRotation)
        }
        addView(cameraButton, LayoutParams(dp(context, 76), dp(context, 38)).apply {
            rightMargin = dp(context, 6)
        })
        addView(trackingButton, LayoutParams(dp(context, 76), dp(context, 38)))
        renderLabels()
    }

    private fun renderLabels() {
        cameraButton.text = "CAM ${cameraRotation}°"
        trackingButton.text = "HAND ${trackingRotation}°"
        cameraButton.contentDescription = "Поворот изображения камеры: ${cameraRotation} градусов"
        trackingButton.contentDescription = "Поворот трекинга рук: ${trackingRotation} градусов"
    }

    private fun makeButton(context: Context) = Button(context).apply {
        textSize = 10f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(0xCC172235.toInt())
            cornerRadius = dp(context, 10).toFloat()
            setStroke(dp(context, 1), 0xFF79C7FF.toInt())
        }
        minHeight = 0; minimumHeight = 0; minWidth = 0; minimumWidth = 0
        stateListAnimator = null
        elevation = dp(context, 3).toFloat()
        setPadding(dp(context, 4), 0, dp(context, 4), 0)
    }

    companion object {
        fun normalize(degrees: Int): Int = ((degrees % 360) + 360) % 360
        private fun dp(context: Context, value: Int) =
            (value * context.resources.displayMetrics.density).toInt()
    }
}
